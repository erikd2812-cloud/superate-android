-- Remove legacy provider tokens accidentally copied into user metadata during imports.
-- This migration is intentionally idempotent and does not touch Supabase Auth session tables.
BEGIN;
UPDATE auth.users SET raw_user_meta_data = COALESCE(raw_user_meta_data, '{}'::jsonb) - ARRAY['access_token','refresh_token','provider_token','provider_refresh_token','id_token','token_type'] WHERE raw_user_meta_data ?| ARRAY['access_token','refresh_token','provider_token','provider_refresh_token','id_token','token_type'];
UPDATE auth.identities SET identity_data = COALESCE(identity_data, '{}'::jsonb) - ARRAY['access_token','refresh_token','provider_token','provider_refresh_token','id_token','token_type'] WHERE identity_data ?| ARRAY['access_token','refresh_token','provider_token','provider_refresh_token','id_token','token_type'];
COMMIT;
