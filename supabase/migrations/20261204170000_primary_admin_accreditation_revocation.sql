-- Include accreditation IDs so the primary administrator can revoke a specific record safely.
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
        'id', sa.id,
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


-- Only the primary administrator may revoke an accreditation.
-- Revocation is soft: the record remains available for audit/history.
create or replace function public.admin_revoke_accreditation(
  p_accreditation_id uuid,
  p_reason text
)
returns void
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_actor uuid := auth.uid();
  v_actor_role text;
  v_target uuid;
  v_before jsonb;
  v_reason text := left(trim(coalesce(p_reason, '')), 500);
begin
  if v_actor is null or not private.has_active_device_session() then
    raise exception 'No existe una sesión administrativa autorizada.' using errcode = '42501';
  end if;

  select ua.admin_role
    into v_actor_role
  from public.user_access ua
  where ua.user_id = v_actor;

  if v_actor_role is distinct from 'PRIMARY_ADMIN' then
    raise exception 'Solo el administrador principal puede retirar acreditaciones.' using errcode = '42501';
  end if;

  if p_accreditation_id is null then
    raise exception 'Acreditación no válida.' using errcode = '22023';
  end if;
  if char_length(v_reason) < 3 then
    raise exception 'Debes indicar un motivo de al menos 3 caracteres.' using errcode = '22023';
  end if;

  select jsonb_build_object(
      'user_id', sa.user_id,
      'specialty_id', sa.specialty_id,
      'accredited_at', sa.accredited_at,
      'revoked_at', sa.revoked_at
    )
    into v_before
  from public.specialty_accreditations sa
  where sa.id = p_accreditation_id
  for update;

  if not found then
    raise exception 'Acreditación no encontrada.' using errcode = 'P0002';
  end if;
  if (v_before->>'revoked_at') is not null then
    raise exception 'La acreditación ya está retirada.' using errcode = '40001';
  end if;

  v_target := (v_before->>'user_id')::uuid;

  update public.specialty_accreditations
  set revoked_at = now(),
      revoked_by = v_actor,
      revocation_reason = v_reason
  where id = p_accreditation_id;

  perform private.write_admin_audit_event(
    v_actor,
    v_target,
    'ACCREDITATION_REVOKED',
    v_before,
    jsonb_build_object('revoked_at', now(), 'reason', v_reason),
    v_reason
  );
end;
$function$;

revoke all on function public.admin_revoke_accreditation(uuid, text) from public, anon;
grant execute on function public.admin_revoke_accreditation(uuid, text) to authenticated;
