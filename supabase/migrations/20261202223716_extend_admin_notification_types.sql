alter table public.app_notifications
  drop constraint if exists app_notifications_notification_type_check,
  drop constraint if exists app_notifications_target_type_check;

alter table public.app_notifications
  add constraint app_notifications_notification_type_check
  check (notification_type = any(array[
    'specialty_request_approved','specialty_request_rejected','chat_announcement',
    'registration_approved','registration_rejected','account_status_changed','account_reactivated'
  ]::text[]));

alter table public.app_notifications
  add constraint app_notifications_target_type_check
  check (target_type = any(array[
    'specialty_request','chat_message','user_registration','account'
  ]::text[]));
