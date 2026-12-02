# Fase 4.2 — Notificaciones

## Objetivo
Añadir un sistema de notificaciones para Supérate APK con bandeja interna persistente, estados de lectura, navegación al elemento relacionado y entrega push. Esta fase se desarrolla sobre la rama de Fase 4.1 y solo contra Supabase DEV de la APK.

## Alcance general recuperado
- Historial/bandeja interna de notificaciones.
- Estado leído/no leído y contador de pendientes.
- Enlaces profundos al evento o sección relacionada.
- Notificaciones push Android.

No se encontraron decisiones explícitas previas que definan la matriz exacta de eventos, reglas de preferencias, agrupación o prioridad. Por tanto, las categorías de eventos de abajo son propuestas técnicas sujetas a validación funcional; no deben activarse todas por defecto.

## Candidatos de eventos
- Cambios de estado de solicitudes de especialidades (aprobada/rechazada).
- Acreditación registrada.
- Mensajes nuevos del chat y comunicados oficiales.
- Comunicaciones administrativas dirigidas a usuarios.
- Cambios relevantes del estado de cuenta o restricciones.

Cada evento debe generarse una sola vez desde el servidor, con deduplicación y validación de destinatario. No confiar en el cliente para crear notificaciones de sistema.

## Diseño y seguridad
- La bandeja pertenece al usuario destinatario y se consulta solo con sesión autenticada y dispositivo activo.
- RLS restrictiva; sin DML directo desde Android. Lectura y cambios de estado mediante RPCs controladas.
- No incluir emails, tokens, secretos ni datos personales innecesarios en payloads push.
- El payload push será mínimo (identificador opaco de notificación y tipo); el contenido se recuperará autenticado desde la bandeja.
- Las operaciones deben ser idempotentes; marcar como leída debe ser seguro ante reintentos.
- La bandeja local, si se incorpora, se almacenará cifrada y particionada por usuario.
- Los enlaces internos deben resolverse mediante una allowlist de destinos de la APK; nunca ejecutar URLs arbitrarias recibidas desde push.
- Sincronización prioriza consistencia del servidor. Offline permite consultar caché previa; no se simula lectura/escritura remota confirmada.

## Push y coste
- No añadir proveedor de pago ni servicio con coste. Evaluar Firebase Cloud Messaging (FCM) en su nivel gratuito.
- El repositorio actual no contiene Firebase Messaging, plugin Google Services ni configuración Firebase. No se inventarán archivos de configuración ni credenciales.
- La integración final de envío push requiere un proyecto Firebase gratuito y credenciales de servidor guardadas como secretos en Supabase DEV; no deben guardarse en Git ni en la APK. Si la cuenta no dispone de ello, el push queda bloqueado hasta intervención manual, mientras la bandeja interna puede desarrollarse y probarse.
- Android 13+ requiere permiso runtime de notificaciones; pedirlo en contexto y no bloquear el uso de la bandeja si se deniega.

## Límites
- Solo `superate-apk-dev`; nunca Supérate Web ni su Supabase de producción.
- Presupuesto: 0 USD.
- No crear cuentas sintéticas ni ejecutar eventos sobre usuarios reales durante desarrollo.
- No fusionar PRs ni cambiar bases sin autorización.
- Pruebas físicas y E2E quedan reservadas a Fase 5.

## Estado inicial auditado
- La rama de Fase 4.1 no contiene implementación de notificaciones ni dependencia Firebase Messaging.
- Supabase DEV no contiene tablas de bandeja/dispositivos push ni Edge Functions de notificaciones.
- El esquema ya contiene las fuentes funcionales de solicitudes, acreditaciones y chat; la implementación deberá integrarse sin alterar contratos existentes.

## Implementación inicial

- Rama: `feat/phase-4-2-notifications`, basada en `feat/phase-4-social-admin` (Fase 4.1); PR independiente, sin fusionar.
- Bandeja persistente `public.app_notifications` creada únicamente en `superate-apk-dev`.
- Eventos iniciales implementados: resultado de revisión de solicitud (aprobada/rechazada, incluyendo motivo de rechazo) y nuevo comunicado oficial del chat.
- Cuatro RPCs protegidas: listar bandeja paginada, contar no leídas, marcar una leída y marcar todas leídas.
- RLS habilitado; DML directo revocado a `anon` y `authenticated`. Las operaciones se realizan mediante RPCs `SECURITY DEFINER`, con `search_path` vacío y ejecución concedida solo a `authenticated`.
- Las notificaciones se deduplican por destinatario y evento. El servidor determina el destinatario; el cliente no puede crear notificaciones.
- Pantalla nativa inicial conectada a Inicio y menú autenticado, con contador, bandeja, lectura individual y lectura global. Los destinos actuales abren solicitudes o chat.
- En modo offline se informa que la bandeja requiere conexión; no se presenta contenido remoto como actualizado.
- Auditoría DEV: tabla existe, RLS activo, 0 notificaciones de prueba/datos creados, 2 triggers de solicitudes, 1 trigger de comunicados, 4 RPCs seguras, 4 grants para authenticated y 0 grants para anon/PUBLIC.

## Pendiente de esta fase

- Integración push Android con FCM gratuito, pendiente de proyecto Firebase y credenciales de servidor. No se inventarán ni se incluirán credenciales en Git o en la APK.
- Registro/revocación de tokens por sesión y entrega segura del payload push.
- Definir si se notificará cada mensaje normal del chat, además de los comunicados oficiales, y la matriz completa de eventos/preferencias.
- Añadir caché cifrada offline si el diseño final de notificaciones lo requiere.
- Pruebas unitarias/CI y auditoría final de la fase. Pruebas E2E y físicas reservadas a Fase 5.
