-- Make retrying a message send safe when the client loses the response.
alter table public.community_messages
  add column if not exists client_request_id uuid;

create unique index if not exists community_messages_author_client_request_uidx
  on public.community_messages(author_user_id, client_request_id)
  where client_request_id is not null;

drop function if exists public.chat_send_message(text,bigint);

create or replace function public.chat_send_message(
  p_body text,
  p_reply_to_id bigint default null,
  p_client_request_id uuid default null
) returns bigint
language plpgsql
volatile
security definer
set search_path = ''
as $function$
declare
  v_uid uuid := auth.uid();
  v_username text;
  v_role text;
  v_id bigint;
begin
  if v_uid is null or not private.has_active_device_session() then
    raise exception 'CHAT_SESSION_REQUIRED' using errcode = '42501';
  end if;
  select ua.username, ua.admin_role into v_username, v_role
  from public.user_access ua
  where ua.user_id = v_uid and ua.status = 'approved';
  if not found then raise exception 'CHAT_ACCOUNT_NOT_APPROVED' using errcode = '42501'; end if;

  if p_client_request_id is not null then
    select m.id into v_id
    from public.community_messages m
    where m.author_user_id = v_uid and m.client_request_id = p_client_request_id;
    if found then return v_id; end if;
  end if;

  if exists (select 1 from public.community_chat_restrictions r
             where r.user_id = v_uid
               and (r.blocked_at is not null or r.muted_until > pg_catalog.now())) then
    raise exception 'CHAT_SENDING_RESTRICTED' using errcode = '42501';
  end if;
  if p_body is null or pg_catalog.length(pg_catalog.btrim(p_body)) = 0
     or pg_catalog.length(pg_catalog.btrim(p_body)) > 2000 then
    raise exception 'CHAT_INVALID_MESSAGE' using errcode = '22023';
  end if;
  if p_reply_to_id is not null and not exists (
    select 1 from public.community_messages m
    where m.id = p_reply_to_id and m.deleted_at is null
  ) then
    raise exception 'CHAT_REPLY_TARGET_NOT_FOUND' using errcode = '22023';
  end if;

  insert into public.community_messages(
    author_user_id, author_username, author_is_admin, body, reply_to_id, client_request_id
  ) values (
    v_uid, v_username, v_role = 'PRIMARY_ADMIN',
    pg_catalog.btrim(p_body), p_reply_to_id, p_client_request_id
  )
  on conflict (author_user_id, client_request_id)
    where client_request_id is not null
    do nothing
  returning id into v_id;

  if v_id is null and p_client_request_id is not null then
    select m.id into v_id
    from public.community_messages m
    where m.author_user_id = v_uid and m.client_request_id = p_client_request_id;
  end if;

  if v_id is null then
    raise exception 'CHAT_SEND_FAILED' using errcode = '40001';
  end if;
  return v_id;
end;
$function$;

revoke all on function public.chat_send_message(text,bigint,uuid) from public, anon;
grant execute on function public.chat_send_message(text,bigint,uuid) to authenticated;
