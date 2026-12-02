create or replace function private.admin_get_user_audit_history(p_user_id uuid,p_limit integer default 50)
returns jsonb
language plpgsql
stable
security definer
set search_path=''
as $function$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not (private.has_app_permission('AUDIT','VIEW') or private.has_app_permission('USERS','MANAGE')) then
    raise exception 'No autorizado para consultar el historial administrativo privado.' using errcode='42501';
  end if;
  if p_user_id is null then raise exception 'Usuario no válido.' using errcode='22023'; end if;
  select coalesce(jsonb_agg(jsonb_build_object(
    'id',id,'actor_user_id',actor_user_id,'action',action,'before_state',before_state,
    'after_state',after_state,'note',note,'created_at',created_at
  ) order by created_at desc),'[]'::jsonb)
  into v_result from (
    select * from private.admin_audit_log where target_user_id=p_user_id
    order by created_at desc limit greatest(1,least(coalesce(p_limit,50),100))
  ) x;
  return v_result;
end;
$function$;
