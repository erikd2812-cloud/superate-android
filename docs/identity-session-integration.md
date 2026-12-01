# Identity, profile, and device session integration

This feature branch connects the Android authentication session to the isolated Supabase development backend and the encrypted Room cache.

## Android flow

1. Supabase Auth restores the persisted PKCE session from `EncryptedAuthStorage`.
2. `RoomSupabaseSessionRepository` obtains the current authenticated user.
3. `SupabaseDeviceSessionRemoteDataSource` registers or refreshes this installation with the server registry.
4. The server checks the approved account state and enforces the device limit: one active device for a standard user and three for an administrator. A device is never evicted automatically; the user must explicitly choose an active device to disconnect.
5. The repository fetches the current user profile through RLS, maps its server-assigned account state and role, and synchronizes the account into SQLCipher-backed Room.
6. The account screen supports server-side username and public-name updates, and logout revokes the device record before clearing local Auth state.

## Revocation enforcement

Each registry record is bound to the Supabase JWT `session_id` claim. A restrictive RLS policy requires a currently registered device session on every RLS-enabled public table. A write trigger applies the same requirement to public-table writes performed inside privileged database routines, which otherwise bypass RLS. Revoking a device therefore blocks its still-unexpired access token from protected table reads and writes.

Privileged registry routines live in the non-exposed `private` schema. Public PostgREST entrypoints are `SECURITY INVOKER` wrappers with execution granted only to `authenticated`.

## Database verification

The development migration was applied only to `superate-apk-dev`. A transaction-scoped SQL test created a temporary Auth user, approved it, and checked:

- the first device could register and read all 519 catalog rows;
- a second device was rejected when it did not select an existing device to disconnect;
- explicit replacement registered the second device;
- the old JWT session then failed the active-session predicate and saw zero catalog rows;
- the replacement device could touch and revoke its own session.

The test transaction was rolled back; no test user or device session remains.

## Deliberate boundaries

Signed offline leases, offline account authorization, profile-photo upload/download, and end-to-end Android device testing are not claimed as complete by this change. These require their own implementation and validation. The current CI workflow runs unit tests and the Debug build; it does not perform Android instrumented tests or live Supabase authentication.

## CI coverage

The Android CI workflow is enabled for pushes and pull requests targeting `main` and `feature/block-9-*` branches. The point-2 branch must pass `testDebugUnitTest` and `assembleDebug` at its current HEAD before this point can be considered build-validated.
