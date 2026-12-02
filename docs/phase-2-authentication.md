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
- Supabase registra 23 migraciones aplicadas; el repositorio contiene 8 archivos SQL en `supabase/migrations`. Quedan 15 migraciones aplicadas sin su fuente SQL versionada. No se deben reconstruir a ciegas ni marcar la infraestructura como reproducible hasta recuperar sus definiciones exactas.
- CI incluye `testDebugUnitTest`, `assembleDebug` y `assembleRelease`, además de verificación con `apksigner` cuando la firma está configurada. La ejecución #46783929331 terminó correctamente: pruebas unitarias, builds Debug/Release y verificación de la firma Release completadas; artefactos publicados.
- El job antiguo de generación de claves fue eliminado para evitar regeneraciones accidentales. Los cuatro secretos de firma Android fueron configurados manualmente por el usuario en GitHub Actions. El keystore original y sus contraseñas deben conservarse para futuras actualizaciones.
- Supabase Auth mantiene desactivada la protección de contraseñas filtradas.
- RLS está habilitado en `private.revoked_app_auth_sessions`, sin políticas ni permisos directos para `anon` o `authenticated`. Las funciones internas `SECURITY DEFINER` conservan su acceso privilegiado.

## Estado técnico encontrado al iniciar la fase

- La conexión inicial de registro, login y recuperación ya existe en Android y usa el proyecto DEV exclusivo de la APK.
- La APK restaura automáticamente la sesión al abrirse, renueva el refresh token cuando corresponde y revalida cuenta/dispositivo mediante Auth y RPC `list_device_sessions`. Si no hay red, intenta validar el lease offline local. La compilación Release firmada y la suite unitaria han pasado en CI.
- Se añadió selección explícita de un dispositivo activo para desconectarlo cuando se alcanza el límite. La compilación y pruebas unitarias han pasado; la prueba física se mantiene aplazada.
- La navegación autenticada ya no permite volver a bienvenida mediante el botón de retroceso; exige usar Cerrar sesión.
- El login y la recuperación usan rate limiting persistente en PostgreSQL, con claves hash SHA-256 y límites separados por IP e identificador; ya no dependen de mapas en memoria del Edge Runtime.
- El patrón de username `[a-z0-9_]{3,20}` coincide entre Android y backend.
- La autorización offline tiene el flujo de emisión y validación implementado en la rama. La clave pública definitiva RSA-3072 está fijada en Android y en `issue-offline-lease`. La Edge Function está ACTIVE en DEV, versión 3, con `verify_jwt=true`. El usuario confirmó que guardó `OFFLINE_LEASE_PRIVATE_KEY` en los secretos de Edge Functions del proyecto DEV. La emisión real y la validación extremo a extremo quedan pendientes para la ronda final de pruebas antes de migrar la APK a producción; no se declara operativa hasta entonces.

## Diseño de autorización offline incorporado en código

- El lease dura como máximo siete días y queda firmado con RSA/SHA-256. Su payload canónico vincula `user_id`, `device_id`, `app_session_id`, `issued_at`, `expires_at` y `authorization_version`.
- La Edge Function `issue-offline-lease` requiere JWT válido, confirma la identidad con Supabase Auth y consulta en DEV que la cuenta esté aprobada y que la fila de dispositivo coincida con el `session_id` real del JWT, el identificador de dispositivo, el identificador de sesión de la APK y la versión de autorización vigente.
- El secreto `OFFLINE_LEASE_PRIVATE_KEY` será exclusivo de esta función. No reutiliza `APK_CATALOG_PRIVATE_KEY` ni su par RSA. La clave pública dedicada se fijará en el verificador Android y en la función para comprobar que ambas mitades coinciden.
- El lease y el ancla temporal se guardan cifrados con AES-GCM y Android Keystore.
- Para evitar que atrasar el reloj del teléfono prolongue el permiso, el tiempo offline se calcula con el reloj monotónico `elapsedRealtime` y el contador de arranques. Si el dispositivo se reinicia y no puede demostrarse una referencia temporal confiable, se exige volver a conectarse para renovar el lease. Es una restricción deliberada de seguridad.
- La APK solo usa el lease para recuperar el estado local. Las operaciones que requieren autorización del servidor no deben ejecutarse basándose únicamente en un lease offline.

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

1. La firma Release ya fue validada en CI y los cuatro secretos de firma están configurados.
2. La clave pública RSA-3072 está incorporada en Android y `issue-offline-lease`; la Edge Function `issue-offline-lease` está ACTIVE en DEV, versión 3, con `verify_jwt=true`.
3. El usuario confirmó que el secreto `OFFLINE_LEASE_PRIVATE_KEY` está guardado en Supabase DEV. La emisión real y la validación extremo a extremo quedan reservadas para las pruebas finales.
4. Recuperar las 15 migraciones SQL históricas aplicadas en DEV pero sin fuente versionada. No reconstruirlas a ciegas.
5. Activar la protección de contraseñas filtradas en Supabase Auth.
6. Las pruebas de integración y las pruebas físicas en Android se realizarán únicamente al final, antes de la migración completa a producción, según decisión del usuario.


## Endurecimiento RLS de tablas auxiliares — 1 de diciembre de 2026

En el proyecto DEV se auditaron 11 tablas públicas auxiliares (chat, insignias comunitarias, metadatos de fotografías y tablas históricas de importación). Todas tenían RLS habilitado pero carecían de políticas; además, los roles API `anon` y `authenticated` conservaban privilegios directos CRUD. La ausencia de políticas impedía el acceso normal a filas, pero los grants eran excesivos y constituían una configuración latente de riesgo.

Se aplicó la migración `20261201223000_harden_unpolicied_public_tables.sql`: revoca los privilegios directos de esos dos roles sobre las 11 tablas y revoca los privilegios predeterminados de tablas para futuras tablas creadas por `postgres`. La verificación confirmó que RLS sigue habilitado, que los roles API no tienen CRUD y que `postgres`/ `service_role` conservan acceso. No se crearon políticas genéricas ni se modificó Storage.

Los datos de staging/importación permanecen intactos (510 y 470 filas). Las tablas de chat y fotos aún requieren políticas específicas antes de habilitar acceso desde la APK. El propietario `supabase_admin` conserva sus privilegios predeterminados de tabla porque la conexión disponible no tiene membresía para alterarlos; queda como pendiente administrativo independiente.
