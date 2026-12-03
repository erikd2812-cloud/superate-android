-- Supérate APK development backend foundation.
-- This migration is applied ONLY to the isolated superate-apk-dev project.
-- Public contracts intentionally preserve Supérate Web's user_access and specialty_requests shapes.

create schema if not exists private;

create table public.user_access (
  user_id uuid primary key references auth.users(id) on delete cascade,
  status text not null default 'pending'
    check (status in ('pending','approved','rejected','suspended','blocked')),
  display_name text,
  created_at timestamptz not null default now(),
  reviewed_at timestamptz,
  reviewed_by uuid references auth.users(id) on delete set null,
  email text,
  username text,
  birth_date date,
  country_code text,
  phone_number text,
  public_name text,
  admin_role text not null default 'USER'
    check (admin_role in ('USER','VIEWER','MODERATOR','COMMUNICATIONS','SPECIALTY_MANAGER','OPERATIONS_ADMIN','PRIMARY_ADMIN')),
  authorization_version bigint not null default 1 check (authorization_version > 0),
  suspended_until timestamptz,
  status_reason text,
  updated_at timestamptz not null default now(),
  check (username is null or username ~ '^[a-z0-9_]{3,20}$'),
  check (country_code is null or country_code ~ '^\\+[1-9][0-9]{0,2}$'),
  check (phone_number is null or phone_number ~ '^[0-9]{6,14}$')
);

create unique index user_access_username_unique on public.user_access (lower(username)) where username is not null;
create unique index user_access_email_unique on public.user_access (lower(email)) where email is not null;
create index user_access_reviewed_by_idx on public.user_access (reviewed_by) where reviewed_by is not null;
create index user_access_status_created_idx on public.user_access (status, created_at desc);

create table public.specialty_categories (
  id bigint generated always as identity primary key,
  name text not null unique,
  sort_order integer not null default 0
);

create table public.specialty_levels (
  id bigint generated always as identity primary key,
  code text not null unique,
  sort_order integer not null unique
);

create table public.specialties (
  id bigint generated always as identity primary key,
  name text not null,
  category_id bigint not null references public.specialty_categories(id) on update cascade on delete restrict,
  level_id bigint references public.specialty_levels(id) on update cascade on delete set null,
  badge_path text,
  source_file text not null default 'Supérate APK development catalog',
  created_at timestamptz not null default now(),
  prerequisite_name text,
  code text,
  updated_at timestamptz not null default now(),
  check (code is null or length(btrim(code)) > 0)
);

create unique index specialties_code_unique_idx on public.specialties(code) where code is not null;
create index specialties_category_idx on public.specialties(category_id);
create index specialties_level_idx on public.specialties(level_id);
create index specialties_name_search_idx on public.specialties using gin (to_tsvector('simple', name));
create index specialties_prerequisite_name_idx on public.specialties(prerequisite_name);

create table public.specialty_prerequisites (
  specialty_id bigint not null references public.specialties(id) on update cascade on delete cascade,
  prerequisite_specialty_id bigint not null references public.specialties(id) on update cascade on delete restrict,
  created_at timestamptz not null default now(),
  primary key (specialty_id, prerequisite_specialty_id),
  check (specialty_id <> prerequisite_specialty_id)
);
create index specialty_prerequisites_prerequisite_idx on public.specialty_prerequisites(prerequisite_specialty_id);

create table public.specialty_requests (
  id bigint generated always as identity primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  specialty_id bigint not null references public.specialties(id) on update cascade on delete restrict,
  status text not null default 'pending'
    check (status in ('pending','approved','rejected','cancelled')),
  submitted_at timestamptz not null default now(),
  reviewed_at timestamptz,
  reviewed_by uuid references auth.users(id) on delete set null,
  review_note text
);
create unique index specialty_requests_one_active_per_user_specialty
  on public.specialty_requests(user_id, specialty_id)
  where status in ('pending','approved');
