-- Permit each authenticated member to read only their own moderation state.
-- The chat message SELECT policy checks this row to hide blocked accounts.
drop policy if exists community_chat_restrictions_owner_read on public.community_chat_restrictions;
create policy community_chat_restrictions_owner_read
  on public.community_chat_restrictions for select to authenticated
  using (user_id = auth.uid() and private.has_active_device_session());
grant select on public.community_chat_restrictions to authenticated;

-- Enable database change events for the two streams consumed by the chat client.
do $publication$
begin
  if not exists (
    select 1 from pg_catalog.pg_publication_tables
    where pubname = 'supabase_realtime'
      and schemaname = 'public'
      and tablename = 'community_messages'
  ) then
    execute 'alter publication supabase_realtime add table public.community_messages';
  end if;
  if not exists (
    select 1 from pg_catalog.pg_publication_tables
    where pubname = 'supabase_realtime'
      and schemaname = 'public'
      and tablename = 'community_message_reactions'
  ) then
    execute 'alter publication supabase_realtime add table public.community_message_reactions';
  end if;
end;
$publication$;
