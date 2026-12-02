-- Fase 4.3: secure account status changes and revoke active app sessions.
create or replace function private.set_user_access_status(
  p_user_id uuid,
  p_status text,
  p_reason text
)
returns void
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_actor_id uuid := auth.uid();
  v_target_role text;
  v_current_status text;
  v_new_status text := lower(trim(coalesce(p_status, '')));
  v_reason text := trim(coalesce(p_reason, ''));
  v_primary_admin_id uuid;
begin
  if v_actor_id is null or not private.has_app_permission('USERS', 'MANAGE') then
    raise exception 'No autorizado' using errcode = '42501';
  end if;
  if p_user_id is null or p_user_id = v_actor_id then
    raise exception 'No puedes cambiar el estado de tu propia cuenta.' using errcode = '22023';
  end if;
  if v_new_status not in ('approved', 'suspended', 'blocked') then
    raise exception 'Estado de cuenta no permitido.' using errcode = '22023';
  end if;
  if v_new_status in ('suspended', 'blocked') and char_length(v_reason) < 3 then
    raise exception 'Debes indicar un motivo de al menos 3 caracteres.' using errcode = '22023';
  end if;
  if char_length(v_reason) > 500 then
    raise exception 'El motivo no puede superar 500 caracteres.' using errcode = '22023';
  end if;

  select ua.user_id into v_primary_admin_id
  from public.user_access ua
  where ua.status = 'approved' and ua.admin_role = 'PRIMARY_ADMIN'
  limit 1;

  select ua.admin_role, ua.status into v_target_role, v_current_status
  from public.user_access ua
  where ua.user_id = p_user_id
  for update;

  if not found then
    raise exception 'No se encontró la cuenta.' using errcode = '22023';
  end if;
  if p_user_id = v_primary_admin_id or v_target_role = 'PRIMARY_ADMIN' then
    raise exception 'La cuenta administradora principal está protegida.' using errcode = '42501';
  end if;
  if v_current_status not in ('approved', 'suspended', 'blocked') then
    raise exception 'Solo se pueden modificar cuentas previamente aprobadas.' using errcode = '22023';
  end if;
  if v_current_status = v_new_status then
    raise exception 'La cuenta ya tiene ese estado.' using errcode = '22023';
  end if;

  update public.user_access
  set status = v_new_status,
      status_reason = case when v_new_status = 'approved' then null else v_reason end,
      suspended_until = null,
      authorization_version = authorization_version + 1,
      updated_at = now()
  where user_id = p_user_id;

  if v_new_status in ('suspended', 'blocked') then
    insert into private.revoked_app_auth_sessions(auth_session_id, user_id, reason)
    select ds.auth_session_id, ds.user_id, 'account_' || v_new_status
    from public.app_device_sessions ds
    where ds.user_id = p_user_id and ds.revoked_at is null
    on conflict (auth_session_id) do nothing;

    update public.app_device_sessions
    set revoked_at = coalesce(revoked_at, now()),
        authorization_version = authorization_version + 1
    where user_id = p_user_id and revoked_at is null;
  end if;
end;
$function$;

create or replace function public.set_user_access_status(
  p_user_id uuid,
  p_status text,
  p_reason text
)
returns void
language sql
set search_path = ''
as $function$
  select private.set_user_access_status(p_user_id, p_status, p_reason)
$function$;

revoke all on function private.set_user_access_status(uuid, text, text) from public, anon;
revoke all on function public.set_user_access_status(uuid, text, text) from public, anon;
grant execute on function private.set_user_access_status(uuid, text, text) to authenticated;
grant execute on function public.set_user_access_status(uuid, text, text) to authenticated;
