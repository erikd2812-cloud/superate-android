-- Permit only the authenticated account owner to clear an expired temporary suspension
-- before registering a fresh device session. All other writes still require an active device.
create or replace function private.enforce_active_device_session()
returns trigger
language plpgsql
security definer
set search_path=''
as $function$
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
       and new.admin_role=old.admin_role
       and new.email is not distinct from old.email
       and new.username is not distinct from old.username
       and new.public_name is not distinct from old.public_name
       and new.display_name is not distinct from old.display_name
       and new.birth_date is not distinct from old.birth_date
       and new.country_code is not distinct from old.country_code
       and new.phone_number is not distinct from old.phone_number
       and new.profile_photo_key is not distinct from old.profile_photo_key
       and new.profile_photo_sha256 is not distinct from old.profile_photo_sha256
       and new.profile_photo_updated_at is not distinct from old.profile_photo_updated_at
       and new.status_reason is null
       and new.authorization_version=old.authorization_version+1
    then
      return new;
    end if;
    raise exception 'La sesión de este dispositivo fue revocada o no está registrada.' using errcode='42501';
  end if;
  if tg_op='DELETE' then return old; end if;
  return new;
end;
$function$;
