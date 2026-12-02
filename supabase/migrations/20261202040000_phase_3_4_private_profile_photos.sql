-- Phase 3.4: private profile photos, per-user cooldown and primary-admin management.
create table if not exists public.user_profile_photos (
  user_id uuid primary key references public.user_access(user_id) on delete cascade,
  storage_path text not null unique,
  mime_type text not null check (mime_type in ('image/jpeg','image/png','image/webp')),
  byte_size bigint not null check (byte_size > 0 and byte_size <= 5242880),
  sha256 text not null check (sha256 ~ '^[0-9a-f]{64}$'),
  updated_at timestamptz not null default now()
);

alter table public.user_profile_photos enable row level security;
revoke all on public.user_profile_photos from anon, authenticated;
grant select on public.user_profile_photos to authenticated;

create or replace function public.is_primary_admin()
returns boolean
language sql
stable
security definer
set search_path = ''
as $function$
  select exists (
    select 1 from public.user_access ua
    where ua.user_id = auth.uid()
      and ua.status = 'approved'
      and ua.admin_role = 'PRIMARY_ADMIN'
  );
$function$;

create or replace function public.can_upload_profile_photo(p_target_user_id uuid, p_sha256 text)
returns boolean
language plpgsql
stable
security definer
set search_path = ''
as $function$
declare
  v_current public.user_profile_photos%rowtype;
  v_is_admin boolean := public.is_primary_admin();
begin
  if auth.uid() is null or not private.has_active_device_session() then
    return false;
  end if;
  if p_target_user_id is null or (auth.uid() <> p_target_user_id and not v_is_admin) then
    return false;
  end if;
  if not exists (
    select 1 from public.user_access ua
    where ua.user_id = p_target_user_id and ua.status = 'approved'
  ) then
    return false;
  end if;
  select * into v_current from public.user_profile_photos where user_id = p_target_user_id;
  if found and v_current.sha256 = lower(coalesce(p_sha256,'')) then
    return true;
  end if;
  return v_is_admin or v_current.user_id is null or v_current.updated_at <= now() - interval '30 days';
end;
$function$;

drop policy if exists profile_photos_select_private on public.user_profile_photos;
create policy profile_photos_select_private on public.user_profile_photos
for select to authenticated
using (user_id = auth.uid() or public.is_primary_admin());

drop policy if exists profile_storage_select_private on storage.objects;
create policy profile_storage_select_private on storage.objects
for select to authenticated
using (
  bucket_id = 'profile-photos'
  and (split_part(name, '/', 1) = auth.uid()::text or public.is_primary_admin())
);

drop policy if exists profile_storage_insert_private on storage.objects;
create policy profile_storage_insert_private on storage.objects
for insert to authenticated
with check (
  bucket_id = 'profile-photos'
  and public.can_upload_profile_photo(
    split_part(name, '/', 1)::uuid,
    coalesce(metadata->>'sha256','')
  )
);

drop policy if exists profile_storage_delete_private on storage.objects;
create policy profile_storage_delete_private on storage.objects
for delete to authenticated
using (
  bucket_id = 'profile-photos'
  and (split_part(name, '/', 1) = auth.uid()::text or public.is_primary_admin())
);

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('profile-photos', 'profile-photos', false, 5242880, array['image/jpeg','image/png','image/webp'])
on conflict (id) do update set
  public = false,
  file_size_limit = 5242880,
  allowed_mime_types = array['image/jpeg','image/png','image/webp'];

create or replace function public.set_profile_photo(
  p_target_user_id uuid,
  p_storage_path text,
  p_mime_type text,
  p_byte_size bigint,
  p_sha256 text
)
returns text
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_previous_path text;
  v_previous_sha text;
  v_is_admin boolean := public.is_primary_admin();
begin
  if auth.uid() is null or not private.has_active_device_session() then
    raise exception 'Sesión de dispositivo no autorizada.' using errcode = '42501';
  end if;
  if p_target_user_id is null or (auth.uid() <> p_target_user_id and not v_is_admin) then
    raise exception 'No tienes permiso para modificar esta foto.' using errcode = '42501';
  end if;
  if p_mime_type not in ('image/jpeg','image/png','image/webp')
     or p_byte_size is null or p_byte_size <= 0 or p_byte_size > 5242880
     or p_sha256 !~ '^[0-9a-f]{64}$'
     or p_storage_path !~ ('^' || p_target_user_id::text || '/[0-9a-f-]{36}\.(jpg|png|webp)$') then
    raise exception 'Archivo de perfil no válido.' using errcode = '22023';
  end if;
  if not exists (
    select 1 from public.user_access ua
    where ua.user_id = p_target_user_id and ua.status = 'approved'
  ) then
    raise exception 'La cuenta no está aprobada.' using errcode = '42501';
  end if;
  if not exists (
    select 1 from storage.objects o
    where o.bucket_id = 'profile-photos'
      and o.name = p_storage_path
      and lower(coalesce(o.metadata->>'sha256','')) = p_sha256
  ) then
    raise exception 'La foto no está cargada o su hash no coincide.' using errcode = '22023';
  end if;

  select storage_path, sha256 into v_previous_path, v_previous_sha
  from public.user_profile_photos where user_id = p_target_user_id for update;

  if v_previous_sha = p_sha256 then
    return 'UNCHANGED:' || coalesce(v_previous_path,'');
  end if;
  if not v_is_admin and v_previous_path is not null and exists (
    select 1 from public.user_profile_photos p
    where p.user_id = p_target_user_id and p.updated_at > now() - interval '30 days'
  ) then
    raise exception 'Solo puedes cambiar tu foto una vez cada 30 días.' using errcode = '42501';
  end if;

  insert into public.user_profile_photos(user_id,storage_path,mime_type,byte_size,sha256,updated_at)
  values (p_target_user_id,p_storage_path,p_mime_type,p_byte_size,p_sha256,now())
  on conflict (user_id) do update set
    storage_path = excluded.storage_path,
    mime_type = excluded.mime_type,
    byte_size = excluded.byte_size,
    sha256 = excluded.sha256,
    updated_at = now();
  return coalesce(v_previous_path,'');
end;
$function$;

create or replace function public.remove_profile_photo(p_target_user_id uuid)
returns text
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_path text;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or (auth.uid() <> p_target_user_id and not public.is_primary_admin()) then
    raise exception 'No tienes permiso para eliminar esta foto.' using errcode = '42501';
  end if;
  if auth.uid() <> p_target_user_id and not public.is_primary_admin() then
    raise exception 'No autorizado.' using errcode = '42501';
  end if;
  select storage_path into v_path from public.user_profile_photos
  where user_id = p_target_user_id for update;
  if v_path is null then return ''; end if;
  delete from public.user_profile_photos where user_id = p_target_user_id;
  return v_path;
end;
$function$;

revoke all on function public.is_primary_admin() from public, anon;
revoke all on function public.can_upload_profile_photo(uuid,text) from public, anon;
revoke all on function public.set_profile_photo(uuid,text,text,bigint,text) from public, anon;
revoke all on function public.remove_profile_photo(uuid) from public, anon;
grant execute on function public.is_primary_admin() to authenticated;
grant execute on function public.can_upload_profile_photo(uuid,text) to authenticated;
grant execute on function public.set_profile_photo(uuid,text,text,bigint,text) to authenticated;
grant execute on function public.remove_profile_photo(uuid) to authenticated;
