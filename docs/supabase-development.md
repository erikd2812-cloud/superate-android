# Supabase APK — development backend

The Android client is deliberately pinned to the isolated project:

- Project: `superate-apk-dev`
- Project ref: `fhmnovnowavuzcieulkq`
- URL: `https://fhmnovnowavuzcieulkq.supabase.co`
- Region: `ca-central-1`

The factory rejects any other project URL. It requires a **publishable key** only. Never use a legacy `service_role` key or a Supabase secret key in the APK, Gradle properties, GitHub Actions artifacts, or this repository.

For a local build, supply Gradle properties outside source control:

```properties
SUPABASE_URL=https://fhmnovnowavuzcieulkq.supabase.co
SUPABASE_PUBLISHABLE_KEY=sb_publishable_...
```

The key is public client configuration and does not replace Row Level Security. All authorization and privileged writes remain server-enforced.

Supabase Auth sessions and PKCE verifiers are encrypted with AES-GCM using a dedicated non-exportable Android Keystore key. They are not stored in Room. Room remains the encrypted offline application database; it must not contain passwords, access tokens, or refresh tokens.

The development database currently contains the mirrored specialty catalog and prerequisites. It contains no copied production users or personal request records. Supérate Web's production project is not referenced by the Android client.
