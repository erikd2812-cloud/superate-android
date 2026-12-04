# Bloque 11 — Fase 2: adaptación Android al contrato de Supérate Web

## Base de trabajo y seguridad

- Repositorio Android: `erikd2812-cloud/superate-android`.
- Rama aislada: `integration/block-11-phase-2-web-contract`.
- Base de trabajo: `23fadef806e73c2873aba7dfe6acd1f349c82f42`.
- Repositorio Web: `erikd2812-cloud/superate-web`.
- Referencia Web: merge commit `9cb767cbc5d22591595ee05d21e65f338eeec2e3` de `cloudflare-migration`.
- Proyecto Supabase oficial Web: `stzziwphennkzqhsenlo`.
- Proyecto Supabase DEV Android: `fhmnovnowavuzcieulkq`.

No se ha cambiado el repositorio Web, el proyecto Supabase oficial, sus datos, migraciones, funciones ni configuración. Android continúa configurado exclusivamente para DEV. No se debe cambiar a producción antes de la fase 6 y de la autorización correspondiente. El PR #31 sigue en borrador y no debe fusionarse todavía.

## Contratos oficiales verificados

### Autenticación y cuentas
- Supabase Auth.
- Login por username mediante Edge Function `username-login`.
- El login oficial solo emite tokens para cuentas aprobadas.
- `user_access` conserva estado, username, datos de registro y vínculo con Auth.
- El registro requiere nombre privado, nombre público, username, correo, fecha de nacimiento, código de país, teléfono y contraseña.
- La aprobación se realiza mediante `review_user_access(p_user_id, p_status)`.
- El backend Web no ofrece registro/revocación de sesiones de dispositivos ni emisión de leases offline de Android.

### Catálogo, solicitudes y acreditaciones
- Tablas: `specialties`, `specialty_prerequisites`, `specialty_requests`.
- Solicitud: `submit_specialty_request(p_specialty_id)`, una llamada por especialidad.
- El servidor valida cuenta aprobada, duplicados y prerrequisitos.
- `specialty_requests.status = 'approved'` es la fuente oficial de acreditaciones.
- Los niveles son datos históricos opcionales de Web y no forman parte del modelo funcional APK.

### Chat
- Tablas: `community_messages`, `community_message_reactions`, `community_chat_restrictions`, `community_badges`, `community_user_badges`.
- RPC oficiales: `community_send_message`, `community_edit_message`, `community_delete_message`, `community_toggle_reaction`, `community_pin_message`, `community_set_user_restriction`, `community_get_members`, `community_mark_chat_read`, `community_get_unread_count`, y RPC de distintivos.
- Los mensajes se consultan directamente mediante PostgREST; reacciones y distintivos se obtienen de sus tablas oficiales.
- Los comunicados se definen al enviar el mensaje. Web no permite convertir o quitar un comunicado después.
- El chat no muestra fotografías de perfil.

### Fotografías
- Bucket privado: `profile-photos`.
- Tabla de referencia activa: `profile_photo_assets`.
- Objeto: `{user_id}/{uuid}.jpg|png|webp`.
- Límite: 3 MiB.
- Cooldown de cambio: 30 días, aplicado por el servidor.
- Web no expone una operación para eliminar la fotografía activa; sí permite sustituirla.

## Adaptaciones implementadas en esta rama

