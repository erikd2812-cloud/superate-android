import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const BUCKET = "profile-photos";
const MAX_BYTES = 5 * 1024 * 1024;
const MIME_TO_EXTENSION: Record<string, string> = {
  "image/jpeg": "jpg",
  "image/png": "png",
  "image/webp": "webp",
};

function json(body: Record<string, unknown>, status = 200) {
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

function sha256Hex(bytes: Uint8Array): Promise<string> {
  return crypto.subtle.digest("SHA-256", bytes).then((digest) =>
    Array.from(new Uint8Array(digest), (value) => value.toString(16).padStart(2, "0")).join("")
  );
}

function rpcRow(data: unknown): Record<string, unknown> | null {
  if (Array.isArray(data)) return (data[0] as Record<string, unknown> | undefined) ?? null;
  if (data && typeof data === "object") return data as Record<string, unknown>;
  return null;
}

async function removeObject(admin: any, key: string | null) {
  if (!key) return;
  const { error } = await admin.storage.from(BUCKET).remove([key]);
  if (error) {
    // Retry once; Storage deletion is idempotent.
    const retry = await admin.storage.from(BUCKET).remove([key]);
    if (retry.error) throw new Error("No se pudo eliminar la fotografía anterior del almacenamiento.");
  }
}

Deno.serve(async (req: Request) => {
  if (req.headers.has("origin")) return json({ error: "INVALID_REQUEST" }, 403);
  if (!["GET", "POST", "DELETE"].includes(req.method)) {
    return json({ error: "METHOD_NOT_ALLOWED" }, 405);
  }

  const authorization = req.headers.get("authorization");
  if (!authorization?.startsWith("Bearer ")) return json({ error: "UNAUTHORIZED" }, 401);

  const url = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!url || !anonKey || !serviceRoleKey) {
    return json({ error: "PHOTO_SERVICE_UNAVAILABLE" }, 503);
  }

  const userClient = createClient(url, anonKey, {
    global: { headers: { Authorization: authorization } },
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const admin = createClient(url, serviceRoleKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  const { data: userData, error: userError } = await userClient.auth.getUser();
  const user = userData?.user;
  if (userError || !user) return json({ error: "UNAUTHORIZED" }, 401);

  const targetHeader = req.headers.get("x-target-user-id");
  const targetFromQuery = new URL(req.url).searchParams.get("user_id");
  const targetUserId = targetHeader ?? targetFromQuery ?? user.id;
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(targetUserId)) {
    return json({ error: "INVALID_TARGET" }, 400);
  }

  if (req.method === "GET") {
    const { data: key, error } = await userClient.rpc("get_profile_photo_key", {
      p_target_user_id: targetUserId,
    });
    if (error) return json({ error: "PHOTO_NOT_AUTHORIZED" }, 403);
    if (typeof key !== "string" || !key) return json({ error: "PHOTO_NOT_FOUND" }, 404);

    const etag = `\"${key}\"`;
    const responseHeaders = {
      "Cache-Control": "private, no-store",
      "X-Content-Type-Options": "nosniff",
      "X-Profile-Photo-Key": key,
      "ETag": etag,
    };
    if (req.headers.get("if-none-match") === etag) {
      return new Response(null, { status: 304, headers: responseHeaders });
    }

    const { data: photo, error: downloadError } = await admin.storage.from(BUCKET).download(key);
    if (downloadError || !photo) return json({ error: "PHOTO_NOT_FOUND" }, 404);
    return new Response(photo, {
      status: 200,
      headers: {
        ...responseHeaders,
        "Content-Type": photo.type || "application/octet-stream",
        "Content-Disposition": "inline",
      },
    });
  }

  if (req.method === "DELETE") {
    const { data, error } = await userClient.rpc("set_profile_photo_key", {
      p_target_user_id: targetUserId,
      p_photo_key: null,
      p_photo_sha256: null,
    });
    if (error) {
      const status = error.message?.includes("PROFILE_PHOTO_COOLDOWN_ACTIVE") ? 429 : 403;
      return json({ error: status === 429 ? "PHOTO_CHANGE_COOLDOWN" : "PHOTO_NOT_AUTHORIZED" }, status);
    }
    const row = rpcRow(data);
    if (!row) return json({ error: "PHOTO_UPDATE_FAILED" }, 500);
    if (row.unchanged !== true && typeof row.old_photo_key === "string") {
      try {
        await removeObject(admin, row.old_photo_key);
      } catch {
        return json({ error: "PHOTO_REMOVED_BUT_OLD_FILE_CLEANUP_FAILED" }, 502);
      }
    }
    return json({
      photo_key: row.new_photo_key ?? null,
      updated_at: row.changed_at ?? null,
      unchanged: row.unchanged === true,
    });
  }

  const mimeType = (req.headers.get("content-type") ?? "").split(";")[0].trim().toLowerCase();
  const extension = MIME_TO_EXTENSION[mimeType];
  if (!extension) return json({ error: "UNSUPPORTED_IMAGE_TYPE" }, 415);

  const contentLength = Number(req.headers.get("content-length") ?? "0");
  if (contentLength > MAX_BYTES) return json({ error: "IMAGE_TOO_LARGE" }, 413);

  const bytes = new Uint8Array(await req.arrayBuffer());
  if (bytes.length === 0 || bytes.length > MAX_BYTES) {
    return json({ error: bytes.length > MAX_BYTES ? "IMAGE_TOO_LARGE" : "EMPTY_IMAGE" }, bytes.length > MAX_BYTES ? 413 : 400);
  }

  const hash = await sha256Hex(bytes);
  const key = `${targetUserId}/${crypto.randomUUID()}.${extension}`;
  const { error: uploadError } = await admin.storage.from(BUCKET).upload(key, bytes, {
    contentType: mimeType,
    cacheControl: "0",
    upsert: false,
  });
  if (uploadError) return json({ error: "PHOTO_UPLOAD_FAILED" }, 502);

  const { data, error } = await userClient.rpc("set_profile_photo_key", {
    p_target_user_id: targetUserId,
    p_photo_key: key,
    p_photo_sha256: hash,
  });
  if (error) {
    await removeObject(admin, key).catch(() => undefined);
    const status = error.message?.includes("PROFILE_PHOTO_COOLDOWN_ACTIVE") ? 429 : 403;
    return json({ error: status === 429 ? "PHOTO_CHANGE_COOLDOWN" : "PHOTO_NOT_AUTHORIZED" }, status);
  }

  const row = rpcRow(data);
  if (!row) {
    await removeObject(admin, key).catch(() => undefined);
    return json({ error: "PHOTO_UPDATE_FAILED" }, 500);
  }

  if (row.unchanged === true) {
    await removeObject(admin, key).catch(() => undefined);
    return json({
      photo_key: row.new_photo_key ?? null,
      sha256: hash,
      updated_at: row.changed_at ?? null,
      unchanged: true,
    });
  }

  if (typeof row.old_photo_key === "string" && row.old_photo_key !== key) {
    try {
      await removeObject(admin, row.old_photo_key);
    } catch {
      return json({ error: "PHOTO_UPDATED_BUT_OLD_FILE_CLEANUP_FAILED" }, 502);
    }
  }

  return json({
    photo_key: key,
    sha256: hash,
    updated_at: row.changed_at ?? null,
    unchanged: false,
  });
});
