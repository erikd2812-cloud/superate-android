-- Server-side RBAC for the APK development backend.
-- The permission matrix mirrors the current fail-closed Kotlin AuthorizationPolicy.
-- It is development-only and must be reconciled with the approved 14 admin modules before production migration.

create table public.admin_role_permissions (
  role text not null check (role in ('USER','VIEWER','MODERATOR','COMMUNICATIONS','SPECIALTY_MANAGER','OPERATIONS_ADMIN','PRIMARY_ADMIN')),
  area text not null check (area in ('USERS','REGISTRATIONS','SPECIALTIES','ACCREDITATIONS','CHAT','COMMUNICATIONS','NOTIFICATIONS','SESSIONS','REPORTS','RESOURCES','AUDIT')),
  permission_level text not null check (permission_level in ('VIEW','MANAGE','ADMINISTER')),
  primary key (role, area)
);

create table public.admin_permission_overrides (
  user_id uuid not null references public.user_access(user_id) on delete cascade,
  area text not null check (area in ('USERS','REGISTRATIONS','SPECIALTIES','ACCREDITATIONS','CHAT','COMMUNICATIONS','NOTIFICATIONS','SESSIONS','REPORTS','RESOURCES','AUDIT')),
  mode text not null check (mode in ('DENY','LIMIT')),
  maximum_level text not null default 'NONE' check (maximum_level in ('NONE','VIEW','MANAGE','ADMINISTER')),
  updated_by uuid not null references auth.users(id) on delete restrict,
  updated_at timestamptz not null default now(),
  primary key (user_id, area),
  check ((mode = 'DENY' and maximum_level = 'NONE') or mode = 'LIMIT')
);

create unique index user_access_single_primary_admin
  on public.user_access ((admin_role))
  where admin_role = 'PRIMARY_ADMIN';

insert into public.admin_role_permissions(role,area,permission_level) values
  ('VIEWER','USERS','VIEW'),
  ('VIEWER','SPECIALTIES','VIEW'),
  ('VIEWER','ACCREDITATIONS','VIEW'),
  ('VIEWER','CHAT','VIEW'),
  ('VIEWER','COMMUNICATIONS','VIEW'),
  ('VIEWER','NOTIFICATIONS','VIEW'),
  ('VIEWER','REPORTS','VIEW'),
  ('VIEWER','RESOURCES','VIEW'),

  ('MODERATOR','USERS','VIEW'),
  ('MODERATOR','REGISTRATIONS','MANAGE'),
  ('MODERATOR','CHAT','MANAGE'),
  ('MODERATOR','COMMUNICATIONS','VIEW'),
  ('MODERATOR','NOTIFICATIONS','VIEW'),
  ('MODERATOR','REPORTS','VIEW'),
  ('MODERATOR','AUDIT','VIEW'),

  ('COMMUNICATIONS','USERS','VIEW'),
  ('COMMUNICATIONS','CHAT','MANAGE'),
  ('COMMUNICATIONS','COMMUNICATIONS','ADMINISTER'),
  ('COMMUNICATIONS','NOTIFICATIONS','MANAGE'),
  ('COMMUNICATIONS','RESOURCES','MANAGE'),
  ('COMMUNICATIONS','REPORTS','VIEW'),

  ('SPECIALTY_MANAGER','USERS','VIEW'),
  ('SPECIALTY_MANAGER','SPECIALTIES','ADMINISTER'),
  ('SPECIALTY_MANAGER','ACCREDITATIONS','MANAGE'),
  ('SPECIALTY_MANAGER','RESOURCES','MANAGE'),
  ('SPECIALTY_MANAGER','REPORTS','VIEW'),

  ('OPERATIONS_ADMIN','USERS','ADMINISTER'),
  ('OPERATIONS_ADMIN','REGISTRATIONS','ADMINISTER'),
  ('OPERATIONS_ADMIN','SPECIALTIES','ADMINISTER'),
  ('OPERATIONS_ADMIN','ACCREDITATIONS','ADMINISTER'),
  ('OPERATIONS_ADMIN','CHAT','ADMINISTER'),
  ('OPERATIONS_ADMIN','COMMUNICATIONS','ADMINISTER'),
  ('OPERATIONS_ADMIN','NOTIFICATIONS','ADMINISTER'),
  ('OPERATIONS_ADMIN','SESSIONS','ADMINISTER'),
  ('OPERATIONS_ADMIN','REPORTS','ADMINISTER'),
  ('OPERATIONS_ADMIN','RESOURCES','ADMINISTER'),
  ('OPERATIONS_ADMIN','AUDIT','VIEW'),

  ('PRIMARY_ADMIN','USERS','ADMINISTER'),
  ('PRIMARY_ADMIN','REGISTRATIONS','ADMINISTER'),
  ('PRIMARY_ADMIN','SPECIALTIES','ADMINISTER'),
  ('PRIMARY_ADMIN','ACCREDITATIONS','ADMINISTER'),
  ('PRIMARY_ADMIN','CHAT','ADMINISTER'),
  ('PRIMARY_ADMIN','COMMUNICATIONS','ADMINISTER'),
  ('PRIMARY_ADMIN','NOTIFICATIONS','ADMINISTER'),
  ('PRIMARY_ADMIN','SESSIONS','ADMINISTER'),
  ('PRIMARY_ADMIN','REPORTS','ADMINISTER'),
  ('PRIMARY_ADMIN','RESOURCES','ADMINISTER'),
  ('PRIMARY_ADMIN','AUDIT','ADMINISTER')
