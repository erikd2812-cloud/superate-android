import { createClient } from "npm:@supabase/supabase-js@2";

const jsonHeaders = { "Content-Type": "application/json" };

function encodeBase64Url(value: Uint8Array | string): string {
  const bytes = typeof value === "string" ? new TextEncoder().encode(value) : value;
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

function constantTimeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let result = 0;
  for (let i = 0; i < a.length; i++) result |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return result === 0;
}

function pemToBytes(pem: string): Uint8Array {
  const body = pem.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "");
  const binary = atob(body);
  return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}

async function createGoogleAccessToken(serviceAccount: {
  client_email: string;
  private_key: string;
  token_uri?: string;
}): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const header = encodeBase64Url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = encodeBase64Url(JSON.stringify({
    iss: serviceAccount.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: serviceAccount.token_uri ?? "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  }));
  const unsigned = header + "." + claims;
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToBytes(serviceAccount.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(unsigned),
  );
  const assertion = unsigned + "." + encodeBase64Url(new Uint8Array(signature));
  const tokenResponse = await fetch(serviceAccount.token_uri ?? "https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  const tokenBody = await tokenResponse.json();
  if (!tokenResponse.ok || typeof tokenBody.access_token !== "string") {
    throw new Error("Google OAuth no pudo emitir el token de acceso.");
  }
  return tokenBody.access_token;
}

Deno.serve(async (request: Request) => {
  if (request.method !== "POST") {
    return new Response(JSON.stringify({ error: "Method not allowed" }), { status: 405, headers: jsonHeaders });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  const supabase = createClient(supabaseUrl, serviceRoleKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const { data: webhookSecret, error: secretError } = await supabase.rpc("get_push_webhook_secret");
  const providedSecret = request.headers.get("x-push-secret") ?? "";
  if (secretError || typeof webhookSecret !== "string" ||
      !constantTimeEqual(webhookSecret, providedSecret)) {
    return new Response(JSON.stringify({ error: "Unauthorized webhook" }), { status: 401, headers: jsonHeaders });
  }

  const serviceAccountRaw = Deno.env.get("FCM_SERVICE_ACCOUNT_JSON") ?? "";
  if (!serviceAccountRaw) {
    return new Response(JSON.stringify({ error: "FCM is not configured" }), { status: 503, headers: jsonHeaders });
  }

  try {
    const event = await request.json();

    // Safe diagnostic path: authenticates with Google OAuth and validates the
    // FCM HTTP v1 endpoint without delivering a message or reading user tokens.
    if (event?.action === "validate_config") {
      const serviceAccount = JSON.parse(serviceAccountRaw);
      const projectId = serviceAccount.project_id;
      if (projectId !== "superate-apk" || !serviceAccount.client_email || !serviceAccount.private_key) {
        throw new Error("La cuenta de servicio FCM no corresponde al proyecto configurado.");
      }
      const accessToken = await createGoogleAccessToken(serviceAccount);
      const validationResponse = await fetch(
        `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(projectId)}/messages:send`,
        {
          method: "POST",
          headers: {
            "Authorization": `Bearer ${accessToken}`,
            "Content-Type": "application/json",
          },
          body: JSON.stringify({
            validate_only: true,
            message: {
              token: "FCM_VALIDATION_ONLY_INVALID_REGISTRATION_TOKEN",
              data: {
                notification_id: "validation-only",
                notification_type: "configuration_check",
              },
              android: { priority: "high" },
            },
          }),
        },
      );
      const validationBody = await validationResponse.json().catch(() => ({}));
      const fcmErrorCode = validationBody?.error?.status ?? null;
      const apiAcceptedAuthentication = validationResponse.status !== 401 &&
        validationResponse.status !== 403 &&
        validationResponse.status !== 404;
      return new Response(JSON.stringify({
        configuration_valid: true,
        oauth_authenticated: true,
        fcm_endpoint_reached: true,
        fcm_api_authorized: apiAcceptedAuthentication,
        validate_only: true,
        validation_http_status: validationResponse.status,
        validation_error_code: fcmErrorCode,
        no_message_delivered: true,
      }), { status: apiAcceptedAuthentication ? 200 : 502, headers: jsonHeaders });
    }

    if (event?.type !== "INSERT" || event?.table !== "app_notifications" || event?.schema !== "public") {
      return new Response(JSON.stringify({ ignored: true }), { status: 200, headers: jsonHeaders });
    }

    const notification = event.record;
    if (!notification?.id || !notification?.recipient_user_id || !notification?.notification_type) {
      return new Response(JSON.stringify({ error: "Invalid notification event" }), { status: 400, headers: jsonHeaders });
    }

    const notificationType = String(notification.notification_type).trim().toLowerCase();
    const notificationCategory = String(notification.category ?? "").trim().toLowerCase();
    if (notificationType === "news" || notificationType.startsWith("news_") || notificationCategory === "news") {
      return new Response(JSON.stringify({ sent: 0, reason: "news_is_in_app_only" }), { status: 200, headers: jsonHeaders });
    }

    const { data: tokenRows, error: tokenError } = await supabase
      .rpc("get_active_push_tokens_for_notification", {
        p_user_id: notification.recipient_user_id,
      });
    if (tokenError) throw tokenError;
    const tokens = (tokenRows ?? []).map((row: { token: string }) => row.token);

    if (tokens.length === 0) {
      return new Response(JSON.stringify({ sent: 0, reason: "no_active_session_tokens" }), { status: 200, headers: jsonHeaders });
    }

    const serviceAccount = JSON.parse(serviceAccountRaw);
    const projectId = serviceAccount.project_id;
    if (!projectId || !serviceAccount.client_email || !serviceAccount.private_key) {
      throw new Error("La cuenta de servicio FCM está incompleta.");
    }
    const accessToken = await createGoogleAccessToken(serviceAccount);

    let sent = 0;
    let failed = 0;
    for (const token of tokens) {
      const response = await fetch(
        `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(projectId)}/messages:send`,
        {
          method: "POST",
          headers: {
            "Authorization": `Bearer ${accessToken}`,
            "Content-Type": "application/json",
          },
          body: JSON.stringify({
            message: {
              token,
              data: {
                notification_id: String(notification.id),
                notification_type: String(notification.notification_type),
              },
              android: { priority: "high" },
            },
          }),
        },
      );
      if (response.ok) sent++;
      else failed++;
    }

    return new Response(JSON.stringify({ sent, failed }), { status: 200, headers: jsonHeaders });
  } catch (_error) {
    return new Response(JSON.stringify({ error: "Push dispatch failed" }), { status: 500, headers: jsonHeaders });
  }
});