create index specialty_requests_reviewed_by_idx
  on public.specialty_requests(reviewed_by) where reviewed_by is not null;
create index specialty_requests_specialty_status_idx on public.specialty_requests(specialty_id, status);
create index specialty_requests_user_status_idx on public.specialty_requests(user_id, status);

-- Canonical accreditation ledger for the APK. specialty_requests remains the web-compatible projection.
create table public.specialty_accreditations (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  specialty_id bigint not null references public.specialties(id) on update cascade on delete restrict,
  source_request_id bigint unique references public.specialty_requests(id) on delete restrict,
  accredited_at timestamptz not null default now(),
  origin text not null check (origin in ('approved_request','admin_direct')),
  approved_by uuid references auth.users(id) on delete set null,
  revoked_at timestamptz,
  revoked_by uuid references auth.users(id) on delete set null,
  revocation_reason text,
  created_at timestamptz not null default now(),
  check (
    (revoked_at is null and revoked_by is null and revocation_reason is null)
    or revoked_at is not null
  )
);
create unique index specialty_accreditations_one_active
  on public.specialty_accreditations(user_id, specialty_id)
  where revoked_at is null;
create index specialty_accreditations_user_idx
  on public.specialty_accreditations(user_id, accredited_at desc);
create index specialty_accreditations_specialty_idx
  on public.specialty_accreditations(specialty_id);

-- A narrow SECURITY DEFINER predicate is used only to avoid recursive RLS when checking
-- the caller's server-assigned role. Clients cannot update admin_role.
create or replace function private.is_app_admin()
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
    from public.user_access ua
    where ua.user_id = (select auth.uid())
      and ua.status = 'approved'
      and ua.admin_role <> 'USER'
  );
$$;

revoke all on function private.is_app_admin() from public, anon;
grant usage on schema private to authenticated;
grant execute on function private.is_app_admin() to authenticated;

create or replace function public.handle_new_auth_user()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  insert into public.user_access (
    user_id, email, status, display_name, public_name, username,
    birth_date, country_code, phone_number
  )
  values (
    new.id,
    lower(new.email),
    'pending',
    nullif(trim(coalesce(new.raw_user_meta_data ->> 'name', '')), ''),
    nullif(trim(coalesce(new.raw_user_meta_data ->> 'public_name', '')), ''),
    nullif(lower(trim(coalesce(new.raw_user_meta_data ->> 'username', ''))), ''),
    nullif(new.raw_user_meta_data ->> 'birth_date', '')::date,
    nullif(new.raw_user_meta_data ->> 'country_code', ''),
    nullif(new.raw_user_meta_data ->> 'phone_number', '')
  )
  on conflict (user_id) do update set
    email = excluded.email,
    display_name = coalesce(public.user_access.display_name, excluded.display_name),
    username = coalesce(public.user_access.username, excluded.username),
    birth_date = coalesce(public.user_access.birth_date, excluded.birth_date),
    country_code = coalesce(public.user_access.country_code, excluded.country_code),
    phone_number = coalesce(public.user_access.phone_number, excluded.phone_number),
    updated_at = now();
  return new;
end;
$$;

create trigger on_auth_user_created_user_access
after insert on auth.users
for each row execute function public.handle_new_auth_user();

create or replace function public.submit_specialty_request(p_specialty_id bigint)
returns bigint
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user_id uuid := auth.uid();
  v_request_id bigint;
  v_is_admin boolean;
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

  v_is_admin := private.is_app_admin();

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
    select 1
    from public.specialty_prerequisites required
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

  if v_is_admin then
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
  if v_admin_id is null or not private.is_app_admin() then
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
      select 1
      from public.specialty_prerequisites required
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
  if v_admin_id is null or not private.is_app_admin() then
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
    select 1
    from public.specialty_prerequisites required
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
  if v_admin_id is null or not private.is_app_admin() then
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

