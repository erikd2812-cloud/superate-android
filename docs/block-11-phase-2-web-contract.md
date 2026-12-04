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

## Revisión de cierre de Fase 2

### Adaptaciones verificadas
- Los módulos administrativos visibles se limitaron a revisión de solicitudes de especialidades, historial de registros y chat. Se retiraron del menú las rutas de auditoría, roles, grupos/overrides de permisos, sesiones/dispositivos, suspensión/bloqueo, informes, feedback y comunicados porque no forman parte del contrato Web.
- Las acciones de perfil administrativo que dependían de roles, suspensión/bloqueo, revocación de acreditaciones o auditoría DEV se retiraron de la interfaz. El historial detallado se informa como no disponible.
- Se eliminaron los diálogos administrativos heredados que aún podían invocar roles, suspensión/bloqueo y revocación desde la ficha. Los métodos de servicio que correspondían a RPC DEV (grupos/roles/overrides, estados, informes, revocaciones, feedback y comunicados heredados) ahora fallan de forma cerrada sin realizar solicitudes de red.
- El panel administrativo ya describe únicamente las operaciones que siguen disponibles en Web; no anuncia módulos DEV ocultos como si estuvieran integrados.
- La consulta y revisión de registros usa `user_access` y `review_user_access`; el lote se procesa secuencialmente y la interfaz advierte que no es una transacción atómica.
- La revisión de solicitudes y la gestión del chat usan las tablas/RPC comunitarias de Web.
- Recuperación de contraseña usa Supabase Auth por correo; confirmación y recuperación tienen un intent-filter Android registrado para `superate://auth`.
- El registro de tokens push está desactivado; no se envían tokens al backend DEV.
- La eliminación de la fotografía activa está deshabilitada; la sustitución usa el almacenamiento privado Web.
- El envío múltiple de especialidades ejecuta la RPC oficial por separado y permite reconciliar reintentos.
- La capa de administración de distintivos de comunidad ya usa las RPC/tablas oficiales. Su interfaz de gestión se reserva para la Fase 3 (unificación funcional), no bloquea el contrato de servicios de esta fase.

### Corrección aplicada durante la revisión final
El backend Web no emite leases offline Android. Se eliminó de `SupabaseAuthService` la llamada a `issue-offline-lease` y la validación de leases heredados de DEV. Si la restauración online falla por falta de conexión, la sesión no se restaura offline. El soporte offline seguro queda desactivado temporalmente hasta que la Fase 4 defina y pruebe un mecanismo compatible. Los datos locales de catálogo/insignias no se eliminan.

### Límites que siguen fuera de Fase 2
- No se puede confirmar desde el repositorio que `superate://auth?flow=confirmation` y `superate://auth?flow=recovery` estén incluidos en la allowlist Redirect URLs del proyecto Supabase oficial. El intent-filter Android sí está registrado. La verificación cruzada contra el proyecto oficial queda para las pruebas autorizadas de la Fase 6; no se modifica su configuración en esta fase.
- Notificaciones push, leases offline, eliminación de foto activa y sincronización integral no se implementan porque Web no ofrece contratos equivalentes. Permanecen explícitamente deshabilitados o aplazados.
- Los métodos heredados para funciones administrativas DEV que aún existan en la clase de servicio no están expuestos por las rutas visibles de la interfaz; no deben conectarse a módulos nuevos sin una adaptación y revisión del contrato.
- La interfaz de administración de distintivos de comunidad se implementará en la Fase 3 junto con la unificación funcional de módulos.

## Regla de cierre

La Fase 2 se cierra cuando los servicios compartidos usan los contratos Web verificados, las funciones sin equivalencia están deshabilitadas y señaladas, no se consumen leases/servicios DEV para autenticación offline y el CI del commit final pasa. La prueba real contra Supabase oficial y Web, incluida la allowlist de redirecciones, queda para la Fase 6 tras autorización explícita.

