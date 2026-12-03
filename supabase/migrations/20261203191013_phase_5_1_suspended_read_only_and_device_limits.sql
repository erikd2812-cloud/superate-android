-- Allow suspended accounts to authenticate and read their own data without permitting writes.
-- Admin views and all mutations still require an approved active device session.
CREATE OR REPLACE FUNCTION private.get_profile_photo_key(p_target_user_id uuid)
 RETURNS text
 LANGUAGE plpgsql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
  v_actor uuid := auth.uid();
  v_target uuid := coalesce(p_target_user_id, auth.uid());
  v_photo_key text;
begin
  if v_actor is null or v_target is null then
    raise exception 'No existe una sesión de dispositivo autorizada.' using errcode = '42501';
  end if;

  if v_target = v_actor then
    if not private.has_readable_device_session() then
      raise exception 'No existe una sesión de dispositivo autorizada.' using errcode = '42501';
    end if;
  else
    if not private.has_active_device_session()
       or not private.has_app_permission('USERS', 'VIEW') then
      raise exception 'No tienes permiso para ver esta fotografía.' using errcode = '42501';
    end if;
  end if;

  select ua.profile_photo_key into v_photo_key
  from public.user_access ua
  where ua.user_id = v_target;

  if not found then
    raise exception 'No se encontró el usuario.' using errcode = '22023';
  end if;

  return v_photo_key;
end;
$function$;

CREATE OR REPLACE FUNCTION private.has_readable_device_session()
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
  SELECT EXISTS (
    SELECT 1
    FROM public.app_device_sessions ds
    JOIN public.user_access ua ON ua.user_id = ds.user_id
    WHERE ds.user_id = auth.uid()
      AND ds.auth_session_id = NULLIF(auth.jwt() ->> 'session_id', '')::uuid
      AND ds.revoked_at IS NULL
      AND ds.authorization_version = ua.authorization_version
      AND ua.status IN ('approved', 'suspended')
  );
$function$;

CREATE OR REPLACE FUNCTION private.list_device_sessions()
 RETURNS TABLE(session_id uuid, user_id uuid, device_id uuid, device_label text, created_at timestamp with time zone, last_seen_at timestamp with time zone, revoked_at timestamp with time zone, authorization_version bigint)
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
  select ds.session_id, ds.user_id, ds.device_id, ds.device_label,
         ds.created_at, ds.last_seen_at, ds.revoked_at, ds.authorization_version
  from public.app_device_sessions ds
  where ds.user_id = auth.uid()
    and private.has_readable_device_session()
  order by ds.last_seen_at desc;
$function$;

CREATE OR REPLACE FUNCTION private.register_device_session(p_session_id uuid, p_device_id uuid, p_device_label text, p_disconnect_session_id uuid DEFAULT NULL::uuid)
 RETURNS TABLE(session_id uuid, user_id uuid, device_id uuid, device_label text, created_at timestamp with time zone, last_seen_at timestamp with time zone, revoked_at timestamp with time zone, authorization_version bigint)
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
  v_user_id uuid := auth.uid();
  v_status text;
  v_role text;
  v_version bigint;
  v_auth_session_id uuid := nullif(auth.jwt() ->> 'session_id', '')::uuid;
  v_previous_auth_session_id uuid;
  v_disconnected_auth_session_id uuid;
  v_limit integer;
  v_active_count integer;
  v_label text := left(trim(coalesce(p_device_label, 'Android')), 80);
