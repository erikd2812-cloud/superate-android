-- Phase 4.4: operational administration modules (DEV only).
-- All administrative reads and mutations are permission-checked server-side.

create table if not exists public.admin_feedback (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  category text not null check (category in ('bug','suggestion','other')),
  subject text not null check (char_length(trim(subject)) between 3 and 120),
  body text not null check (char_length(trim(body)) between 10 and 3000),
  status text not null default 'open' check (status in ('open','in_progress','resolved','closed')),
  admin_note text,
  assigned_to uuid references auth.users(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  resolved_at timestamptz
);
alter table public.admin_feedback enable row level security;
revoke all on public.admin_feedback from public, anon, authenticated;
create index if not exists admin_feedback_status_created_idx
  on public.admin_feedback(status, created_at desc);
create index if not exists admin_feedback_user_created_idx
  on public.admin_feedback(user_id, created_at desc);

create or replace function public.submit_app_feedback(p_category text,p_subject text,p_body text)
returns uuid language plpgsql security definer set search_path=''
as $$
declare v_user uuid:=auth.uid(); v_id uuid;
begin
  if v_user is null or not private.has_active_device_session() then
    raise exception 'Se requiere una sesión activa y autorizada.' using errcode='42501';
  end if;
  if p_category not in ('bug','suggestion','other')
     or char_length(trim(coalesce(p_subject,''))) not between 3 and 120
     or char_length(trim(coalesce(p_body,''))) not between 10 and 3000 then
    raise exception 'Los datos del reporte no cumplen los requisitos.' using errcode='22023';
  end if;
  insert into public.admin_feedback(user_id,category,subject,body)
  values(v_user,p_category,trim(p_subject),trim(p_body)) returning id into v_id;
  return v_id;
end $$;
revoke all on function public.submit_app_feedback(text,text,text) from public,anon;
grant execute on function public.submit_app_feedback(text,text,text) to authenticated;

create or replace function public.admin_list_specialty_requests(p_limit integer default 100)
returns jsonb language plpgsql stable security definer set search_path=''
as $$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('ACCREDITATIONS','VIEW') then
    raise exception 'No autorizado para consultar solicitudes.' using errcode='42501';
  end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.submitted_at desc),'[]'::jsonb) into v_result
  from (
    select r.id request_id,r.user_id,coalesce(u.username,'') username,
      coalesce(nullif(u.public_name,''),u.username,'') display_name,
      r.specialty_id,s.name specialty_name,coalesce(c.name,'') category_name,
      r.status,r.submitted_at,r.reviewed_at,r.review_note
    from public.specialty_requests r
    join public.user_access u on u.user_id=r.user_id
    join public.specialties s on s.id=r.specialty_id
    left join public.specialty_categories c on c.id=s.category_id
    order by r.submitted_at desc,r.id desc
    limit greatest(1,least(coalesce(p_limit,100),500))
  ) x;
  return v_result;
end $$;
revoke all on function public.admin_list_specialty_requests(integer) from public,anon;
grant execute on function public.admin_list_specialty_requests(integer) to authenticated;

create or replace function public.admin_list_accreditations(p_limit integer default 200)
returns jsonb language plpgsql stable security definer set search_path=''
as $$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('ACCREDITATIONS','VIEW') then
    raise exception 'No autorizado para consultar acreditaciones.' using errcode='42501';
  end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.accredited_at desc),'[]'::jsonb) into v_result
  from (
    select a.id,a.user_id,coalesce(u.username,'') username,
      coalesce(nullif(u.public_name,''),u.username,'') display_name,
      a.specialty_id,s.name specialty_name,coalesce(c.name,'') category_name,
      a.accredited_at,a.origin,a.approved_by,a.revoked_at,a.revocation_reason
    from public.specialty_accreditations a
    join public.user_access u on u.user_id=a.user_id
    join public.specialties s on s.id=a.specialty_id
    left join public.specialty_categories c on c.id=s.category_id
    order by a.accredited_at desc,a.id desc
    limit greatest(1,least(coalesce(p_limit,200),1000))
  ) x;
  return v_result;
