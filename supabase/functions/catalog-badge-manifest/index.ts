import "jsr:@supabase/functions-js/edge-runtime.d.ts";

// Public half pinned in the Android verifier. The server checks the configured private key against it on every request.
const PINNED_PUBLIC_KEY_DER_BASE64 =
  "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA2FAl5OAO62cQmC42PR0GaHNVJMbrfGLIRgKVAk5/q+bPXvHjPhz8eY+q1rOpjmQBjnpoRU4WP/FAGVPCashX4ePpmDxEORs6PZk0aFccegH3HHtGaoWoMB8Xff9PrIpVbx7jSb5DmlXKPkkoUTq8t+sAv8/RT0m0O8alv5L4ZZWGRA+afAEvaVOnkBQrjtSm6bMnFKmPeW4nJy0IIjv5b0NpSBUpPoGqRkaL1jNks5X2h934FtUQxlEcFTtmZOgqS4O2PK+Nn4jAnL8XSgivsBZwgnamDGUJynm6NGUv6O7KxKDMGJZZQErbfzdgODKIWuRJxquQqmiXSwdFdITmYQIDAQAB";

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
    const [catalogResponse, manifestResponse] = await Promise.all([
      fetch(`${supabaseUrl}/rest/v1/specialties?select=code,updated_at&order=code.asc`, { headers }),
      fetch(`${supabaseUrl}/rest/v1/app_badge_manifest?select=specialty_code,sha256,catalog_version&order=specialty_code.asc`, { headers }),
    ]);
    if (!catalogResponse.ok) throw new Error(`Catalog query failed: HTTP ${catalogResponse.status}`);
    if (!manifestResponse.ok) throw new Error(`Badge manifest query failed: HTTP ${manifestResponse.status}`);

    const catalogRows = await catalogResponse.json() as Array<{ code: string; updated_at: string }>;
    const manifestRows = await manifestResponse.json() as Array<{
      specialty_code: string;
      sha256: string;
      catalog_version: number;
    }>;
    if (catalogRows.length !== 519 || manifestRows.length !== 519) {
      throw new Error(`Expected 519 catalog and manifest rows; received ${catalogRows.length} and ${manifestRows.length}.`);
    }

    const catalogVersion = Math.max(...catalogRows.map((row) => Date.parse(row.updated_at)));
    if (!Number.isFinite(catalogVersion) || catalogVersion <= 0) throw new Error("Invalid catalog version.");
    if (manifestRows.some((row) => row.catalog_version !== catalogVersion)) {
      throw new Error("The stored badge manifest is not for the current catalog version.");
    }

    const catalogCodes = catalogRows.map((row) => row.code).sort();
    const entries = manifestRows.map((row) => ({
      specialtyCode: row.specialty_code,
      sha256: row.sha256.toLowerCase(),
    }));
    const manifestCodes = entries.map((entry) => entry.specialtyCode).sort();
    if (catalogCodes.some((code, index) => code !== manifestCodes[index])) {
      throw new Error("The stored badge manifest does not cover the exact current catalog.");
    }
    if (entries.some((entry) =>
      !/^[A-Z]{2}[0-9]{3}$/.test(entry.specialtyCode) ||
      !/^[a-f0-9]{64}$/.test(entry.sha256)
    )) throw new Error("The stored badge manifest contains invalid entries.");

    const privateKeyBase64 = privateKeyPem
      .replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "");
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
      .map((entry) => `${entry.specialtyCode}:${entry.sha256}\n`)
      .join("");
    const signature = await crypto.subtle.sign(
      "RSASSA-PKCS1-v1_5",
      privateKey,
      new TextEncoder().encode(canonical),
    );
    const publicKey = await crypto.subtle.importKey(
      "spki",
      decodeBase64(PINNED_PUBLIC_KEY_DER_BASE64),
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["verify"],
    );
    const keyMatchesAndroid = await crypto.subtle.verify(
      "RSASSA-PKCS1-v1_5",
      publicKey,
      signature,
      new TextEncoder().encode(canonical),
    );
    if (!keyMatchesAndroid) {
      throw new Error("APK_CATALOG_PRIVATE_KEY does not match the Android pinned public key.");
    }
    const signatureBase64 = btoa(String.fromCharCode(...new Uint8Array(signature)));
    return new Response(JSON.stringify({ catalogVersion, entries, signature: signatureBase64 }), { headers: cors });
  } catch (error) {
    return new Response(JSON.stringify({ error: error instanceof Error ? error.message : "Manifest generation failed." }), {
      status: 500,
      headers: cors,
    });
  }
});