on conflict (role,area) do update set permission_level=excluded.permission_level;

create or replace function private.has_app_permission(p_area text, p_required_level text)
returns boolean
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_status text;
  v_role text;
  v_primary_admin_id uuid;
  v_base_rank integer;
  v_limit_rank integer;
  v_required_rank integer;
begin
  if v_uid is null then return false; end if;
  if p_area not in ('USERS','REGISTRATIONS','SPECIALTIES','ACCREDITATIONS','CHAT','COMMUNICATIONS','NOTIFICATIONS','SESSIONS','REPORTS','RESOURCES','AUDIT') then
    return false;
  end if;
  v_required_rank := case p_required_level
    when 'VIEW' then 1
    when 'MANAGE' then 2
    when 'ADMINISTER' then 3
    else 0
  end;
  if v_required_rank = 0 then return false; end if;

  select ua.status, ua.admin_role
    into v_status, v_role
  from public.user_access ua
  where ua.user_id = v_uid;

  if not found or v_status <> 'approved' or v_role = 'USER' then
    return false;
  end if;

  select ua.user_id into v_primary_admin_id
  from public.user_access ua
  where ua.status = 'approved' and ua.admin_role = 'PRIMARY_ADMIN'
  limit 1;

  if v_role = 'PRIMARY_ADMIN' and v_uid is distinct from v_primary_admin_id then
    return false;
  end if;
  if v_uid is not distinct from v_primary_admin_id and v_role <> 'PRIMARY_ADMIN' then
    return false;
  end if;

  select case arp.permission_level
      when 'VIEW' then 1
      when 'MANAGE' then 2
      when 'ADMINISTER' then 3
      else 0
    end
    into v_base_rank
  from public.admin_role_permissions arp
  where arp.role = v_role and arp.area = p_area;

  if coalesce(v_base_rank,0) = 0 then return false; end if;

  if exists (
    select 1 from public.admin_permission_overrides apo
    where apo.user_id = v_uid and apo.area = p_area and apo.mode = 'DENY'
  ) then
    return false;
  end if;

  select case apo.maximum_level
      when 'NONE' then 0
      when 'VIEW' then 1
      when 'MANAGE' then 2
      when 'ADMINISTER' then 3
      else 0
    end
    into v_limit_rank
  from public.admin_permission_overrides apo
  where apo.user_id = v_uid and apo.area = p_area and apo.mode = 'LIMIT';

  return least(v_base_rank, coalesce(v_limit_rank,v_base_rank)) >= v_required_rank;
end;
$$;

revoke all on function private.has_app_permission(text,text) from public, anon;
grant execute on function private.has_app_permission(text,text) to authenticated;

create or replace function private.is_app_admin()
returns boolean
language sql
stable
set search_path = ''
as $$
  select private.has_app_permission('USERS','VIEW');
$$;

