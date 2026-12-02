# Fase 4.2 — Notificaciones

## Alcance implementado

- Bandeja persistente de notificaciones con paginación, lectura individual, lectura global y contador de no leídas.
- Eventos de servidor: solicitud de especialidad aprobada/rechazada (incluye motivo si existe) y nuevo comunicado oficial del chat.
- Dedupe por usuario/evento. El cliente no puede crear notificaciones de sistema.
- Navegación desde bandeja a solicitudes o chat. Los avisos push abren directamente la bandeja.
- Sincronización online; en modo offline no se simula que el estado remoto se haya actualizado.
- No se generan avisos por cada mensaje normal del chat: solo comunicados oficiales hasta que se apruebe una matriz de eventos más amplia.

## Seguridad de la bandeja

- Tabla `public.app_notifications` con RLS activo y sin DML directo de `anon` o `authenticated`.
- RPCs protegidas para listar, contar, marcar una o todas leídas.
- Validación de sesión de dispositivo activa y cuenta aprobada.
- Triggers del servidor para las fuentes de eventos; deduplicación mediante clave única.

## Integración Android FCM

- Firebase Messaging integrado mediante Firebase BoM 35.2.0.
- Firebase se inicializa solo cuando existen los valores de configuración cliente; si faltan, la APK compila y la bandeja interna sigue funcionando, pero push queda desactivado.
- Configuración cliente por Gradle properties o variables de entorno: `FIREBASE_API_KEY`, `FIREBASE_APP_ID`, `FIREBASE_PROJECT_ID`, `FIREBASE_MESSAGING_SENDER_ID`; `FIREBASE_DEBUG_APP_ID` es opcional para el paquete debug `com.superate.app.debug`.
- Servicio Android registra tokens y recibe mensajes de datos. El payload solo contiene `notification_id` y `notification_type`; no transporta el texto privado.
- Canal Android `Avisos de Supérate`.
- Permiso `POST_NOTIFICATIONS` declarado y solicitud contextual en Android 13+. Si se deniega, la bandeja interna sigue disponible.
- Al tocar un push, la app abre la bandeja de notificaciones.

## Backend push

- Tabla `public.app_push_tokens` con RLS activo, tokens vinculados a la sesión de dispositivo autorizada, sin DML directo del cliente.
- RPCs para registrar/revocar token. Un trigger elimina los tokens cuando se revoca la sesión del dispositivo.
- El dispatcher solo considera tokens de sesiones activas y cuentas aprobadas.
- Edge Function `dispatch-notification-push` desplegada en `superate-apk-dev`, versión 3. Usa FCM HTTP v1 y credenciales solo del lado servidor.
- El envío automático está conectado por trigger Postgres + `pg_net`. El secreto compartido se genera una sola vez y se guarda en Supabase Vault; no está en Git ni en la APK. La Edge Function obtiene y compara ese secreto mediante una RPC accesible solo a `service_role`.
- La clave JSON de la cuenta de servicio FCM se guarda en Edge Function Secrets como `FCM_SERVICE_ACCOUNT_JSON`; nunca en el repositorio.

## Configuración de cuenta que aún requiere intervención manual

No se puede crear una identidad Firebase dentro de la cuenta del usuario ni generar una cuenta de servicio con permisos en su Google Cloud sin acceso/autorización de esa cuenta. Para activar la entrega real:

1. Crear un proyecto Firebase gratuito y registrar la app Android con paquete `com.superate.app`.
2. En Firebase Project settings > General, obtener Web API key, App ID, Project ID y Cloud Messaging sender ID.
3. Guardar los valores como **GitHub Actions repository variables**: `FIREBASE_API_KEY`, `FIREBASE_APP_ID`, `FIREBASE_PROJECT_ID`, `FIREBASE_MESSAGING_SENDER_ID`. Para probar el APK debug, registrar además `com.superate.app.debug` y guardar su App ID como `FIREBASE_DEBUG_APP_ID`.
4. En Firebase > Project settings > Service accounts, generar una clave JSON con permiso para enviar mensajes FCM HTTP v1.
5. En Supabase DEV > Edge Functions > Secrets, guardar el JSON completo como `FCM_SERVICE_ACCOUNT_JSON`.

No hay que configurar manualmente un Database Webhook: el trigger de Postgres ya quedó desplegado. Una vez configurados los dos lados de Firebase, ejecutar CI otra vez y reservar la prueba real de recepción en dispositivos para Fase 5.

## Restricciones y auditoría DEV

- Solo se modificó el proyecto `superate-apk-dev`; no Supérate Web ni su Supabase de producción.
- Coste previsto: 0 USD; FCM se usa en su modalidad sin coste y no se añadieron proveedores de pago.
- No se crearon cuentas sintéticas ni se ejecutaron acciones sobre usuarios reales.
- Auditoría: RLS activo en ambas tablas; RPCs de token concedidas solo a `authenticated`; RPC de secreto solo a `service_role`; 0 permisos públicos; 0 tokens y 0 notificaciones de prueba.
- Triggers verificados: 2 de solicitudes, 1 de comunicados, 1 de envío push y 1 de limpieza de tokens al revocar sesión.
- CI y pruebas de compilación deben quedar verdes antes de cerrar la fase. Pruebas físicas/E2E y recepción real de FCM quedan reservadas para Fase 5.
