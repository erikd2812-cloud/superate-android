create or replace function private.admin_list_registration_history(p_limit integer default 100)
returns jsonb
language plpgsql
stable
security definer
set search_path=''
as $function$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('REGISTRATIONS','VIEW') then
    raise exception 'No autorizado para consultar el historial de registros.' using errcode='42501';
  end if;
  select coalesce(jsonb_agg(jsonb_build_object(
    'user_id',ua.user_id,
    'username',ua.username,
    'display_name',coalesce(nullif(ua.public_name,''),nullif(ua.display_name,''),ua.username,''),
    'email',ua.email,
    'status',ua.status,
    'submitted_at',ua.created_at,
    'reviewed_at',ua.reviewed_at,
    'reviewed_by',ua.reviewed_by,
    'reviewer_name',coalesce(nullif(reviewer.public_name,''),nullif(reviewer.display_name,''),reviewer.username,''),
    'review_note',ua.admin_review_note
  ) order by ua.reviewed_at desc),'[]'::jsonb)
  into v_result
  from (
    select * from public.user_access
    where status in ('approved','rejected') and reviewed_at is not null
    order by reviewed_at desc
    limit greatest(1,least(coalesce(p_limit,100),250))
  ) ua
  left join public.user_access reviewer on reviewer.user_id=ua.reviewed_by;
  return v_result;
end;
$function$;

create or replace function public.admin_list_registration_history(p_limit integer default 100)
returns jsonb language sql set search_path=''
as $function$
  select private.admin_list_registration_history($1)
$function$;

revoke all on function private.admin_list_registration_history(integer) from public,anon;
revoke all on function public.admin_list_registration_history(integer) from public,anon;
grant execute on function private.admin_list_registration_history(integer) to authenticated;
grant execute on function public.admin_list_registration_history(integer) to authenticated;
