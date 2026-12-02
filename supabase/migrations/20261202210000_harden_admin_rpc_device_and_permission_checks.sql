-- Fase 4.3 hardening: require an authorized active app device for every
-- administrative RPC and enforce the same permission level as the native UI.

create or replace function private.review_user_access(p_user_id uuid, p_status text)
returns void
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_admin_id uuid := auth.uid();
  v_status text := lower(trim(coalesce(p_status, '')));
begin
  if v_admin_id is null
     or not private.has_active_device_session()
     or not private.has_app_permission('REGISTRATIONS','MANAGE') then
    raise exception 'No autorizado desde este dispositivo.' using errcode = '42501';
  end if;
  if p_user_id is null or p_user_id = v_admin_id or v_status not in ('approved','rejected') then
    raise exception 'Estado o usuario no válido' using errcode = '22023';
  end if;
  update public.user_access
  set status = v_status, reviewed_at = now(), reviewed_by = v_admin_id,
      authorization_version = authorization_version + 1, updated_at = now()
  where user_id = p_user_id and status = 'pending';
  if not found then
    raise exception 'La solicitud de registro ya no está pendiente' using errcode = '40001';
  end if;
end;
$function$;

create or replace function private.assign_admin_role(p_user_id uuid, p_role text)
returns void
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_actor_id uuid := auth.uid();
  v_actor_role text;
  v_primary_admin_id uuid;
  v_target_role text;
  v_target_status text;
  v_new_role text := upper(trim(coalesce(p_role,'')));
begin
  if v_actor_id is null
     or not private.has_active_device_session()
     or not private.has_app_permission('USERS','ADMINISTER') then
    raise exception 'No autorizado para administrar roles desde este dispositivo.' using errcode = '42501';
  end if;
  if p_user_id is null or p_user_id = v_actor_id then
    raise exception 'No puedes cambiar tu propio rol.' using errcode = '22023';
  end if;
  if v_new_role not in ('USER','VIEWER','MODERATOR','COMMUNICATIONS','SPECIALTY_MANAGER','OPERATIONS_ADMIN') then
    raise exception 'Rol no permitido para asignación.' using errcode = '22023';
  end if;

  select ua.admin_role into v_actor_role
  from public.user_access ua
  where ua.user_id = v_actor_id and ua.status = 'approved'
  for update;

  select ua.user_id into v_primary_admin_id
  from public.user_access ua
  where ua.admin_role = 'PRIMARY_ADMIN' and ua.status = 'approved'
  limit 1;

  select ua.admin_role,ua.status into v_target_role,v_target_status
  from public.user_access ua
  where ua.user_id = p_user_id
  for update;

  if not found or v_target_status <> 'approved' then
    raise exception 'El usuario de destino no existe o no está aprobado.' using errcode = '22023';
  end if;
  if p_user_id = v_primary_admin_id or v_target_role = 'PRIMARY_ADMIN' then
    raise exception 'La cuenta administradora principal está protegida.' using errcode = '42501';
  end if;
  if v_target_role = 'OPERATIONS_ADMIN' and v_actor_role <> 'PRIMARY_ADMIN' then
    raise exception 'Solo el administrador principal puede cambiar el rol de otro administrador de operaciones.' using errcode = '42501';
  end if;

  if v_actor_role = 'PRIMARY_ADMIN' and v_actor_id = v_primary_admin_id then
    null;
  elsif v_actor_role = 'OPERATIONS_ADMIN'
      and v_new_role in ('USER','VIEWER','MODERATOR','COMMUNICATIONS','SPECIALTY_MANAGER') then
    null;
  else
    raise exception 'No tienes permiso para asignar este rol.' using errcode = '42501';
  end if;

  update public.user_access
  set admin_role = v_new_role,
      authorization_version = authorization_version + 1,
      updated_at = now()
  where user_id = p_user_id;

  delete from public.admin_permission_overrides where user_id = p_user_id;
end;
$function$;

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
  v_actor_role text;
  v_target_role text;
  v_current_status text;
  v_new_status text := lower(trim(coalesce(p_status, '')));
  v_reason text := trim(coalesce(p_reason, ''));
  v_primary_admin_id uuid;
begin
  if v_actor_id is null
     or not private.has_active_device_session()
     or not private.has_app_permission('USERS', 'MANAGE') then
    raise exception 'No autorizado desde este dispositivo.' using errcode = '42501';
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

  select ua.admin_role into v_actor_role
  from public.user_access ua
  where ua.user_id = v_actor_id and ua.status = 'approved';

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
  if v_target_role = 'OPERATIONS_ADMIN' and v_actor_role <> 'PRIMARY_ADMIN' then
    raise exception 'Solo el administrador principal puede cambiar el estado de otro administrador de operaciones.' using errcode = '42501';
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

