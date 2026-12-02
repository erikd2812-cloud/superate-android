-- Prevent OPERATIONS_ADMIN from changing the role of a peer OPERATIONS_ADMIN.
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
  if v_actor_id is null then
    raise exception 'Debes iniciar sesión.' using errcode = '28000';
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