drop policy if exists "Users and admins can read access records" on public.user_access;
create policy "Users and permitted admins can read access records"
on public.user_access for select to authenticated
using (user_id = (select auth.uid()) or (select private.has_app_permission('USERS','VIEW')));

drop policy if exists "Users and admins can read specialty requests" on public.specialty_requests;
create policy "Users and permitted admins can read specialty requests"
on public.specialty_requests for select to authenticated
using (user_id = (select auth.uid()) or (select private.has_app_permission('ACCREDITATIONS','VIEW')));

drop policy if exists "Users and admins can read specialty accreditations" on public.specialty_accreditations;
create policy "Users and permitted admins can read specialty accreditations"
on public.specialty_accreditations for select to authenticated
using (user_id = (select auth.uid()) or (select private.has_app_permission('ACCREDITATIONS','VIEW')));

alter table public.admin_role_permissions enable row level security;
alter table public.admin_permission_overrides enable row level security;

create policy "Signed-in users can read role permission definitions"
on public.admin_role_permissions for select to authenticated
using ((select auth.uid()) is not null);

create policy "Users and authorized admins can read permission overrides"
on public.admin_permission_overrides for select to authenticated
using (
  user_id = (select auth.uid())
  or (select private.has_app_permission('USERS','ADMINISTER'))
);

revoke all on public.admin_role_permissions, public.admin_permission_overrides from anon, authenticated;
grant select on public.admin_role_permissions, public.admin_permission_overrides to authenticated;

create or replace function public.submit_specialty_request(p_specialty_id bigint)
returns bigint
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user_id uuid := auth.uid();
  v_request_id bigint;
  v_is_accreditation_manager boolean;
begin
  if v_user_id is null then
    raise exception 'Debes iniciar sesión para continuar.' using errcode = '28000';
  end if;
  if not exists (
    select 1 from public.user_access ua
    where ua.user_id = v_user_id and ua.status = 'approved'
  ) then
    raise exception 'Tu cuenta todavía no está aprobada o tiene acceso restringido.' using errcode = '42501';
  end if;
  if not exists (select 1 from public.specialties s where s.id = p_specialty_id) then
    raise exception 'La especialidad seleccionada no existe.' using errcode = '22023';
  end if;

  v_is_accreditation_manager := private.has_app_permission('ACCREDITATIONS','MANAGE');

  if exists (
    select 1 from public.specialty_accreditations a
    where a.user_id = v_user_id and a.specialty_id = p_specialty_id and a.revoked_at is null
  ) or exists (
    select 1 from public.specialty_requests r
    where r.user_id = v_user_id and r.specialty_id = p_specialty_id
      and r.status in ('pending','approved')
  ) then
    raise exception 'Ya existe una solicitud pendiente o una acreditación para esta especialidad.' using errcode = '23505';
  end if;

  if exists (
    select 1 from public.specialty_prerequisites required
    where required.specialty_id = p_specialty_id
      and not exists (
        select 1 from public.specialty_accreditations a
        where a.user_id = v_user_id
          and a.specialty_id = required.prerequisite_specialty_id
          and a.revoked_at is null
      )
  ) then
    raise exception 'No puedes solicitar esta especialidad: primero debes tener acreditados todos sus requisitos previos.' using errcode = '23514';
  end if;

  if v_is_accreditation_manager then
    insert into public.specialty_requests
      (user_id, specialty_id, status, reviewed_at, reviewed_by, review_note)
    values
      (v_user_id, p_specialty_id, 'approved', now(), v_user_id, 'Acreditación directa por administración')
    returning id into v_request_id;

    insert into public.specialty_accreditations
      (user_id, specialty_id, source_request_id, accredited_at, origin, approved_by)
    values
      (v_user_id, p_specialty_id, v_request_id, now(), 'admin_direct', v_user_id);
  else
    insert into public.specialty_requests (user_id, specialty_id)
    values (v_user_id, p_specialty_id)
    returning id into v_request_id;
  end if;

  return v_request_id;
exception
  when unique_violation then
    raise exception 'Ya existe una solicitud pendiente o una acreditación para esta especialidad.' using errcode = '23505';
end;
$$;

