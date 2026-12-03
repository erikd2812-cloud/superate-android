-- A muted or blocked member must not bypass the restriction by editing an old post.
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
  if exists (
    select 1 from public.community_chat_restrictions r
    where r.user_id = v_uid
      and (r.blocked_at is not null or r.muted_until > pg_catalog.now())
  ) then
    raise exception 'CHAT_EDITING_RESTRICTED' using errcode = '42501';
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

revoke all on function public.chat_edit_message(bigint,text) from public, anon;
grant execute on function public.chat_edit_message(bigint,text) to authenticated;