end $$;
revoke all on function public.admin_list_accreditations(integer) from public,anon;
grant execute on function public.admin_list_accreditations(integer) to authenticated;

create or replace function public.admin_revoke_accreditation(p_accreditation_id uuid,p_reason text)
returns void language plpgsql security definer set search_path=''
as $$
declare v_actor uuid:=auth.uid(); v_target uuid; v_before jsonb;
begin
  if v_actor is null or not private.has_active_device_session()
     or not private.has_app_permission('ACCREDITATIONS','MANAGE') then
    raise exception 'No autorizado para revocar acreditaciones.' using errcode='42501';
  end if;
  if char_length(trim(coalesce(p_reason,'')))<3 then
    raise exception 'Debes indicar un motivo de al menos 3 caracteres.' using errcode='22023';
  end if;
  select jsonb_build_object('user_id',user_id,'specialty_id',specialty_id,'revoked_at',revoked_at)
    into v_before from public.specialty_accreditations where id=p_accreditation_id for update;
  if not found then raise exception 'Acreditación no encontrada.' using errcode='P0002'; end if;
  if (v_before->>'revoked_at') is not null then raise exception 'La acreditación ya está revocada.' using errcode='40001'; end if;
  v_target:=(v_before->>'user_id')::uuid;
  update public.specialty_accreditations set revoked_at=now(),revoked_by=v_actor,
    revocation_reason=left(trim(p_reason),500) where id=p_accreditation_id;
  perform private.write_admin_audit_event(v_actor,v_target,'ACCREDITATION_REVOKED',v_before,
    jsonb_build_object('revoked_at',now(),'reason',left(trim(p_reason),500)),left(trim(p_reason),500));
end $$;
revoke all on function public.admin_revoke_accreditation(uuid,text) from public,anon;
grant execute on function public.admin_revoke_accreditation(uuid,text) to authenticated;

create or replace function public.admin_list_device_sessions(p_limit integer default 200)
returns jsonb language plpgsql stable security definer set search_path=''
as $$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('SESSIONS','VIEW') then
    raise exception 'No autorizado para consultar sesiones.' using errcode='42501';
  end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.last_seen_at desc),'[]'::jsonb) into v_result
  from (
    select d.session_id,d.user_id,coalesce(u.username,'') username,
      coalesce(nullif(u.public_name,''),u.username,'') display_name,
      d.device_label,d.created_at,d.last_seen_at,d.revoked_at,d.authorization_version
    from public.app_device_sessions d join public.user_access u on u.user_id=d.user_id
    order by d.last_seen_at desc
    limit greatest(1,least(coalesce(p_limit,200),1000))
  ) x;
  return v_result;
end $$;
revoke all on function public.admin_list_device_sessions(integer) from public,anon;
grant execute on function public.admin_list_device_sessions(integer) to authenticated;

create or replace function public.admin_revoke_device_session(p_session_id uuid,p_reason text)
returns void language plpgsql security definer set search_path=''
as $$
declare v_actor uuid:=auth.uid(); v_user uuid; v_auth uuid; v_before jsonb;
begin
  if v_actor is null or not private.has_active_device_session()
     or not private.has_app_permission('SESSIONS','MANAGE') then
    raise exception 'No autorizado para revocar sesiones.' using errcode='42501';
  end if;
  select user_id,auth_session_id,to_jsonb(d) into v_user,v_auth,v_before
    from public.app_device_sessions d where session_id=p_session_id and revoked_at is null for update;
  if not found then raise exception 'La sesión no existe o ya fue revocada.' using errcode='P0002'; end if;
  if v_user=v_actor then raise exception 'No puedes revocar desde este módulo tu propia sesión.' using errcode='42501'; end if;
  insert into private.revoked_app_auth_sessions(auth_session_id,user_id,reason)
    values(v_auth,v_user,'admin_revoked:'||left(coalesce(p_reason,'admin_action'),100))
    on conflict(auth_session_id) do nothing;
  update public.app_device_sessions set revoked_at=now(),
    authorization_version=authorization_version+1 where session_id=p_session_id;
  perform private.write_admin_audit_event(v_actor,v_user,'DEVICE_SESSION_REVOKED',v_before,
    jsonb_build_object('session_id',p_session_id,'revoked_at',now()),left(coalesce(p_reason,''),500));
