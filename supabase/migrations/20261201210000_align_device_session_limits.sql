-- Keep server-side device admission aligned with the approved Android policy:
-- standard accounts: 3 active devices; administrative accounts: 5.
create or replace function private.register_device_session(
  p_session_id uuid,
  p_device_id uuid,
  p_device_label text,
  p_disconnect_session_id uuid default null
)
returns table(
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
set search_path to ''
as $function$
declare
  v_user_id uuid := auth.uid();
  v_status text;
  v_role text;
  v_version bigint;
  v_auth_session_id uuid := nullif(auth.jwt() ->> 'session_id', '')::uuid;
  v_previous_auth_session_id uuid;
  v_disconnected_auth_session_id uuid;
  v_limit integer;
  v_active_count integer;
  v_label text := left(trim(coalesce(p_device_label, 'Android')), 80);
begin
  if v_user_id is null or v_auth_session_id is null then
    raise exception 'Debes iniciar sesión con una sesión válida.' using errcode = '28000';
  end if;
  if exists (
    select 1 from private.revoked_app_auth_sessions ras
    where ras.auth_session_id = v_auth_session_id
  ) then
    raise exception 'DEVICE_SESSION_REVOKED' using errcode = '42501';
  end if;
  if p_session_id is null or p_device_id is null or v_label = '' then
    raise exception 'Datos del dispositivo no válidos.' using errcode = '22023';
  end if;

  select ua.status, ua.admin_role, ua.authorization_version
    into v_status, v_role, v_version
  from public.user_access ua
  where ua.user_id = v_user_id
  for update;

  if not found or v_status <> 'approved' then
    raise exception 'La cuenta no tiene autorización para registrar dispositivos.' using errcode = '42501';
  end if;

  v_limit := case when v_role = 'USER' then 3 else 5 end;

  select ds.auth_session_id into v_previous_auth_session_id
  from public.app_device_sessions ds
  where ds.user_id = v_user_id
    and ds.device_id = p_device_id
    and ds.revoked_at is null
  for update;

  if found then
    if v_previous_auth_session_id <> v_auth_session_id then
      insert into private.revoked_app_auth_sessions(auth_session_id, user_id, reason)
      values (v_previous_auth_session_id, v_user_id, 'replaced_by_new_auth_session')
      on conflict (auth_session_id) do nothing;
    end if;

    update public.app_device_sessions ds
    set auth_session_id = v_auth_session_id,
        last_seen_at = now(),
        device_label = v_label,
        authorization_version = v_version
    where ds.user_id = v_user_id
      and ds.device_id = p_device_id
      and ds.revoked_at is null
    returning ds.session_id into session_id;

    return query
      select ds.session_id, ds.user_id, ds.device_id, ds.device_label,
             ds.created_at, ds.last_seen_at, ds.revoked_at, ds.authorization_version
      from public.app_device_sessions ds
      where ds.session_id = register_device_session.session_id;
    return;
  end if;

  select count(*)::integer into v_active_count
  from public.app_device_sessions ds
  where ds.user_id = v_user_id and ds.revoked_at is null;

  if v_active_count >= v_limit then
    if p_disconnect_session_id is null then
      raise exception 'DEVICE_SESSION_LIMIT_REACHED:%', v_limit using errcode = 'P0001';
    end if;

    update public.app_device_sessions ds
    set revoked_at = now()
    where ds.session_id = p_disconnect_session_id
      and ds.user_id = v_user_id
      and ds.revoked_at is null
    returning ds.auth_session_id into v_disconnected_auth_session_id;

    if not found then
      raise exception 'El dispositivo seleccionado ya no está activo o no pertenece a tu cuenta.' using errcode = '22023';
    end if;

    insert into private.revoked_app_auth_sessions(auth_session_id, user_id, reason)
    values (v_disconnected_auth_session_id, v_user_id, 'disconnected_by_account_owner')
    on conflict (auth_session_id) do nothing;

    if v_active_count - 1 >= v_limit then
      raise exception 'Hay más sesiones activas que el límite permitido; desconecta otro dispositivo.' using errcode = 'P0001';
    end if;
  elsif p_disconnect_session_id is not null then
    raise exception 'No es necesario desconectar otro dispositivo.' using errcode = '22023';
  end if;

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
