-- The signing key value is provisioned separately in Supabase Vault; never embed it in SQL or source control.
BEGIN;
CREATE OR REPLACE FUNCTION public.internal_get_apk_catalog_signing_key()
RETURNS text LANGUAGE sql SECURITY DEFINER SET search_path TO ''
AS $function$
  SELECT decrypted_secret FROM vault.decrypted_secrets WHERE name = 'apk_catalog_signing_key' LIMIT 1
$function$;
REVOKE ALL ON FUNCTION public.internal_get_apk_catalog_signing_key() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.internal_get_apk_catalog_signing_key() TO service_role;
COMMIT;
