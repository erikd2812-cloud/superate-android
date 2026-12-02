create or replace function private.clear_permission_group_after_role_change()
returns trigger
language plpgsql
security definer
set search_path=''
as $function$
begin
  if old.admin_role is distinct from new.admin_role then
    delete from private.admin_user_permission_groups where user_id=new.user_id;
  end if;
  return new;
end;
$function$;

drop trigger if exists admin_clear_permission_group_on_role_change on public.user_access;
create trigger admin_clear_permission_group_on_role_change
after update of admin_role on public.user_access
for each row when (old.admin_role is distinct from new.admin_role)
execute function private.clear_permission_group_after_role_change();

revoke all on function private.clear_permission_group_after_role_change() from public,anon,authenticated;

create or replace function private.admin_list_registration_history(p_limit integer default 100)
returns jsonb language plpgsql stable security definer set search_path=''
as $function$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('REGISTRATIONS','VIEW') then
    raise exception 'No autorizado para consultar el historial de registros.' using errcode='42501';
  end if;
  select coalesce(jsonb_agg(jsonb_build_object(
    'user_id',ua.user_id,'username',ua.username,
    'display_name',coalesce(nullif(ua.public_name,''),nullif(ua.display_name,''),ua.username,''),
    'email',ua.email,'current_status',ua.status,'submitted_at',ua.created_at,
    'reviewed_at',ua.reviewed_at,'reviewed_by',ua.reviewed_by,
    'reviewer_name',coalesce(nullif(reviewer.public_name,''),nullif(reviewer.display_name,''),reviewer.username,''),
    'review_note',ua.admin_review_note,
    'review_decision',coalesce(
      (select al.action from private.admin_audit_log al
        where al.target_user_id=ua.user_id and al.action in ('REGISTRATION_APPROVED','REGISTRATION_REJECTED')
        order by al.created_at desc limit 1),
      case when ua.status='rejected' or ua.admin_review_note is not null
        then 'REGISTRATION_REJECTED' else 'REGISTRATION_APPROVED' end
    ),
    'private_note',(select al.note from private.admin_audit_log al
      where al.target_user_id=ua.user_id and al.action in ('REGISTRATION_APPROVED','REGISTRATION_REJECTED')
      order by al.created_at desc limit 1)
  ) order by ua.reviewed_at desc),'[]'::jsonb)
  into v_result
  from (
    select * from public.user_access where reviewed_at is not null
    order by reviewed_at desc limit greatest(1,least(coalesce(p_limit,100),250))
  ) ua
  left join public.user_access reviewer on reviewer.user_id=ua.reviewed_by;
  return v_result;
end;
$function$;
