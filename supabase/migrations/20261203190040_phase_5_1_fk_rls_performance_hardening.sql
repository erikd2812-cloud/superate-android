-- Phase 5.1: cover foreign keys and avoid per-row auth context evaluation in chat RLS.
CREATE INDEX IF NOT EXISTS idx_admin_user_permission_groups_group_id
  ON private.admin_user_permission_groups (group_id);
CREATE INDEX IF NOT EXISTS idx_revoked_app_auth_sessions_user_id
  ON private.revoked_app_auth_sessions (user_id);
CREATE INDEX IF NOT EXISTS idx_admin_feedback_assigned_to
  ON public.admin_feedback (assigned_to);
CREATE INDEX IF NOT EXISTS idx_community_badges_created_by
  ON public.community_badges (created_by);
CREATE INDEX IF NOT EXISTS idx_community_chat_restrictions_updated_by
  ON public.community_chat_restrictions (updated_by);
CREATE INDEX IF NOT EXISTS idx_community_message_reactions_user_id
  ON public.community_message_reactions (user_id);
CREATE INDEX IF NOT EXISTS idx_community_messages_deleted_by
  ON public.community_messages (deleted_by);
CREATE INDEX IF NOT EXISTS idx_community_messages_reply_to_id
  ON public.community_messages (reply_to_id);
CREATE INDEX IF NOT EXISTS idx_community_user_badges_assigned_by
  ON public.community_user_badges (assigned_by);
CREATE INDEX IF NOT EXISTS idx_community_user_badges_badge_id
  ON public.community_user_badges (badge_id);
CREATE INDEX IF NOT EXISTS idx_specialty_catalog_reconciliation_existing_specialty_id
  ON public.specialty_catalog_reconciliation (existing_specialty_id);

DROP POLICY IF EXISTS community_messages_active_members_read ON public.community_messages;
CREATE POLICY community_messages_active_members_read
  ON public.community_messages FOR SELECT TO authenticated
  USING (
    (SELECT private.has_active_device_session())
    AND NOT EXISTS (
      SELECT 1 FROM public.community_chat_restrictions r
      WHERE r.user_id = (SELECT auth.uid()) AND r.blocked_at IS NOT NULL
    )
  );

DROP POLICY IF EXISTS community_reactions_active_members_read ON public.community_message_reactions;
CREATE POLICY community_reactions_active_members_read
  ON public.community_message_reactions FOR SELECT TO authenticated
  USING (
    (SELECT private.has_active_device_session())
    AND NOT EXISTS (
      SELECT 1 FROM public.community_chat_restrictions r
      WHERE r.user_id = (SELECT auth.uid()) AND r.blocked_at IS NOT NULL
    )
  );

DROP POLICY IF EXISTS community_chat_restrictions_owner_read ON public.community_chat_restrictions;
CREATE POLICY community_chat_restrictions_owner_read
  ON public.community_chat_restrictions FOR SELECT TO authenticated
  USING (
    user_id = (SELECT auth.uid())
    AND (SELECT private.has_active_device_session())
  );
