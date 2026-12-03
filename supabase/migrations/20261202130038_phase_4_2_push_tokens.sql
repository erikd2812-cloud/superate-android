-- Fase 4.2: tokens FCM vinculados a la sesión de dispositivo autorizada.
create table if not exists public.app_push_tokens (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  app_device_session_id uuid not null references public.app_device_sessions(session_id) on delete cascade,
  token text not null unique check (char_length(token) between 20 and 4096),
  platform text not null default 'android' check (platform = 'android'),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint app_push_tokens_user_session_unique unique (user_id, app_device_session_id)
);
create index if not exists app_push_tokens_user_idx on public.app_push_tokens(user_id);
alter table public.app_push_tokens enable row level security;
revoke all on table public.app_push_tokens from anon, authenticated;

create or replace function public.register_my_push_token(p_token text)
returns boolean
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_user_id uuid := auth.uid();
  v_auth_session_id uuid := nullif(auth.jwt() ->> 'session_id','')::uuid;
  v_app_session_id uuid;
begin
  if v_user_id is null or not private.has_active_device_session() then
    raise exception 'No autorizado para registrar notificaciones push.' using errcode='42501';
  end if;
  if p_token is null or char_length(p_token) < 20 or char_length(p_token) > 4096 then
    raise exception 'Token de notificación no válido.' using errcode='22023';
  end if;
  select ds.session_id into v_app_session_id
  from public.app_device_sessions ds
  where ds.user_id=v_user_id and ds.auth_session_id=v_auth_session_id
    and ds.revoked_at is null;
  if v_app_session_id is null then
    raise exception 'No existe una sesión de dispositivo activa.' using errcode='42501';
  end if;

  delete from public.app_push_tokens
  where user_id=v_user_id and app_device_session_id=v_app_session_id;

  insert into public.app_push_tokens(user_id,app_device_session_id,token,platform)
  values(v_user_id,v_app_session_id,p_token,'android')
  on conflict(token) do update set
    user_id=excluded.user_id,
    app_device_session_id=excluded.app_device_session_id,
    platform='android',
    updated_at=now();
  return true;
end;
$function$;

create or replace function public.unregister_my_push_token(p_token text)
returns boolean
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_user_id uuid := auth.uid();
  v_auth_session_id uuid := nullif(auth.jwt() ->> 'session_id','')::uuid;
begin
  if v_user_id is null or not private.has_active_device_session() then
    raise exception 'No autorizado para revocar notificaciones push.' using errcode='42501';
  end if;
  delete from public.app_push_tokens t
  using public.app_device_sessions ds
  where t.token=p_token and t.user_id=v_user_id
    and ds.session_id=t.app_device_session_id
    and ds.user_id=v_user_id and ds.auth_session_id=v_auth_session_id;
  return found;
end;
$function$;

create or replace function public.get_active_push_tokens_for_notification(p_user_id uuid)
returns table(token text)
language sql
stable
security definer
set search_path = ''
as $function$
  select t.token
  from public.app_push_tokens t
  join public.app_device_sessions ds on ds.session_id=t.app_device_session_id
  join public.user_access ua on ua.user_id=t.user_id
  where t.user_id=p_user_id
    and ds.revoked_at is null
    and ds.authorization_version=ua.authorization_version
    and ua.status='approved';
$function$;

revoke all on function public.register_my_push_token(text) from public,anon;
revoke all on function public.unregister_my_push_token(text) from public,anon;
revoke all on function public.get_active_push_tokens_for_notification(uuid) from public,anon,authenticated;
grant execute on function public.register_my_push_token(text) to authenticated;
grant execute on function public.unregister_my_push_token(text) to authenticated;
grant execute on function public.get_active_push_tokens_for_notification(uuid) to service_role;
