-- Complete the approved Phase 4.3 administrative workflows.
alter table public.user_access
  add column if not exists admin_review_note text;

create table if not exists private.admin_audit_log (
  id bigint generated always as identity primary key,
  actor_user_id uuid,
  target_user_id uuid not null,
  action text not null,
  before_state jsonb not null default '{}'::jsonb,
  after_state jsonb not null default '{}'::jsonb,
  note text,
  created_at timestamptz not null default now()
);
create index if not exists admin_audit_log_target_created_idx
  on private.admin_audit_log(target_user_id, created_at desc);
create index if not exists admin_audit_log_actor_created_idx
  on private.admin_audit_log(actor_user_id, created_at desc);
revoke all on private.admin_audit_log from public, anon, authenticated;

create table if not exists private.admin_permission_groups (
  id uuid primary key default gen_random_uuid(),
  group_key text not null unique,
  display_name text not null,
  description text not null default '',
  created_at timestamptz not null default now()
);
create table if not exists private.admin_permission_group_areas (
  group_id uuid not null references private.admin_permission_groups(id) on delete cascade,
  area text not null,
  permission_level text not null check (permission_level in ('NONE','VIEW','MANAGE','ADMINISTER')),
  primary key(group_id,area)
);
create table if not exists private.admin_user_permission_groups (
  user_id uuid primary key references public.user_access(user_id) on delete cascade,
  group_id uuid not null references private.admin_permission_groups(id),
  assigned_by uuid not null,
  assigned_at timestamptz not null default now()
);
revoke all on private.admin_permission_groups, private.admin_permission_group_areas,
  private.admin_user_permission_groups from public, anon, authenticated;

insert into private.admin_permission_groups(group_key,display_name,description) values
 ('READ_ONLY','Solo lectura','Acceso de consulta a las áreas permitidas por el rol base.'),
 ('COMMUNICATIONS_LIMITED','Comunicaciones limitado','Gestión de comunicaciones, chat y recursos, sin administración de usuarios.'),
 ('SPECIALTY_LIMITED','Especialidades limitado','Gestión de especialidades y acreditaciones, sin administración de cuentas.')
on conflict (group_key) do update set display_name=excluded.display_name,description=excluded.description;

insert into private.admin_permission_group_areas(group_id,area,permission_level)
select g.id, a.area,
  case
    when g.group_key='READ_ONLY' then 'VIEW'
    when g.group_key='COMMUNICATIONS_LIMITED' and a.area in ('CHAT','COMMUNICATIONS','NOTIFICATIONS','RESOURCES') then 'MANAGE'
    when g.group_key='SPECIALTY_LIMITED' and a.area in ('SPECIALTIES','ACCREDITATIONS','RESOURCES') then 'MANAGE'
    else 'NONE'
  end
from private.admin_permission_groups g
cross join (values
 ('USERS'),('REGISTRATIONS'),('SPECIALTIES'),('ACCREDITATIONS'),('CHAT'),('COMMUNICATIONS'),
 ('NOTIFICATIONS'),('SESSIONS'),('REPORTS'),('RESOURCES'),('AUDIT'),('FEEDBACK')
) as a(area)
on conflict (group_id,area) do update set permission_level=excluded.permission_level;

create or replace function private.write_admin_audit_event(
  p_actor uuid,p_target uuid,p_action text,p_before jsonb,p_after jsonb,p_note text default null
) returns void
language sql security definer set search_path=''
as $function$
  insert into private.admin_audit_log(actor_user_id,target_user_id,action,before_state,after_state,note)
  values(p_actor,p_target,p_action,coalesce(p_before,'{}'::jsonb),coalesce(p_after,'{}'::jsonb),nullif(left(trim(coalesce(p_note,'')),1000),''));
$function$;

