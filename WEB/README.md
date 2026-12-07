# Supérate Web

Aplicación Web independiente en estructura y ejecución, alojada dentro del repositorio único superate-android.

## Arquitectura

- Todo el código Web vive en WEB/. No se modifican módulos, recursos ni configuración Android.
- React + TypeScript + Vite para la interfaz; Cloudflare Worker como única API.
- El navegador consume rutas same-origin /api/*. No inicializa un cliente Supabase.
- El Worker centraliza autenticación, sesiones de navegador, autorización, validación, PostgREST, RPC, Storage y Realtime.
- Proyecto Supabase de desarrollo: fhmnovnowavuzcieulkq. No se utiliza el proyecto histórico.
- Los tokens Supabase se guardan en una cookie HttpOnly; Secure; SameSite=Lax, cifrada con AES-GCM. No se almacenan en localStorage ni se entregan al código de interfaz.
- Cada navegador registra su propia sesión en app_device_sessions y valida estado de cuenta, autorización y revocación. No se limita la cantidad de sesiones.
- Catálogo: specialties, specialty_categories y specialty_prerequisites. La Web no consulta niveles.
- Insignias: bucket oficial specialty-badges. El Worker sirve los archivos; la Web verifica firma del manifiesto y SHA-256 antes de mostrarlos.
- Fotografías: Edge Function profile-photo, con almacenamiento privado y autorización.
- Chat: RPC existentes y canal Realtime de community_messages / community_message_reactions, proxificado por el Worker. No admite multimedia.

## API

### Autenticación
- POST /api/auth/register: alta de cuenta.
- POST /api/auth/login: reutiliza username-login, registra sesión del navegador y crea cookie cifrada.
- GET /api/auth/session: valida identidad, aprobación, sesión y versión de autorización.
- POST /api/auth/logout: revoca la sesión y cierra Supabase Auth.
- POST /api/auth/recovery: recuperación por usuario o correo, con rate limit y redirección Web.
- POST /api/auth/confirm y POST /api/auth/password: confirmación de correo y actualización de contraseña.
- GET /api/health: estado del Worker y sus secretos.

### Usuario
- GET /api/catalog: catálogo, categorías, prerrequisitos, acreditaciones y manifiesto firmado.
- GET /api/badges/:filename: proxy de insignias oficiales.
- GET /api/requests, GET /api/accreditations, GET /api/account.
- POST /api/rpc: allowlist de RPC; operaciones administrativas solo para PRIMARY_ADMIN.
- GET/POST/DELETE /api/profile/photo: proxy autenticado a la Edge Function de fotografía.
- GET /api/realtime: proxy WebSocket; el Worker inyecta el JWT en el join Phoenix sin exponerlo al navegador.

### Administración
- Directorio de cuentas y registros pendientes mediante /api/admin/users y RLS.
- Revisión de registros y solicitudes, acreditaciones, perfiles, sesiones, chat, comunicados, insignias, informes, auditoría y reportes mediante RPC existentes.
- Las autorizaciones se comprueban también en PostgreSQL. La interfaz no sustituye las reglas de servidor.

## Configuración del Worker

SUPABASE_URL y SUPABASE_ANON_KEY (publishable key) ya están definidas como variables públicas en wrangler.jsonc. Solo faltan dos secrets, que deben añadirse en Cloudflare → Workers & Pages → superate-web-v2 → Settings → Variables and Secrets:

| Nombre | Tipo | Origen |
|---|---|---|
| SUPABASE_SERVICE_ROLE_KEY | Secret | Service-role key del proyecto Supabase indicado. Nunca compartirla ni exponerla al cliente. |
| SESSION_ENCRYPTION_KEY | Secret | Generar una clave criptográficamente aleatoria de 32 bytes. Se acepta hexadecimal de 64 caracteres o base64url que decodifique a 32 bytes. |

No guardar secrets en GitHub, el navegador ni archivos versionados. Mientras falte cualquiera de los dos, /api/health devuelve needs_configuration y la integración no se considera operativa.

Para desarrollo local, usa .dev.vars (excluido por .gitignore) con los mismos nombres.

## Desarrollo y validación

Desde esta carpeta:

    npm install
    npm run dev
    npm run check
    npm run build

## Límites

- Los cambios de esta etapa están en main dentro de WEB/.
- CI Web ejecuta TypeScript y build.
- No se despliega a producción desde esta implementación.
- La migración `phase_2b_admin_operations` está aplicada en el proyecto Supabase de desarrollo. No se modificaron políticas RLS, buckets ni Edge Functions.
- Los dos secrets están configurados en el Worker independiente `superate-web-v2`. La validación integrada contra el Worker y la conexión de despliegue continuo con GitHub siguen pendientes.

## Protección del Worker de producción

El Worker Cloudflare existente `superate-web` está desplegado con el sitio estable Supérate Web 2.0.0.700 y mantiene el 100 % del tráfico. La nueva implementación de `WEB/` está configurada para el Worker independiente `superate-web-v2`; no debe publicarse sobre `superate-web` durante el desarrollo. El corte de producción queda reservado para la autorización expresa y la validación final.

## Redirecciones de correo pendientes

En Supabase → Authentication → URL Configuration, añade como Redirect URLs los callbacks locales y los del host Worker que se use para la Web:
- http://localhost:5173/auth/confirm
- http://localhost:5173/auth/recovery
- https://<host-worker>/auth/confirm
- https://<host-worker>/auth/recovery

Sustituye <host-worker> por el dominio exacto del Worker Web una vez publicado en el entorno de desarrollo. Esta allowlist no se ha cambiado desde la integración.

## Operaciones administrativas que requieren migración pendiente

El archivo WEB/database/migrations/20261207203336_phase_2b_admin_operations.sql prepara tres RPC auditadas que no existen actualmente en Supabase:
- admin_delete_notification: elimina el aviso y todas sus copias de destinatarios con la misma clave de deduplicación.
- admin_assign_community_badge y admin_revoke_community_badge: asignan o retiran distinciones de usuarios.

El SQL corregido está versionado en `WEB/database/migrations/20261207203336_phase_2b_admin_operations.sql` y ya se aplicó como migración `phase_2b_admin_operations`. Mantiene las políticas RLS actuales, exige sesión de dispositivo activa y PRIMARY_ADMIN, y registra cada operación en `private.admin_audit_log`.
