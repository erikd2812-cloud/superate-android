-- Fase 4.2: bandeja interna de notificaciones. Solo Supabase DEV de la APK.
create table if not exists public.app_notifications (
  id uuid primary key default gen_random_uuid(),
  recipient_user_id uuid not null references auth.users(id) on delete cascade,
  notification_type text not null check (notification_type in (
    'specialty_request_approved',
    'specialty_request_rejected',
    'chat_announcement'
  )),
  title text not null check (char_length(title) between 1 and 120),
  body text not null check (char_length(body) between 1 and 500),
  target_type text not null check (target_type in ('specialty_request','chat_message')),
  target_id text not null check (char_length(target_id) between 1 and 80),
  dedupe_key text not null,
  created_at timestamptz not null default now(),
  read_at timestamptz,
  constraint app_notifications_recipient_dedupe_key unique (recipient_user_id, dedupe_key)
);

create index if not exists app_notifications_inbox_idx
  on public.app_notifications (recipient_user_id, created_at desc, id desc);
create index if not exists app_notifications_unread_idx
  on public.app_notifications (recipient_user_id, created_at desc)
  where read_at is null;

alter table public.app_notifications enable row level security;
revoke all on table public.app_notifications from anon, authenticated;

create or replace function private.create_specialty_request_notification()
returns trigger
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_specialty_name text;
  v_title text;
  v_body text;
  v_status text;
begin
  if tg_op = 'INSERT' then
    v_status := new.status;
  else
    if old.status <> 'pending' or new.status not in ('approved','rejected') or old.status = new.status then
      return new;
    end if;
    v_status := new.status;
  end if;

  if v_status not in ('approved','rejected') then
    return new;
  end if;

  select s.name into v_specialty_name
  from public.specialties s
  where s.id = new.specialty_id;

  if v_specialty_name is null then
    return new;
  end if;

  if v_status = 'approved' then
    v_title := 'Solicitud aprobada';
    v_body := 'Tu solicitud de ' || v_specialty_name || ' fue aprobada.';
  else
    v_title := 'Solicitud rechazada';
    v_body := 'Tu solicitud de ' || v_specialty_name || ' fue rechazada.';
    if nullif(btrim(coalesce(new.review_note,'')), '') is not null then
      v_body := v_body || ' Motivo: ' || left(btrim(new.review_note), 250);
    end if;
  end if;

  insert into public.app_notifications (
    recipient_user_id, notification_type, title, body, target_type, target_id, dedupe_key
  ) values (
    new.user_id,
    case when v_status = 'approved' then 'specialty_request_approved' else 'specialty_request_rejected' end,
    v_title,
    left(v_body, 500),
    'specialty_request',
    new.id::text,
    'specialty_request:' || new.id::text || ':' || v_status
  )
  on conflict (recipient_user_id, dedupe_key) do nothing;

  return new;
end;
$function$;

drop trigger if exists app_notifications_specialty_request_insert on public.specialty_requests;
create trigger app_notifications_specialty_request_insert
after insert on public.specialty_requests
for each row execute function private.create_specialty_request_notification();

drop trigger if exists app_notifications_specialty_request_update on public.specialty_requests;
create trigger app_notifications_specialty_request_update
after update of status on public.specialty_requests
for each row execute function private.create_specialty_request_notification();

create or replace function private.create_chat_announcement_notifications()
returns trigger
language plpgsql
security definer
set search_path = ''
as $function$
begin
  if new.is_announcement is distinct from true or new.deleted_at is not null then
    return new;
  end if;

  insert into public.app_notifications (
    recipient_user_id, notification_type, title, body, target_type, target_id, dedupe_key
  )
  select
    ua.user_id,
    'chat_announcement',
    'Nuevo comunicado oficial',
    left('Hay un nuevo comunicado en el chat grupal: ' || coalesce(new.body,''), 500),
    'chat_message',
    new.id::text,
    'chat_announcement:' || new.id::text
  from public.user_access ua
  where ua.status = 'approved'
    and ua.user_id <> new.author_user_id
  on conflict (recipient_user_id, dedupe_key) do nothing;

  return new;
