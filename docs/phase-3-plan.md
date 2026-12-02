# Fase 3 — Especialidades, solicitudes, acreditaciones y progreso

## Objetivo

Convertir la sesión autenticada de la APK en un espacio funcional para cada usuario: consultar el catálogo, conocer su estado por especialidad, enviar solicitudes, recibir decisiones administrativas, ver acreditaciones y medir su progreso. El funcionamiento offline debe mostrar únicamente datos locales previamente sincronizados y encolar acciones compatibles; nunca presentar una acción pendiente como aceptada por el servidor.

## Bloques de entrega

1. **Estado personal de especialidades**
   - Relacionar catálogo local con solicitudes y acreditaciones del usuario autenticado.
   - Estados visibles y diferenciados: no solicitada, pendiente, rechazada, acreditada y acreditación revocada.
   - Mostrar motivo de rechazo/revocación cuando exista.
   - Los datos de otros usuarios nunca se mezclan con la caché de la sesión actual.

2. **Solicitudes de acreditación**
   - Selección múltiple de hasta 20 especialidades.
   - Validación local inmediata de duplicados, solicitudes pendientes/activas y prerrequisitos.
   - El servidor sigue siendo la autoridad final: usar RPC protegida, nunca insertar directamente desde el cliente.
   - Cada especialidad genera su solicitud independiente y cada respuesta se conserva por separado.
   - Sin conexión, conservar la intención como pendiente de sincronización y mostrarla claramente como no enviada/no confirmada.

3. **Acreditaciones y progreso**
   - Sincronizar acreditaciones activas e historial de solicitudes.
   - Calcular progreso desde acreditaciones activas del servidor/caché, no desde solicitudes pendientes.
   - Mantener fecha, origen y administrador que aprobó, cuando existan.

4. **Perfil**
   - Consultar/editar los campos de perfil permitidos por el contrato existente.
   - Fotografía privada: cifrado local, almacenamiento remoto privado y sincronización segura.
   - No mostrar imágenes de perfil en el chat grupal.

5. **Sincronización offline**
   - Caché local cifrada por Room/SQLCipher.
   - Outbox idempotente y asociada a userId/deviceId.
   - Revalidar sesión y autorización antes de transmitir operaciones.
   - Aceptación local no equivale a aceptación del servidor.
   - Cambiar de cuenta debe impedir que se expongan datos cacheados de la cuenta anterior.

## Criterios de cierre

- El usuario puede abrir la aplicación y consultar catálogo y su estado personal sin red, usando datos previamente sincronizados.
- Los estados de solicitud y acreditación se muestran correctamente y se actualizan desde DEV.
- El usuario puede enviar una o varias solicitudes; el backend aplica autorización, sesión activa, prerrequisitos, duplicados y reglas de negocio.
- Las decisiones administrativas aparecen sin confundir pendiente con aprobado.
- Las acreditaciones revocadas dejan de contar para prerrequisitos y progreso.
- El progreso se calcula únicamente con acreditaciones vigentes.
- La cola offline es idempotente, aislada por cuenta y dispositivo, con reintentos seguros.
- Perfil y fotografía cumplen las reglas de privacidad y cifrado aprobadas.
- Las migraciones Room y Supabase están versionadas y reproducibles.
- CI, pruebas unitarias y revisión estática pasan.
- Las pruebas de integración reales y físicas en Android se ejecutan únicamente en la ronda final, antes de migrar la APK completa a producción.

## Orden de implementación

1. Caché personal de solicitudes y acreditaciones (Room).
2. Fuente remota y sincronización de estado personal.
3. Pantallas de estado, solicitudes y progreso.
4. Envío protegido de solicitudes y outbox offline.
5. Perfil y fotografía.
6. Revisión final de aislamiento por cuenta, sincronización, seguridad y migraciones.

## Restricciones

- Proyecto exclusivo: Supabase DEV superate-apk-dev; no modificar Supérate Web ni su Supabase.
- No fusionar PR #8 ni PR #9 como parte de este trabajo.
- No realizar pruebas físicas, E2E ni pruebas generales de integración durante el desarrollo intermedio. Se reservan para el cierre final.
- Coste cero; sin servicios o infraestructura de pago.
- Backups exclusivamente manuales.
