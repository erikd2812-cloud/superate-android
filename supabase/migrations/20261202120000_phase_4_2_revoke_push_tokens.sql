create or replace function private.cleanup_push_tokens_on_device_revoke()
returns trigger
language plpgsql
security definer
set search_path = ''
as $function$
begin
  if old.revoked_at is null and new.revoked_at is not null then
    delete from public.app_push_tokens
    where app_device_session_id = new.session_id;
  end if;
  return new;
end;
$function$;

drop trigger if exists app_push_tokens_cleanup_revoked_session on public.app_device_sessions;
create trigger app_push_tokens_cleanup_revoked_session
after update of revoked_at on public.app_device_sessions
for each row
when (old.revoked_at is null and new.revoked_at is not null)
execute function private.cleanup_push_tokens_on_device_revoke();

revoke all on function private.cleanup_push_tokens_on_device_revoke() from public,anon,authenticated;
