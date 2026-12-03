-- Remove all per-account device/session admission limits.
-- Sessions remain individually registered so owners can list and revoke them.
-- The legacy p_disconnect_session_id argument is retained for RPC compatibility
-- with already shipped clients, but is intentionally ignored: login never evicts
-- another active session automatically.

drop index if exists public.app_device_sessions_one_active_device_idx;

create or replace function private.register_device_session(
  p_session_id uuid,
  p_device_id uuid,
  p_device_label text,
  p_disconnect_session_id uuid default null
)
returns table (
  session_id uuid,
  user_id uuid,
  device_id uuid,
  device_label text,
  created_at timestamptz,
  last_seen_at timestamptz,
  revoked_at timestamptz,
  authorization_version bigint
)
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_user_id uuid := auth.uid();
  v_status text;
  v_version bigint;
  v_auth_session_id uuid := nullif(auth.jwt() ->> 'session_id', '')::uuid;
  v_label text := left(trim(coalesce(p_device_label, 'Android')), 80);
begin
  if v_user_id is null or v_auth_session_id is null then
    raise exception 'Debes iniciar sesión con una sesión válida.' using errcode = '28000';
  end if;

  if exists (
    select 1
    from private.revoked_app_auth_sessions ras
    where ras.auth_session_id = v_auth_session_id
  ) then
    raise exception 'DEVICE_SESSION_REVOKED' using errcode = '42501';
  end if;

  if p_session_id is null or p_device_id is null or v_label = '' then
    raise exception 'Datos del dispositivo no válidos.' using errcode = '22023';
  end if;

  select ua.status, ua.authorization_version
    into v_status, v_version
  from public.user_access ua
  where ua.user_id = v_user_id
  for update;

  if not found or v_status not in ('approved', 'suspended') then
    raise exception 'La cuenta no tiene autorización para registrar sesiones.' using errcode = '42501';
  end if;

  -- Every successful authentication creates its own row. No device/session
  -- count is calculated, and no existing session is revoked during login.
  insert into public.app_device_sessions (
    session_id, user_id, device_id, auth_session_id, device_label, authorization_version
  ) values (
    p_session_id, v_user_id, p_device_id, v_auth_session_id, v_label, v_version
  );

  return query
    select ds.session_id, ds.user_id, ds.device_id, ds.device_label,
           ds.created_at, ds.last_seen_at, ds.revoked_at, ds.authorization_version
    from public.app_device_sessions ds
    where ds.session_id = p_session_id;
end;
$function$;
