# Auditoría de Fase 1 y Fase 2 — 1 de diciembre de 2026

## Alcance y separación

- Proyecto auditado: Supérate APK.
- Repositorio: `erikd2812-cloud/superate-android`.
- Backend DEV exclusivo: `superate-apk-dev` (`fhmnovnowavuzcieulkq`).
- Supérate Web y su proyecto Supabase quedan fuera de este trabajo y no se modificaron.
- PR #8 y PR #9 permanecen abiertos, en borrador y sin fusionar.

## Fase 1 — Catálogo e insignias

### Verificado en DEV / CI
- 519 especialidades y 519 códigos únicos.
- 519 registros de manifiesto con 519 códigos únicos.
- 0 hashes con formato SHA-256 inválido.
- 519 recursos de insignias comprobados por el paso de CI.
- Catálogo local Room, validación de snapshots, manifiesto firmado RSA y verificación de recursos implementados.
- CI anterior aprobó pruebas unitarias y compilación Debug.

### Pendiente técnico
- Corregir la actualización no atómica entre la carpeta de insignias y la transacción Room mediante una estrategia versionada con recuperación tras interrupción.
- Resolver la posible falta de atomicidad entre la actualización de insignias y Room.
- Verificar una ejecución real del endpoint firmado y la correspondencia efectiva de `APK_CATALOG_PRIVATE_KEY` con la clave pública fijada en Android.

## Fase 2 — Cuentas, autenticación y dispositivos

### Implementado en esta rama
- Rate limiting persistente en PostgreSQL para login y recuperación; los Edge Functions ya no dependen de contadores en memoria.
- Login: hasta 8 intentos por IP y 5 por username por minuto; recuperación: hasta 5 por IP y 3 por identificador por minuto. Solo se almacenan hashes SHA-256, no IP ni username en claro.
- Registro Supabase Auth con redirección de confirmación `superate://auth?flow=confirmation`.
- Login por username mediante `username-login`; la aprobación de cuenta se valida en servidor.
- Recuperación por `username-recovery` y deep link de recuperación.
- Tokens almacenados con AES-GCM y clave de Android Keystore.
- Renovación del refresh token cuando el access token está próximo a expirar.
- Restauración al iniciar la APK, revalidando usuario, estado `approved`, dispositivo, sesión y versión de autorización con el servidor.
- En el límite de dispositivos, la pantalla permite elegir explícitamente una sesión para revocar antes de registrar la nueva.
- La pantalla autenticada no ofrece navegación de regreso a bienvenida; el usuario debe cerrar sesión.
- Backend aplica límites de 3 dispositivos estándar y 5 administrativos.
- Las solicitudes de especialidades requieren cuenta aprobada y sesión activa.

### Pendiente técnico
- Completar autorización offline firmada de hasta 7 días. Requiere clave asimétrica dedicada y secreto privado configurado en servidor; no se reutilizará la clave del manifiesto.
- Recuperar y versionar las 15 migraciones SQL aplicadas en DEV que no tienen fuente SQL en el repositorio. No se crearán placeholders ni se reconstruirá el esquema a ciegas.
- Resolver la advertencia RLS de `private.revoked_app_auth_sessions` después de aprobar la política de acceso. Las funciones internas que consultan la tabla son `SECURITY DEFINER` propiedad de `postgres` con `BYPASSRLS`; el acceso directo de `anon` y `authenticated` a la tabla no está concedido.
- Activar la protección de contraseñas filtradas en Supabase Auth desde la configuración de Auth; no hay una acción de configuración disponible mediante la conexión actual.
- Configurar los secretos de firma Android en GitHub Actions para producir APK Release firmado. Sin secretos, CI genera un APK Release sin firmar.

## CI / distribución

- CI ejecuta `testDebugUnitTest`, `assembleDebug` y `assembleRelease`.
- El paso de firma es opcional y solo utiliza secretos de GitHub Actions.
- Artefactos Debug y Release se cargan por separado.
- La variante Release sin firma no es apta para distribución.
- El CI de los cambios recientes debe terminar antes de declarar la compilación validada.

## Aplazado expresamente por el usuario

- Pruebas automatizadas de integración.
- Pruebas físicas en el teléfono.
- No fusionar PR #8 ni PR #9 hasta que el usuario lo autorice expresamente.

## Estado

La Fase 1 está implementada en su núcleo, con validación CI previa; la Fase 2 ha avanzado con restauración de sesión y selección de dispositivo. No se declara cerrada ninguna de las dos fases todavía.


## Auditoría RLS adicional — 1 de diciembre de 2026

Se revisaron en Supabase DEV las 11 tablas públicas siguientes: `community_badges`, `community_chat_reads`, `community_chat_restrictions`, `community_message_reactions`, `community_messages`, `community_user_badges`, `profile_photo_assets`, `profile_photo_metadata`, `specialties_catalog_staging_20261127`, `specialties_import` y `specialty_catalog_reconciliation`.

- Las 11 tenían RLS activado y cero políticas.
- Antes del endurecimiento, `anon` y `authenticated` tenían privilegios CRUD de tabla, aunque la ausencia de políticas RLS impedía el acceso normal a filas.
- Se añadió y aplicó la migración `20261201223000_harden_unpolicied_public_tables.sql`.
- La migración revoca todos los privilegios directos de tabla de `anon` y `authenticated` sobre esas 11 tablas. No crea políticas permisivas.
- Verificación posterior: las 11 mantienen RLS activado; `anon` y `authenticated` ya no tienen SELECT/INSERT/UPDATE/DELETE; `postgres` y `service_role` conservan acceso.
- Los datos de las tablas de importación se conservaron: 510 filas en `specialties_catalog_staging_20261127`, 470 en `specialties_import` y 0 en `specialty_catalog_reconciliation`.
- Se revocaron también los privilegios predeterminados de tablas para `anon` y `authenticated` al crear tablas futuras por el rol `postgres`.
- Pendiente: los privilegios predeterminados equivalentes del propietario `supabase_admin` no se pudieron cambiar con la conexión disponible; PostgreSQL rechazó esa operación por falta de membresía del rol. No se intentó eludir esa restricción.
- Las tablas de chat/fotografías siguen sin políticas de acceso. Antes de habilitar esas funciones en la APK se deben diseñar políticas por usuario/administrador y comprobar su uso previsto. No se modificó el bucket privado `profile-photos` ni sus políticas.
- Esta migración no borra filas ni altera la estructura o interfaz de la aplicación.

La migración incrementa el inventario del repositorio a 9 archivos SQL; DEV pasa de 23 a 24 migraciones aplicadas.
