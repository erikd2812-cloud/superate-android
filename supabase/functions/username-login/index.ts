import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

function response(body: Record<string, unknown>, status: number) {
  return Response.json(body, {
    status,
    headers: {
      "Cache-Control": "no-store, max-age=0",
      "Pragma": "no-cache",
      "X-Content-Type-Options": "nosniff",
      "Referrer-Policy": "no-referrer",
    },
  });
}

function requestIp(req: Request): string {
  return req.headers.get("cf-connecting-ip")
    ?? req.headers.get("x-forwarded-for")?.split(",")[0]?.trim()
    ?? "unknown";
}

async function isRateLimited(admin: any, scope: string, value: string, maxAttempts: number): Promise<boolean> {
  const input = new TextEncoder().encode(scope + ":" + value.trim().toLowerCase());
  const digest = await crypto.subtle.digest("SHA-256", input);
  const keyHash = Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, "0"))
    .join("");
  const { data, error } = await admin.rpc("consume_auth_rate_limit", {
    p_scope: scope,
    p_key_hash: keyHash,
    p_max_attempts: maxAttempts,
    p_window_seconds: 60,
  });
  if (error) throw error;
  return data !== true;
}

Deno.serve(async (req: Request) => {
  if (req.headers.has("origin")) return response({ error: "INVALID_REQUEST" }, 403);
  if (req.method !== "POST") return response({ error: "METHOD_NOT_ALLOWED" }, 405);

  const url = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!url || !anonKey || !serviceKey) return response({ error: "AUTH_SERVICE_UNAVAILABLE" }, 503);

  const admin = createClient(url, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  try {
    if (await isRateLimited(admin, "username-login-ip", requestIp(req), 8)) {
      return response({ error: "TOO_MANY_ATTEMPTS" }, 429);
    }
  } catch (error) {
    console.error("username-login rate-limit service failed:", error);
    return response({ error: "AUTH_SERVICE_UNAVAILABLE" }, 503);
  }

  try {
    const payload = await req.json();
    const username = String(payload?.username ?? "").trim().toLowerCase();
    const password = payload?.password;

    if (await isRateLimited(admin, "username-login-user", username || "invalid", 5)) {
      return response({ error: "TOO_MANY_ATTEMPTS" }, 429);
    }
    if (!/^[a-z0-9_]{3,20}$/.test(username) || typeof password !== "string" || password.length === 0) {
      return response({ error: "INVALID_CREDENTIALS" }, 401);
    }

    const { data: account, error: lookupError } = await admin
      .from("user_access")
      .select("email,status")
      .eq("username", username)
      .maybeSingle();

    if (lookupError || !account?.email || account.status !== "approved") {
      return response({ error: "INVALID_CREDENTIALS" }, 401);
    }

    const auth = createClient(url, anonKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });
    const { data, error } = await auth.auth.signInWithPassword({
      email: account.email,
      password,
    });

    if (error || !data.session) return response({ error: "INVALID_CREDENTIALS" }, 401);

    return response({
      access_token: data.session.access_token,
      refresh_token: data.session.refresh_token,
      expires_in: data.session.expires_in,
      token_type: data.session.token_type,
    }, 200);
  } catch (error) {
    console.error("username-login request failed:", error);
    return response({ error: "AUTH_SERVICE_UNAVAILABLE" }, 503);
  }
});
