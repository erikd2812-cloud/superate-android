-- Chat participants can see the community distinctions attached to message authors.
-- Access is limited to approved, non-blocked chat members; no public/anonymous access.
drop policy if exists "Users and administrators can read visible community badges"
  on public.community_badges;
create policy "Approved chat members can read community badges"
  on public.community_badges
  for select to authenticated
  using (
    (select public.is_community_admin())
    or (
      exists (
        select 1 from public.user_access ua
        where ua.user_id = (select auth.uid()) and ua.status = 'approved'
      )
      and not exists (
        select 1 from public.community_chat_restrictions cr
        where cr.user_id = (select auth.uid()) and cr.blocked_at is not null
      )
    )
  );

drop policy if exists "Users and administrators can read visible community assignments"
  on public.community_user_badges;
create policy "Approved chat members can read assigned community badges"
  on public.community_user_badges
  for select to authenticated
  using (
    (select public.is_community_admin())
    or (
      exists (
        select 1 from public.user_access ua
        where ua.user_id = (select auth.uid()) and ua.status = 'approved'
      )
      and not exists (
        select 1 from public.community_chat_restrictions cr
        where cr.user_id = (select auth.uid()) and cr.blocked_at is not null
      )
    )
  );