begin
  if v_user_id is null or v_auth_session_id is null then
    raise exception 'Debes iniciar sesión con una sesión válida.' using errcode = '28000';
  end if;
  if exists (
    select 1 from private.revoked_app_auth_sessions ras
    where ras.auth_session_id = v_auth_session_id
  ) then
    raise exception 'DEVICE_SESSION_REVOKED' using errcode = '42501';
  end if;
  if p_session_id is null or p_device_id is null or v_label = '' then
    raise exception 'Datos del dispositivo no válidos.' using errcode = '22023';
  end if;

  select ua.status, ua.admin_role, ua.authorization_version
    into v_status, v_role, v_version
  from public.user_access ua
  where ua.user_id = v_user_id
  for update;

  if not found or v_status not in ('approved', 'suspended') then
    raise exception 'La cuenta no tiene autorización para registrar dispositivos.' using errcode = '42501';
  end if;

  v_limit := case when v_role = 'ADMIN' then 3 else 1 end;

  select ds.auth_session_id into v_previous_auth_session_id
  from public.app_device_sessions ds
  where ds.user_id = v_user_id
    and ds.device_id = p_device_id
    and ds.revoked_at is null
  for update;

  if found then
    if v_previous_auth_session_id <> v_auth_session_id then
      insert into private.revoked_app_auth_sessions(auth_session_id, user_id, reason)
      values (v_previous_auth_session_id, v_user_id, 'replaced_by_new_auth_session')
      on conflict (auth_session_id) do nothing;
    end if;

    update public.app_device_sessions ds
    set auth_session_id = v_auth_session_id,
        last_seen_at = now(),
        device_label = v_label,
        authorization_version = v_version
    where ds.user_id = v_user_id
      and ds.device_id = p_device_id
      and ds.revoked_at is null
    returning ds.session_id into session_id;

    return query
      select ds.session_id, ds.user_id, ds.device_id, ds.device_label,
             ds.created_at, ds.last_seen_at, ds.revoked_at, ds.authorization_version
      from public.app_device_sessions ds
      where ds.session_id = register_device_session.session_id;
    return;
  end if;

  select count(*)::integer into v_active_count
  from public.app_device_sessions ds
  where ds.user_id = v_user_id and ds.revoked_at is null;

  if v_active_count >= v_limit then
    if p_disconnect_session_id is null then
      raise exception 'DEVICE_SESSION_LIMIT_REACHED:%', v_limit using errcode = 'P0001';
    end if;

    update public.app_device_sessions ds
    set revoked_at = now()
    where ds.session_id = p_disconnect_session_id
      and ds.user_id = v_user_id
      and ds.revoked_at is null
    returning ds.auth_session_id into v_disconnected_auth_session_id;

    if not found then
      raise exception 'El dispositivo seleccionado ya no está activo o no pertenece a tu cuenta.' using errcode = '22023';
    end if;

    insert into private.revoked_app_auth_sessions(auth_session_id, user_id, reason)
    values (v_disconnected_auth_session_id, v_user_id, 'disconnected_by_account_owner')
    on conflict (auth_session_id) do nothing;

    if v_active_count - 1 >= v_limit then
      raise exception 'Hay más sesiones activas que el límite permitido; desconecta otro dispositivo.' using errcode = 'P0001';
    end if;
  elsif p_disconnect_session_id is not null then
    raise exception 'No es necesario desconectar otro dispositivo.' using errcode = '22023';
  end if;

  insert into public.app_device_sessions (
    session_id, user_id, device_id, auth_session_id, device_label, authorization_version
  ) values (
    p_session_id, v_user_id, p_device_id, v_auth_session_id, v_label, v_version
  );

  return query
    select ds.session_id, ds.user_id, ds.device_id, ds.device_label,
           ds.created_at, ds.last_seen_at, ds.revoked_at, ds.authorization_version
    from public.app_device_sessions ds
    where ds.session_id = p_session_id;
end;
$function$;

CREATE OR REPLACE FUNCTION private.touch_device_session(p_session_id uuid)
 RETURNS void
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
  v_user_id uuid := auth.uid();
  v_auth_session_id uuid := nullif(auth.jwt() ->> 'session_id', '')::uuid;
  v_version bigint;
begin
  if v_user_id is null or v_auth_session_id is null then
    raise exception 'Debes iniciar sesión.' using errcode = '28000';
  end if;
  if exists (select 1 from private.revoked_app_auth_sessions ras where ras.auth_session_id = v_auth_session_id) then
    raise exception 'DEVICE_SESSION_REVOKED' using errcode = '42501';
  end if;

  select ua.authorization_version into v_version
  from public.user_access ua
  where ua.user_id = v_user_id and ua.status in ('approved', 'suspended');
  if not found then
    raise exception 'La cuenta no está aprobada o tiene acceso restringido.' using errcode = '42501';
  end if;

  update public.app_device_sessions ds
  set last_seen_at = now()
  where ds.session_id = p_session_id
    and ds.user_id = v_user_id
    and ds.auth_session_id = v_auth_session_id
    and ds.revoked_at is null
    and ds.authorization_version = v_version;
  if not found then
    raise exception 'La sesión del dispositivo fue revocada o dejó de estar autorizada.' using errcode = '42501';
  end if;
end;
$function$;

CREATE OR REPLACE FUNCTION public.chat_list_messages(p_before_id bigint DEFAULT NULL::bigint, p_limit integer DEFAULT 40)
 RETURNS jsonb
 LANGUAGE plpgsql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
  v_uid uuid := auth.uid();
  v_messages jsonb;
  v_has_more boolean;
  v_next_cursor bigint;
begin
  if v_uid is null or not private.has_readable_device_session() then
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

CREATE OR REPLACE FUNCTION public.chat_unread_count()
 RETURNS bigint
 LANGUAGE plpgsql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
  v_uid uuid := auth.uid();
  v_last_read timestamptz;
begin
  if v_uid is null or not private.has_readable_device_session() then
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

CREATE OR REPLACE FUNCTION public.count_my_unread_notifications()
 RETURNS integer
 LANGUAGE plpgsql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
  v_user_id uuid := auth.uid();
  v_count integer;