create or replace function private.review_user_access_v2(
  p_user_id uuid,p_status text,p_review_note text default null
) returns void
language plpgsql security definer set search_path=''
as $function$
declare
  v_actor uuid:=auth.uid();
  v_status text:=lower(trim(coalesce(p_status,'')));
  v_note text:=left(trim(coalesce(p_review_note,'')),500);
  v_before jsonb;
  v_after jsonb;
  v_title text;
  v_body text;
begin
  if v_actor is null or not private.has_active_device_session()
     or not private.has_app_permission('REGISTRATIONS','MANAGE') then
    raise exception 'No autorizado desde este dispositivo.' using errcode='42501';
  end if;
  if p_user_id is null or p_user_id=v_actor or v_status not in ('approved','rejected') then
    raise exception 'Usuario o decisión no válida.' using errcode='22023';
  end if;
  if v_status='rejected' and char_length(v_note)<3 then
    raise exception 'El motivo de rechazo es obligatorio (mínimo 3 caracteres).' using errcode='22023';
  end if;
  select jsonb_build_object('status',status,'admin_review_note',admin_review_note)
    into v_before from public.user_access where user_id=p_user_id and status='pending' for update;
  if not found then raise exception 'El registro ya no está pendiente.' using errcode='40001'; end if;
  update public.user_access
    set status=v_status,reviewed_at=now(),reviewed_by=v_actor,
        admin_review_note=case when v_status='rejected' then v_note else null end,
        authorization_version=authorization_version+1,updated_at=now()
    where user_id=p_user_id;
  select jsonb_build_object('status',status,'admin_review_note',admin_review_note)
    into v_after from public.user_access where user_id=p_user_id;
  perform private.write_admin_audit_event(v_actor,p_user_id,'REGISTRATION_'||upper(v_status),v_before,v_after,v_note);
  v_title:=case when v_status='approved' then 'Registro aprobado' else 'Registro rechazado' end;
  v_body:=case when v_status='approved' then 'Tu cuenta de Supérate fue aprobada.'
    else 'Tu registro fue rechazado. Motivo: '||v_note end;
  insert into public.app_notifications(recipient_user_id,notification_type,title,body,target_type,target_id,dedupe_key)
  values(p_user_id,'registration_'||v_status,v_title,left(v_body,500),'user_registration',p_user_id::text,
    'user_registration:'||p_user_id::text||':'||v_status)
  on conflict(recipient_user_id,dedupe_key) do nothing;
end;
$function$;

create or replace function private.review_user_access(p_user_id uuid,p_status text)
returns void language sql security definer set search_path=''
as $function$
  select private.review_user_access_v2(p_user_id,p_status,null)
$function$;

create or replace function private.review_user_access_batch(p_reviews jsonb)
returns integer language plpgsql security definer set search_path=''
as $function$
declare
  v_item jsonb;
  v_count integer:=0;
begin
  if jsonb_typeof(p_reviews)<>'array' or jsonb_array_length(p_reviews)=0 or jsonb_array_length(p_reviews)>100 then
    raise exception 'Selecciona entre 1 y 100 registros.' using errcode='22023';
  end if;
  if exists(select 1 from jsonb_array_elements(p_reviews) x
    group by x->>'user_id' having count(*)>1) then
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

create or replace function private.set_user_access_status_v2(
  p_user_id uuid,p_status text,p_reason text,p_suspended_until timestamptz default null
) returns void
language plpgsql security definer set search_path=''
as $function$
declare
  v_actor uuid:=auth.uid();
  v_actor_role text;
  v_target_role text;
  v_old_status text;
  v_old_until timestamptz;
  v_new_status text:=lower(trim(coalesce(p_status,'')));
  v_reason text:=left(trim(coalesce(p_reason,'')),500);
  v_primary uuid;
  v_before jsonb;
  v_after jsonb;
  v_label text;