create or replace function private.set_admin_permission_override(
  p_user_id uuid,
  p_area text,
  p_mode text,
  p_maximum_level text default 'NONE'
)
returns void
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_actor_id uuid := auth.uid();
  v_primary_admin_id uuid;
  v_actor_role text;
  v_target_role text;
  v_target_status text;
  v_base_level text;
  v_base_rank integer;
  v_limit_rank integer;
  v_mode text := upper(trim(coalesce(p_mode,'')));
  v_maximum_level text := upper(trim(coalesce(p_maximum_level,'NONE')));
begin
  if v_actor_id is null or not private.has_active_device_session() then
    raise exception 'Se requiere una sesión de dispositivo autorizada.' using errcode = '42501';
  end if;
  if p_area not in ('USERS','REGISTRATIONS','SPECIALTIES','ACCREDITATIONS','CHAT','COMMUNICATIONS','NOTIFICATIONS','SESSIONS','REPORTS','RESOURCES','AUDIT','FEEDBACK') then
    raise exception 'Área de permisos no válida.' using errcode = '22023';
  end if;
  if v_mode not in ('DENY','LIMIT') or v_maximum_level not in ('NONE','VIEW','MANAGE','ADMINISTER') then
    raise exception 'Override no válido.' using errcode = '22023';
  end if;
  if v_mode = 'DENY' and v_maximum_level <> 'NONE' then
    raise exception 'DENY debe usar nivel NONE.' using errcode = '22023';
  end if;

  select ua.admin_role into v_actor_role
  from public.user_access ua
  where ua.user_id = v_actor_id and ua.status = 'approved';
  select ua.user_id into v_primary_admin_id
  from public.user_access ua
  where ua.admin_role = 'PRIMARY_ADMIN' and ua.status = 'approved'
  limit 1;
  if v_actor_role <> 'PRIMARY_ADMIN' or v_actor_id is distinct from v_primary_admin_id then
    raise exception 'Solo el administrador principal puede establecer overrides.' using errcode = '42501';
  end if;
  if p_user_id is null or p_user_id = v_primary_admin_id then
    raise exception 'No puedes limitar ni bloquear al administrador principal.' using errcode = '22023';
  end if;

  select ua.admin_role,ua.status into v_target_role,v_target_status
  from public.user_access ua where ua.user_id = p_user_id for update;
  if not found or v_target_status <> 'approved' then
    raise exception 'El usuario de destino no existe o no está aprobado.' using errcode = '22023';
  end if;

  if v_mode = 'LIMIT' then
    select arp.permission_level into v_base_level
    from public.admin_role_permissions arp
    where arp.role = v_target_role and arp.area = p_area;
    v_base_rank := case v_base_level
      when 'VIEW' then 1 when 'MANAGE' then 2 when 'ADMINISTER' then 3 else 0 end;
    v_limit_rank := case v_maximum_level
      when 'NONE' then 0 when 'VIEW' then 1 when 'MANAGE' then 2 when 'ADMINISTER' then 3 else 0 end;
    if v_limit_rank > v_base_rank then
      raise exception 'Un override LIMIT no puede elevar el permiso base.' using errcode = '42501';
    end if;
  end if;

  insert into public.admin_permission_overrides(user_id,area,mode,maximum_level,updated_by,updated_at)
  values (p_user_id,p_area,v_mode,v_maximum_level,v_actor_id,now())
  on conflict (user_id,area) do update set
    mode = excluded.mode,
    maximum_level = excluded.maximum_level,
    updated_by = excluded.updated_by,
    updated_at = now();

  update public.user_access
  set authorization_version = authorization_version + 1, updated_at = now()
  where user_id = p_user_id;
end;
$function$;

create or replace function private.clear_admin_permission_override(p_user_id uuid, p_area text)
returns void
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_actor_id uuid := auth.uid();
  v_primary_admin_id uuid;
begin
  if v_actor_id is null or not private.has_active_device_session() then
    raise exception 'Se requiere una sesión de dispositivo autorizada.' using errcode = '42501';
  end if;
  if p_area not in ('USERS','REGISTRATIONS','SPECIALTIES','ACCREDITATIONS','CHAT','COMMUNICATIONS','NOTIFICATIONS','SESSIONS','REPORTS','RESOURCES','AUDIT','FEEDBACK') then
    raise exception 'Área de permisos no válida.' using errcode = '22023';
  end if;
  select ua.user_id into v_primary_admin_id
  from public.user_access ua
  where ua.admin_role = 'PRIMARY_ADMIN' and ua.status = 'approved'
  limit 1;
  if v_actor_id is distinct from v_primary_admin_id then
    raise exception 'Solo el administrador principal puede quitar overrides.' using errcode = '42501';
  end if;
  if p_user_id is null or p_user_id = v_primary_admin_id then
    raise exception 'No puedes quitar overrides de la cuenta principal.' using errcode = '22023';
  end if;
  delete from public.admin_permission_overrides
  where user_id = p_user_id and area = p_area;
  update public.user_access
  set authorization_version = authorization_version + 1, updated_at = now()
  where user_id = p_user_id;
end;
$function$;