create or replace function public.review_specialty_request(
  p_request_id bigint,
  p_status text,
  p_review_note text default null
)
returns bigint
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_admin_id uuid := auth.uid();
  v_user_id uuid;
  v_specialty_id bigint;
  v_current_status text;
  v_target_status text := lower(trim(coalesce(p_status, '')));
  v_note text := nullif(left(trim(coalesce(p_review_note, '')), 1000), '');
begin
  if v_admin_id is null or not private.has_app_permission('ACCREDITATIONS','MANAGE') then
    raise exception 'No autorizado para revisar solicitudes' using errcode = '42501';
  end if;
  if p_request_id is null or p_request_id <= 0 or v_target_status not in ('approved','rejected') then
    raise exception 'Datos de revisión no válidos' using errcode = '22023';
  end if;

  select r.user_id, r.specialty_id, r.status
    into v_user_id, v_specialty_id, v_current_status
  from public.specialty_requests r
  where r.id = p_request_id
  for update;

  if not found or v_current_status <> 'pending' then
    raise exception 'La solicitud no existe o ya fue revisada' using errcode = '40001';
  end if;

  if v_target_status = 'approved' then
    perform 1 from public.user_access ua
    where ua.user_id = v_user_id and ua.status = 'approved'
    for update;
    if not found then
      raise exception 'La cuenta no está aprobada o tiene acceso restringido.' using errcode = '42501';
    end if;
    if exists (
      select 1 from public.specialty_accreditations a
      where a.user_id = v_user_id and a.specialty_id = v_specialty_id and a.revoked_at is null
    ) then
      raise exception 'El usuario ya tiene acreditada esta especialidad.' using errcode = '23505';
    end if;
    if exists (
      select 1 from public.specialty_prerequisites required
      where required.specialty_id = v_specialty_id
        and not exists (
          select 1 from public.specialty_accreditations a
          where a.user_id = v_user_id
            and a.specialty_id = required.prerequisite_specialty_id
            and a.revoked_at is null
        )
    ) then
      raise exception 'No se puede aprobar: faltan requisitos previos acreditados.' using errcode = '23514';
    end if;
  end if;

  update public.specialty_requests
  set status = v_target_status,
      reviewed_at = now(),
      reviewed_by = v_admin_id,
      review_note = v_note
  where id = p_request_id;

  if v_target_status = 'approved' then
    insert into public.specialty_accreditations
      (user_id, specialty_id, source_request_id, accredited_at, origin, approved_by)
    values
      (v_user_id, v_specialty_id, p_request_id, now(), 'approved_request', v_admin_id);
  end if;

  return p_request_id;
exception
  when unique_violation then
    raise exception 'La solicitud entra en conflicto con una acreditación o solicitud activa existente.' using errcode = '23505';
end;
$$;

create or replace function public.admin_accredit_specialty(
  p_user_id uuid,
  p_specialty_id bigint,
  p_accredited_at timestamptz default null
)
returns bigint
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_admin_id uuid := auth.uid();
  v_request_id bigint;
  v_accredited_at timestamptz := coalesce(p_accredited_at, now());
begin
  if v_admin_id is null or not private.has_app_permission('ACCREDITATIONS','MANAGE') then
    raise exception 'No autorizado para acreditar especialidades.' using errcode = '42501';
  end if;
  if p_user_id is null or p_specialty_id is null then
    raise exception 'Usuario y especialidad son obligatorios.' using errcode = '22023';
  end if;
  if not exists (
    select 1 from public.user_access ua
    where ua.user_id = p_user_id and ua.status = 'approved'
  ) then
    raise exception 'La cuenta de destino no está aprobada.' using errcode = '42501';
  end if;
  if not exists (select 1 from public.specialties s where s.id = p_specialty_id) then
    raise exception 'La especialidad no existe.' using errcode = '22023';
  end if;
  if exists (
    select 1 from public.specialty_accreditations a
    where a.user_id = p_user_id and a.specialty_id = p_specialty_id and a.revoked_at is null
  ) then
    raise exception 'El usuario ya tiene acreditada esta especialidad.' using errcode = '23505';
  end if;
  if exists (
    select 1 from public.specialty_prerequisites required
    where required.specialty_id = p_specialty_id
      and not exists (
        select 1 from public.specialty_accreditations a
        where a.user_id = p_user_id
          and a.specialty_id = required.prerequisite_specialty_id
          and a.revoked_at is null
      )
  ) then
    raise exception 'No se puede acreditar: faltan requisitos previos acreditados.' using errcode = '23514';
  end if;

  insert into public.specialty_requests
    (user_id, specialty_id, status, submitted_at, reviewed_at, reviewed_by, review_note)
  values
    (p_user_id, p_specialty_id, 'approved', v_accredited_at, v_accredited_at, v_admin_id,
     'Acreditación directa por administración')
  returning id into v_request_id;

  insert into public.specialty_accreditations
    (user_id, specialty_id, source_request_id, accredited_at, origin, approved_by)
  values
    (p_user_id, p_specialty_id, v_request_id, v_accredited_at, 'admin_direct', v_admin_id);

  return v_request_id;