begin
  if v_actor is null or not private.has_active_device_session()
     or not private.has_app_permission('USERS','MANAGE') then
    raise exception 'No autorizado desde este dispositivo.' using errcode='42501';
  end if;
  if p_user_id is null or p_user_id=v_actor then raise exception 'No puedes cambiar tu propia cuenta.' using errcode='22023'; end if;
  if v_new_status not in ('approved','suspended','blocked') then raise exception 'Estado no permitido.' using errcode='22023'; end if;
  if v_new_status in ('suspended','blocked') and char_length(v_reason)<3 then
    raise exception 'El motivo es obligatorio (mínimo 3 caracteres).' using errcode='22023';
  end if;
  if v_new_status='suspended' and p_suspended_until is not null and p_suspended_until<=now() then
    raise exception 'La fecha de finalización debe estar en el futuro.' using errcode='22023';
  end if;
  if v_new_status<>'suspended' and p_suspended_until is not null then
    raise exception 'Solo una suspensión puede tener fecha de finalización.' using errcode='22023';
  end if;
  select admin_role into v_actor_role from public.user_access where user_id=v_actor and status='approved';
  select user_id into v_primary from public.user_access where status='approved' and admin_role='PRIMARY_ADMIN' limit 1;
  select admin_role,status,suspended_until into v_target_role,v_old_status,v_old_until
    from public.user_access where user_id=p_user_id for update;
  if not found then raise exception 'No se encontró la cuenta.' using errcode='22023'; end if;
  if p_user_id=v_primary or v_target_role='PRIMARY_ADMIN' then raise exception 'La cuenta principal está protegida.' using errcode='42501'; end if;
  if v_target_role='OPERATIONS_ADMIN' and v_actor_role<>'PRIMARY_ADMIN' then
    raise exception 'Solo el administrador principal puede modificar otro administrador de operaciones.' using errcode='42501';
  end if;
  if v_old_status not in ('approved','suspended','blocked') then
    raise exception 'Solo se pueden modificar cuentas aprobadas previamente.' using errcode='22023';
  end if;
  if v_old_status=v_new_status and v_old_until is not distinct from p_suspended_until then
    raise exception 'La cuenta ya tiene ese estado y plazo.' using errcode='22023';
  end if;
  v_before:=jsonb_build_object('status',v_old_status,'suspended_until',v_old_until);
  update public.user_access set status=v_new_status,
    status_reason=case when v_new_status='approved' then null else v_reason end,
    suspended_until=case when v_new_status='suspended' then p_suspended_until else null end,
    authorization_version=authorization_version+1,updated_at=now()
    where user_id=p_user_id;
  if v_new_status in ('suspended','blocked') then
    insert into private.revoked_app_auth_sessions(auth_session_id,user_id,reason)
    select ds.auth_session_id,ds.user_id,'account_'||v_new_status
    from public.app_device_sessions ds where ds.user_id=p_user_id and ds.revoked_at is null
    on conflict(auth_session_id) do nothing;
    update public.app_device_sessions set revoked_at=coalesce(revoked_at,now()),
      authorization_version=authorization_version+1 where user_id=p_user_id and revoked_at is null;
  end if;
  v_after:=jsonb_build_object('status',v_new_status,'suspended_until',p_suspended_until);
  perform private.write_admin_audit_event(v_actor,p_user_id,'ACCOUNT_'||upper(v_new_status),v_before,v_after,v_reason);
  v_label:=case when v_new_status='approved' then 'reactivada' when v_new_status='blocked' then 'bloqueada' else 'suspendida' end;
  insert into public.app_notifications(recipient_user_id,notification_type,title,body,target_type,target_id,dedupe_key)
  values(p_user_id,'account_status_changed','Estado de cuenta actualizado',
    left('Tu cuenta fue '||v_label||'.'||case when v_new_status='suspended' and p_suspended_until is not null then ' Finaliza: '||p_suspended_until::text||'.' else '' end||case when v_new_status<>'approved' then ' Motivo: '||v_reason else '' end,500),
    'account',p_user_id::text,'account_status:'||p_user_id::text||':'||(select authorization_version::text from public.user_access where user_id=p_user_id))
  on conflict(recipient_user_id,dedupe_key) do nothing;
