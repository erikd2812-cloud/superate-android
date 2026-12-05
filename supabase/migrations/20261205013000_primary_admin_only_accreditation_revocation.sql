create or replace function public.admin_revoke_specialty_accreditation(p_request_id bigint, p_reason text)
returns boolean language plpgsql security definer set search_path = ''
as $function$
declare v_actor uuid := auth.uid(); v_user uuid; v_target_admin_role text; v_specialty text; v_specialty_id bigint; v_before jsonb;
begin
  if v_actor is null or not private.is_session_authorized_for_app() or not private.is_primary_admin() then
    raise exception 'Solo el administrador principal puede retirar acreditaciones.' using errcode='42501';
  end if;
  if p_request_id is null then raise exception 'La acreditación seleccionada no es válida.' using errcode='22023'; end if;
  if char_length(trim(coalesce(p_reason,''))) < 3 or char_length(trim(coalesce(p_reason,''))) > 500 then
    raise exception 'El motivo debe tener entre 3 y 500 caracteres.' using errcode='22023';
  end if;
  select r.user_id,ua.admin_role,s.name,r.specialty_id,to_jsonb(r) into v_user,v_target_admin_role,v_specialty,v_specialty_id,v_before
  from public.specialty_requests r join public.user_access ua on ua.user_id=r.user_id join public.specialties s on s.id=r.specialty_id
  where r.id=p_request_id and r.status='approved' and r.revoked_at is null for update of r;
  if not found then return false; end if;
  if v_user <> v_actor and coalesce(v_target_admin_role,'USER') <> 'USER' then
    raise exception 'No se pueden retirar acreditaciones de otras cuentas administrativas.' using errcode='42501';
  end if;
  if exists (select 1 from public.specialty_prerequisites prereq join public.specialty_requests dependent on dependent.specialty_id=prereq.specialty_id and dependent.user_id=v_user
    where prereq.prerequisite_specialty_id=v_specialty_id and (dependent.status='pending' or (dependent.status='approved' and dependent.revoked_at is null))) then
    raise exception 'No se puede retirar esta acreditación: existen especialidades dependientes pendientes o acreditadas.' using errcode='23514';
  end if;
  update public.specialty_requests set revoked_at=now(),revoked_by=v_actor,revocation_reason=trim(p_reason) where id=p_request_id;
  perform private.write_admin_audit_event(v_actor,v_user,'SPECIALTY_ACCREDITATION_REVOKED',v_before,jsonb_build_object('request_id',p_request_id,'specialty_name',v_specialty,'revocation_reason',trim(p_reason)),trim(p_reason));
  insert into public.app_notifications(recipient_user_id,notification_type,title,body,target_type,target_id,dedupe_key)
  values(v_user,'specialty_accreditation_revoked','Acreditación retirada',left('Tu acreditación de '||v_specialty||' fue retirada. Motivo: '||trim(p_reason),500),'specialty_request',p_request_id::text,'specialty-accreditation-revoked:'||p_request_id)
  on conflict(recipient_user_id,dedupe_key) do nothing;
  return true;
end;
$function$;
revoke all on function public.admin_revoke_specialty_accreditation(bigint,text) from public,anon;
grant execute on function public.admin_revoke_specialty_accreditation(bigint,text) to authenticated;