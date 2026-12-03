import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const WINDOW_MS = 60_000;
const MAX_ATTEMPTS_PER_WINDOW = 8;
const attempts = new Map<string, { startedAt: number; count: number }>();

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

function isRateLimited(ip: string): boolean {
  const now = Date.now();
  const current = attempts.get(ip);
  if (!current || now - current.startedAt >= WINDOW_MS) {
    attempts.set(ip, { startedAt: now, count: 1 });
    for (const [key, value] of attempts) {
      if (now - value.startedAt >= WINDOW_MS) attempts.delete(key);
    }
    return false;
  }
  current.count += 1;
  return current.count > MAX_ATTEMPTS_PER_WINDOW;
}

Deno.serve(async (req: Request) => {
  // This endpoint is for the native APK only. Browser origins are intentionally rejected.
  if (req.headers.has("origin")) {
    return response({ error: "INVALID_REQUEST" }, 403);
  }
  if (req.method !== "POST") {
    return response({ error: "METHOD_NOT_ALLOWED" }, 405);
  }

  if (isRateLimited(requestIp(req))) {
    return response({ error: "TOO_MANY_ATTEMPTS" }, 429);
  }

  try {
    const payload = await req.json();
    const username = String(payload?.username ?? "").trim().toLowerCase();
    const password = payload?.password;

    if (!/^[a-z0-9_]{3,20}$/.test(username) || typeof password !== "string" || password.length === 0) {
      return response({ error: "INVALID_CREDENTIALS" }, 401);
    }

    const url = Deno.env.get("SUPABASE_URL");
    const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
    const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
    if (!url || !anonKey || !serviceKey) {
      return response({ error: "AUTH_SERVICE_UNAVAILABLE" }, 503);
    }

    const admin = createClient(url, serviceKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });
    const { data: account, error: lookupError } = await admin
      .from("user_access")
      .select("email,status")
      .eq("username", username)
      .maybeSingle();

    // Pending, rejected, suspended, blocked, and unknown usernames all receive
    // the same response. No email address or account status is disclosed.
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

    if (error || !data.session) {
      return response({ error: "INVALID_CREDENTIALS" }, 401);
    }

    return response({
      access_token: data.session.access_token,
      refresh_token: data.session.refresh_token,
      expires_in: data.session.expires_in,
      token_type: data.session.token_type,
    }, 200);
  } catch {
    return response({ error: "INVALID_CREDENTIALS" }, 401);
  }
});
