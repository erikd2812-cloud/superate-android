-- Private profile photos: only the owner and authorized administrators may view them.
-- Regular users may replace their photo once per 30 days; identical content is a no-op.

alter table public.user_access
  add column if not exists profile_photo_key text,
  add column if not exists profile_photo_sha256 text,
  add column if not exists profile_photo_updated_at timestamptz;

alter table public.user_access
  add constraint user_access_profile_photo_sha256_check
  check (profile_photo_sha256 is null or profile_photo_sha256 ~ '^[a-f0-9]{64}$');

alter table public.user_access
  add constraint user_access_profile_photo_key_check
  check (
    profile_photo_key is null
    or (
      length(profile_photo_key) <= 180
      and profile_photo_key ~ '^[0-9a-fA-F-]{36}/[0-9a-fA-F-]{36}\.(jpg|png|webp)$'
    )
  );

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'profile-photos',
  'profile-photos',
  false,
  5242880,
  array['image/jpeg','image/png','image/webp']
)
on conflict (id) do update
set public = false,
    file_size_limit = 5242880,
    allowed_mime_types = excluded.allowed_mime_types;

-- All profile-photo reads/writes go through the authenticated Edge Function.
-- The function uses service_role only server-side after checking the caller with RPCs.
create policy profile_photos_no_direct_authenticated_access
on storage.objects as restrictive
for all to authenticated
using (bucket_id <> 'profile-photos')
with check (bucket_id <> 'profile-photos');

create or replace function private.get_profile_photo_key(p_target_user_id uuid)
returns text
language plpgsql
stable
security definer
set search_path = ''
as $function$
declare
  v_actor uuid := auth.uid();
  v_target uuid := coalesce(p_target_user_id, auth.uid());
  v_photo_key text;
begin
  if v_actor is null or v_target is null or not private.has_active_device_session() then
    raise exception 'No existe una sesión de dispositivo autorizada.' using errcode = '42501';
  end if;

  if v_target <> v_actor and not private.has_app_permission('USERS', 'VIEW') then
    raise exception 'No tienes permiso para ver esta fotografía.' using errcode = '42501';
  end if;

  select ua.profile_photo_key into v_photo_key
  from public.user_access ua
  where ua.user_id = v_target;

  if not found then
    raise exception 'No se encontró el usuario.' using errcode = '22023';
  end if;

  return v_photo_key;
end;
$function$;

create or replace function private.set_profile_photo_key(
  p_target_user_id uuid,
  p_photo_key text,
  p_photo_sha256 text
)
returns table (
  old_photo_key text,
  new_photo_key text,
  unchanged boolean,
  changed_at timestamptz
)
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_actor uuid := auth.uid();
  v_target uuid := coalesce(p_target_user_id, auth.uid());
  v_role text;
  v_old_key text;
  v_old_hash text;
  v_updated_at timestamptz;
  v_new_key text := nullif(trim(coalesce(p_photo_key, '')), '');
  v_new_hash text := nullif(lower(trim(coalesce(p_photo_sha256, ''))), '');
begin
  if v_actor is null or v_target is null or not private.has_active_device_session() then
    raise exception 'No existe una sesión de dispositivo autorizada.' using errcode = '42501';
  end if;

  if v_target <> v_actor and not private.has_app_permission('USERS', 'MANAGE') then
    raise exception 'No tienes permiso para modificar esta fotografía.' using errcode = '42501';
  end if;

  if (v_new_key is null) <> (v_new_hash is null) then
    raise exception 'La ruta y la huella de la fotografía deben enviarse juntas.' using errcode = '22023';
  end if;
  if v_new_key is not null and (
    length(v_new_key) > 180
    or v_new_key !~ ('^' || v_target::text || '/[0-9a-fA-F-]{36}\.(jpg|png|webp)$')
    or v_new_hash !~ '^[a-f0-9]{64}$'
  ) then
    raise exception 'Los datos de la fotografía no son válidos.' using errcode = '22023';
  end if;

  select ua.admin_role, ua.profile_photo_key, ua.profile_photo_sha256, ua.profile_photo_updated_at
    into v_role, v_old_key, v_old_hash, v_updated_at
  from public.user_access ua
  where ua.user_id = v_target
  for update;

  if not found then
    raise exception 'No se encontró el usuario.' using errcode = '22023';
  end if;

  -- Selecting the same image again is a no-op and never consumes the 30-day window.
  if v_new_key is not null and v_old_key is not null and v_new_hash = v_old_hash then
    return query select v_old_key, v_old_key, true, v_updated_at;
    return;
  end if;
  if v_new_key is null and v_old_key is null then
    return query select null::text, null::text, true, v_updated_at;
    return;
  end if;

  if v_actor = v_target
     and v_role = 'USER'
     and v_updated_at is not null
     and v_updated_at > now() - interval '30 days' then
    raise exception 'PROFILE_PHOTO_COOLDOWN_ACTIVE' using errcode = 'P0001';
  end if;

  update public.user_access ua
  set profile_photo_key = v_new_key,
      profile_photo_sha256 = v_new_hash,
      profile_photo_updated_at = now(),
      updated_at = now()
  where ua.user_id = v_target;

  return query select v_old_key, v_new_key, false, now();
end;
$function$;

revoke all on function private.get_profile_photo_key(uuid) from public, anon;
revoke all on function private.set_profile_photo_key(uuid,text,text) from public, anon;
grant execute on function private.get_profile_photo_key(uuid) to authenticated;
grant execute on function private.set_profile_photo_key(uuid,text,text) to authenticated;

create or replace function public.get_profile_photo_key(p_target_user_id uuid default null)
returns text
language sql
security invoker
set search_path = ''
as $$ select private.get_profile_photo_key($1) $$;

create or replace function public.set_profile_photo_key(
  p_target_user_id uuid,
  p_photo_key text,
  p_photo_sha256 text
)
returns table (old_photo_key text, new_photo_key text, unchanged boolean, changed_at timestamptz)
language sql
security invoker
set search_path = ''
as $$ select * from private.set_profile_photo_key($1,$2,$3) $$;

revoke all on function public.get_profile_photo_key(uuid) from public, anon;
revoke all on function public.set_profile_photo_key(uuid,text,text) from public, anon;
grant execute on function public.get_profile_photo_key(uuid) to authenticated;
grant execute on function public.set_profile_photo_key(uuid,text,text) to authenticated;
