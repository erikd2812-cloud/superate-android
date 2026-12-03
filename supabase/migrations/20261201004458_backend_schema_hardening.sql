-- Tighten development schema details found during post-migration verification.
alter table public.user_access
  drop constraint if exists user_access_country_code_check;

alter table public.user_access
  add constraint user_access_country_code_format_check
  check (
    country_code is null
    or (
      left(country_code, 1) = chr(43)
      and substring(country_code from 2) ~ '^[1-9][0-9]{0,2}$'
    )
  );

create index specialty_accreditations_approved_by_idx
  on public.specialty_accreditations(approved_by)
  where approved_by is not null;

create index specialty_accreditations_revoked_by_idx
  on public.specialty_accreditations(revoked_by)
  where revoked_by is not null;

create or replace function public.set_my_public_name(p_public_name text)
returns void
language plpgsql
security definer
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
  update public.user_access set public_name = v_name, updated_at = now()
  where user_id = auth.uid();
  if not found then raise exception 'No se encontró tu cuenta.'; end if;
end;
$$;

revoke all on function public.set_my_public_name(text) from public, anon;
grant execute on function public.set_my_public_name(text) to authenticated;
