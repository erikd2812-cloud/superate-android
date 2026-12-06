#!/usr/bin/env python3
"""Smoke-test the live production catalog manifest without creating build artifacts."""

import base64
import json
import os
import re
import subprocess
import tempfile
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError

SUPABASE_URL = "https://stzziwphennkzqhsenlo.supabase.co"
ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InN0enppd3BoZW5ua3pxaHNlbmxvIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTU0NzY5NzYsImV4cCI6MjExMTA1Mjk3Nn0.TgOy7pJ2nk7YHouQWB2xSLsPUXx6Odq9U4OGy1yWbDA"
PUBLIC_KEY_DER_BASE64 = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA3EbdwgqVsGYj3LP99v7nVGcOYkzQQ08LnlKz+oHj0/gGZyzF/SmgLYuoJzspTg7gDvFYlh9q19hT72UUUBw3pgK4e+LWXvkUUpGc6RGW2iS6w/qIRcIxiJCp+RRknujOUvmMo257MdRJerTWcAZIQrVA+gNSrJGqoIHQ5rIB97Peg5ypDnatpy93mODkYaMCc/sfMYEFCZc+ko5qs3NjVz+W6Av4p0UgqrkoduXmoz93zDWze/Voodo/scQaoQ9HC7b8GbkCeW9LQlURhn2MMhBa852OGPLiqAagjaQgGqorJO8sc9RmAQn8xgjuRt7CEOEkvSLBD+ci/jN6bQZJpwIDAQAB"
OFFLINE_PUBLIC_KEY_DER_BASE64 = "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEAnO6RQdqI/QpQ3xNjoAAyqv4VWygsMNIhZMaLprjF3vMExcBwdTZbf6HKUgZF7Iikt5Tf/njAPNXAxVSUMsdS0hp852ybzfMJLurwYwIoRg91lMYYFyilN9UQJcvXRruPHwn999LEI/0g7jP3mDr18IUnZS2++7ZPeR/opHEL80/BqclTj29ru+AVlMBvTZGcUTCuqe71Onuw4vMWK3jIFgk6zDv6DMWXUOnfKVw5XSD5BMiETLWF+vYqm2xQQ4sGA0uju4aOLAYafzTLH7K0h/CpT7NDlBUS0HiXzworLsvcJux4Kr/Xch5PhwcSAbFEmRTjnsSuCiUuaRTsWZhC/b9n3+yteeGAZf4TZk37pQAH1AF2rvD4U5FHtwSQm2S9bkSzyC+qcxRYQfZv/ug1QW9nrcDAv1utjKd5YHtm8zcasApM32IUsRPRg+SVkr557pes7JqsBh2Bj/jv0Gw9iQXrEAvnOxu9rgEl0oMttIBn61/QIoAtfb7TSqJhktSTAgMBAAE="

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
public_key = payload.get("publicKeyDerBase64")
if not isinstance(public_key, str) or not public_key:
    raise SystemExit("Production manifest did not provide its public verification key.")
if PUBLIC_KEY_DER_BASE64 and public_key != PUBLIC_KEY_DER_BASE64:
    raise SystemExit("Production manifest public key does not match the Android pinned key.")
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
    der.write_bytes(base64.b64decode(public_key))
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

offline_request = Request(
    f"{SUPABASE_URL}/functions/v1/issue-offline-lease?health=signing-key",
    headers={"apikey": ANON_KEY, "Authorization": f"Bearer {ANON_KEY}", "Accept": "application/json"},
)
try:
    with urlopen(offline_request, timeout=30) as response:
        offline_health = json.loads(response.read())
except HTTPError as error:
    body = error.read().decode("utf-8", errors="replace")
    raise SystemExit(f"Production offline signing-key health returned HTTP {error.code}: {body}")
offline_public_key = offline_health.get("publicKeyDerBase64")
if offline_health.get("ready") is not True or not isinstance(offline_public_key, str) or not offline_public_key:
    raise SystemExit("Production offline signing key is not ready.")
if OFFLINE_PUBLIC_KEY_DER_BASE64 and offline_public_key != OFFLINE_PUBLIC_KEY_DER_BASE64:
    raise SystemExit("Production offline public key does not match the Android pinned key.")
with tempfile.TemporaryDirectory(prefix="superate-offline-key-check-") as temp:
    der = Path(temp) / "offline-public.der"
    pem = Path(temp) / "offline-public.pem"
    der.write_bytes(base64.b64decode(offline_public_key))
    subprocess.run(
        ["openssl", "pkey", "-pubin", "-inform", "DER", "-in", str(der), "-out", str(pem)],
        check=True, capture_output=True,
    )

fcm_request = Request(
    f"{SUPABASE_URL}/functions/v1/dispatch-notification-push?health=fcm",
    headers={"apikey": ANON_KEY, "Authorization": f"Bearer {ANON_KEY}", "Accept": "application/json"},
)
try:
    with urlopen(fcm_request, timeout=30) as response:
        fcm_health = json.loads(response.read())
except HTTPError as error:
    body = error.read().decode("utf-8", errors="replace")
    if error.code == 503 and '"reason":"FCM_NOT_CONFIGURED"' in body:
        if os.environ.get("REQUIRE_FCM", "false").lower() == "true":
            raise SystemExit("Production FCM_SERVICE_ACCOUNT_JSON is missing; refusing to create a test APK with broken push notifications.")
        fcm_health = {"configuration_valid": False, "reason": "FCM_NOT_CONFIGURED"}
        print("::warning::FCM credentials are not configured in production; push notifications remain a release blocker.")
    else:
        raise SystemExit(f"Production FCM health returned HTTP {error.code}: {body}")
if fcm_health.get("reason") != "FCM_NOT_CONFIGURED" and (
    fcm_health.get("configuration_valid") is not True
    or fcm_health.get("oauth_authenticated") is not True
    or fcm_health.get("fcm_api_authorized") is not True
    or fcm_health.get("no_message_delivered") is not True
):
    raise SystemExit("Production FCM service-account validation failed.")

print(f"Production manifest verified: version={version}, entries={len(entries)}, RSA/SHA-256 signature valid.")
print(f"PRODUCTION_CATALOG_PUBLIC_KEY_DER_BASE64={public_key}")
print(f"PRODUCTION_OFFLINE_PUBLIC_KEY_DER_BASE64={offline_public_key}")
if fcm_health.get("configuration_valid") is True:
    print("Production FCM service account validated through FCM validate_only; no message delivered.")
