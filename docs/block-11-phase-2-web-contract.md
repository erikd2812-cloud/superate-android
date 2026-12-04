# Bloque 11 — Fase 2: contrato de Supérate Web para Android

## Base de trabajo y seguridad

- Repositorio Android: `erikd2812-cloud/superate-android`.
- Rama aislada: `integration/block-11-phase-2-web-contract`.
- Punto de partida: commit `23fadef806e73c2873aba7dfe6acd1f349c82f42` (rama de trabajo del PR #30).
- Repositorio Web: `erikd2812-cloud/superate-web`.
- Referencia Web inspeccionada: merge commit `9cb767cbc5d22591595ee05d21e65f338eeec2e3` del PR #11, cuya base es `cloudflare-migration`.
- Proyecto Supabase oficial Web: `stzziwphennkzqhsenlo`.
- Proyecto Supabase DEV Android: `fhmnovnowavuzcieulkq`.

No se ha cambiado el repositorio Web, el proyecto Supabase oficial, sus datos, migraciones, funciones ni configuración. Android sigue configurado para DEV. No se debe cambiar a producción antes de la fase 6 y de la autorización correspondiente.

## Contratos oficiales comprobados

### Autenticación y cuentas
- La autenticación es Supabase Auth.
- El login por nombre de usuario usa Edge Function `username-login`.
- La función oficial verifica `user_access.status = approved` antes de emitir tokens.
- La tabla oficial `user_access` contiene el estado de acceso, nombre de usuario, datos de registro y vínculo con `auth.users`.
- El registro Web requiere nombre privado, nombre público, username, correo, fecha de nacimiento, código de país, teléfono y contraseña.
- La aprobación se realiza con RPC `review_user_access(p_user_id, p_status)`.
- La APK no debe depender de RPC de registro de dispositivos, control de permisos o lease offline que existan únicamente en el backend DEV.

### Catálogo y solicitudes
- Tablas oficiales identificadas: `specialties`, `specialty_prerequisites`, `specialty_requests`.
- Envío oficial: RPC `submit_specialty_request(p_specialty_id)`.
- La base de datos valida cuenta aprobada, duplicados y todos los prerrequisitos.
- El estado `approved` en `specialty_requests` representa la especialidad completada/acreditada en el modelo Web.
- La APK no debe crear ni consultar una tabla paralela de acreditaciones como fuente de verdad.
- Los niveles no forman parte del modelo funcional de la APK.

### Chat
- El contrato oficial usa tablas `community_messages` y `community_message_reactions`, además de las tablas auxiliares de lectura y restricciones.
- RPC oficiales confirmados: `community_send_message`, `community_edit_message`, `community_delete_message`, `community_toggle_reaction`, `community_pin_message`, `community_set_user_restriction`, `community_get_members`, `community_mark_chat_read`, `community_get_unread_count`.
- La APK debe abandonar su contrato DEV `chat_*` y usar el contrato `community_*` sin introducir avatares ni fotografías en el chat.

### Fotografías
- Bucket oficial: `profile-photos`, privado.
- Objeto esperado: `{user_id}/avatar`.
- Límite del bucket: 3 MiB.
- La política oficial controla el cambio cada 30 días para usuarios y permite la gestión administrativa.
- La APK debe respetar el límite y las políticas del servidor; no debe usar una Edge Function exclusiva de DEV como autoridad.

## Cambios realizados en esta fase

- Se creó esta rama de integración aislada sobre el estado actual de Android.
- Se añadió `SupabaseWebContract.kt` como catálogo central de nombres oficiales verificados y límites de fotografías.
- El contrato no cambia el comportamiento de la aplicación ni realiza llamadas de red. Sirve como única referencia para adaptar los servicios de forma controlada.
- No se ejecutaron operaciones contra producción ni se modificó Supérate Web.

## Trabajo pendiente de la Fase 2

1. Adaptar autenticación Android al flujo oficial, incluyendo todos los campos obligatorios de registro.
2. Eliminar dependencias de RPC/tablas DEV para sesiones y permisos; conservar controles locales solo donde sean seguros y compatibles.
3. Adaptar el acceso a catálogo, solicitudes y acreditaciones a las tablas/RPC oficiales.
4. Sustituir los servicios `chat_*` por el contrato `community_*`.
5. Adaptar fotografías al bucket privado y al límite oficial de 3 MiB.
6. Identificar funciones Android que no existen en Web y definirlas como locales, no disponibles o pendientes; no crear tablas en producción para sostenerlas.
7. Añadir pruebas de contrato y ejecutar CI en esta rama.

## Regla de cierre

La Fase 2 no se considera terminada por añadir este contrato. Solo se cerrará cuando los adaptadores Android estén implementados, revisados y compilados contra contratos verificados, manteniendo el backend de desarrollo aislado. La integración real con producción y sus pruebas cruzadas corresponden a las fases posteriores.
