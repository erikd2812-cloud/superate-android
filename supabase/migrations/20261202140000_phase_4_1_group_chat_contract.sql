-- Fase 4.1: safe read access and server-authoritative chat operations.
-- No client-side table writes; all mutations pass through authenticated RPCs.

create index if not exists community_messages_created_id_desc_idx
  on public.community_messages (created_at desc, id desc);
create index if not exists community_message_reactions_message_idx
  on public.community_message_reactions (message_id);
create index if not exists community_user_badges_user_idx
  on public.community_user_badges (user_id);

drop policy if exists community_messages_active_members_read on public.community_messages;
create policy community_messages_active_members_read
  on public.community_messages for select to authenticated
  using (
    private.has_active_device_session()
    and not exists (
      select 1 from public.community_chat_restrictions r
      where r.user_id = auth.uid() and r.blocked_at is not null
    )
  );

drop policy if exists community_reactions_active_members_read on public.community_message_reactions;
create policy community_reactions_active_members_read
  on public.community_message_reactions for select to authenticated
  using (
    private.has_active_device_session()
    and not exists (
      select 1 from public.community_chat_restrictions r
      where r.user_id = auth.uid() and r.blocked_at is not null
    )
  );

drop policy if exists community_badges_active_members_read on public.community_badges;
create policy community_badges_active_members_read
  on public.community_badges for select to authenticated
  using (private.has_active_device_session());

drop policy if exists community_user_badges_active_members_read on public.community_user_badges;
create policy community_user_badges_active_members_read
  on public.community_user_badges for select to authenticated
  using (private.has_active_device_session());

grant select on public.community_messages,
  public.community_message_reactions,
  public.community_badges,
  public.community_user_badges
to authenticated;

revoke all on public.community_messages,
  public.community_message_reactions,
  public.community_chat_reads,
  public.community_chat_restrictions,
  public.community_badges,
  public.community_user_badges
from anon, authenticated;

-- Re-grant only the read surface needed for rendering and Realtime.
grant select on public.community_messages,
  public.community_message_reactions,
  public.community_badges,
  public.community_user_badges
to authenticated;

create or replace function public.chat_list_messages(
  p_before_id bigint default null,
  p_limit integer default 40
) returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $function$
declare
  v_uid uuid := auth.uid();
  v_messages jsonb;
  v_has_more boolean;
  v_next_cursor bigint;
begin
  if v_uid is null or not private.has_active_device_session() then
    raise exception 'CHAT_SESSION_REQUIRED' using errcode = '42501';
  end if;
  if exists (select 1 from public.community_chat_restrictions r
             where r.user_id = v_uid and r.blocked_at is not null) then
    raise exception 'CHAT_ACCESS_BLOCKED' using errcode = '42501';
  end if;
  if p_limit is null or p_limit < 1 or p_limit > 100 then
    raise exception 'CHAT_INVALID_PAGE_SIZE' using errcode = '22023';
  end if;

  with page as (
    select m.*
    from public.community_messages m
    where (p_before_id is null or m.id < p_before_id)
    order by m.id desc
    limit p_limit + 1
  ),
  visible as (
    select * from page order by id desc limit p_limit
  )
  select
    coalesce(
      jsonb_agg(
        jsonb_build_object(
          'id', m.id,
          'author_user_id', m.author_user_id,
          'author_username', m.author_username,
          'author_is_admin', m.author_is_admin,
          'body', m.body,
          'reply_to_id', m.reply_to_id,
          'is_announcement', m.is_announcement,
          'pinned_at', m.pinned_at,
          'created_at', m.created_at,
          'edited_at', m.edited_at,
          'deleted_at', m.deleted_at,
          'deleted_by', m.deleted_by,
          'reactions', (
            select coalesce(jsonb_agg(jsonb_build_object(
              'emoji', x.emoji,
              'count', x.reaction_count,
              'reacted_by_current_user', x.reacted_by_current_user
            ) order by x.emoji), '[]'::jsonb)
            from (
              select r.emoji,
                     count(*)::integer as reaction_count,
                     bool_or(r.user_id = v_uid) as reacted_by_current_user
              from public.community_message_reactions r
              where r.message_id = m.id
              group by r.emoji
            ) x
          ),
          'badges', (
            select coalesce(jsonb_agg(jsonb_build_object(
              'name', b.name, 'color', b.color
            ) order by b.name), '[]'::jsonb)
            from public.community_user_badges ub
            join public.community_badges b on b.id = ub.badge_id
            where ub.user_id = m.author_user_id
          )
        ) order by m.id asc
      ),
      '[]'::jsonb
    ),
    (select count(*) > p_limit from page),
    (select min(id) from visible)
  into v_messages, v_has_more, v_next_cursor
  from visible m;

  return jsonb_build_object(
    'messages', coalesce(v_messages, '[]'::jsonb),
    'has_more', coalesce(v_has_more, false),
    'next_cursor', v_next_cursor
  );
