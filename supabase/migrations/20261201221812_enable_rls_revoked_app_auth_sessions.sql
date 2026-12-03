-- This private registry is accessed only through owner-checked SECURITY DEFINER functions.
ALTER TABLE private.revoked_app_auth_sessions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE private.revoked_app_auth_sessions FROM PUBLIC, anon, authenticated, service_role;
