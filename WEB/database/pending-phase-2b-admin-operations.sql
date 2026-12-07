-- PENDING: this SQL has NOT been applied to Supabase.
-- Apply only after explicit authorization and after a manual database backup.
-- Adds the two admin workflows that do not exist in the current database API:
-- global notification deletion and community distinction assignment/removal.
-- Existing RLS policies remain unchanged; each function requires the active
-- browser/device session and the single PRIMARY_ADMIN account.

create or replace function public.admin_assign_community_badge(
  p_user_id uuid,
  p_badge_id bigint
)
returns void
language plpgsql
security definer
set search_path to ''
as $function$
declare
  v_actor uuid := auth.uid();
  v_actor_role text;
  v_target_role text;
  v_badge record;
begin
  if v_actor is null or not private.has_active_device_session() then
    raise exception 'No existe una sesión administrativa autorizada.' using errcode = '42501';
  end if;

  select ua.admin_role into v_actor_role
  from public.user_access ua
  where ua.user_id = v_actor;

  if v_actor_role is distinct from 'PRIMARY_ADMIN' then
    raise exception 'Solo el administrador principal puede asignar distinciones.' using errcode = '42501';
  end if;

  if p_user_id is null or p_badge_id is null then
    raise exception 'Usuario o distinción no válidos.' using errcode = '22023';
  end if;

  select ua.admin_role into v_target_role
  from public.user_access ua
  where ua.user_id = p_user_id
  for update;

  if not found then
    raise exception 'Usuario no encontrado.' using errcode = 'P0002';
  end if;
  if p_user_id <> v_actor and v_target_role is distinct from 'USER' then
    raise exception 'Solo puedes asignar distinciones a tu cuenta o a usuarios estándar.' using errcode = '42501';
  end if;

  select cb.id, cb.name, cb.color
  into v_badge
  from public.community_badges cb
  where cb.id = p_badge_id;

  if not found then
    raise exception 'Distinción no encontrada.' using errcode = 'P0002';
  end if;

  insert into public.community_user_badges(user_id, badge_id, assigned_by, assigned_at)
  values (p_user_id, p_badge_id, v_actor, now())
  on conflict (user_id, badge_id) do nothing;

  if not found then
    raise exception 'El usuario ya tiene asignada esta distinción.' using errcode = '23505';
  end if;

  perform private.write_admin_audit_event(
    v_actor,
    p_user_id,
    'COMMUNITY_BADGE_ASSIGNED',
    '{}'::jsonb,
    jsonb_build_object('badge_id', v_badge.id, 'badge_name', v_badge.name, 'color', v_badge.color),
    'Distinción asignada desde Supérate Web.'
  );
end;
$function$;

create or replace function public.admin_revoke_community_badge(
  p_user_id uuid,
  p_badge_id bigint
)
returns void
language plpgsql
security definer
set search_path to ''
as $function$
declare
  v_actor uuid := auth.uid();
  v_actor_role text;
  v_target_role text;
  v_before jsonb;
begin
  if v_actor is null or not private.has_active_device_session() then
    raise exception 'No existe una sesión administrativa autorizada.' using errcode = '42501';
  end if;

  select ua.admin_role into v_actor_role
  from public.user_access ua
  where ua.user_id = v_actor;

  if v_actor_role is distinct from 'PRIMARY_ADMIN' then
    raise exception 'Solo el administrador principal puede retirar distinciones.' using errcode = '42501';
  end if;

  select ua.admin_role into v_target_role
  from public.user_access ua
  where ua.user_id = p_user_id
  for update;

  if not found then
    raise exception 'Usuario no encontrado.' using errcode = 'P0002';
  end if;
  if p_user_id <> v_actor and v_target_role is distinct from 'USER' then
    raise exception 'Solo puedes retirar distinciones de tu cuenta o de usuarios estándar.' using errcode = '42501';
  end if;

  delete from public.community_user_badges cub
  where cub.user_id = p_user_id and cub.badge_id = p_badge_id
  returning jsonb_build_object(
    'user_id', cub.user_id,
    'badge_id', cub.badge_id,
    'assigned_by', cub.assigned_by,
    'assigned_at', cub.assigned_at
  ) into v_before;

  if not found then
    raise exception 'La distinción no está asignada a ese usuario.' using errcode = 'P0002';
  end if;

  perform private.write_admin_audit_event(
    v_actor,
    p_user_id,
    'COMMUNITY_BADGE_REVOKED',
    v_before,
    '{}'::jsonb,
    'Distinción retirada desde Supérate Web.'
  );
end;
$function$;

create or replace function public.admin_delete_notification(
  p_notification_id uuid
)
returns integer
language plpgsql
security definer
set search_path to ''
as $function$
declare
  v_actor uuid := auth.uid();
  v_actor_role text;
  v_notification public.app_notifications%rowtype;
  v_before jsonb;
  v_deleted integer := 0;
begin
  if v_actor is null or not private.has_active_device_session() then
    raise exception 'No existe una sesión administrativa autorizada.' using errcode = '42501';
  end if;

  select ua.admin_role into v_actor_role
  from public.user_access ua
  where ua.user_id = v_actor;

  if v_actor_role is distinct from 'PRIMARY_ADMIN' then
    raise exception 'Solo el administrador principal puede eliminar notificaciones.' using errcode = '42501';
  end if;

  select n.* into v_notification
  from public.app_notifications n
  where n.id = p_notification_id
  for update;

  if not found then
    raise exception 'Notificación no encontrada.' using errcode = 'P0002';
  end if;

  if v_notification.dedupe_key is null then
    select jsonb_agg(jsonb_build_object(
      'id', n.id, 'recipient_user_id', n.recipient_user_id,
      'notification_type', n.notification_type, 'title', n.title,
      'target_type', n.target_type, 'target_id', n.target_id
    )) into v_before
    from public.app_notifications n
    where n.id = p_notification_id;

    delete from public.app_notifications n where n.id = p_notification_id;
  else
    select jsonb_agg(jsonb_build_object(
      'id', n.id, 'recipient_user_id', n.recipient_user_id,
      'notification_type', n.notification_type, 'title', n.title,
      'target_type', n.target_type, 'target_id', n.target_id
    )) into v_before
    from public.app_notifications n
    where n.dedupe_key = v_notification.dedupe_key
      and n.notification_type = v_notification.notification_type
      and n.target_type = v_notification.target_type
      and n.target_id = v_notification.target_id;

    delete from public.app_notifications n
    where n.dedupe_key = v_notification.dedupe_key
      and n.notification_type = v_notification.notification_type
      and n.target_type = v_notification.target_type
      and n.target_id = v_notification.target_id;
  end if;

  get diagnostics v_deleted = row_count;

  perform private.write_admin_audit_event(
    v_actor,
    null,
    'NOTIFICATION_DELETED_FOR_ALL',
    coalesce(v_before, '[]'::jsonb),
    jsonb_build_object('deleted_count', v_deleted, 'notification_type', v_notification.notification_type),
    'Notificación eliminada para todos sus destinatarios desde Supérate Web.'
  );

  return v_deleted;
end;
$function$;

revoke all on function public.admin_assign_community_badge(uuid, bigint) from public, anon;
revoke all on function public.admin_revoke_community_badge(uuid, bigint) from public, anon;
revoke all on function public.admin_delete_notification(uuid) from public, anon;

grant execute on function public.admin_assign_community_badge(uuid, bigint) to authenticated;
grant execute on function public.admin_revoke_community_badge(uuid, bigint) to authenticated;
grant execute on function public.admin_delete_notification(uuid) to authenticated;
