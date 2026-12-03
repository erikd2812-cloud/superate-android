-- A valid password-recovery session is not yet registered as an app device.
-- It must still be able to revoke this user's previous device sessions before global sign-out.
-- The function only ever affects auth.uid()'s own rows, so an active device binding is not required.

create or replace function private.revoke_all_device_sessions()
returns void
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_user_id uuid := auth.uid();
begin
  if v_user_id is null then
    raise exception 'Debes iniciar sesión.' using errcode = '28000';
  end if;

  insert into private.revoked_app_auth_sessions(auth_session_id, user_id, reason)
  select ds.auth_session_id, ds.user_id, 'global_password_recovery'
  from public.app_device_sessions ds
  where ds.user_id = v_user_id and ds.revoked_at is null
  on conflict (auth_session_id) do nothing;

  update public.app_device_sessions ds
  set revoked_at = now()
  where ds.user_id = v_user_id and ds.revoked_at is null;
end;
$function$;

revoke all on function private.revoke_all_device_sessions() from public, anon;
grant execute on function private.revoke_all_device_sessions() to authenticated;