end;
$function$;

drop trigger if exists app_notifications_chat_announcement on public.community_messages;
create trigger app_notifications_chat_announcement
after insert on public.community_messages
for each row execute function private.create_chat_announcement_notifications();

create or replace function public.list_my_notifications(
  p_limit integer default 30,
  p_before timestamptz default null
)
returns table (
  notification_id uuid,
  notification_type text,
  title text,
  body text,
  target_type text,
  target_id text,
  created_at timestamptz,
  read_at timestamptz
)
language plpgsql
stable
security definer
set search_path = ''
as $function$
declare
  v_user_id uuid := auth.uid();
  v_limit integer := greatest(1, least(coalesce(p_limit,30), 100));
begin
  if v_user_id is null
     or not private.has_active_device_session()
     or not exists (
       select 1 from public.user_access ua
       where ua.user_id = v_user_id and ua.status = 'approved'
     ) then
    raise exception 'No autorizado para consultar notificaciones.' using errcode = '42501';
  end if;

  return query
  select n.id, n.notification_type, n.title, n.body, n.target_type, n.target_id, n.created_at, n.read_at
  from public.app_notifications n
  where n.recipient_user_id = v_user_id
    and (p_before is null or n.created_at < p_before)
  order by n.created_at desc, n.id desc
  limit v_limit;
end;
$function$;

create or replace function public.count_my_unread_notifications()
returns integer
language plpgsql
stable
security definer
set search_path = ''
as $function$
declare
  v_user_id uuid := auth.uid();
  v_count integer;
begin
  if v_user_id is null
     or not private.has_active_device_session()
     or not exists (
       select 1 from public.user_access ua
       where ua.user_id = v_user_id and ua.status = 'approved'
     ) then
    raise exception 'No autorizado para consultar notificaciones.' using errcode = '42501';
  end if;

  select count(*)::integer into v_count
  from public.app_notifications n
  where n.recipient_user_id = v_user_id and n.read_at is null;
  return coalesce(v_count,0);
end;
$function$;

create or replace function public.mark_notification_read(p_notification_id uuid)
returns boolean
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_user_id uuid := auth.uid();
begin
  if v_user_id is null or not private.has_active_device_session() then
    raise exception 'No autorizado para actualizar notificaciones.' using errcode = '42501';
  end if;
  update public.app_notifications n
  set read_at = now()
  where n.id = p_notification_id
    and n.recipient_user_id = v_user_id
    and n.read_at is null;
  return found;
end;
$function$;

create or replace function public.mark_all_notifications_read()
returns integer
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_user_id uuid := auth.uid();
  v_count integer;
begin
  if v_user_id is null or not private.has_active_device_session() then
    raise exception 'No autorizado para actualizar notificaciones.' using errcode = '42501';
  end if;
  update public.app_notifications n
  set read_at = now()
  where n.recipient_user_id = v_user_id and n.read_at is null;
  get diagnostics v_count = row_count;
  return v_count;
end;
$function$;

revoke all on function public.list_my_notifications(integer,timestamptz) from public, anon;
revoke all on function public.count_my_unread_notifications() from public, anon;
revoke all on function public.mark_notification_read(uuid) from public, anon;
revoke all on function public.mark_all_notifications_read() from public, anon;
grant execute on function public.list_my_notifications(integer,timestamptz) to authenticated;
grant execute on function public.count_my_unread_notifications() to authenticated;
grant execute on function public.mark_notification_read(uuid) to authenticated;
grant execute on function public.mark_all_notifications_read() to authenticated;

revoke all on function private.create_specialty_request_notification() from public, anon, authenticated;
revoke all on function private.create_chat_announcement_notifications() from public, anon, authenticated;
