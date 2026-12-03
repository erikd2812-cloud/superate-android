create extension if not exists pg_net;

do $block$
begin
  if not exists (
    select 1 from vault.secrets where name='superate_push_webhook_secret'
  ) then
    perform vault.create_secret(
      encode(extensions.gen_random_bytes(32),'hex'),
      'superate_push_webhook_secret',
      'Shared secret for the private notification-to-FCM database trigger',
      null
    );
  end if;
end;
$block$;

create or replace function public.get_push_webhook_secret()
returns text
language sql
stable
security definer
set search_path = ''
as $function$
  select ds.decrypted_secret
  from vault.decrypted_secrets ds
  where ds.name='superate_push_webhook_secret'
  limit 1;
$function$;
revoke all on function public.get_push_webhook_secret() from public,anon,authenticated;
grant execute on function public.get_push_webhook_secret() to service_role;

create or replace function private.dispatch_app_notification_push()
returns trigger
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_secret text;
begin
  select ds.decrypted_secret into v_secret
  from vault.decrypted_secrets ds
  where ds.name='superate_push_webhook_secret'
  limit 1;

  if v_secret is null or v_secret='' then
    return new;
  end if;

  perform net.http_post(
    url := 'https://fhmnovnowavuzcieulkq.supabase.co/functions/v1/dispatch-notification-push',
    headers := jsonb_build_object(
      'Content-Type','application/json',
      'x-push-secret',v_secret
    ),
    body := jsonb_build_object(
      'type','INSERT',
      'table','app_notifications',
      'schema','public',
      'record',to_jsonb(new)
    ),
    timeout_milliseconds := 5000
  );
  return new;
end;
$function$;

drop trigger if exists app_notifications_dispatch_push on public.app_notifications;
create trigger app_notifications_dispatch_push
after insert on public.app_notifications
for each row execute function private.dispatch_app_notification_push();

revoke all on function private.dispatch_app_notification_push() from public,anon,authenticated;