- Login Android adaptado a `username-login` y verificación del estado aprobado en `user_access`.
- Restauración de sesión ya no depende de `list_device_sessions` ni de tablas de sesiones DEV.
- Cierre de sesión usa Supabase Auth sin RPC de revocación de dispositivos.
- Registro Android envía los campos obligatorios de Web y valida fecha y teléfono según las reglas de Web.
- Catálogo consulta categorías, especialidades y prerrequisitos del esquema oficial Web, sin depender de `specialty_levels`; el filtro local por niveles fue retirado.
- La versión del catálogo se calcula de forma determinista a partir de los datos Web. La APK instala únicamente las insignias empaquetadas cuyos SHA-256 están incluidos en el APK firmado; no descarga imágenes públicas sin manifiesto firmado.
- Acreditaciones se consultan desde solicitudes aprobadas.
- Envío múltiple Android ejecuta la RPC oficial individual por cada especialidad; se mantienen los límites de selección y la validación autoritativa del servidor.
- Permisos administrativos básicos se basan en la identidad de la cuenta administradora oficial, no en tablas DEV de roles y overrides.
- Solicitudes pendientes se leen desde `specialty_requests` y se revisan mediante `review_specialty_request`.
- Registro de usuarios se aprueba/rechaza mediante `review_user_access`, individualmente o en secuencia para lotes.
- Listado y edición básica de usuarios usan `user_access` y Edge Function `admin-update-user`.
- Chat migrado a tablas y RPC `community_*`; Realtime observa tablas comunitarias y distintivos. El servicio Android también incluye consultas y RPC oficiales para miembros y administración de distintivos.
- El envío de mensajes contempla comunicados al crear el mensaje. El cambio posterior de comunicado quedó deshabilitado porque Web no ofrece esa operación.
- Las insignias de comunidad se consultan desde `community_badges` y `community_user_badges`; las operaciones administrativas usan `community_create_badge`, `community_update_badge`, `community_delete_badge`, `community_assign_badge` y `community_unassign_badge`.
- Fotografías consultan `profile_photo_assets` y usan Storage privado; límite Android ajustado a 3 MiB.
- Se retiró de la pantalla de cuenta la acción de eliminar foto activa, no disponible en Web.
- Se añadieron pruebas unitarias para validación de registro y nombres del contrato oficial.

## Pendientes obligatorios antes de cerrar Fase 2

1. Revisar y adaptar los módulos administrativos Android que aún llaman RPC/tablas DEV: auditoría, grupos de permisos, roles, overrides, sesiones/dispositivos, estados suspendido/bloqueado, informes y operaciones administrativas. No deben ejecutarse contra Web ni quedar aparentando compatibilidad.
2. Revisar y adaptar la consulta de miembros/restricciones del chat, controles de moderación y cualquier operación de insignias que siga usando servicios DEV.
3. Revisar recuperación de cuenta y confirmación de correo frente a los flujos oficiales de Web.
4. Definir explícitamente el comportamiento offline. El lease firmado actual depende de una Edge Function DEV que Web no ofrece; no se puede afirmar que el modo offline esté integrado. Las operaciones sensibles deben requerir conexión hasta que exista un diseño compatible y validado.
5. Revisar notificaciones push y registro de tokens: el registro contra el backend DEV se desactivó porque Web no expone ese contrato. La bandeja de notificaciones queda oculta hasta disponer de un backend compatible.
6. Revisar eliminación de fotografías: actualmente no existe una operación Web equivalente; mantenerla deshabilitada hasta que el contrato oficial la contemple.
7. Añadir pruebas de contrato para servicios y respuestas, ejecutar CI completo en el último commit y revisar los artefactos.
8. Implementar en la interfaz Android la administración de distintivos de comunidad ya adaptada en la capa de datos, manteniendo las mismas validaciones y límites de Web.
8. Hacer revisión final de todos los endpoints/RPC restantes para demostrar que ninguna ruta de producción depende de `chat_*`, `specialty_accreditations`, `list_device_sessions`, tablas de permisos DEV o Edge Functions exclusivas de DEV.

## Regla de cierre

La Fase 2 no se considera terminada por compilar. Solo se cerrará cuando los adaptadores compatibles estén implementados, los módulos no compatibles estén identificados y controlados, los servicios Android ya no dependan accidentalmente de contratos DEV para las funciones compartidas y CI esté aprobado en el commit final. El modo offline y la sincronización integral se completarán en la fase 4, pero su contrato y límites deben quedar documentados antes de avanzar.

La integración real con producción y las pruebas cruzadas contra la Web oficial corresponden a la fase 6, después de autorización explícita.
