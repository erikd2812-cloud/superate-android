#!/usr/bin/env python3
"""Smoke-test the live production catalog manifest without creating build artifacts."""

import base64
import json
import re
import subprocess
import tempfile
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError

SUPABASE_URL = "https://stzziwphennkzqhsenlo.supabase.co"
ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InN0enppd3BoZW5ua3pxaHNlbmxvIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTU0NzY5NzYsImV4cCI6MjExMTA1Mjk3Nn0.TgOy7pJ2nk7YHouQWB2xSLsPUXx6Odq9U4OGy1yWbDA"
PUBLIC_KEY_DER_BASE64 = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA2FAl5OAO62cQmC42PR0GaHNVJMbrfGLIRgKVAk5/q+bPXvHjPhz8eY+q1rOpjmQBjnpoRU4WP/FAGVPCashX4ePpmDxEORs6PZk0aFccegH3HHtGaoWoMB8Xff9PrIpVbx7jSb5DmlXKPkkoUTq8t+sAv8/RT0m0O8alv5L4ZZWGRA+afAEvaVOnkBQrjtSm6bMnFKmPeW4nJy0IIjv5b0NpSBUpPoGqRkaL1jNks5X2h934FtUQxlEcFTtmZOgqS4O2PK+Nn4jAnL8XSgivsBZwgnamDGUJynm6NGUv6O7KxKDMGJZZQErbfzdgODKIWuRJxquQqmiXSwdFdITmYQIDAQAB"

request = Request(
    f"{SUPABASE_URL}/functions/v1/catalog-badge-manifest",
    headers={"apikey": ANON_KEY, "Authorization": f"Bearer {ANON_KEY}", "Accept": "application/json"},
)
try:
    with urlopen(request, timeout=30) as response:
        if response.status != 200:
            raise SystemExit(f"Production catalog manifest returned HTTP {response.status}.")
        payload = json.loads(response.read())
except HTTPError as error:
    body = error.read().decode("utf-8", errors="replace")
    raise SystemExit(f"Production catalog manifest returned HTTP {error.code}: {body}")

version = payload.get("catalogVersion")
entries = payload.get("entries")
signature = payload.get("signature")
if not isinstance(version, int) or version <= 0 or not isinstance(entries, list) or not entries:
    raise SystemExit("Production manifest has an invalid version or empty entries.")
if len(entries) != len({entry.get("specialtyCode") for entry in entries}):
    raise SystemExit("Production manifest contains duplicate specialty codes.")
for entry in entries:
    if not re.fullmatch(r"[A-Z]{2}[0-9]{3}", str(entry.get("specialtyCode", ""))):
        raise SystemExit("Production manifest contains an invalid specialty code.")
    if not re.fullmatch(r"[a-f0-9]{64}", str(entry.get("sha256", ""))):
        raise SystemExit("Production manifest contains an invalid SHA-256 digest.")
if not isinstance(signature, str) or not signature:
    raise SystemExit("Production manifest has no signature.")

canonical = f"{version}\n" + "".join(
    f"{entry['specialtyCode']}:{entry['sha256'].lower()}\n"
    for entry in sorted(entries, key=lambda item: item["specialtyCode"])
)

with tempfile.TemporaryDirectory(prefix="superate-manifest-check-") as temp:
    root = Path(temp)
    der = root / "public.der"
    pem = root / "public.pem"
    message = root / "manifest.txt"
    sig = root / "signature.bin"
    der.write_bytes(base64.b64decode(PUBLIC_KEY_DER_BASE64))
    pem.write_bytes(b"")
    message.write_text(canonical, encoding="utf-8")
    sig.write_bytes(base64.b64decode(signature))
    subprocess.run(
        ["openssl", "pkey", "-pubin", "-inform", "DER", "-in", str(der), "-out", str(pem)],
        check=True, capture_output=True,
    )
    subprocess.run(
        ["openssl", "dgst", "-sha256", "-verify", str(pem), "-signature", str(sig), str(message)],
        check=True, capture_output=True,
    )

print(f"Production manifest verified: version={version}, entries={len(entries)}, RSA/SHA-256 signature valid.")