end $$;
revoke all on function public.admin_revoke_device_session(uuid,text) from public,anon;
grant execute on function public.admin_revoke_device_session(uuid,text) to authenticated;

create or replace function public.admin_list_audit_events(p_limit integer default 200)
returns jsonb language plpgsql stable security definer set search_path=''
as $$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('AUDIT','VIEW') then
    raise exception 'No autorizado para consultar auditoría.' using errcode='42501';
  end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.created_at desc),'[]'::jsonb) into v_result
  from (
    select a.id,a.actor_user_id,coalesce(actor.username,'') actor_username,
      a.target_user_id,coalesce(target.username,'') target_username,
      a.action,a.before_state,a.after_state,a.note,a.created_at
    from private.admin_audit_log a
    left join public.user_access actor on actor.user_id=a.actor_user_id
    left join public.user_access target on target.user_id=a.target_user_id
    order by a.created_at desc limit greatest(1,least(coalesce(p_limit,200),1000))
  ) x;
  return v_result;
end $$;
revoke all on function public.admin_list_audit_events(integer) from public,anon;
grant execute on function public.admin_list_audit_events(integer) to authenticated;

create or replace function public.admin_report_summary()
returns jsonb language plpgsql stable security definer set search_path=''
as $$
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('REPORTS','VIEW') then
    raise exception 'No autorizado para consultar informes.' using errcode='42501';
  end if;
  return jsonb_build_object(
    'users_total',(select count(*) from public.user_access),
    'users_approved',(select count(*) from public.user_access where status='approved'),
    'users_pending',(select count(*) from public.user_access where status='pending'),
    'users_suspended',(select count(*) from public.user_access where status='suspended'),
    'users_blocked',(select count(*) from public.user_access where status='blocked'),
    'specialties_total',(select count(*) from public.specialties),
    'requests_pending',(select count(*) from public.specialty_requests where status='pending'),
    'accreditations_active',(select count(*) from public.specialty_accreditations where revoked_at is null),
    'accreditations_revoked',(select count(*) from public.specialty_accreditations where revoked_at is not null),
    'chat_messages_total',(select count(*) from public.community_messages where deleted_at is null),
    'sessions_active',(select count(*) from public.app_device_sessions where revoked_at is null)
  );
end $$;
revoke all on function public.admin_report_summary() from public,anon;
grant execute on function public.admin_report_summary() to authenticated;

create or replace function public.admin_list_feedback(p_limit integer default 200)
returns jsonb language plpgsql stable security definer set search_path=''
as $$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('FEEDBACK','VIEW') then
    raise exception 'No autorizado para consultar reportes.' using errcode='42501';
  end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.created_at desc),'[]'::jsonb) into v_result
  from (
    select f.id,f.user_id,coalesce(u.username,'') username,f.category,f.subject,f.body,
      f.status,f.admin_note,f.assigned_to,f.created_at,f.updated_at,f.resolved_at
    from public.admin_feedback f join public.user_access u on u.user_id=f.user_id
    order by f.created_at desc limit greatest(1,least(coalesce(p_limit,200),1000))
  ) x;
  return v_result;
end $$;
revoke all on function public.admin_list_feedback(integer) from public,anon;
grant execute on function public.admin_list_feedback(integer) to authenticated;

