#!/usr/bin/env python3
"""Validate the complete offline badge payload bundled in the Supérate APK."""
import base64
import hashlib
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app" / "src" / "main" / "assets"
CATALOG_PATH = ASSETS / "catalog.json"
BUNDLES_DIR = ASSETS / "badge-bundles"
CODE_RE = re.compile(r"^[A-Z]{2}[0-9]{3}$")
HASH_RE = re.compile(r"^[a-f0-9]{64}$")


def fail(message: str) -> None:
    raise SystemExit(f"ERROR: {message}")


catalog = json.loads(CATALOG_PATH.read_text(encoding="utf-8"))
specialties = catalog.get("specialties")
if not isinstance(specialties, list) or len(specialties) != 519:
    fail("catalog.json must contain exactly 519 specialties.")

expected = {}
for specialty in specialties:
    code = specialty.get("code")
    badge_name = specialty.get("badgeAssetName")
    if not isinstance(code, str) or not CODE_RE.fullmatch(code):
        fail(f"Invalid specialty code: {code!r}")
    if code in expected:
        fail(f"Duplicate specialty code: {code}")
    if badge_name != f"{code}.jpg":
        fail(f"Badge filename does not match code: {code} -> {badge_name!r}")
    expected[code] = badge_name

bundle_files = sorted(BUNDLES_DIR.glob("badges-*.json"))
if not bundle_files:
    fail("No bundled badge JSON files found.")

images = {}
total_bytes = 0
for bundle_path in bundle_files:
    bundle = json.loads(bundle_path.read_text(encoding="utf-8"))
    entries = bundle.get("images")
    if not isinstance(entries, list) or not entries:
        fail(f"Empty or malformed bundle: {bundle_path.name}")
    for entry in entries:
        code = entry.get("code")
        encoded = entry.get("base64")
        expected_hash = entry.get("sha256")
        if not isinstance(code, str) or not CODE_RE.fullmatch(code):
            fail(f"Invalid badge code in {bundle_path.name}: {code!r}")
        if code in images:
            fail(f"Duplicate bundled badge: {code}")
        if not isinstance(expected_hash, str) or not HASH_RE.fullmatch(expected_hash):
            fail(f"Invalid SHA-256 for {code}")
        if not isinstance(encoded, str):
            fail(f"Missing base64 payload for {code}")
        try:
            data = base64.b64decode(encoded, validate=True)
        except Exception as exc:
            fail(f"Invalid base64 for {code}: {exc}")
        if len(data) < 4 or len(data) > 2 * 1024 * 1024:
            fail(f"Invalid image size for {code}: {len(data)} bytes")
        if not (data[:3] == b"\xff\xd8\xff" and data[-2:] == b"\xff\xd9"):
            fail(f"Invalid JPEG markers for {code}")
        actual_hash = hashlib.sha256(data).hexdigest()
        if actual_hash != expected_hash:
            fail(f"SHA-256 mismatch for {code}")
        images[code] = actual_hash
        total_bytes += len(data)

missing = sorted(set(expected) - set(images))
unexpected = sorted(set(images) - set(expected))
if missing or unexpected:
    fail(f"Badge coverage mismatch; missing={missing[:10]}, unexpected={unexpected[:10]}")
if len(images) != 519:
    fail(f"Expected 519 unique badges, found {len(images)}")

print(
    f"OK: {len(specialties)} specialties, {len(bundle_files)} bundles, "
    f"{len(images)} unique JPEG badges, {total_bytes} decoded image bytes; "
    "all SHA-256 hashes and code mappings verified."
)
