-- Restrict the primary administrator's accreditation removal to their own account
-- and standard user accounts; preserve every revoked row for audit history.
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
  v_target_role text;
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
    ),
    sa.user_id,
    ua.admin_role
    into v_before, v_target, v_target_role
  from public.specialty_accreditations sa
  join public.user_access ua on ua.user_id = sa.user_id
  where sa.id = p_accreditation_id
  for update of sa;

  if not found then
    raise exception 'Acreditación no encontrada.' using errcode = 'P0002';
  end if;
  if (v_before->>'revoked_at') is not null then
    raise exception 'La acreditación ya está retirada.' using errcode = '40001';
  end if;
  if v_target <> v_actor and v_target_role is distinct from 'USER' then
    raise exception 'Solo puedes retirar acreditaciones de tu cuenta o de usuarios estándar.' using errcode = '42501';
  end if;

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