create or replace function public.admin_update_feedback(
  p_feedback_id uuid,p_status text,p_admin_note text default null
) returns void language plpgsql security definer set search_path=''
as $$
declare v_actor uuid:=auth.uid(); v_user uuid; v_before jsonb;
begin
  if v_actor is null or not private.has_active_device_session()
     or not private.has_app_permission('FEEDBACK','MANAGE') then
    raise exception 'No autorizado para actualizar reportes.' using errcode='42501';
  end if;
  if p_status not in ('open','in_progress','resolved','closed') then
    raise exception 'Estado de reporte no válido.' using errcode='22023';
  end if;
  select user_id,to_jsonb(f) into v_user,v_before from public.admin_feedback f
    where id=p_feedback_id for update;
  if not found then raise exception 'Reporte no encontrado.' using errcode='P0002'; end if;
  update public.admin_feedback set status=p_status,admin_note=left(nullif(trim(coalesce(p_admin_note,'')),''),1000),
    assigned_to=case when p_status='in_progress' then v_actor else assigned_to end,
    resolved_at=case when p_status in ('resolved','closed') then coalesce(resolved_at,now()) else null end,
    updated_at=now() where id=p_feedback_id;
  perform private.write_admin_audit_event(v_actor,v_user,'FEEDBACK_'||upper(p_status),v_before,
    jsonb_build_object('feedback_id',p_feedback_id,'status',p_status),left(coalesce(p_admin_note,''),500));
end $$;
revoke all on function public.admin_update_feedback(uuid,text,text) from public,anon;
grant execute on function public.admin_update_feedback(uuid,text,text) to authenticated;

create or replace function public.admin_list_badge_resources(p_limit integer default 600)
returns jsonb language plpgsql stable security definer set search_path=''
as $$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('RESOURCES','VIEW') then
    raise exception 'No autorizado para consultar recursos.' using errcode='42501';
  end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.specialty_code),'[]'::jsonb) into v_result
  from (
    select m.specialty_code,m.sha256,m.catalog_version,m.updated_at,
      s.name specialty_name
    from public.app_badge_manifest m
    left join public.specialties s on s.code=m.specialty_code
    order by m.specialty_code limit greatest(1,least(coalesce(p_limit,600),1000))
  ) x;
  return v_result;
end $$;
revoke all on function public.admin_list_badge_resources(integer) from public,anon;
grant execute on function public.admin_list_badge_resources(integer) to authenticated;

create or replace function public.admin_list_chat_messages(p_limit integer default 200)
returns jsonb language plpgsql stable security definer set search_path=''
as $$
declare v_result jsonb;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('CHAT','VIEW') then
    raise exception 'No autorizado para consultar el chat.' using errcode='42501';
  end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.created_at desc),'[]'::jsonb) into v_result
  from (
    select id,author_user_id,author_username,body,is_announcement,pinned_at,created_at,edited_at,deleted_at
    from public.community_messages order by created_at desc
    limit greatest(1,least(coalesce(p_limit,200),500))
  ) x;
  return v_result;
end $$;
revoke all on function public.admin_list_chat_messages(integer) from public,anon;
grant execute on function public.admin_list_chat_messages(integer) to authenticated;

create or replace function public.admin_publish_announcement(p_body text)
returns bigint language plpgsql security definer set search_path=''
as $$
declare v_actor uuid:=auth.uid(); v_message_id bigint; v_username text;
begin
  if v_actor is null or not private.has_active_device_session()
     or not private.has_app_permission('COMMUNICATIONS','MANAGE')
     or not private.has_app_permission('CHAT','MANAGE') then
    raise exception 'No autorizado para publicar comunicados.' using errcode='42501';
  end if;
  if char_length(trim(coalesce(p_body,''))) not between 1 and 4000 then
    raise exception 'El comunicado debe tener entre 1 y 4000 caracteres.' using errcode='22023';
  end if;
  select username into v_username from public.user_access where user_id=v_actor;
  insert into public.community_messages(author_user_id,author_username,author_is_admin,body,is_announcement)
  values(v_actor,coalesce(v_username,'admin'),true,trim(p_body),true)
  returning id into v_message_id;
  return v_message_id;
end $$;
revoke all on function public.admin_publish_announcement(text) from public,anon;
grant execute on function public.admin_publish_announcement(text) to authenticated;
