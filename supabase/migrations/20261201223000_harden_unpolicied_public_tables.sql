-- Harden legacy and not-yet-integrated public tables.
-- RLS remains enabled; no broad policies are introduced here.
-- API access must be granted explicitly alongside table-specific RLS policies.

REVOKE ALL PRIVILEGES ON TABLE
  public.community_badges,
  public.community_chat_reads,
  public.community_chat_restrictions,
  public.community_message_reactions,
  public.community_messages,
  public.community_user_badges,
  public.profile_photo_assets,
  public.profile_photo_metadata,
  public.specialties_catalog_staging_20261127,
  public.specialties_import,
  public.specialty_catalog_reconciliation
FROM anon, authenticated;

-- Prevent future public tables created by the known schema owners from
-- automatically inheriting broad API privileges. Future API access must be
-- granted deliberately by a migration after RLS policies are defined.
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public
  REVOKE ALL ON TABLES FROM anon, authenticated;

ALTER DEFAULT PRIVILEGES FOR ROLE supabase_admin IN SCHEMA public
  REVOKE ALL ON TABLES FROM anon, authenticated;
