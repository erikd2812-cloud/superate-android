# Fase 2 — Cuentas y autenticación

## Alcance aprobado

Esta fase implementa el ciclo de vida de las cuentas de Supérate APK sobre el proyecto Supabase DEV exclusivo de la APK (`superate-apk-dev`). No se conecta, modifica ni reutiliza Supérate Web ni su proyecto de producción.

### Reglas de cuenta
- El registro solicita nombre completo, nombre de usuario, correo y contraseña con confirmación.
- El registro crea una solicitud pendiente; nunca concede acceso automáticamente.
- Estados de acceso: `pending`, `approved`, `rejected`, `suspended` y `blocked`.
- Solo una cuenta aprobada puede iniciar una sesión normal.
- El nombre de usuario es el identificador visible de la cuenta en la aplicación; el correo se conserva para verificación y recuperación.
- El usuario inicial administrador se provisiona por un procedimiento controlado. El registro público jamás puede asignar roles administrativos.
- El administrador inicial es la única cuenta con rol administrativo completo. Los demás permisos administrativos se conceden según el sistema de roles/permisos ya definido en DEV.

### Sesiones y dispositivos
- Límite simultáneo: 3 dispositivos por cuenta estándar y 5 para la cuenta administradora.
- Al alcanzar el límite, no se desconecta ningún dispositivo automáticamente. La persona debe elegir explícitamente cuál revocar.
- Las sesiones revocadas, cuentas suspendidas/bloqueadas y cambios de autorización deben impedir nuevas operaciones protegidas.
- La sesión offline usa una autorización firmada por el servidor, vinculada a usuario y dispositivo, con duración máxima de 7 días.
- Sin autorización offline vigente, la app no debe fingir que la cuenta está autenticada ni permitir operaciones protegidas.

### Seguridad y almacenamiento
- Supabase Auth gestiona las credenciales; la APK nunca guarda contraseñas.
- Ninguna clave service-role ni secreto de servidor se incluye en la APK o en Git.
- Los tokens y datos locales de sesión se guardan cifrados; Room usa SQLCipher y la clave de base de datos está protegida por Android Keystore.
- Los permisos y el estado de la cuenta se verifican en el servidor para toda operación protegida.
- Las operaciones offline se encolan localmente y solo se consideran confirmadas después de la aceptación del servidor.
- El cambio de contraseña/correo y la revocación de sesiones deben invalidar o renovar las sesiones conforme a las reglas de seguridad.
- La recuperación se realiza mediante un flujo de correo seguro; las respuestas no revelan si una cuenta existe.
- Los respaldos continúan siendo exclusivamente manuales.

## Estado técnico auditado — 1 de diciembre de 2026

- Proyecto DEV activo (`superate-apk-dev`, PostgreSQL 17.12).
- Catálogo: 519 especialidades y 519 códigos únicos; manifiesto: 519 códigos únicos y hashes SHA-256 con formato válido.
- Supabase registra 22 migraciones aplicadas; el repositorio contiene 7 archivos SQL en `supabase/migrations`. Quedan 15 migraciones aplicadas sin su fuente SQL versionada. No se deben reconstruir a ciegas ni marcar la infraestructura como reproducible hasta recuperar sus definiciones exactas.
- CI aprobó `testDebugUnitTest` y `assembleDebug` antes de estos cambios. La CI ahora compila también `assembleRelease`; puede firmarlo si existen los secretos protegidos `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` y `ANDROID_KEY_PASSWORD`. Sin esos secretos, el APK Release es unsigned y no es distribuible.
- Supabase Auth mantiene desactivada la protección de contraseñas filtradas.
- El asesor de Supabase detecta RLS desactivado en `private.revoked_app_auth_sessions`. Su habilitación requiere revisar el acceso de las funciones `SECURITY DEFINER`; no se cambia automáticamente sin completar esa revisión.

## Estado técnico encontrado al iniciar la fase

- La conexión inicial de registro, login y recuperación ya existe en Android y usa el proyecto DEV exclusivo de la APK.
- Se añadieron restauración de sesión al iniciar la app, renovación del refresh token cuando está próximo a expirar y revalidación de cuenta/dispositivo mediante Auth y RPC `list_device_sessions`. Esto está implementado en código, pero todavía no se ha probado en dispositivo ni con pruebas de integración.
- Se añadió selección explícita de un dispositivo activo para desconectarlo cuando se alcanza el límite. La lógica necesita validación de CI y prueba real.
- La navegación autenticada ya no permite volver a bienvenida mediante el botón de retroceso; exige usar Cerrar sesión.
- El login y la recuperación usan rate limiting persistente en PostgreSQL, con claves hash SHA-256 y límites separados por IP e identificador; ya no dependen de mapas en memoria del Edge Runtime.
- El patrón de username `[a-z0-9_]{3,20}` coincide entre Android y backend.
- La autorización offline firmada de hasta siete días todavía no está integrada de extremo a extremo.