end;
$function$;

create or replace function private.set_user_access_status(p_user_id uuid,p_status text,p_reason text)
returns void language sql security definer set search_path=''
as $function$
  select private.set_user_access_status_v2(p_user_id,p_status,p_reason,null)
$function$;

create or replace function private.refresh_expired_own_suspension()
returns boolean language plpgsql security definer set search_path=''
as $function$
declare v_user uuid:=auth.uid(); v_old_until timestamptz;
begin
  if v_user is null then raise exception 'Sesión no válida.' using errcode='28000'; end if;
  update public.user_access set status='approved',suspended_until=null,status_reason=null,
    authorization_version=authorization_version+1,updated_at=now()
  where user_id=v_user and status='suspended' and suspended_until is not null and suspended_until<=now()
  returning suspended_until into v_old_until;
  if found then
    perform private.write_admin_audit_event(null,v_user,'ACCOUNT_AUTO_REACTIVATED',
      jsonb_build_object('status','suspended','suspended_until',v_old_until),
      jsonb_build_object('status','approved'),'Fin del periodo de suspensión');
    insert into public.app_notifications(recipient_user_id,notification_type,title,body,target_type,target_id,dedupe_key)
    values(v_user,'account_reactivated','Cuenta reactivada','Tu periodo de suspensión terminó. Ya puedes iniciar sesión.',
      'account',v_user::text,'account_auto_reactivated:'||v_user::text||':'||extract(epoch from now())::bigint::text)
    on conflict(recipient_user_id,dedupe_key) do nothing;
    return true;
  end if;
  return false;
end;
$function$;

create or replace function private.admin_update_user_profile(
  p_user_id uuid,p_display_name text,p_birth_date date,p_country_code text,p_phone_number text
) returns void
language plpgsql security definer set search_path=''
as $function$
declare
  v_actor uuid:=auth.uid(); v_before jsonb; v_after jsonb;
  v_name text:=nullif(trim(coalesce(p_display_name,'')),'');
  v_country text:=nullif(trim(coalesce(p_country_code,'')),'');
  v_phone text:=nullif(trim(coalesce(p_phone_number,'')),'');
begin
  if v_actor is null or not private.has_active_device_session()
     or not private.has_app_permission('USERS','MANAGE') then
    raise exception 'No autorizado desde este dispositivo.' using errcode='42501';
  end if;
  if p_user_id is null then raise exception 'Usuario no válido.' using errcode='22023'; end if;
  if v_name is null or char_length(v_name)<2 or char_length(v_name)>80 then raise exception 'El nombre debe tener entre 2 y 80 caracteres.' using errcode='22023'; end if;
  if v_country is not null and v_country !~ '^\+[0-9]{1,4}$' then raise exception 'Código telefónico no válido.' using errcode='22023'; end if;
  if v_phone is not null and v_phone !~ '^[0-9 ()-]{5,25}$' then raise exception 'Número telefónico no válido.' using errcode='22023'; end if;
  select jsonb_build_object('public_name',public_name,'birth_date',birth_date,'country_code',country_code,'phone_number',phone_number)
    into v_before from public.user_access where user_id=p_user_id for update;
  if not found then raise exception 'No se encontró el usuario.' using errcode='22023'; end if;
  update public.user_access set public_name=v_name,birth_date=p_birth_date,country_code=v_country,
    phone_number=v_phone,updated_at=now() where user_id=p_user_id;
  select jsonb_build_object('public_name',public_name,'birth_date',birth_date,'country_code',country_code,'phone_number',phone_number)
    into v_after from public.user_access where user_id=p_user_id;
  perform private.write_admin_audit_event(v_actor,p_user_id,'USER_PROFILE_UPDATED',v_before,v_after,'Edición administrativa de perfil');
end;
$function$;

create or replace function private.admin_get_user_audit_history(p_user_id uuid,p_limit integer default 50)
returns jsonb language plpgsql stable security definer set search_path=''
as $function$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not (private.has_app_permission('AUDIT','VIEW') or private.has_app_permission('USERS','VIEW')) then
    raise exception 'No autorizado para consultar el historial.' using errcode='42501';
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