exception
  when unique_violation then
    raise exception 'Ya existe una solicitud activa o una acreditación para esta especialidad.' using errcode = '23505';
end;
$$;

create or replace function public.review_user_access(p_user_id uuid, p_status text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_admin_id uuid := auth.uid();
  v_status text := lower(trim(coalesce(p_status, '')));
begin
  if v_admin_id is null or not private.has_app_permission('REGISTRATIONS','MANAGE') then
    raise exception 'No autorizado' using errcode = '42501';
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
$$;

create or replace function public.assign_admin_role(p_user_id uuid, p_role text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_actor_id uuid := auth.uid();
  v_actor_role text;
  v_primary_admin_id uuid;
  v_target_role text;
  v_target_status text;
  v_new_role text := upper(trim(coalesce(p_role,'')));
begin
  if v_actor_id is null then raise exception 'Debes iniciar sesión.' using errcode = '28000'; end if;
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
$$;

create or replace function public.set_admin_permission_override(
  p_user_id uuid,
  p_area text,
  p_mode text,
  p_maximum_level text default 'NONE'
)
returns void
language plpgsql
security definer
set search_path = ''
as $$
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
  if v_actor_id is null then raise exception 'Debes iniciar sesión.' using errcode = '28000'; end if;
  if p_area not in ('USERS','REGISTRATIONS','SPECIALTIES','ACCREDITATIONS','CHAT','COMMUNICATIONS','NOTIFICATIONS','SESSIONS','REPORTS','RESOURCES','AUDIT') then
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
  from public.user_access ua where ua.user_id = p_user_id;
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
$$;

create or replace function public.clear_admin_permission_override(p_user_id uuid, p_area text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_actor_id uuid := auth.uid();
  v_primary_admin_id uuid;
begin
  select ua.user_id into v_primary_admin_id
  from public.user_access ua
  where ua.admin_role = 'PRIMARY_ADMIN' and ua.status = 'approved'
  limit 1;
  if v_actor_id is null or v_actor_id is distinct from v_primary_admin_id then
    raise exception 'Solo el administrador principal puede quitar overrides.' using errcode = '42501';
  end if;
  delete from public.admin_permission_overrides
  where user_id = p_user_id and area = p_area;
  update public.user_access
  set authorization_version = authorization_version + 1, updated_at = now()
  where user_id = p_user_id;
end;
$$;

revoke all on function public.assign_admin_role(uuid,text) from public, anon;
revoke all on function public.set_admin_permission_override(uuid,text,text,text) from public, anon;
revoke all on function public.clear_admin_permission_override(uuid,text) from public, anon;
grant execute on function public.assign_admin_role(uuid,text) to authenticated;
grant execute on function public.set_admin_permission_override(uuid,text,text,text) to authenticated;
grant execute on function public.clear_admin_permission_override(uuid,text) to authenticated;

revoke all on function public.submit_specialty_request(bigint) from public, anon;
revoke all on function public.review_specialty_request(bigint,text,text) from public, anon;
revoke all on function public.admin_accredit_specialty(uuid,bigint,timestamptz) from public, anon;
revoke all on function public.review_user_access(uuid,text) from public, anon;
grant execute on function public.submit_specialty_request(bigint) to authenticated;
grant execute on function public.review_specialty_request(bigint,text,text) to authenticated;
grant execute on function public.admin_accredit_specialty(uuid,bigint,timestamptz) to authenticated;
grant execute on function public.review_user_access(uuid,text) to authenticated;