## Entregas de la fase

1. Contrato de autenticación Android ↔ Edge Functions/Supabase Auth.
2. Registro seguro y persistencia de solicitudes pendientes.
3. Inicio de sesión por nombre de usuario y contraseña, sin revelar correos ni estados de otras cuentas.
4. Flujo de recuperación de acceso por correo con deep link seguro.
5. Almacenamiento cifrado de sesión, renovación y cierre de sesión.
6. Registro de dispositivo, límites de 3/5 dispositivos y revocación explícita.
7. Estado de cuenta y autorización offline firmada de hasta 7 días.
8. Pruebas unitarias, de integración y validación posterior en dispositivo.

## Criterios de aceptación

La fase no se cierra hasta demostrar que:
- un registro crea una cuenta pendiente y no permite entrar;
- una cuenta pendiente/rechazada/suspendida/bloqueada no obtiene acceso;
- una cuenta aprobada puede iniciar sesión con nombre de usuario;
- tokens, cierre y renovación funcionan sin exponer secretos;
- los límites de dispositivos y la revocación se aplican en servidor;
- una sesión offline solo se acepta con firma válida, dispositivo correcto, versión de autorización vigente y plazo no superior a 7 días;
- los datos de sesión permanecen protegidos localmente;
- las pruebas automatizadas y de integración pasan.

La validación física en el teléfono queda aplazada por decisión del usuario. Posponerla no equivale a aprobarla.

## Progreso de implementación — primera conexión de pantallas

- Las pantallas de registro, inicio de sesión y solicitud de recuperación ya llaman al proyecto Supabase DEV exclusivo de la APK.
- El registro usa Supabase Auth y envía `name`, `public_name` y `username` como metadatos; el trigger existente crea la fila `user_access` en estado `pending`. La solicitud de registro incluye una redirección explícita a `superate://auth?flow=confirmation`; la APK valida el token recibido contra Auth y muestra que el correo quedó confirmado, sin aprobar la cuenta.
- El inicio de sesión usa la Edge Function `username-login`, que solo devuelve tokens cuando la cuenta está aprobada. A continuación, la APK llama a `register_device_session`; si el servidor no autoriza el dispositivo, la APK no conserva los tokens localmente.
- Los tokens y el identificador de sesión se guardan cifrados con AES-GCM y una clave protegida por Android Keystore. La contraseña no se guarda.
- El cierre de sesión exige que el servidor revoque primero la sesión del dispositivo; si la revocación falla, la APK conserva el estado local en lugar de fingir que cerró la sesión.
- La pantalla de recuperación envía la solicitud a `username-recovery`; el manifiesto Android ya declara `superate://auth`, y la app procesa el token del enlace y actualiza la contraseña mediante Supabase Auth.

### Pendiente antes de considerar completa la conexión de cuentas

1. Resolver la actualización no atómica entre carpeta de insignias y Room con una estrategia versionada recuperable tras interrupciones.
2. Completar la autorización offline firmada: generar una clave asimétrica dedicada, guardar su clave privada como secreto de servidor, emitir el lease vinculado a usuario/dispositivo/versión de autorización y verificarlo en Android. No se reutilizará la clave de firma del catálogo.
3. Recuperar las 15 migraciones SQL que están aplicadas en DEV pero no tienen fuente versionada en el repositorio. No se crearán archivos ficticios ni se reconstruirá el esquema a ciegas.
4. Revisar y resolver la advertencia RLS de `private.revoked_app_auth_sessions`; la remediación requiere confirmar el diseño de políticas y el acceso de las funciones privilegiadas.
4. Activar la protección de contraseñas filtradas en Supabase Auth. Esta opción no está expuesta por las herramientas conectadas y requiere configuración en el panel.
5. Configurar los cuatro secretos de firma Android en GitHub Actions si se desea generar un APK Release firmado. Sin ellos, el artefacto Release seguirá siendo unsigned.
6. Las pruebas automatizadas de integración quedan pospuestas expresamente. Las pruebas físicas en el teléfono también quedan pospuestas por decisión del usuario.
