import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Content-Type": "application/json",
  "Cache-Control": "public, max-age=300",
};

function decodeBase64(value: string): Uint8Array {
  const binary = atob(value);
  return Uint8Array.from(binary, (character) => character.charCodeAt(0));
}

async function mapLimit<T, R>(items: T[], limit: number, fn: (item: T) => Promise<R>): Promise<R[]> {
  const output = new Array<R>(items.length);
  let cursor = 0;
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (true) {
      const index = cursor++;
      if (index >= items.length) return;
      output[index] = await fn(items[index]);
    }
  }));
  return output;
}

Deno.serve(async (request: Request) => {
  if (request.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (request.method !== "GET") return new Response(JSON.stringify({ error: "Method not allowed" }), { status: 405, headers: cors });

  try {
    const supabaseUrl = Deno.env.get("SUPABASE_URL");
    const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
    const privateKeyPem = Deno.env.get("APK_CATALOG_PRIVATE_KEY");
    if (!supabaseUrl || !serviceKey || !privateKeyPem) {
      throw new Error("Required DEV server configuration is missing.");
    }

    const headers = { apikey: serviceKey, Authorization: `Bearer ${serviceKey}` };
    const response = await fetch(
      `${supabaseUrl}/rest/v1/specialties?select=code,updated_at&order=code.asc`,
      { headers },
    );
    if (!response.ok) throw new Error(`Catalog query failed: HTTP ${response.status}`);
    const rows = await response.json() as Array<{ code: string; updated_at: string }>;
    if (rows.length !== 519) throw new Error(`Expected 519 specialties, received ${rows.length}.`);

    const catalogVersion = Math.max(...rows.map((row) => Date.parse(row.updated_at)));
    if (!Number.isFinite(catalogVersion) || catalogVersion <= 0) throw new Error("Invalid catalog version.");

    const entries = await mapLimit(rows, 16, async (row) => {
      if (!/^[A-Z]{2}[0-9]{3}$/.test(row.code)) throw new Error(`Invalid specialty code: ${row.code}`);
      const image = await fetch(
        `${supabaseUrl}/storage/v1/object/specialty-badges/${row.code}.jpg`,
        { headers },
      );
      if (!image.ok) throw new Error(`Badge missing for ${row.code}: HTTP ${image.status}`);
      const bytes = await image.arrayBuffer();
      if (bytes.byteLength < 4 || bytes.byteLength > 2 * 1024 * 1024) throw new Error(`Invalid badge size for ${row.code}`);
      const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", bytes));
      const sha256 = Array.from(digest, (byte) => byte.toString(16).padStart(2, "0")).join("");
      return { specialtyCode: row.code, sha256 };
    });

    const privateKeyBase64 = privateKeyPem
      .replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\\s/g, "");
    const privateKey = await crypto.subtle.importKey(
      "pkcs8",
      decodeBase64(privateKeyBase64),
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["sign"],
    );
    const canonical = `${catalogVersion}\n` + entries
      .slice()
      .sort((a, b) => a.specialtyCode.localeCompare(b.specialtyCode))
      .map((entry) => `${entry.specialtyCode}:${entry.sha256.toLowerCase()}\n`)
      .join("");
    const signature = await crypto.subtle.sign(
      "RSASSA-PKCS1-v1_5",
      privateKey,
      new TextEncoder().encode(canonical),
    );
    const signatureBase64 = btoa(String.fromCharCode(...new Uint8Array(signature)));
    return new Response(JSON.stringify({ catalogVersion, entries, signature: signatureBase64 }), { headers: cors });
  } catch (error) {
    return new Response(JSON.stringify({ error: error instanceof Error ? error.message : "Manifest generation failed." }), {
      status: 500,
      headers: cors,
    });
  }
});
