import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const REDIRECT_TO = "superate://auth?flow=recovery";

function response(status = 200) {
  return Response.json(
    { message: "Si la cuenta existe y está habilitada, recibirás instrucciones para recuperar el acceso." },
    {
      status,
      headers: {
        "Cache-Control": "no-store, max-age=0",
        "Pragma": "no-cache",
        "X-Content-Type-Options": "nosniff",
        "Referrer-Policy": "no-referrer",
      },
    },
  );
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
  if (req.headers.has("origin")) {
    return Response.json({ error: "INVALID_REQUEST" }, { status: 403 });
  }
  if (req.method !== "POST") {
    return Response.json({ error: "METHOD_NOT_ALLOWED" }, { status: 405 });
  }

  const url = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!url || !anonKey || !serviceKey) return response(503);

  const admin = createClient(url, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  try {
    if (await isRateLimited(admin, "username-recovery-ip", requestIp(req), 5)) {
      return Response.json({ error: "TOO_MANY_ATTEMPTS" }, { status: 429 });
    }
  } catch (error) {
    console.error("username-recovery rate-limit service failed:", error);
    return response(503);
  }

  try {
    const payload = await req.json();
    const identifier = String(payload?.identifier ?? "").trim().toLowerCase();
    if (await isRateLimited(admin, "username-recovery-identifier", identifier || "invalid", 3)) {
      return response();
    }
    if (identifier.length < 3 || identifier.length > 254) return response();

    let account: { email: string; status: string } | null = null;
    if (identifier.includes("@")) {
      if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(identifier)) return response();
      const { data } = await admin
        .from("user_access")
        .select("email,status")
        .eq("email", identifier)
        .maybeSingle();
      account = data;
    } else {
      if (!/^[a-z0-9_]{3,20}$/.test(identifier)) return response();
      const { data } = await admin
        .from("user_access")
        .select("email,status")
        .eq("username", identifier)
        .maybeSingle();
      account = data;
    }

    if (account?.email && account.status === "approved") {
      const auth = createClient(url, anonKey, {
        auth: { persistSession: false, autoRefreshToken: false },
      });
      const { error: sendError } = await auth.auth.resetPasswordForEmail(account.email, {
        redirectTo: REDIRECT_TO,
      });
      if (sendError) console.error("username-recovery email handoff failed:", sendError.message);
    }

    return response();
  } catch (error) {
    console.error("username-recovery request failed:", error);
    return response();
  }
});
