# Supabase — shared production backend

The Android application and Supérate Web use the same official Supabase project:

- Project ref: `stzziwphennkzqhsenlo`
- URL: `https://stzziwphennkzqhsenlo.supabase.co`

The Android client embeds only the public publishable and legacy anon API keys. These are public client identifiers; database access is enforced by RLS, authenticated RPCs, and server-side authorization. Never embed a service-role key, database password, or signing private key in the APK or repository.

## Authentication and sessions

- Username/password login uses the production `username-login` Edge Function.
- Session authorization, account approval, device revocation, and authorization-version checks are enforced by the shared production database.
- There is no device/session-count limit. Existing sessions are not terminated when a new device signs in.
- Offline access is accepted only with a valid, server-signed lease bound to the user, device, app session, and authorization version.

## Catalog and badge assets

- The canonical catalog, prerequisites, and accreditation data are shared with Supérate Web.
- The Android app packages the 519 official badge assets for offline availability.
- The signed badge manifest is verified locally before remote catalog assets are trusted.
- Catalog and offline-lease private keys are generated on the server and stored encrypted in Supabase Vault. Only service-role-restricted RPCs expose them to Edge Functions; Android embeds only pinned public verification keys.

## Profile photos

- Profile photos are private in Storage.
- Access is mediated by the production `profile-photo` Edge Function and authorization RPCs.
- The server enforces owner/admin visibility and the 30-day user change limit; admin changes remain unrestricted.
- The upload limit is 5 MB. No service-role credential is shipped in the Android client.

## CI and cost controls

- CI runs source checks, catalog verification, and unit tests only.
- CI must not run `assembleDebug`, `assembleRelease`, or upload APK artifacts.
- The only APK build is reserved for the final testing stage.
- Do not create paid Supabase branches or enable paid resources. Backups remain manual.