begin
  if v_user_id is null
     or not private.has_readable_device_session()
     or not exists (
       select 1 from public.user_access ua
       where ua.user_id = v_user_id and ua.status in ('approved', 'suspended')
     ) then
    raise exception 'No autorizado para consultar notificaciones.' using errcode = '42501';
  end if;

  select count(*)::integer into v_count
  from public.app_notifications n
  where n.recipient_user_id = v_user_id and n.read_at is null;
  return coalesce(v_count,0);
end;
$function$;

CREATE OR REPLACE FUNCTION public.list_my_notifications(p_limit integer DEFAULT 30, p_before timestamp with time zone DEFAULT NULL::timestamp with time zone)
 RETURNS TABLE(notification_id uuid, notification_type text, title text, body text, target_type text, target_id text, created_at timestamp with time zone, read_at timestamp with time zone)
 LANGUAGE plpgsql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
  v_user_id uuid := auth.uid();
  v_limit integer := greatest(1, least(coalesce(p_limit,30), 100));
begin
  if v_user_id is null
     or not private.has_readable_device_session()
     or not exists (
       select 1 from public.user_access ua
       where ua.user_id = v_user_id and ua.status in ('approved', 'suspended')
     ) then
    raise exception 'No autorizado para consultar notificaciones.' using errcode = '42501';
  end if;

  return query
  select n.id, n.notification_type, n.title, n.body, n.target_type, n.target_id, n.created_at, n.read_at
  from public.app_notifications n
  where n.recipient_user_id = v_user_id
    and (p_before is null or n.created_at < p_before)
  order by n.created_at desc, n.id desc
  limit v_limit;
end;
$function$;

REVOKE ALL ON FUNCTION private.has_readable_device_session() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION private.has_readable_device_session() TO authenticated, service_role;

DROP POLICY IF EXISTS "Users can read their own device sessions" ON public.app_device_sessions;
CREATE POLICY "Users can read their own device sessions"
ON public.app_device_sessions FOR SELECT TO authenticated
USING (user_id = (SELECT auth.uid()) AND (SELECT private.has_readable_device_session()));

DROP POLICY IF EXISTS "Users and permitted admins can read access records" ON public.user_access;
CREATE POLICY "Users and permitted admins can read access records"
ON public.user_access FOR SELECT TO authenticated
USING (
  (user_id = (SELECT auth.uid()) AND (SELECT private.has_readable_device_session()))
  OR (SELECT private.has_app_permission('USERS', 'VIEW'))
);

DROP POLICY IF EXISTS "Users can update their own public profile fields" ON public.user_access;
CREATE POLICY "Users can update their own public profile fields"
ON public.user_access FOR UPDATE TO authenticated
USING (user_id = (SELECT auth.uid()) AND (SELECT private.has_active_device_session()))
WITH CHECK (user_id = (SELECT auth.uid()) AND (SELECT private.has_active_device_session()));

DROP POLICY IF EXISTS "Users and permitted admins can read specialty requests" ON public.specialty_requests;
CREATE POLICY "Users and permitted admins can read specialty requests"
ON public.specialty_requests FOR SELECT TO authenticated
USING (
  (user_id = (SELECT auth.uid()) AND (SELECT private.has_readable_device_session()))
  OR (SELECT private.has_app_permission('ACCREDITATIONS', 'VIEW'))
);

DROP POLICY IF EXISTS "Users and permitted admins can read specialty accreditations" ON public.specialty_accreditations;
CREATE POLICY "Users and permitted admins can read specialty accreditations"
ON public.specialty_accreditations FOR SELECT TO authenticated
USING (
  (user_id = (SELECT auth.uid()) AND (SELECT private.has_readable_device_session()))
  OR (SELECT private.has_app_permission('ACCREDITATIONS', 'VIEW'))
);

DROP POLICY IF EXISTS community_messages_active_members_read ON public.community_messages;
CREATE POLICY community_messages_active_members_read
ON public.community_messages FOR SELECT TO authenticated
USING (
  (SELECT private.has_readable_device_session())
  AND NOT EXISTS (
    SELECT 1 FROM public.community_chat_restrictions r
    WHERE r.user_id = (SELECT auth.uid()) AND r.blocked_at IS NOT NULL
  )
);

DROP POLICY IF EXISTS community_reactions_active_members_read ON public.community_message_reactions;
CREATE POLICY community_reactions_active_members_read
ON public.community_message_reactions FOR SELECT TO authenticated
USING (
  (SELECT private.has_readable_device_session())
  AND NOT EXISTS (
    SELECT 1 FROM public.community_chat_restrictions r
    WHERE r.user_id = (SELECT auth.uid()) AND r.blocked_at IS NOT NULL
  )
);

DROP POLICY IF EXISTS community_chat_restrictions_owner_read ON public.community_chat_restrictions;
CREATE POLICY community_chat_restrictions_owner_read
ON public.community_chat_restrictions FOR SELECT TO authenticated
USING (
  user_id = (SELECT auth.uid())
  AND (SELECT private.has_readable_device_session())
);
