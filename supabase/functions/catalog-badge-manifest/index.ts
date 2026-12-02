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

const PAGE_SIZE = 500;
const MAX_CATALOG_ROWS = 50000;

async function fetchAllRows<T>(url: string, headers: Record<string, string>): Promise<T[]> {
  const rows: T[] = [];
  for (let start = 0; ; start += PAGE_SIZE) {
    if (start >= MAX_CATALOG_ROWS) throw new Error("Catalog exceeds the supported row limit.");
    const response = await fetch(url, {
      headers: {
        ...headers,
        "Range-Unit": "items",
        Range: `${start}-${start + PAGE_SIZE - 1}`,
      },
    });
    if (!response.ok) throw new Error(`Catalog query failed: HTTP ${response.status}`);
    const page = await response.json() as T[];
    rows.push(...page);
    if (page.length < PAGE_SIZE) return rows;
  }
}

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
    const [catalogRows, manifestRows, stateRows] = await Promise.all([
      fetchAllRows<{ code: string }>(
        `${supabaseUrl}/rest/v1/specialties?select=code&order=code.asc`,
        headers,
      ),
      fetchAllRows<{
        specialty_code: string;
        sha256: string;
        catalog_version: number;
      }>(
        `${supabaseUrl}/rest/v1/app_badge_manifest?select=specialty_code,sha256,catalog_version&order=specialty_code.asc`,
        headers,
      ),
      fetchAllRows<{ version: number }>(
        `${supabaseUrl}/rest/v1/app_catalog_state?select=version&singleton=eq.true`,
        headers,
      ),
    ]);
    if (catalogRows.length === 0 || catalogRows.length !== manifestRows.length) {
      throw new Error(`Catalog and manifest row counts do not match: ${catalogRows.length} and ${manifestRows.length}.`);
    }
    if (stateRows.length !== 1 || !Number.isSafeInteger(stateRows[0].version) || stateRows[0].version <= 0) {
      throw new Error("Catalog version state is missing or invalid.");
    }
    const catalogVersion = stateRows[0].version;
    if (manifestRows.some((row) => row.catalog_version !== catalogVersion)) {
      throw new Error("The stored badge manifest is not for the current catalog version.");
    }

    const catalogCodes = catalogRows.map((row) => row.code).sort();
    const entries = manifestRows.map((row) => ({
      specialtyCode: row.specialty_code,
      sha256: row.sha256.toLowerCase(),
    }));
    const manifestCodes = entries.map((entry) => entry.specialtyCode).sort();
    if (
      new Set(catalogCodes).size !== catalogCodes.length ||
      new Set(manifestCodes).size !== manifestCodes.length ||
      catalogCodes.some((code, index) => code !== manifestCodes[index])
    ) {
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
