-- Add a dedicated permission area for the approved "Errores y sugerencias" module.
alter table public.admin_role_permissions
  drop constraint admin_role_permissions_area_check;
alter table public.admin_role_permissions
  add constraint admin_role_permissions_area_check
  check (area in (
    'USERS','REGISTRATIONS','SPECIALTIES','ACCREDITATIONS','CHAT',
    'COMMUNICATIONS','NOTIFICATIONS','SESSIONS','REPORTS','RESOURCES',
    'AUDIT','FEEDBACK'
  ));

alter table public.admin_permission_overrides
  drop constraint admin_permission_overrides_area_check;
alter table public.admin_permission_overrides
  add constraint admin_permission_overrides_area_check
  check (area in (
    'USERS','REGISTRATIONS','SPECIALTIES','ACCREDITATIONS','CHAT',
    'COMMUNICATIONS','NOTIFICATIONS','SESSIONS','REPORTS','RESOURCES',
    'AUDIT','FEEDBACK'
  ));

insert into public.admin_role_permissions(role, area, permission_level)
values
  ('OPERATIONS_ADMIN','FEEDBACK','ADMINISTER'),
  ('PRIMARY_ADMIN','FEEDBACK','ADMINISTER')
on conflict (role, area) do update
set permission_level = excluded.permission_level;

-- Extend both server-side allowlists without weakening their existing checks.
do $$
declare
  v_definition text;
  v_updated text;
begin
  v_definition := pg_get_functiondef('private.has_app_permission(text,text)'::regprocedure);
  v_updated := replace(
    v_definition,
    '''RESOURCES'',''AUDIT''',
    '''RESOURCES'',''AUDIT'',''FEEDBACK'''
  );
  if v_updated = v_definition then
    raise exception 'Could not extend private.has_app_permission area allowlist';
  end if;
  execute v_updated;

  v_definition := pg_get_functiondef('public.set_admin_permission_override(uuid,text,text,text)'::regprocedure);
  v_updated := replace(
    v_definition,
    '''RESOURCES'',''AUDIT''',
    '''RESOURCES'',''AUDIT'',''FEEDBACK'''
  );
  if v_updated = v_definition then
    raise exception 'Could not extend set_admin_permission_override area allowlist';
  end if;
  execute v_updated;
end;
$$;
