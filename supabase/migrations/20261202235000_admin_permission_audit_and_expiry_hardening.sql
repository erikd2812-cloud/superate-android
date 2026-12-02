-- Record role/override changes in the same administrative audit history.
create or replace function private.audit_admin_permission_changes()
returns trigger
language plpgsql
security definer
set search_path=''
as $function$
declare
  v_actor uuid:=auth.uid();
  v_target uuid;
  v_before jsonb:='{}'::jsonb;
  v_after jsonb:='{}'::jsonb;
  v_action text;
begin
  if tg_table_name='user_access' then
    if tg_op='UPDATE' and old.admin_role is distinct from new.admin_role then
      perform private.write_admin_audit_event(v_actor,new.user_id,'ADMIN_ROLE_CHANGED',
        jsonb_build_object('admin_role',old.admin_role),
        jsonb_build_object('admin_role',new.admin_role),'Cambio de rol administrativo');
    end if;
    return new;
  end if;

  if tg_op='DELETE' then
    v_target:=old.user_id;
    v_before:=jsonb_build_object('area',old.area,'mode',old.mode,'maximum_level',old.maximum_level);
    v_action:='PERMISSION_OVERRIDE_REMOVED';
    perform private.write_admin_audit_event(v_actor,v_target,v_action,v_before,'{}'::jsonb,'Restricción individual eliminada');
    return old;
  elsif tg_op='INSERT' then
    v_target:=new.user_id;
    v_after:=jsonb_build_object('area',new.area,'mode',new.mode,'maximum_level',new.maximum_level);
    v_action:='PERMISSION_OVERRIDE_SET';
    perform private.write_admin_audit_event(coalesce(v_actor,new.updated_by),v_target,v_action,'{}'::jsonb,v_after,'Restricción individual aplicada');
    return new;
  else
    v_target:=new.user_id;
    v_before:=jsonb_build_object('area',old.area,'mode',old.mode,'maximum_level',old.maximum_level);
    v_after:=jsonb_build_object('area',new.area,'mode',new.mode,'maximum_level',new.maximum_level);
    if v_before is distinct from v_after then
      perform private.write_admin_audit_event(coalesce(v_actor,new.updated_by),v_target,'PERMISSION_OVERRIDE_CHANGED',v_before,v_after,'Restricción individual modificada');
    end if;
    return new;
  end if;
end;
$function$;

drop trigger if exists admin_audit_role_change on public.user_access;
create trigger admin_audit_role_change
after update of admin_role on public.user_access
for each row when (old.admin_role is distinct from new.admin_role)
execute function private.audit_admin_permission_changes();

drop trigger if exists admin_audit_permission_override on public.admin_permission_overrides;
create trigger admin_audit_permission_override
after insert or update or delete on public.admin_permission_overrides
for each row execute function private.audit_admin_permission_changes();

revoke all on function private.write_admin_audit_event(uuid,uuid,text,jsonb,jsonb,text) from public,anon,authenticated;
revoke all on function private.audit_admin_permission_changes() from public,anon,authenticated;

-- Preserve the actual suspension deadline in the automatic reactivation audit entry.
create or replace function private.refresh_expired_own_suspension()
returns boolean
language plpgsql
security definer
set search_path=''
as $function$
declare
  v_user uuid:=auth.uid();
  v_old_until timestamptz;
begin
  if v_user is null then raise exception 'Sesión no válida.' using errcode='28000'; end if;
  select suspended_until into v_old_until from public.user_access
  where user_id=v_user and status='suspended' and suspended_until is not null and suspended_until<=now()
  for update;
  if not found then return false; end if;
  update public.user_access set status='approved',suspended_until=null,status_reason=null,
    authorization_version=authorization_version+1,updated_at=now()
  where user_id=v_user and status='suspended' and suspended_until<=now();
  if not found then return false; end if;
  perform private.write_admin_audit_event(null,v_user,'ACCOUNT_AUTO_REACTIVATED',
    jsonb_build_object('status','suspended','suspended_until',v_old_until),
    jsonb_build_object('status','approved'),'Fin del periodo de suspensión');
  insert into public.app_notifications(recipient_user_id,notification_type,title,body,target_type,target_id,dedupe_key)
  values(v_user,'account_reactivated','Cuenta reactivada','Tu periodo de suspensión terminó. Ya puedes iniciar sesión.',
    'account',v_user::text,'account_auto_reactivated:'||v_user::text||':'||extract(epoch from v_old_until)::bigint::text)
  on conflict(recipient_user_id,dedupe_key) do nothing;
  return true;
end;
$function$;
