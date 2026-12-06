-- Community distinctions are private to the assigned account.
-- The primary administrator retains visibility for account administration.
drop policy if exists "Approved chat members can read assigned community badges"
  on public.community_badges;

create policy "Users and administrators can read visible community badges"
  on public.community_badges
  for select
  to authenticated
  using (
    (select public.is_community_admin())
    or exists (
      select 1
      from public.community_user_badges cub
      join public.user_access ua on ua.user_id = cub.user_id
      where cub.badge_id = community_badges.id
        and cub.user_id = (select auth.uid())
        and ua.status = 'approved'
        and not exists (
          select 1
          from public.community_chat_restrictions cr
          where cr.user_id = (select auth.uid())
            and cr.blocked_at is not null
        )
    )
  );

drop policy if exists "Approved chat members can read assigned community badges"
  on public.community_user_badges;

create policy "Users and administrators can read visible community assignments"
  on public.community_user_badges
  for select
  to authenticated
  using (
    (select public.is_community_admin())
    or (
      user_id = (select auth.uid())
      and exists (
        select 1
        from public.user_access ua
        where ua.user_id = (select auth.uid())
          and ua.status = 'approved'
      )
      and not exists (
        select 1
        from public.community_chat_restrictions cr
        where cr.user_id = (select auth.uid())
          and cr.blocked_at is not null
      )
    )
  );
