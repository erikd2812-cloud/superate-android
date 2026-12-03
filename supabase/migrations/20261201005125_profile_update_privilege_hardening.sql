-- Keep self-service profile edits invoker-scoped and index the audit actor FK.
create index admin_permission_overrides_updated_by_idx
  on public.admin_permission_overrides(updated_by);

create or replace function private.touch_user_access_updated_at()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

create trigger user_access_touch_updated_at
before update on public.user_access
for each row execute function private.touch_user_access_updated_at();

create policy "Users can update their own public profile fields"
on public.user_access for update to authenticated
using (user_id = (select auth.uid()))
with check (user_id = (select auth.uid()));

grant update(username,public_name) on public.user_access to authenticated;

create or replace function public.set_my_username(p_username text)
returns void
language plpgsql
security invoker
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
  update public.user_access set username = v_username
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
security invoker
set search_path = ''
as $$
declare
  v_name text := trim(regexp_replace(coalesce(p_public_name, ''), '[[:space:]]+', ' ', 'g'));
begin
  if auth.uid() is null then
    raise exception 'Debes iniciar sesión.' using errcode = '28000';
  end if;
  if char_length(v_name) < 2 or char_length(v_name) > 40 then
    raise exception 'El nombre público debe tener entre 2 y 40 caracteres.' using errcode = '22023';
  end if;
  update public.user_access set public_name = v_name
  where user_id = auth.uid();
  if not found then raise exception 'No se encontró tu cuenta.'; end if;
end;
$$;

revoke all on function public.set_my_username(text) from public, anon;
revoke all on function public.set_my_public_name(text) from public, anon;
grant execute on function public.set_my_username(text) to authenticated;
grant execute on function public.set_my_public_name(text) to authenticated;
