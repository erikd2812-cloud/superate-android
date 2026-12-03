-- Atomic multi-specialty submission for the APK (up to 20 distinct selections).
create or replace function public.submit_specialty_requests(p_specialty_ids bigint[])
returns bigint[]
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user_id uuid := auth.uid();
  v_is_accreditation_manager boolean;
  v_specialty_id bigint;
  v_request_id bigint;
  v_result bigint[] := array[]::bigint[];
  v_now timestamptz := now();
begin
  if v_user_id is null then
    raise exception 'Debes iniciar sesión para continuar.' using errcode = '28000';
  end if;
  if p_specialty_ids is null
      or cardinality(p_specialty_ids) < 1
      or cardinality(p_specialty_ids) > 20
      or array_position(p_specialty_ids, null) is not null then
    raise exception 'Selecciona entre 1 y 20 especialidades válidas.' using errcode = '22023';
  end if;
  if (select count(distinct selected.id) from unnest(p_specialty_ids) as selected(id))
      <> cardinality(p_specialty_ids) then
    raise exception 'La selección contiene especialidades repetidas.' using errcode = '22023';
  end if;
  if not exists (
    select 1 from public.user_access ua
    where ua.user_id = v_user_id and ua.status = 'approved'
  ) then
    raise exception 'Tu cuenta todavía no está aprobada o tiene acceso restringido.' using errcode = '42501';
  end if;
  if exists (
    select 1 from unnest(p_specialty_ids) as selected(id)
    where not exists (select 1 from public.specialties s where s.id = selected.id)
  ) then
    raise exception 'La selección contiene una especialidad que no existe.' using errcode = '22023';
  end if;

  v_is_accreditation_manager := private.has_app_permission('ACCREDITATIONS','MANAGE');

  if exists (
    select 1 from unnest(p_specialty_ids) as selected(id)
    where exists (
      select 1 from public.specialty_accreditations a
      where a.user_id = v_user_id and a.specialty_id = selected.id and a.revoked_at is null
    )
    or exists (
      select 1 from public.specialty_requests r
      where r.user_id = v_user_id and r.specialty_id = selected.id
        and r.status in ('pending','approved')
    )
  ) then
    raise exception 'Una o más especialidades ya tienen una solicitud pendiente o una acreditación.' using errcode = '23505';
  end if;

  if exists (
    select 1
    from unnest(p_specialty_ids) as selected(id)
    join public.specialty_prerequisites required on required.specialty_id = selected.id
    where not exists (
      select 1 from public.specialty_accreditations a
      where a.user_id = v_user_id
        and a.specialty_id = required.prerequisite_specialty_id
        and a.revoked_at is null
    )
  ) then
    raise exception 'No puedes enviar la selección: primero debes tener acreditados todos los requisitos previos.' using errcode = '23514';
  end if;

  foreach v_specialty_id in array p_specialty_ids loop
    if v_is_accreditation_manager then
      insert into public.specialty_requests
        (user_id, specialty_id, status, submitted_at, reviewed_at, reviewed_by, review_note)
      values
        (v_user_id, v_specialty_id, 'approved', v_now, v_now, v_user_id,
         'Acreditación directa por administración')
      returning id into v_request_id;

      insert into public.specialty_accreditations
        (user_id, specialty_id, source_request_id, accredited_at, origin, approved_by)
      values
        (v_user_id, v_specialty_id, v_request_id, v_now, 'admin_direct', v_user_id);
    else
      insert into public.specialty_requests (user_id, specialty_id, submitted_at)
      values (v_user_id, v_specialty_id, v_now)
      returning id into v_request_id;
    end if;

    v_result := array_append(v_result, v_request_id);
  end loop;

  return v_result;
exception
  when unique_violation then
    raise exception 'Una o más especialidades ya tienen una solicitud activa o acreditación.' using errcode = '23505';
end;
$$;

create or replace function public.submit_specialty_request(p_specialty_id bigint)
returns bigint
language plpgsql
security invoker
set search_path = ''
as $$
declare
  v_request_ids bigint[];
begin
  v_request_ids := public.submit_specialty_requests(array[p_specialty_id]);
  return v_request_ids[1];
end;
$$;

revoke all on function public.submit_specialty_requests(bigint[]) from public, anon;
revoke all on function public.submit_specialty_request(bigint) from public, anon;
grant execute on function public.submit_specialty_requests(bigint[]) to authenticated;
grant execute on function public.submit_specialty_request(bigint) to authenticated;
