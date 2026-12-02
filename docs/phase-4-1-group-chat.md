# Fase 4.1 — Chat grupal nativo

## Contrato funcional aprobado

La APK debe reproducir el chat grupal único de Supérate Web, conservando sus funciones y reglas sin añadir ni eliminar capacidades.

- Un solo chat grupal; no salas, foros ni mensajes privados.
- Solo texto. No se permiten imágenes, documentos ni adjuntos multimedia.
- No se muestran fotos de perfil, avatares ni enlaces a perfiles dentro del chat.
- El autor se identifica por su nombre de usuario; el administrador principal se distingue con el símbolo aprobado, no con la palabra «admin».
- Respuestas a mensajes.
- Reacciones con los emojis permitidos por el backend.
- Edición y eliminación de mensajes propios; los mensajes editados deben indicarlo.
- Mensajes fijados y comunicados/anuncios oficiales.
- Contador de mensajes no leídos.
- Insignias y colores asociados a usuarios/mensajes según las reglas actuales.
- Moderación administrativa: eliminar mensajes ajenos, silenciar, bloquear y aplicar las acciones autorizadas por los permisos efectivos.
- Conservar el contenido, los permisos y la seguridad del backend Supabase; ninguna autorización se decide solo en Android.

## Requisitos de experiencia nativa

- Historial con carga progresiva y paginación; no descargar todo el historial de una vez.
- Actualizaciones en tiempo real mediante Supabase Realtime.
- Envío y recepción sin bloquear la interfaz; scroll fluido y posición de lectura conservada.
- Caché local cifrada para consultar mensajes previamente descargados sin conexión.
- Sin afirmar que un mensaje se envió mientras el servidor no lo haya confirmado.
- Estados locales claros: enviando, enviado y error; reintento sin duplicados.
- Reconexión automática y reconciliación con el servidor, priorizando consistencia sobre velocidad.

## Auditoría inicial (2 dic 2026)

- En Supabase DEV ya existen las tablas `community_messages`, `community_message_reactions`, `community_chat_reads`, `community_chat_restrictions`, `community_badges` y `community_user_badges`.
- Las tablas tienen RLS habilitado, pero en la auditoría no aparecen políticas para ellas ni privilegios SELECT/INSERT/UPDATE/DELETE para `authenticated`. Por tanto, no deben consumirse directamente desde la APK hasta completar y verificar el contrato seguro.
- La matriz de permisos ya contiene el área `CHAT` con niveles para VIEWER, MODERATOR, COMMUNICATIONS, OPERATIONS_ADMIN y PRIMARY_ADMIN.
- La APK tiene una entidad Room `CachedMessageEntity` y un DAO básico, pero la pantalla y el flujo de chat no están conectados en `MainActivity`.

## Límites de desarrollo

- Solo el proyecto Supabase DEV exclusivo de la APK; no tocar Supérate Web ni su proyecto de producción.
- No utilizar service_role en Android.
- No ejecutar acciones reales de moderación ni modificar mensajes reales durante las pruebas.
- No mostrar fotografías de perfil en el chat.
- Presupuesto total: 0 USD.
- La integración E2E y las pruebas físicas se reservan para la Fase 5.


## Implementación en curso

- Migraciones versionadas para Supabase DEV: contrato RPC del chat, políticas RLS de lectura, privilegios mínimos y publicación Realtime de mensajes/reacciones.
- El cliente autenticado solo obtiene SELECT sobre contenido visible; no tiene INSERT/UPDATE/DELETE directo en tablas del chat. Las mutaciones se realizan mediante RPCs con validación de sesión, autoría, estado de cuenta, restricciones y permisos RBAC.
- RPCs implementadas: historial paginado, enviar, editar, eliminar, alternar reacción, marcar lectura, contar no leídos, fijar/anuncio y aplicar restricciones de moderación.
- La APK incorpora caché Room cifrada y separada por usuario, con migración local 2→3. El historial ya descargado puede consultarse sin conexión; enviar, reaccionar y moderar requieren conexión.
- Cliente Realtime usa WebSocket con token de sesión, heartbeat y reconexión; refresca el historial confirmado por el servidor.
- Pantalla nativa conectada desde el menú autenticado. No muestra fotos de perfil, avatares ni enlaces a perfiles. Incluye respuestas, edición/eliminación, reacciones, fijados, comunicados y controles de moderación.
- Límite de texto: 2.000 caracteres, validado en cliente y servidor.

## Validación de Fase 4.1 (2 dic 2026)

- CI Android del commit `380261ac76fa43e79b9e8a737b03f9ad5b15ef66`: **correcto**. Pasaron pruebas unitarias, compilación debug, compilación release y verificación del APK firmado.
- Auditoría de Supabase DEV: las nueve RPCs `chat_*` existen; todas son SECURITY DEFINER con `search_path` vacío; EXECUTE está concedido a `authenticated` y no a `anon`.
- Las tablas de chat mantienen RLS habilitado. `authenticated` solo tiene SELECT donde corresponde; no tiene INSERT, UPDATE ni DELETE directos sobre tablas de chat.
- Las políticas de lectura exigen sesión de dispositivo activa y bloquean la lectura a cuentas bloqueadas. La restricción individual solo permite al usuario leer su propio estado.
- Las tablas `community_messages` y `community_message_reactions` están publicadas en `supabase_realtime`.
- Las cuatro migraciones de Fase 4.1 aparecen registradas en el historial de Supabase DEV.
- Se detectó y corrigió una condición en el cliente Realtime: respuestas Phoenix ajenas al `join` (por ejemplo, heartbeat) ya no pueden marcar la suscripción como conectada. Se añadieron pruebas unitarias para aceptar solo el ACK del `join` vigente y detectar su rechazo.
- No se ejecutaron operaciones de moderación ni se alteraron mensajes reales.

## Validación reservada para Fase 5

- Prueba integrada con cuentas sintéticas autorizadas: envío/recepción real, renovación/reconexión, deduplicación extremo a extremo, permisos efectivos y restricciones.
- Pruebas de paginación, scroll y caché en ejecución integrada, además de pruebas físicas en Android.
- No se han creado usuarios sintéticos ni se han ejecutado operaciones reales de moderación durante esta fase, de acuerdo con los límites de desarrollo.
