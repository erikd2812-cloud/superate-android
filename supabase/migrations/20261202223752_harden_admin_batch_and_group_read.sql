create or replace function private.review_user_access_batch(p_reviews jsonb)
returns integer
language plpgsql
security definer
set search_path=''
as $function$
declare
  v_item jsonb;
  v_count integer:=0;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('REGISTRATIONS','MANAGE') then
    raise exception 'No autorizado desde este dispositivo.' using errcode='42501';
  end if;
  if p_reviews is null or jsonb_typeof(p_reviews) is distinct from 'array'
     or jsonb_array_length(p_reviews)=0 or jsonb_array_length(p_reviews)>100 then
    raise exception 'Selecciona entre 1 y 100 registros.' using errcode='22023';
  end if;
  if exists(select 1 from jsonb_array_elements(p_reviews) as items(value)
    group by value->>'user_id' having count(*)>1) then
    raise exception 'La selección contiene usuarios duplicados.' using errcode='22023';
  end if;
  for v_item in select value from jsonb_array_elements(p_reviews) loop
    perform private.review_user_access_v2(
      nullif(v_item->>'user_id','')::uuid,
      v_item->>'status',
      v_item->>'review_note'
    );
    v_count:=v_count+1;
  end loop;
  return v_count;
end;
$function$;

create or replace function private.list_admin_permission_groups()
returns jsonb
language plpgsql
stable
security definer
set search_path=''
as $function$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not exists(select 1 from public.user_access ua
       where ua.user_id=auth.uid() and ua.status='approved' and ua.admin_role='PRIMARY_ADMIN') then
    raise exception 'Solo el administrador principal puede consultar los grupos de permisos.' using errcode='42501';
  end if;
  select coalesce(jsonb_agg(jsonb_build_object('id',g.id,'group_key',g.group_key,
    'display_name',g.display_name,'description',g.description,
    'areas',(select coalesce(jsonb_agg(jsonb_build_object('area',ga.area,'permission_level',ga.permission_level) order by ga.area),'[]'::jsonb)
      from private.admin_permission_group_areas ga where ga.group_id=g.id)
  ) order by g.display_name),'[]'::jsonb) into v_result
  from private.admin_permission_groups g;
  return v_result;
end;
$function$;
