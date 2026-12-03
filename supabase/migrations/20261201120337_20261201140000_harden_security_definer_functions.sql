-- Keep privileged database routines outside the exposed PostgREST schema.
-- Public RPC entrypoints become SECURITY INVOKER wrappers; authorization and
-- privileged writes remain in private SECURITY DEFINER implementations.

alter function public.admin_accredit_specialty(uuid,bigint,timestamptz) set schema private;
alter function public.assign_admin_role(uuid,text) set schema private;
alter function public.clear_admin_permission_override(uuid,text) set schema private;
alter function public.handle_new_auth_user() set schema private;
alter function public.review_specialty_request(bigint,text,text) set schema private;
alter function public.review_user_access(uuid,text) set schema private;
alter function public.set_admin_permission_override(uuid,text,text,text) set schema private;
alter function public.submit_specialty_requests(bigint[]) set schema private;

-- Internal functions are not directly callable by anonymous or signed-in clients
-- through SQL grants. Trigger execution remains valid after moving its function.
revoke all on function private.admin_accredit_specialty(uuid,bigint,timestamptz) from public, anon;
revoke all on function private.assign_admin_role(uuid,text) from public, anon;
revoke all on function private.clear_admin_permission_override(uuid,text) from public, anon;
revoke all on function private.handle_new_auth_user() from public, anon, authenticated;
revoke all on function private.review_specialty_request(bigint,text,text) from public, anon;
revoke all on function private.review_user_access(uuid,text) from public, anon;
revoke all on function private.set_admin_permission_override(uuid,text,text,text) from public, anon;
revoke all on function private.submit_specialty_requests(bigint[]) from public, anon;

-- Preserve authenticated RPC access only through invoker wrappers.
create function public.admin_accredit_specialty(
  p_user_id uuid, p_specialty_id bigint, p_accredited_at timestamptz default null
) returns bigint
language sql
security invoker
set search_path = ''
as $$ select private.admin_accredit_specialty(p_user_id,p_specialty_id,p_accredited_at) $$;

create function public.assign_admin_role(p_user_id uuid,p_role text)
returns void language sql security invoker set search_path = ''
as $$ select private.assign_admin_role(p_user_id,p_role) $$;

create function public.clear_admin_permission_override(p_user_id uuid,p_area text)
returns void language sql security invoker set search_path = ''
as $$ select private.clear_admin_permission_override(p_user_id,p_area) $$;

create function public.review_specialty_request(
  p_request_id bigint,p_status text,p_review_note text default null
) returns bigint
language sql security invoker set search_path = ''
as $$ select private.review_specialty_request(p_request_id,p_status,p_review_note) $$;

create function public.review_user_access(p_user_id uuid,p_status text)
returns void language sql security invoker set search_path = ''
as $$ select private.review_user_access(p_user_id,p_status) $$;

create function public.set_admin_permission_override(
  p_user_id uuid,p_area text,p_mode text,p_maximum_level text default 'NONE'
) returns void
language sql security invoker set search_path = ''
as $$ select private.set_admin_permission_override(p_user_id,p_area,p_mode,p_maximum_level) $$;

create function public.submit_specialty_requests(p_specialty_ids bigint[])
returns bigint[]
language sql security invoker set search_path = ''
as $$ select private.submit_specialty_requests(p_specialty_ids) $$;

revoke all on function public.admin_accredit_specialty(uuid,bigint,timestamptz) from public, anon;
revoke all on function public.assign_admin_role(uuid,text) from public, anon;
revoke all on function public.clear_admin_permission_override(uuid,text) from public, anon;
revoke all on function public.review_specialty_request(bigint,text,text) from public, anon;
revoke all on function public.review_user_access(uuid,text) from public, anon;
revoke all on function public.set_admin_permission_override(uuid,text,text,text) from public, anon;
revoke all on function public.submit_specialty_requests(bigint[]) from public, anon;

grant execute on function public.admin_accredit_specialty(uuid,bigint,timestamptz) to authenticated, service_role;
grant execute on function public.assign_admin_role(uuid,text) to authenticated, service_role;
grant execute on function public.clear_admin_permission_override(uuid,text) to authenticated, service_role;
grant execute on function public.review_specialty_request(bigint,text,text) to authenticated, service_role;
grant execute on function public.review_user_access(uuid,text) to authenticated, service_role;
grant execute on function public.set_admin_permission_override(uuid,text,text,text) to authenticated, service_role;
grant execute on function public.submit_specialty_requests(bigint[]) to authenticated, service_role;

-- Enforce the same rejection-note invariant in the database, not only in Kotlin.
create or replace function private.review_specialty_request(
  p_request_id bigint, p_status text, p_review_note text default null
) returns bigint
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
  if v_admin_id is null or not private.has_app_permission('ACCREDITATIONS','MANAGE') then
    raise exception 'No autorizado para revisar solicitudes' using errcode = '42501';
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

-- Re-assert the intended private routine grants after replacement.
revoke all on function private.review_specialty_request(bigint,text,text) from public, anon;
grant execute on function private.review_specialty_request(bigint,text,text) to authenticated, service_role;
