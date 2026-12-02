alter table public.user_access add column if not exists admin_private_note text;

create or replace function private.review_user_access_v2(
  p_user_id uuid,p_status text,p_review_note text,p_private_note text
) returns void
language plpgsql security definer set search_path=''
as $function$
declare
  v_actor uuid:=auth.uid();
  v_status text:=lower(trim(coalesce(p_status,'')));
  v_note text:=left(trim(coalesce(p_review_note,'')),500);
  v_private_note text:=left(trim(coalesce(p_private_note,'')),1000);
  v_before jsonb;
  v_after jsonb;
  v_title text;
  v_body text;
  v_audit_note text;
begin
  if v_actor is null or not private.has_active_device_session()
     or not private.has_app_permission('REGISTRATIONS','MANAGE') then
    raise exception 'No autorizado desde este dispositivo.' using errcode='42501';
  end if;
  if p_user_id is null or p_user_id=v_actor or v_status not in ('approved','rejected') then
    raise exception 'Usuario o decisión no válida.' using errcode='22023';
  end if;
  if v_status='rejected' and char_length(v_note)<3 then
    raise exception 'El motivo visible del rechazo es obligatorio (mínimo 3 caracteres).' using errcode='22023';
  end if;
  select jsonb_build_object('status',status,'admin_review_note',admin_review_note,'admin_private_note',admin_private_note)
    into v_before from public.user_access where user_id=p_user_id and status='pending' for update;
  if not found then raise exception 'El registro ya no está pendiente.' using errcode='40001'; end if;
  update public.user_access
    set status=v_status,reviewed_at=now(),reviewed_by=v_actor,
        admin_review_note=case when v_status='rejected' then v_note else null end,
        admin_private_note=nullif(v_private_note,''),
        authorization_version=authorization_version+1,updated_at=now()
    where user_id=p_user_id;
  select jsonb_build_object('status',status,'admin_review_note',admin_review_note,'admin_private_note',admin_private_note)
    into v_after from public.user_access where user_id=p_user_id;
  v_audit_note:=concat_ws(E'\n',
    case when v_note<>'' then 'Motivo visible: '||v_note end,
    case when v_private_note<>'' then 'Observación privada: '||v_private_note end);
  perform private.write_admin_audit_event(v_actor,p_user_id,'REGISTRATION_'||upper(v_status),v_before,v_after,v_audit_note);
  v_title:=case when v_status='approved' then 'Registro aprobado' else 'Registro rechazado' end;
  v_body:=case when v_status='approved' then 'Tu cuenta de Supérate fue aprobada.'
    else 'Tu registro fue rechazado. Motivo: '||v_note end;
  insert into public.app_notifications(recipient_user_id,notification_type,title,body,target_type,target_id,dedupe_key)
  values(p_user_id,'registration_'||v_status,v_title,left(v_body,500),'user_registration',p_user_id::text,
    'user_registration:'||p_user_id::text||':'||v_status)
  on conflict(recipient_user_id,dedupe_key) do nothing;
end;
$function$;

create or replace function private.review_user_access_v2(
  p_user_id uuid,p_status text,p_review_note text default null
) returns void language sql security definer set search_path=''
as $function$
  select private.review_user_access_v2($1,$2,$3,null)
$function$;

create or replace function private.review_user_access(p_user_id uuid,p_status text)
returns void language sql security definer set search_path=''
as $function$
  select private.review_user_access_v2(p_user_id,p_status,null,null)
$function$;

create or replace function private.review_user_access_batch(p_reviews jsonb)
returns integer language plpgsql security definer set search_path=''
as $function$
declare v_item jsonb; v_count integer:=0;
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
      v_item->>'review_note',
      v_item->>'private_note'
    );
    v_count:=v_count+1;
  end loop;
  return v_count;
end;
$function$;

create or replace function public.review_user_access_v2(p_user_id uuid,p_status text,p_review_note text default null)
returns void language sql set search_path='' as $function$
  select private.review_user_access_v2($1,$2,$3)
$function$;
create or replace function public.review_user_access_v2(p_user_id uuid,p_status text,p_review_note text,p_private_note text)
returns void language sql set search_path='' as $function$
  select private.review_user_access_v2($1,$2,$3,$4)
$function$;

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
    'email',ua.email,'status',ua.status,'submitted_at',ua.created_at,
    'reviewed_at',ua.reviewed_at,'reviewed_by',ua.reviewed_by,
    'reviewer_name',coalesce(nullif(reviewer.public_name,''),nullif(reviewer.display_name,''),reviewer.username,''),
    'review_note',ua.admin_review_note,'private_note',ua.admin_private_note
  ) order by ua.reviewed_at desc),'[]'::jsonb)
  into v_result
  from (
    select * from public.user_access where status in ('approved','rejected') and reviewed_at is not null
    order by reviewed_at desc limit greatest(1,least(coalesce(p_limit,100),250))
  ) ua
  left join public.user_access reviewer on reviewer.user_id=ua.reviewed_by;
  return v_result;
end;
$function$;

revoke all on function private.review_user_access_v2(uuid,text,text,text) from public,anon;
revoke all on function public.review_user_access_v2(uuid,text,text,text) from public,anon;
grant execute on function private.review_user_access_v2(uuid,text,text,text) to authenticated;
grant execute on function public.review_user_access_v2(uuid,text,text,text) to authenticated;
