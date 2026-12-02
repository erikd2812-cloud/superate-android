-- Fase 4.3 M1: secure administrative profile detail read.
create or replace function private.admin_get_user_profile_detail(p_user_id uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $function$
declare
  v_result jsonb;
begin
  if auth.uid() is null
     or not private.has_active_device_session()
     or not private.has_app_permission('USERS','VIEW') then
    raise exception 'No autorizado para consultar fichas administrativas desde este dispositivo.' using errcode = '42501';
  end if;
  if p_user_id is null then
    raise exception 'Usuario no válido.' using errcode = '22023';
  end if;

  select jsonb_build_object(
    'user', jsonb_build_object(
      'user_id', ua.user_id,
      'username', ua.username,
      'display_name', coalesce(nullif(ua.public_name,''),nullif(ua.display_name,''),ua.username,''),
      'email', ua.email,
      'birth_date', ua.birth_date,
      'country_code', ua.country_code,
      'phone_number', ua.phone_number,
      'status', ua.status,
      'status_reason', ua.status_reason,
      'suspended_until', ua.suspended_until,
      'admin_role', ua.admin_role,
      'created_at', ua.created_at,
      'updated_at', ua.updated_at,
      'reviewed_at', ua.reviewed_at,
      'reviewed_by', ua.reviewed_by
    ),
    'last_activity', (select max(ds.last_seen_at) from public.app_device_sessions ds where ds.user_id = ua.user_id),
    'sessions', coalesce((
      select jsonb_agg(jsonb_build_object(
        'session_id', ds.session_id,
        'device_label', ds.device_label,
        'created_at', ds.created_at,
        'last_seen_at', ds.last_seen_at,
        'revoked_at', ds.revoked_at
      ) order by ds.last_seen_at desc)
      from public.app_device_sessions ds where ds.user_id = ua.user_id
    ), '[]'::jsonb),
    'accreditations', coalesce((
      select jsonb_agg(jsonb_build_object(
        'specialty_id', sa.specialty_id,
        'specialty_name', s.name,
        'category_name', coalesce(sc.name,''),
        'accredited_at', sa.accredited_at,
        'revoked_at', sa.revoked_at,
        'revocation_reason', sa.revocation_reason
      ) order by sa.accredited_at desc)
      from public.specialty_accreditations sa
      join public.specialties s on s.id = sa.specialty_id
      left join public.specialty_categories sc on sc.id = s.category_id
      where sa.user_id = ua.user_id
    ), '[]'::jsonb),
    'requests', coalesce((
      select jsonb_agg(jsonb_build_object(
        'request_id', sr.id,
        'specialty_id', sr.specialty_id,
        'specialty_name', s.name,
        'category_name', coalesce(sc.name,''),
        'status', sr.status,
        'submitted_at', sr.submitted_at,
        'reviewed_at', sr.reviewed_at,
        'review_note', sr.review_note
      ) order by sr.submitted_at desc)
      from public.specialty_requests sr
      join public.specialties s on s.id = sr.specialty_id
      left join public.specialty_categories sc on sc.id = s.category_id
      where sr.user_id = ua.user_id
    ), '[]'::jsonb)
  ) into v_result
  from public.user_access ua
  where ua.user_id = p_user_id;

  if v_result is null then
    raise exception 'No se encontró el usuario.' using errcode = '22023';
  end if;
  return v_result;
end;
$function$;

create or replace function public.admin_get_user_profile_detail(p_user_id uuid)
returns jsonb
language sql
set search_path = ''
as $function$
  select private.admin_get_user_profile_detail(p_user_id)
$function$;

revoke all on function private.admin_get_user_profile_detail(uuid) from public, anon;
revoke all on function public.admin_get_user_profile_detail(uuid) from public, anon;
grant execute on function private.admin_get_user_profile_detail(uuid) to authenticated;
grant execute on function public.admin_get_user_profile_detail(uuid) to authenticated;
