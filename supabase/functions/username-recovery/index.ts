import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const WINDOW_MS = 60_000;
const MAX_ATTEMPTS_PER_WINDOW = 5;
const attempts = new Map<string, { startedAt: number; count: number }>();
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
  // Native APK endpoint; reject browser-origin requests.
  if (req.headers.has("origin")) {
    return Response.json({ error: "INVALID_REQUEST" }, { status: 403 });
  }
  if (req.method !== "POST") {
    return Response.json({ error: "METHOD_NOT_ALLOWED" }, { status: 405 });
  }
  if (isRateLimited(requestIp(req))) {
    return Response.json({ error: "TOO_MANY_ATTEMPTS" }, { status: 429 });
  }

  try {
    const payload = await req.json();
    const identifier = String(payload?.identifier ?? "").trim().toLowerCase();
    if (identifier.length < 3 || identifier.length > 254) return response();

    const url = Deno.env.get("SUPABASE_URL");
    const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
    const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
    if (!url || !anonKey || !serviceKey) return response(503);

    const admin = createClient(url, serviceKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });

    let account: { email: string; status: string } | null = null;
    if (identifier.includes("@")) {
      if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(identifier)) return response();
      const { data } = await admin
        .from("user_access")
        .select("email,status")
        .ilike("email", identifier)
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

    // Unknown, pending, rejected, suspended and blocked accounts are indistinguishable.
    if (account?.email && account.status === "approved") {
      const auth = createClient(url, anonKey, {
        auth: { persistSession: false, autoRefreshToken: false },
      });
      // Auth itself enforces its password-reset email rate limit.
      const { error: sendError } = await auth.auth.resetPasswordForEmail(account.email, {
        redirectTo: REDIRECT_TO,
      });
      if (sendError) {
        // Keep the client response generic; diagnostics belong only in server logs.
        console.error("username-recovery email handoff failed:", sendError.message);
      }
    }

    return response();
  } catch (error) {
    // Never reveal whether an account exists or whether an email was sent.
    console.error("username-recovery request failed:", error);
    return response();
  }
});
