# Supérate Web

Aplicación Web independiente en ejecución y arquitectura, alojada dentro del repositorio único `superate-android`.

## Arquitectura

- Todo el código Web vive en `WEB/`. No se modifican módulos, recursos ni configuración Android.
- React + TypeScript + Vite para la interfaz; Cloudflare Worker como única API.
- El navegador solo consume rutas same-origin `/api/*`. No importa ni inicializa un cliente Supabase.
- El Worker centraliza autenticación, sesiones de navegador, autorización, validación, consultas PostgREST, RPC, Storage privado y proxy Realtime.
- Supabase del entorno de desarrollo: `fhmnovnowavuzcieulkq`. No se consulta ni modifica el proyecto histórico.
- Las sesiones se guardan en cookie `HttpOnly; Secure; SameSite=Lax`, cifrada AES-GCM con una clave exclusiva del Worker. Los tokens Supabase nunca se guardan en localStorage ni se entregan al código de interfaz.
- Cada sesión Web registra su propio `app_device_sessions` y valida el estado de cuenta, versión de autorización y revocación. No existe límite de sesiones.
- El catálogo se consulta desde `specialties`, `specialty_categories` y `specialty_prerequisites`. La Web no consulta niveles.
- Las insignias se sirven desde el bucket público oficial `specialty-badges`; la Web verifica la firma del manifiesto y el SHA-256 de cada archivo antes de mostrarlo.
- Las fotografías se obtienen exclusivamente mediante la Edge Function `profile-photo`, que aplica autorización y almacenamiento privado.
- Chat: RPC existentes y canal Realtime de `community_messages` / `community_message_reactions`, proxificado por el Worker para no exponer el JWT.
- No se incluyen archivos multimedia en el chat.

## Rutas implementadas

### Autenticación
- `POST /api/auth/register`: alta de cuenta con nombre, usuario, correo y contraseña.
- `POST /api/auth/login`: reutiliza `username-login`, registra la sesión de navegador y establece la cookie cifrada.
- `GET /api/auth/session`: comprueba identidad, aprobación, sesión activa y versión de autorización.
- `POST /api/auth/logout`: revoca la sesión de navegador y cierra la sesión Auth.
- `POST /api/auth/recovery`: recuperación por usuario o correo, con límites de intentos y redirección Web.
- `POST /api/auth/confirm` y `POST /api/auth/password`: confirmación de correo y actualización de contraseña.
- `GET /api/health`: estado de disponibilidad y configuración del Worker.

### Usuario
- `GET /api/catalog`: catálogo, categorías, prerrequisitos, acreditaciones y manifiesto firmado.\n- `GET /api/badges/:filename`: proxy de insignias oficiales, con verificación SHA-256 en la Web.
- `GET /api/requests`, `GET /api/accreditations`, `GET /api/account`.
- `POST /api/rpc`: allowlist de RPC de usuario y RPC administrativas solo para `PRIMARY_ADMIN`.
- `GET/POST/DELETE /api/profile/photo`: proxy autenticado a la Edge Function de fotografía.
- `GET /api/realtime`: proxy WebSocket autenticado; el Worker inyecta el JWT en el join Phoenix sin entregarlo al navegador.

### Administración
- Directorio de cuentas y registros pendientes mediante `/api/admin/users` y RLS.
- Revisión de registros, solicitudes, acreditaciones, perfiles, sesiones, chat, comunicados, informes, auditoría y reportes mediante RPC existentes.
- Las autorizaciones administrativas se verifican también dentro de las funciones PostgreSQL. La interfaz no sustituye esas comprobaciones.

## Configuración obligatoria del Worker

La URL y la publishable key del proyecto de desarrollo están declaradas como variables públicas en `wrangler.jsonc`. Las dos credenciales siguientes deben configurarse como **secrets** en Cloudflare → Workers & Pages → `superate-web` → Settings → Variables and Secrets. No las guardes en GitHub, en el navegador ni en archivos versionados.

| Nombre | Tipo | Origen |
|---|---|---|
| `SUPABASE_URL` | Variable o secret | URL del proyecto de desarrollo Supabase |
| `SUPABASE_ANON_KEY` | Variable o secret | Publishable/anon key del mismo proyecto |
| `SUPABASE_SERVICE_ROLE_KEY` | Secret | Service-role key del mismo proyecto; nunca exponerla al cliente |
| `SESSION_ENCRYPTION_KEY` | Secret | 32 bytes aleatorios codificados en Base64 |

Genera `SESSION_ENCRYPTION_KEY` con `openssl rand -base64 32`; debe ser una clave aleatoria Base64 que al decodificarse produzca exactamente 32 bytes. No reutilices contraseñas ni claves de otros proyectos. No compartas esta clave ni la service-role key en el chat.

Mientras falte cualquiera de los dos secrets, `/api/health` devuelve `needs_configuration` y las rutas de datos no se consideran operativas.

## Desarrollo y validación

Desde esta carpeta:

```bash
npm install
npm run dev
npm run check
npm run build
```

Para desarrollo local, utiliza `.dev.vars` (excluido por `.gitignore`) con los mismos nombres. Nunca lo subas al repositorio.

## Límites de despliegue

- Los cambios de esta fase se guardan en `main`, dentro de `WEB/`.
- El CI Web comprueba TypeScript y el build.
- No se despliega a producción desde esta fase.
- No se aplican migraciones, cambios de RLS, políticas de Storage ni modificaciones de Edge Functions.
- La configuración de secretos en Cloudflare es una acción manual previa a la validación integrada contra el Worker desplegado.
