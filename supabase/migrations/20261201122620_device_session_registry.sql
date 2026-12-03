-- Server-authoritative device session registry for the native APK.
-- Device admission is serialized on the user's access row to avoid concurrent limit bypasses.

create table public.app_device_sessions (
  session_id uuid primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  device_id uuid not null,
  auth_session_id uuid not null,
  device_label text not null default 'Android',
  created_at timestamptz not null default now(),
  last_seen_at timestamptz not null default now(),
  revoked_at timestamptz,
  authorization_version bigint not null check (authorization_version > 0),
  check (char_length(device_label) between 1 and 80)
);

create unique index app_device_sessions_auth_session_active_idx
  on public.app_device_sessions(auth_session_id)
  where revoked_at is null;
create index app_device_sessions_user_active_idx
  on public.app_device_sessions(user_id, last_seen_at desc)
  where revoked_at is null;
create unique index app_device_sessions_one_active_device_idx
  on public.app_device_sessions(user_id, device_id)
  where revoked_at is null;

alter table public.app_device_sessions enable row level security;
revoke all on public.app_device_sessions from public, anon;
grant select on public.app_device_sessions to authenticated;

create policy "Users can read their own device sessions"
on public.app_device_sessions for select to authenticated
using (user_id = (select auth.uid()));


-- Bind every active app session to the Supabase Auth session_id claim. Revoking a
-- device removes this binding, so its still-unexpired JWT can no longer pass RLS
-- or protected-table write triggers.
create or replace function private.has_active_device_session()
returns boolean
language sql
stable
security definer
set search_path = ''
as $function$
  select exists (
    select 1
    from public.app_device_sessions ds
    join public.user_access ua on ua.user_id = ds.user_id
    where ds.user_id = auth.uid()
      and ds.auth_session_id = nullif(auth.jwt() ->> 'session_id', '')::uuid
      and ds.revoked_at is null
      and ds.authorization_version = ua.authorization_version
      and ua.status = 'approved'
  );
$function$;

create or replace function private.enforce_active_device_session()
returns trigger
language plpgsql
security definer
set search_path = ''
as $function$
begin
  if auth.uid() is not null and not private.has_active_device_session() then
    raise exception 'La sesión de este dispositivo fue revocada o no está registrada.' using errcode = '42501';
  end if;
  if tg_op = 'DELETE' then
    return old;
  end if;
  return new;
end;
$function$;

revoke all on function private.has_active_device_session() from public, anon;
grant execute on function private.has_active_device_session() to authenticated;

do $block$
declare
  v_table record;
begin
  for v_table in
    select c.relname
    from pg_class c
    join pg_namespace n on n.oid = c.relnamespace
    where n.nspname = 'public'
      and c.relkind in ('r','p')
      and c.relrowsecurity
  loop
    execute format(
      'create policy app_require_active_device_session on public.%I as restrictive for all to authenticated using (private.has_active_device_session()) with check (private.has_active_device_session())',
      v_table.relname
    );
  end loop;

  for v_table in
    select c.relname
    from pg_class c
    join pg_namespace n on n.oid = c.relnamespace
    where n.nspname = 'public'
      and c.relkind in ('r','p')
      and c.relname <> 'app_device_sessions'
  loop
    execute format(
      'create trigger app_require_active_device_session before insert or update or delete on public.%I for each row execute function private.enforce_active_device_session()',
      v_table.relname
    );
  end loop;
end;
$block$;

create or replace function private.register_device_session(
  p_session_id uuid,
  p_device_id uuid,
  p_device_label text,
  p_disconnect_session_id uuid default null
)
returns table (
  session_id uuid,
  user_id uuid,
  device_id uuid,
  device_label text,
  created_at timestamptz,
  last_seen_at timestamptz,
  revoked_at timestamptz,
  authorization_version bigint
)
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_user_id uuid := auth.uid();
  v_status text;
  v_role text;
  v_version bigint;
  v_auth_session_id uuid := nullif(auth.jwt() ->> 'session_id', '')::uuid;
  v_limit integer;
  v_active_count integer;
  v_label text := left(trim(coalesce(p_device_label, 'Android')), 80);
begin
  if v_user_id is null then
    raise exception 'Debes iniciar sesión.' using errcode = '28000';
  end if;
  if v_auth_session_id is null then
    raise exception 'La sesión de autenticación no contiene un identificador válido.' using errcode = '28000';
  end if;
  if p_session_id is null or p_device_id is null or v_label = '' then
    raise exception 'Datos del dispositivo no válidos.' using errcode = '22023';
  end if;

  select ua.status, ua.admin_role, ua.authorization_version
    into v_status, v_role, v_version
  from public.user_access ua
  where ua.user_id = v_user_id
  for update;

  if not found or v_status <> 'approved' then
    raise exception 'La cuenta no tiene autorización para registrar dispositivos.' using errcode = '42501';
  end if;

  v_limit := case when v_role = 'USER' then 1 else 3 end;

  -- Reopening the same installation refreshes its existing session row.
  update public.app_device_sessions ds
  set last_seen_at = now(),
      auth_session_id = v_auth_session_id,
      device_label = v_label,
      authorization_version = v_version
  where ds.user_id = v_user_id
    and ds.device_id = p_device_id
    and ds.revoked_at is null
  returning ds.session_id into session_id;

  if found then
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
      and ds.revoked_at is null;

    if not found then
      raise exception 'El dispositivo seleccionado ya no está activo o no pertenece a tu cuenta.' using errcode = '22023';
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