create or replace function public.set_my_username(p_username text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_username text := lower(trim(coalesce(p_username, '')));
begin
  if auth.uid() is null then
    raise exception 'Debes iniciar sesión.' using errcode = '28000';
  end if;
  if v_username !~ '^[a-z0-9_]{3,20}$' then
    raise exception 'El nombre de usuario debe tener entre 3 y 20 caracteres y usar solo letras sin acentos, números o guion bajo.' using errcode = '22023';
  end if;
  update public.user_access set username = v_username, updated_at = now()
  where user_id = auth.uid();
  if not found then raise exception 'No se encontró tu cuenta.'; end if;
exception
  when unique_violation then
    raise exception 'Ese nombre de usuario ya está en uso.' using errcode = '23505';
end;
$$;

create or replace function public.set_my_public_name(p_public_name text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_name text := trim(regexp_replace(coalesce(p_public_name, ''), '\\s+', ' ', 'g'));
begin
  if auth.uid() is null then
    raise exception 'Debes iniciar sesión.' using errcode = '28000';
  end if;
  if char_length(v_name) < 2 or char_length(v_name) > 40 then
    raise exception 'El nombre público debe tener entre 2 y 40 caracteres.' using errcode = '22023';
  end if;
  update public.user_access set public_name = v_name, updated_at = now()
  where user_id = auth.uid();
  if not found then raise exception 'No se encontró tu cuenta.'; end if;
end;
$$;

alter table public.user_access enable row level security;
alter table public.specialty_categories enable row level security;
alter table public.specialty_levels enable row level security;
alter table public.specialties enable row level security;
alter table public.specialty_prerequisites enable row level security;
alter table public.specialty_requests enable row level security;
alter table public.specialty_accreditations enable row level security;

create policy "Catalog categories are readable" on public.specialty_categories
for select to anon, authenticated using (true);
create policy "Catalog levels are readable" on public.specialty_levels
for select to anon, authenticated using (true);
create policy "Catalog specialties are readable" on public.specialties
for select to anon, authenticated using (true);
create policy "Catalog prerequisites are readable" on public.specialty_prerequisites
for select to anon, authenticated using (true);
create policy "Users and admins can read access records" on public.user_access
for select to authenticated using (user_id = (select auth.uid()) or (select private.is_app_admin()));
create policy "Users and admins can read specialty requests" on public.specialty_requests
for select to authenticated using (user_id = (select auth.uid()) or (select private.is_app_admin()));
create policy "Users and admins can read specialty accreditations" on public.specialty_accreditations
for select to authenticated using (user_id = (select auth.uid()) or (select private.is_app_admin()));

revoke all on public.user_access, public.specialty_categories, public.specialty_levels,
  public.specialties, public.specialty_prerequisites, public.specialty_requests,
  public.specialty_accreditations from anon, authenticated;
grant select on public.specialty_categories, public.specialty_levels, public.specialties,
  public.specialty_prerequisites to anon, authenticated;
grant select on public.user_access, public.specialty_requests, public.specialty_accreditations
  to authenticated;

revoke all on function public.handle_new_auth_user() from public, anon, authenticated;
revoke all on function public.submit_specialty_request(bigint) from public, anon;
revoke all on function public.review_specialty_request(bigint,text,text) from public, anon;
revoke all on function public.admin_accredit_specialty(uuid,bigint,timestamptz) from public, anon;
revoke all on function public.review_user_access(uuid,text) from public, anon;
revoke all on function public.set_my_username(text) from public, anon;
revoke all on function public.set_my_public_name(text) from public, anon;

grant execute on function public.submit_specialty_request(bigint) to authenticated;
grant execute on function public.review_specialty_request(bigint,text,text) to authenticated;
grant execute on function public.admin_accredit_specialty(uuid,bigint,timestamptz) to authenticated;
grant execute on function public.review_user_access(uuid,text) to authenticated;
grant execute on function public.set_my_username(text) to authenticated;
grant execute on function public.set_my_public_name(text) to authenticated;
