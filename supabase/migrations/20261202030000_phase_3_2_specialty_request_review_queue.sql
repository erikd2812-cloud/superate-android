-- Phase 3.2: expose a permission-checked pending specialty request queue.
create or replace function private.list_pending_specialty_requests()
returns table (
  request_id bigint,
  user_id uuid,
  username text,
  display_name text,
  specialty_id bigint,
  specialty_name text,
  category_name text,
  submitted_at timestamptz
)
language plpgsql
stable
security definer
set search_path = ''
as $function$
begin
  if auth.uid() is null or not private.has_app_permission('ACCREDITATIONS', 'VIEW') then
    raise exception 'No autorizado para consultar solicitudes de especialidades.' using errcode = '42501';
  end if;

  return query
  select
    r.id,
    r.user_id,
    coalesce(ua.username, ''),
    coalesce(nullif(ua.public_name, ''), nullif(ua.display_name, ''), ua.username, ''),
    r.specialty_id,
    s.name,
    coalesce(c.name, ''),
    r.submitted_at
  from public.specialty_requests r
  join public.user_access ua on ua.user_id = r.user_id
  join public.specialties s on s.id = r.specialty_id
  left join public.specialty_categories c on c.id = s.category_id
  where r.status = 'pending'
  order by r.submitted_at asc, r.id asc;
end;
$function$;

revoke all on function private.list_pending_specialty_requests() from public, anon;
grant execute on function private.list_pending_specialty_requests() to authenticated;

create or replace function public.list_pending_specialty_requests()
returns table (
  request_id bigint,
  user_id uuid,
  username text,
  display_name text,
  specialty_id bigint,
  specialty_name text,
  category_name text,
  submitted_at timestamptz
)
language sql
stable
set search_path = ''
as $function$
  select * from private.list_pending_specialty_requests()
$function$;

revoke all on function public.list_pending_specialty_requests() from public, anon;
grant execute on function public.list_pending_specialty_requests() to authenticated;