create or replace function private.touch_device_session(p_session_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_user_id uuid := auth.uid();
  v_version bigint;
begin
  if v_user_id is null then
    raise exception 'Debes iniciar sesión.' using errcode = '28000';
  end if;
  select ua.authorization_version into v_version
  from public.user_access ua
  where ua.user_id = v_user_id and ua.status = 'approved';
  if not found then
    raise exception 'La cuenta no está aprobada o tiene acceso restringido.' using errcode = '42501';
  end if;

  update public.app_device_sessions ds
  set last_seen_at = now()
  where ds.session_id = p_session_id
    and ds.user_id = v_user_id
    and ds.revoked_at is null
    and ds.authorization_version = v_version;
  if not found then
    raise exception 'La sesión del dispositivo fue revocada o dejó de estar autorizada.' using errcode = '42501';
  end if;
end;
$function$;

create or replace function private.revoke_device_session(p_session_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $function$
begin
  if auth.uid() is null then
    raise exception 'Debes iniciar sesión.' using errcode = '28000';
  end if;
  update public.app_device_sessions ds
  set revoked_at = coalesce(ds.revoked_at, now())
  where ds.session_id = p_session_id
    and ds.user_id = auth.uid();
  if not found then
    raise exception 'No se encontró la sesión del dispositivo.' using errcode = '22023';
  end if;
end;
$function$;

create or replace function private.list_device_sessions()
returns table (
  session_id uuid,
  user_id uuid,
  device_id uuid,
  device_label text,
  created_at timestamptz,
  last_seen_at timestamptz,
  revoked_at timestamptz,
  authorization_version bigint
)
language sql
stable
security definer
set search_path = ''
as $function$
  select ds.session_id, ds.user_id, ds.device_id, ds.device_label,
         ds.created_at, ds.last_seen_at, ds.revoked_at, ds.authorization_version
  from public.app_device_sessions ds
  where ds.user_id = auth.uid()
  order by ds.last_seen_at desc;
$function$;

revoke all on function private.register_device_session(uuid,uuid,text,uuid) from public, anon;
revoke all on function private.touch_device_session(uuid) from public, anon;
revoke all on function private.revoke_device_session(uuid) from public, anon;
revoke all on function private.list_device_sessions() from public, anon;
grant usage on schema private to authenticated;
grant execute on function private.register_device_session(uuid,uuid,text,uuid) to authenticated;
grant execute on function private.touch_device_session(uuid) to authenticated;
grant execute on function private.revoke_device_session(uuid) to authenticated;
grant execute on function private.list_device_sessions() to authenticated;

create or replace function public.register_device_session(
  p_session_id uuid, p_device_id uuid, p_device_label text, p_disconnect_session_id uuid default null
)
returns table (
  session_id uuid, user_id uuid, device_id uuid, device_label text,
  created_at timestamptz, last_seen_at timestamptz, revoked_at timestamptz,
  authorization_version bigint
)
language sql
security invoker
set search_path = ''
as $$ select * from private.register_device_session($1,$2,$3,$4) $$;

create or replace function public.touch_device_session(p_session_id uuid)
returns void language sql security invoker set search_path = ''
as $$ select private.touch_device_session($1) $$;

create or replace function public.revoke_device_session(p_session_id uuid)
returns void language sql security invoker set search_path = ''
as $$ select private.revoke_device_session($1) $$;

create or replace function public.list_device_sessions()
returns table (
  session_id uuid, user_id uuid, device_id uuid, device_label text,
  created_at timestamptz, last_seen_at timestamptz, revoked_at timestamptz,
  authorization_version bigint
)
language sql
security invoker
set search_path = ''
as $$ select * from private.list_device_sessions() $$;

revoke all on function public.register_device_session(uuid,uuid,text,uuid) from public, anon;
revoke all on function public.touch_device_session(uuid) from public, anon;
revoke all on function public.revoke_device_session(uuid) from public, anon;
revoke all on function public.list_device_sessions() from public, anon;
grant execute on function public.register_device_session(uuid,uuid,text,uuid) to authenticated;
grant execute on function public.touch_device_session(uuid) to authenticated;
grant execute on function public.revoke_device_session(uuid) to authenticated;
grant execute on function public.list_device_sessions() to authenticated;
