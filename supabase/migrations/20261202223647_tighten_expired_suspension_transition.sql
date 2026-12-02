create or replace function private.enforce_active_device_session()
returns trigger
language plpgsql
security definer
set search_path=''
as $function$
declare
  v_allowed_expiry_transition boolean:=false;
begin
  if auth.uid() is not null and not private.has_active_device_session() then
    if tg_table_schema='public' and tg_table_name='user_access'
       and tg_op='UPDATE'
       and old.user_id=auth.uid()
       and old.status='suspended'
       and old.suspended_until is not null
       and old.suspended_until<=now()
       and new.status='approved'
       and new.suspended_until is null
       and new.status_reason is null
       and new.authorization_version=old.authorization_version+1
       and (to_jsonb(new)-array['status','suspended_until','status_reason','authorization_version','updated_at'])
           = (to_jsonb(old)-array['status','suspended_until','status_reason','authorization_version','updated_at'])
    then
      v_allowed_expiry_transition:=true;
    end if;
    if not v_allowed_expiry_transition then
      raise exception 'La sesión de este dispositivo fue revocada o no está registrada.' using errcode='42501';
    end if;
  end if;
  if tg_op='DELETE' then return old; end if;
  return new;
end;
$function$;
