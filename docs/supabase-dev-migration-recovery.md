# Supabase DEV migration source recovery

The DEV project reports 60 applied migrations. The repository now contains a source file for every applied ledger entry.

- 42 phase-3/phase-4 SQL files were recovered from the historical integration branch and mapped to the exact DEV version/name pairs.
- Four catalog migration files were already present in main; their contents were compared with the historical branch and found byte-for-byte identical.
- 12 earlier backend, RBAC, identity-session and profile-photo migrations were retained from the audited mainline.
- Five missing source files were reconstructed from live DEV definitions: legacy auth-token metadata normalization, the Vault-backed APK manifest signing-key accessor, the HTTP extension, RLS for revoked app-auth sessions, and RLS for private admin tables.
- A 60th Phase 5.1 migration adds missing FK indexes and changes three chat RLS policies to use initplan-friendly auth context calls.
- The signing key itself remains in Supabase Vault and is not present in SQL or Git.
- This recovery changes repository source only. It does not re-run applied migrations or modify application data.

Run `python scripts/verify_migration_history.py` to verify filenames against the captured DEV ledger.
