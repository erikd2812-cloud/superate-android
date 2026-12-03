#!/usr/bin/env python3
"""Verify checked-in SQL migration filenames against the audited DEV ledger."""
import json, re, sys
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
manifest = json.loads((ROOT / "docs/supabase-dev-migration-ledger.json").read_text(encoding="utf-8"))
files = sorted(p.name for p in (ROOT / "supabase/migrations").glob("*.sql"))
expected = {f"{m['version']}_{m['name']}.sql" for m in manifest["migrations"]}
actual = set(files)
rx = re.compile(r"^(\d{14})_(.+)\.sql$")
invalid = [name for name in files if not rx.match(name)]
versions = [rx.match(name).group(1) for name in files if rx.match(name)]
duplicates = sorted({v for v in versions if versions.count(v) > 1})
missing, extra = sorted(expected - actual), sorted(actual - expected)
if invalid or duplicates or missing or extra or len(files) != manifest["migration_count"]:
    print("Migration ledger verification failed.")
    if invalid: print("Invalid filenames:", invalid)
    if duplicates: print("Duplicate versions:", duplicates)
    if missing: print("Missing files:", missing)
    if extra: print("Unexpected files:", extra)
    print(f"Expected {manifest['migration_count']} SQL files; found {len(files)}.")
    sys.exit(1)
print(f"Verified {len(files)} SQL migrations against Supabase DEV ledger {manifest['project_ref']}.")