create or replace function private.list_admin_permission_groups()
returns jsonb language plpgsql stable security definer set search_path=''
as $function$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('USERS','ADMINISTER') then
    raise exception 'No autorizado para consultar grupos de permisos.' using errcode='42501';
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

create or replace function private.assign_admin_permission_group(p_user_id uuid,p_group_id uuid)
returns void language plpgsql security definer set search_path=''
as $function$
declare
  v_actor uuid:=auth.uid(); v_primary uuid; v_role text; v_status text;
  v_group_key text; v_area text; v_group_level text; v_base_level text;
  v_group_rank integer; v_base_rank integer; v_mode text; v_before jsonb;
begin
  if v_actor is null or not private.has_active_device_session() then
    raise exception 'Se requiere una sesión activa.' using errcode='42501';
  end if;
  select user_id into v_primary from public.user_access where status='approved' and admin_role='PRIMARY_ADMIN' limit 1;
  if v_actor is distinct from v_primary then raise exception 'Solo el administrador principal puede aplicar grupos.' using errcode='42501'; end if;
  select admin_role,status into v_role,v_status from public.user_access where user_id=p_user_id for update;
  if not found or v_status<>'approved' or p_user_id=v_primary then raise exception 'Usuario de destino no válido.' using errcode='22023'; end if;
  select group_key into v_group_key from private.admin_permission_groups where id=p_group_id;
  if not found then raise exception 'Grupo de permisos no encontrado.' using errcode='22023'; end if;
  select coalesce(jsonb_object_agg(area, jsonb_build_object('mode',mode,'maximum_level',maximum_level)),'{}'::jsonb)
    into v_before from public.admin_permission_overrides where user_id=p_user_id;
  delete from public.admin_permission_overrides where user_id=p_user_id;
  for v_area in select unnest(array['USERS','REGISTRATIONS','SPECIALTIES','ACCREDITATIONS','CHAT','COMMUNICATIONS','NOTIFICATIONS','SESSIONS','REPORTS','RESOURCES','AUDIT','FEEDBACK']) loop
    select permission_level into v_group_level from private.admin_permission_group_areas where group_id=p_group_id and area=v_area;
    v_group_level:=coalesce(v_group_level,'NONE');
    select permission_level into v_base_level from public.admin_role_permissions where role=v_role and area=v_area;
    v_group_rank:=case v_group_level when 'VIEW' then 1 when 'MANAGE' then 2 when 'ADMINISTER' then 3 else 0 end;
    v_base_rank:=case v_base_level when 'VIEW' then 1 when 'MANAGE' then 2 when 'ADMINISTER' then 3 else 0 end;
    if v_group_rank=0 then
      insert into public.admin_permission_overrides(user_id,area,mode,maximum_level,updated_by,updated_at)
      values(p_user_id,v_area,'DENY','NONE',v_actor,now());
    else
      v_mode:='LIMIT';
      if v_group_rank>v_base_rank then v_group_level:=coalesce(v_base_level,'NONE'); end if;
      insert into public.admin_permission_overrides(user_id,area,mode,maximum_level,updated_by,updated_at)
      values(p_user_id,v_area,'LIMIT',v_group_level,v_actor,now());
    end if;
  end loop;
  insert into private.admin_user_permission_groups(user_id,group_id,assigned_by,assigned_at)
  values(p_user_id,p_group_id,v_actor,now())
  on conflict(user_id) do update set group_id=excluded.group_id,assigned_by=excluded.assigned_by,assigned_at=now();
  update public.user_access set authorization_version=authorization_version+1,updated_at=now() where user_id=p_user_id;
  perform private.write_admin_audit_event(v_actor,p_user_id,'PERMISSION_GROUP_ASSIGNED',v_before,
    jsonb_build_object('group_id',p_group_id,'group_key',v_group_key),'Grupo de permisos: '||v_group_key);