end;
$function$;

create or replace function public.chat_send_message(
  p_body text,
  p_reply_to_id bigint default null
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
    author_user_id, author_username, author_is_admin, body, reply_to_id
  ) values (
    v_uid, v_username, v_role = 'PRIMARY_ADMIN',
    pg_catalog.btrim(p_body), p_reply_to_id
  ) returning id into v_id;
  return v_id;
end;
$function$;

create or replace function public.chat_edit_message(
  p_message_id bigint,
  p_body text
) returns boolean
language plpgsql
volatile
security definer
set search_path = ''
as $function$
declare
  v_uid uuid := auth.uid();
begin
  if v_uid is null or not private.has_active_device_session() then
    raise exception 'CHAT_SESSION_REQUIRED' using errcode = '42501';
  end if;
  if p_body is null or pg_catalog.length(pg_catalog.btrim(p_body)) = 0
     or pg_catalog.length(pg_catalog.btrim(p_body)) > 2000 then
    raise exception 'CHAT_INVALID_MESSAGE' using errcode = '22023';
  end if;
  update public.community_messages
  set body = pg_catalog.btrim(p_body), edited_at = pg_catalog.now()
  where id = p_message_id and author_user_id = v_uid and deleted_at is null;
  return found;
end;
$function$;

create or replace function public.chat_delete_message(p_message_id bigint)
returns boolean
language plpgsql
volatile
security definer
set search_path = ''
as $function$
declare
  v_uid uuid := auth.uid();
begin
  if v_uid is null or not private.has_active_device_session() then
    raise exception 'CHAT_SESSION_REQUIRED' using errcode = '42501';
  end if;
  update public.community_messages
  set body = null, deleted_at = pg_catalog.now(), deleted_by = v_uid
  where id = p_message_id and deleted_at is null
    and (author_user_id = v_uid or private.has_app_permission('CHAT','MANAGE'));
  return found;
end;
$function$;

create or replace function public.chat_toggle_reaction(
  p_message_id bigint,
  p_emoji text
) returns boolean
language plpgsql
volatile
security definer
set search_path = ''
as $function$
declare
  v_uid uuid := auth.uid();
begin
  if v_uid is null or not private.has_active_device_session() then
    raise exception 'CHAT_SESSION_REQUIRED' using errcode = '42501';
  end if;
  if p_emoji not in ('👍','❤️','😂','👏','🔥','🎉','🤔','🙏','😮') then
    raise exception 'CHAT_INVALID_REACTION' using errcode = '22023';
  end if;
  if exists (select 1 from public.community_chat_restrictions r
             where r.user_id = v_uid and r.blocked_at is not null) then
    raise exception 'CHAT_ACCESS_BLOCKED' using errcode = '42501';
  end if;
  if not exists (select 1 from public.community_messages m
                 where m.id = p_message_id and m.deleted_at is null) then
    raise exception 'CHAT_MESSAGE_NOT_FOUND' using errcode = '22023';
  end if;
  delete from public.community_message_reactions
  where message_id = p_message_id and user_id = v_uid and emoji = p_emoji;
  if found then return false; end if;
  insert into public.community_message_reactions(message_id,user_id,emoji)
  values (p_message_id,v_uid,p_emoji);
  return true;
end;
$function$;

create or replace function public.chat_mark_read()
returns timestamptz
language plpgsql
volatile
security definer
set search_path = ''
as $function$
declare
  v_uid uuid := auth.uid();
  v_now timestamptz := pg_catalog.now();
begin
  if v_uid is null or not private.has_active_device_session() then
    raise exception 'CHAT_SESSION_REQUIRED' using errcode = '42501';
  end if;
  if exists (select 1 from public.community_chat_restrictions r
             where r.user_id = v_uid and r.blocked_at is not null) then
    raise exception 'CHAT_ACCESS_BLOCKED' using errcode = '42501';
  end if;
  insert into public.community_chat_reads(user_id,last_read_at)
  values (v_uid,v_now)
  on conflict (user_id) do update set last_read_at = excluded.last_read_at;
  return v_now;
end;
$function$;

