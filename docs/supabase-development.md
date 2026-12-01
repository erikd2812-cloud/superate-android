# Supabase APK — development backend

The Android client is deliberately pinned to the isolated project:

- Project: `superate-apk-dev`
- Project ref: `fhmnovnowavuzcieulkq`
- URL: `https://fhmnovnowavuzcieulkq.supabase.co`
- Region: `ca-central-1`

The development URL and its **publishable** API key are the build defaults. They may be overridden with Gradle properties for local builds, but `SupabaseClientFactory` rejects every URL other than this isolated development project.

The `sb_publishable_...` key is public client configuration intended to be embedded in mobile/web apps. It is not a password or service credential. Never use a legacy `service_role` key or a Supabase secret key in the APK, Gradle properties, GitHub Actions artifacts, or this repository.

All authorization and privileged writes remain server-enforced through Row Level Security and validated RPCs. A publishable key does not grant database access by itself.

Username/password login is resolved by the development-only `username-login` Edge Function. It does not return the user's email, returns only the short-lived Auth session tokens, checks that the account is approved, rejects browser-origin requests, and applies a best-effort per-IP rate limit. The function is deployed only to `superate-apk-dev`.

Supabase Auth sessions and PKCE verifiers are encrypted with AES-GCM using a dedicated non-exportable Android Keystore key. They are not stored in Room. Room remains the encrypted offline application database; it must not contain passwords, access tokens, or refresh tokens.

The development database currently contains the mirrored specialty catalog and prerequisites. It contains no copied production users or personal request records. Supérate Web's production project is not referenced by the Android client.

Password recovery is handled by the development-only `username-recovery` Edge Function. It accepts a username or email, resolves the email on the server, sends recovery only for approved accounts, and always returns a generic response to avoid account enumeration. The service-role key is used only inside the Edge Function. The function applies an in-memory per-instance rate limit as defense in depth; Supabase Auth's own recovery endpoint rate limits remain enabled.

The recovery redirect is `superate://auth?flow=recovery`. Before testing email delivery, add that exact URI to **Authentication → URL Configuration → Redirect URLs** in `superate-apk-dev`. The Android manifest handles the `superate://auth` callback and the app exchanges the PKCE callback before showing the new-password screen. This flow is not considered validated until an end-to-end test confirms email delivery, deep-link handling, and password update using a synthetic account.

The Android recovery callback is treated as complete only from the supabase-kt `handleDeeplinks` session-success callback. The app does not expose the new-password form merely because an external link opened; the PKCE code must first be exchanged successfully and the resulting session persisted in encrypted Auth storage.

After a successful recovery password update, the Android client requests global Supabase Auth sign-out (`SignOutScope.GLOBAL`) so refresh sessions on other devices are revoked. If global revocation fails after the password itself was changed, the UI reports that partial outcome accurately and performs a local sign-out fallback.

Email delivery constraint: Supabase's built-in SMTP on hosted projects is intended for testing, sends only to addresses belonging to the project's organization team, and is currently limited to 2 emails per hour. The APK dev project was created after the June 2026 policy change. The current Auth SMTP configuration has not been independently verified, so password recovery is **not considered operational for ordinary users** until a custom SMTP option with a verified $0 plan is configured and tested. Do not disable email confirmation or weaken account verification to work around this restriction.


## Privileged database functions

Privileged write implementations live in the non-exposed `private` schema with an empty `search_path` and explicit authorization checks. The exposed `public` RPC names are `SECURITY INVOKER` wrappers only; they preserve the Android RPC contract without exposing privileged function bodies through PostgREST. Anonymous execution is revoked. The auth-user trigger implementation also lives in `private` and is not directly executable by client roles.

The development project's security advisors must remain clear of authenticated `SECURITY DEFINER` functions in exposed schemas. Keep privileged authorization checks server-side; Android-side role checks are presentation safeguards, not authorization boundaries.
