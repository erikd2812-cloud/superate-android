-- Phase 3.2 hardening: require the currently authorized app device for review actions.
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
  if auth.uid() is null
     or not private.has_active_device_session()
     or not private.has_app_permission('ACCREDITATIONS', 'VIEW') then
    raise exception 'No autorizado para consultar solicitudes de especialidades desde este dispositivo.' using errcode = '42501';
  end if;

  return query
  select r.id, r.user_id, coalesce(ua.username, ''),
         coalesce(nullif(ua.public_name, ''), nullif(ua.display_name, ''), ua.username, ''),
         r.specialty_id, s.name, coalesce(c.name, ''), r.submitted_at
  from public.specialty_requests r
  join public.user_access ua on ua.user_id = r.user_id
  join public.specialties s on s.id = r.specialty_id
  left join public.specialty_categories c on c.id = s.category_id
  where r.status = 'pending'
  order by r.submitted_at asc, r.id asc;
end;
$function$;

create or replace function private.review_specialty_request(
  p_request_id bigint,
  p_status text,
  p_review_note text default null
)
returns bigint
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_admin_id uuid := auth.uid();
  v_user_id uuid;
  v_specialty_id bigint;
  v_current_status text;
  v_target_status text := lower(trim(coalesce(p_status, '')));
  v_note text := nullif(left(trim(coalesce(p_review_note, '')), 1000), '');
begin
  if v_admin_id is null
     or not private.has_active_device_session()
     or not private.has_app_permission('ACCREDITATIONS','MANAGE') then
    raise exception 'No autorizado para revisar solicitudes desde este dispositivo.' using errcode = '42501';
  end if;
  if p_request_id is null or p_request_id <= 0 or v_target_status not in ('approved','rejected') then
    raise exception 'Datos de revisión no válidos' using errcode = '22023';
  end if;
  if v_target_status = 'rejected' and v_note is null then
    raise exception 'Debes indicar el motivo del rechazo.' using errcode = '22023';
  end if;

  select r.user_id,r.specialty_id,r.status
    into v_user_id,v_specialty_id,v_current_status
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
  set status = v_target_status, reviewed_at = now(), reviewed_by = v_admin_id, review_note = v_note
  where id = p_request_id;

  if v_target_status = 'approved' then
    insert into public.specialty_accreditations
      (user_id,specialty_id,source_request_id,accredited_at,origin,approved_by)
    values (v_user_id,v_specialty_id,p_request_id,now(),'approved_request',v_admin_id);
  end if;
  return p_request_id;
exception
  when unique_violation then
    raise exception 'La solicitud entra en conflicto con una acreditación o solicitud activa existente.' using errcode = '23505';
end;
$function$;
