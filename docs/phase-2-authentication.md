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

## Estado técnico auditado — 1 de diciembre de 2026\n\n- Proyecto DEV activo (`superate-apk-dev`, PostgreSQL 17.12).\n- Catálogo: 519 especialidades y 519 códigos únicos; manifiesto: 519 códigos únicos y hashes SHA-256 con formato válido.\n- Supabase registra 21 migraciones aplicadas; el repositorio contiene 6 archivos SQL en `supabase/migrations`. Quedan 15 migraciones aplicadas sin su fuente SQL versionada. No se deben reconstruir a ciegas ni marcar la infraestructura como reproducible hasta recuperar sus definiciones exactas.\n- CI aprobó `testDebugUnitTest` y `assembleDebug` en el commit anterior. La CI se amplía ahora para compilar también `assembleRelease`; el APK Release generado por CI es unsigned y no es distribuible hasta configurar firma segura.\n- Supabase Auth mantiene desactivada la protección de contraseñas filtradas.\n- El asesor de Supabase detecta RLS desactivado en `private.revoked_app_auth_sessions`. Su habilitación requiere revisar el acceso de las funciones `SECURITY DEFINER`; no se cambia automáticamente sin completar esa revisión.\n\n## Estado técnico encontrado al iniciar la fase

- La APK ya contiene pantallas visuales de bienvenida, inicio de sesión, registro y recuperación, pero los botones todavía no llaman a un servicio real.
- Existe validación local de formularios, entidades Room para metadatos de cuenta y sesiones, y una política de límite de dispositivos/sesión offline.
- El backend DEV ya tiene `user_access`, `app_device_sessions`, políticas RLS, registro/revocación de sesiones, revisión administrativa de usuarios y Edge Functions `username-login` y `username-recovery`.
- La función de login actual acepta nombres de usuario con el patrón `[a-z0-9_]{3,20}`; la validación Android se alineará con esa regla y con la restricción SQL existente.
- El backend crea una fila `user_access` en estado `pending` mediante un trigger al crear un usuario de Supabase Auth.
- No se ha comprobado todavía el flujo de registro, aprobación, inicio de sesión, refresh de tokens, límite de dispositivos ni autorización offline de extremo a extremo.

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

La validación física en el teléfono se hará cuando el flujo de cuentas esté suficientemente integrado; posponerla no equivale a aprobarla.

## Progreso de implementación — primera conexión de pantallas

- Las pantallas de registro, inicio de sesión y solicitud de recuperación ya llaman al proyecto Supabase DEV exclusivo de la APK.
- El registro usa Supabase Auth y envía `name`, `public_name` y `username` como metadatos; el trigger existente crea la fila `user_access` en estado `pending`. La solicitud de registro incluye una redirección explícita a `superate://auth?flow=confirmation`; la APK valida el token recibido contra Auth y muestra que el correo quedó confirmado, sin aprobar la cuenta.
- El inicio de sesión usa la Edge Function `username-login`, que solo devuelve tokens cuando la cuenta está aprobada. A continuación, la APK llama a `register_device_session`; si el servidor no autoriza el dispositivo, la APK no conserva los tokens localmente.
- Los tokens y el identificador de sesión se guardan cifrados con AES-GCM y una clave protegida por Android Keystore. La contraseña no se guarda.
- El cierre de sesión exige que el servidor revoque primero la sesión del dispositivo; si la revocación falla, la APK conserva el estado local en lugar de fingir que cerró la sesión.
- La pantalla de recuperación envía la solicitud a `username-recovery`; el manifiesto Android ya declara `superate://auth`, y la app procesa el token del enlace y actualiza la contraseña mediante Supabase Auth.

### Pendiente antes de considerar completa la conexión de cuentas

1. Confirmar en Supabase Auth → URL Configuration que estén incluidas ambas direcciones en Redirect URLs: `superate://auth?flow=recovery` y `superate://auth?flow=confirmation`. La primera se usa para recuperar contraseña y la segunda para confirmar el correo del registro.
2. Implementar renovación del refresh token, restauración segura de sesión al reabrir la APK y revalidación de autorización.
3. Añadir pruebas automatizadas de los contratos HTTP y pruebas de integración para registro pendiente, login aprobado/no aprobado, recuperación, límite de dispositivos y revocación.
4. Ejecutar CI y después validar en el dispositivo físico. No se declara todavía que la integración esté probada de extremo a extremo ni que la Fase 2 esté cerrada.