end;
$function$;

create or replace function public.review_user_access_v2(p_user_id uuid,p_status text,p_review_note text default null)
returns void language sql set search_path='' as $function$
  select private.review_user_access_v2($1,$2,$3)
$function$;
create or replace function public.review_user_access_batch(p_reviews jsonb)
returns integer language sql set search_path='' as $function$
  select private.review_user_access_batch($1)
$function$;
create or replace function public.set_user_access_status_v2(p_user_id uuid,p_status text,p_reason text,p_suspended_until timestamptz default null)
returns void language sql set search_path='' as $function$
  select private.set_user_access_status_v2($1,$2,$3,$4)
$function$;
create or replace function public.refresh_expired_own_suspension()
returns boolean language sql set search_path='' as $function$
  select private.refresh_expired_own_suspension()
$function$;
create or replace function public.admin_update_user_profile(p_user_id uuid,p_display_name text,p_birth_date date,p_country_code text,p_phone_number text)
returns void language sql set search_path='' as $function$
  select private.admin_update_user_profile($1,$2,$3,$4,$5)
$function$;
create or replace function public.admin_get_user_audit_history(p_user_id uuid,p_limit integer default 50)
returns jsonb language sql set search_path='' as $function$
  select private.admin_get_user_audit_history($1,$2)
$function$;
create or replace function public.list_admin_permission_groups()
returns jsonb language sql set search_path='' as $function$
  select private.list_admin_permission_groups()
$function$;
create or replace function public.assign_admin_permission_group(p_user_id uuid,p_group_id uuid)
returns void language sql set search_path='' as $function$
  select private.assign_admin_permission_group($1,$2)
$function$;

revoke all on function private.review_user_access_v2(uuid,text,text) from public,anon;
revoke all on function private.review_user_access_batch(jsonb) from public,anon;
revoke all on function private.set_user_access_status_v2(uuid,text,text,timestamptz) from public,anon;
revoke all on function private.refresh_expired_own_suspension() from public,anon;
revoke all on function private.admin_update_user_profile(uuid,text,date,text,text) from public,anon;
revoke all on function private.admin_get_user_audit_history(uuid,integer) from public,anon;
revoke all on function private.list_admin_permission_groups() from public,anon;
revoke all on function private.assign_admin_permission_group(uuid,uuid) from public,anon;
revoke all on function public.review_user_access_v2(uuid,text,text) from public,anon;
revoke all on function public.review_user_access_batch(jsonb) from public,anon;
revoke all on function public.set_user_access_status_v2(uuid,text,text,timestamptz) from public,anon;
revoke all on function public.refresh_expired_own_suspension() from public,anon;
revoke all on function public.admin_update_user_profile(uuid,text,date,text,text) from public,anon;
revoke all on function public.admin_get_user_audit_history(uuid,integer) from public,anon;
revoke all on function public.list_admin_permission_groups() from public,anon;
revoke all on function public.assign_admin_permission_group(uuid,uuid) from public,anon;
grant execute on function private.review_user_access_v2(uuid,text,text),private.review_user_access_batch(jsonb),
 private.set_user_access_status_v2(uuid,text,text,timestamptz),private.refresh_expired_own_suspension(),
 private.admin_update_user_profile(uuid,text,date,text,text),private.admin_get_user_audit_history(uuid,integer),
 private.list_admin_permission_groups(),private.assign_admin_permission_group(uuid,uuid) to authenticated;
grant execute on function public.review_user_access_v2(uuid,text,text),public.review_user_access_batch(jsonb),
 public.set_user_access_status_v2(uuid,text,text,timestamptz),public.refresh_expired_own_suspension(),
 public.admin_update_user_profile(uuid,text,date,text,text),public.admin_get_user_audit_history(uuid,integer),
 public.list_admin_permission_groups(),public.assign_admin_permission_group(uuid,uuid) to authenticated;
