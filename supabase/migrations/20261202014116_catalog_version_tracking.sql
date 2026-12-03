CREATE TABLE IF NOT EXISTS public.app_catalog_state (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    version bigint NOT NULL CHECK (version > 0)
);

ALTER TABLE public.app_catalog_state ENABLE ROW LEVEL SECURITY;
REVOKE ALL PRIVILEGES ON TABLE public.app_catalog_state FROM anon, authenticated;
GRANT SELECT ON TABLE public.app_catalog_state TO service_role;

INSERT INTO public.app_catalog_state (singleton, version)
SELECT true, GREATEST(
    1,
    (EXTRACT(EPOCH FROM MAX(updated_at)) * 1000)::bigint
)
FROM public.specialties
ON CONFLICT (singleton) DO NOTHING;

UPDATE public.app_badge_manifest
SET catalog_version = (SELECT version FROM public.app_catalog_state WHERE singleton = true)
WHERE catalog_version IS DISTINCT FROM
      (SELECT version FROM public.app_catalog_state WHERE singleton = true);

CREATE OR REPLACE FUNCTION private.bump_app_catalog_version()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    next_version bigint;
BEGIN
    UPDATE public.app_catalog_state
    SET version = GREATEST(
        version + 1,
        (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::bigint
    )
    WHERE singleton = true
    RETURNING version INTO next_version;

    IF next_version IS NULL THEN
        RAISE EXCEPTION 'Catalog version state is missing.';
    END IF;

    UPDATE public.app_badge_manifest
    SET catalog_version = next_version
    WHERE catalog_version IS DISTINCT FROM next_version;

    RETURN NULL;
END;
$$;

REVOKE ALL ON FUNCTION private.bump_app_catalog_version() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS app_catalog_version_specialties ON public.specialties;
CREATE TRIGGER app_catalog_version_specialties
AFTER INSERT OR UPDATE OR DELETE ON public.specialties
FOR EACH STATEMENT EXECUTE FUNCTION private.bump_app_catalog_version();

DROP TRIGGER IF EXISTS app_catalog_version_prerequisites ON public.specialty_prerequisites;
CREATE TRIGGER app_catalog_version_prerequisites
AFTER INSERT OR UPDATE OR DELETE ON public.specialty_prerequisites
FOR EACH STATEMENT EXECUTE FUNCTION private.bump_app_catalog_version();

DROP TRIGGER IF EXISTS app_catalog_version_categories ON public.specialty_categories;
CREATE TRIGGER app_catalog_version_categories
AFTER INSERT OR UPDATE OR DELETE ON public.specialty_categories
FOR EACH STATEMENT EXECUTE FUNCTION private.bump_app_catalog_version();

DROP TRIGGER IF EXISTS app_catalog_version_levels ON public.specialty_levels;
CREATE TRIGGER app_catalog_version_levels
AFTER INSERT OR UPDATE OR DELETE ON public.specialty_levels
FOR EACH STATEMENT EXECUTE FUNCTION private.bump_app_catalog_version();

DROP TRIGGER IF EXISTS app_catalog_version_manifest_insert ON public.app_badge_manifest;
CREATE TRIGGER app_catalog_version_manifest_insert
AFTER INSERT ON public.app_badge_manifest
FOR EACH STATEMENT EXECUTE FUNCTION private.bump_app_catalog_version();

DROP TRIGGER IF EXISTS app_catalog_version_manifest_delete ON public.app_badge_manifest;
CREATE TRIGGER app_catalog_version_manifest_delete
AFTER DELETE ON public.app_badge_manifest
FOR EACH STATEMENT EXECUTE FUNCTION private.bump_app_catalog_version();

DROP TRIGGER IF EXISTS app_catalog_version_manifest_content_update ON public.app_badge_manifest;
CREATE TRIGGER app_catalog_version_manifest_content_update
AFTER UPDATE OF specialty_code, sha256 ON public.app_badge_manifest
FOR EACH STATEMENT EXECUTE FUNCTION private.bump_app_catalog_version();