create or replace function public.chat_unread_count()
returns bigint
language plpgsql
stable
security definer
set search_path = ''
as $function$
declare
  v_uid uuid := auth.uid();
  v_last_read timestamptz;
begin
  if v_uid is null or not private.has_active_device_session() then
    raise exception 'CHAT_SESSION_REQUIRED' using errcode = '42501';
  end if;
  if exists (select 1 from public.community_chat_restrictions r
             where r.user_id = v_uid and r.blocked_at is not null) then
    return 0;
  end if;
  select cr.last_read_at into v_last_read
  from public.community_chat_reads cr where cr.user_id = v_uid;
  return (
    select count(*) from public.community_messages m
    where m.deleted_at is null and m.author_user_id <> v_uid
      and (v_last_read is null or m.created_at > v_last_read)
  );
end;
$function$;

create or replace function public.chat_set_message_flags(
  p_message_id bigint,
  p_pinned boolean,
  p_announcement boolean
) returns boolean
language plpgsql
volatile
security definer
set search_path = ''
as $function$
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('CHAT','MANAGE') then
    raise exception 'CHAT_MANAGE_PERMISSION_REQUIRED' using errcode = '42501';
  end if;
  update public.community_messages
  set pinned_at = case when coalesce(p_pinned,false) then coalesce(pinned_at,pg_catalog.now()) else null end,
      is_announcement = coalesce(p_announcement,false)
  where id = p_message_id and deleted_at is null;
  return found;
end;
$function$;

create or replace function public.chat_set_restriction(
  p_target_user_id uuid,
  p_muted_until timestamptz default null,
  p_blocked boolean default false,
  p_reason text default null
) returns boolean
language plpgsql
volatile
security definer
set search_path = ''
as $function$
declare
  v_target_role text;
begin
  if auth.uid() is null or not private.has_active_device_session()
     or not private.has_app_permission('CHAT','MANAGE') then
    raise exception 'CHAT_MANAGE_PERMISSION_REQUIRED' using errcode = '42501';
  end if;
  if p_target_user_id is null or p_target_user_id = auth.uid() then
    raise exception 'CHAT_INVALID_MODERATION_TARGET' using errcode = '22023';
  end if;
  select ua.admin_role into v_target_role
  from public.user_access ua
  where ua.user_id = p_target_user_id and ua.status = 'approved';
  if not found or v_target_role = 'PRIMARY_ADMIN' then
    raise exception 'CHAT_INVALID_MODERATION_TARGET' using errcode = '42501';
  end if;
  insert into public.community_chat_restrictions(
    user_id, muted_until, blocked_at, reason, updated_by, updated_at
  ) values (
    p_target_user_id, p_muted_until,
    case when coalesce(p_blocked,false) then pg_catalog.now() else null end,
    nullif(pg_catalog.btrim(coalesce(p_reason,'')),''),
    auth.uid(), pg_catalog.now()
  )
  on conflict (user_id) do update set
    muted_until = excluded.muted_until,
    blocked_at = excluded.blocked_at,
    reason = excluded.reason,
    updated_by = excluded.updated_by,
    updated_at = excluded.updated_at;
  return true;
end;
$function$;

revoke all on function public.chat_list_messages(bigint,integer) from public, anon;
revoke all on function public.chat_send_message(text,bigint) from public, anon;
revoke all on function public.chat_edit_message(bigint,text) from public, anon;
revoke all on function public.chat_delete_message(bigint) from public, anon;
revoke all on function public.chat_toggle_reaction(bigint,text) from public, anon;
revoke all on function public.chat_mark_read() from public, anon;
revoke all on function public.chat_unread_count() from public, anon;
revoke all on function public.chat_set_message_flags(bigint,boolean,boolean) from public, anon;
revoke all on function public.chat_set_restriction(uuid,timestamptz,boolean,text) from public, anon;

grant execute on function public.chat_list_messages(bigint,integer) to authenticated;
grant execute on function public.chat_send_message(text,bigint) to authenticated;
grant execute on function public.chat_edit_message(bigint,text) to authenticated;
grant execute on function public.chat_delete_message(bigint) to authenticated;
grant execute on function public.chat_toggle_reaction(bigint,text) to authenticated;
grant execute on function public.chat_mark_read() to authenticated;
grant execute on function public.chat_unread_count() to authenticated;
grant execute on function public.chat_set_message_flags(bigint,boolean,boolean) to authenticated;
grant execute on function public.chat_set_restriction(uuid,timestamptz,boolean,text) to authenticated;
