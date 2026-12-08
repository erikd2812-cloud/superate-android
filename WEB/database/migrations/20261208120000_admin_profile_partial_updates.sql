create or replace function public.admin_update_user_profile_complete(
  p_actor_user_id uuid,
  p_target_user_id uuid,
  p_username text,
  p_email text,
  p_full_name text,
  p_public_name text,
  p_birth_date date,
  p_country_code text,
  p_phone_number text
)
returns void
language plpgsql
security definer
set search_path to ''
as $function$
declare
  v_before jsonb;
  v_after jsonb;
  v_username text := lower(trim(coalesce(p_username,'')));
  v_email text := lower(trim(coalesce(p_email,'')));
  v_full_name text := nullif(trim(coalesce(p_full_name,'')),'');
  v_public_name text := nullif(trim(coalesce(p_public_name,'')),'');
  v_country text := nullif(trim(coalesce(p_country_code,'')),'');
  v_phone text := nullif(trim(coalesce(p_phone_number,'')),'');
begin
  if not exists (
    select 1 from public.user_access
    where user_id=p_actor_user_id and status='approved' and admin_role='PRIMARY_ADMIN'
  ) then
    raise exception 'Solo el administrador principal puede editar perfiles.' using errcode='42501';
  end if;
  if p_target_user_id is null then
    raise exception 'Usuario no válido.' using errcode='22023';
  end if;
  if v_username !~ '^[a-z0-9_]{3,20}$' then
    raise exception 'Nombre de usuario no válido.' using errcode='22023';
  end if;
  if v_email !~ '^[^[:space:]@]+@[^[:space:]@]+[.][^[:space:]@]+$' then
    raise exception 'Correo electrónico no válido.' using errcode='22023';
  end if;
  if v_full_name is not null and (char_length(v_full_name)<2 or char_length(v_full_name)>120) then
    raise exception 'El nombre completo debe tener entre 2 y 120 caracteres, o dejarse vacío.' using errcode='22023';
  end if;
  if v_public_name is not null and (char_length(v_public_name)<2 or char_length(v_public_name)>80) then
    raise exception 'El nombre público debe tener entre 2 y 80 caracteres, o dejarse vacío.' using errcode='22023';
  end if;
  if p_birth_date is not null and p_birth_date > current_date then
    raise exception 'La fecha de nacimiento no puede estar en el futuro.' using errcode='22023';
  end if;
  if v_country is not null and v_country !~ '^\+[0-9]{1,4}$' then
    raise exception 'Código telefónico no válido.' using errcode='22023';
  end if;
  if v_phone is not null and v_phone !~ '^[0-9 ()-]{5,25}$' then
    raise exception 'Número telefónico no válido.' using errcode='22023';
  end if;
  if exists(select 1 from public.user_access where username=v_username and user_id<>p_target_user_id) then
    raise exception 'Ese nombre de usuario ya está en uso.' using errcode='23505';
  end if;
  if exists(select 1 from public.user_access where email=v_email and user_id<>p_target_user_id) then
    raise exception 'Ese correo electrónico ya está en uso.' using errcode='23505';
  end if;

  select jsonb_build_object(
    'username',username,'email',email,'display_name',display_name,'public_name',public_name,
    'birth_date',birth_date,'country_code',country_code,'phone_number',phone_number
  )
  into v_before from public.user_access where user_id=p_target_user_id for update;
  if not found then
    raise exception 'No se encontró el usuario.' using errcode='22023';
  end if;

  update public.user_access
  set username=v_username,email=v_email,display_name=v_full_name,public_name=v_public_name,
      birth_date=p_birth_date,country_code=v_country,phone_number=v_phone,updated_at=now()
  where user_id=p_target_user_id;

  select jsonb_build_object(
    'username',username,'email',email,'display_name',display_name,'public_name',public_name,
    'birth_date',birth_date,'country_code',country_code,'phone_number',phone_number
  )
  into v_after from public.user_access where user_id=p_target_user_id;

  perform private.write_admin_audit_event(
    p_actor_user_id,p_target_user_id,'USER_PROFILE_UPDATED',v_before,v_after,
    'Edición parcial de perfil desde administración'
  );
end;
$function$;