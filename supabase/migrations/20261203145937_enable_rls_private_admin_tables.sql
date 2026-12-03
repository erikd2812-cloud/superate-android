-- Private administrative tables are accessed only through narrowly scoped SECURITY DEFINER RPCs.
-- No direct PostgREST policies or grants are intended for client roles.
ALTER TABLE private.admin_audit_log ENABLE ROW LEVEL SECURITY;
ALTER TABLE private.admin_permission_group_areas ENABLE ROW LEVEL SECURITY;
ALTER TABLE private.admin_permission_groups ENABLE ROW LEVEL SECURITY;
ALTER TABLE private.admin_user_permission_groups ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE private.admin_audit_log FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL ON TABLE private.admin_permission_group_areas FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL ON TABLE private.admin_permission_groups FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL ON TABLE private.admin_user_permission_groups FROM PUBLIC, anon, authenticated, service_role;
