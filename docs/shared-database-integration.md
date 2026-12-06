# Supérate — integración de una base de datos compartida

## Objetivo obligatorio

Supérate Web y Supérate Android son dos aplicaciones independientes que utilizan **un único proyecto Supabase oficial** para toda la información compartida. Una escritura aceptada por cualquiera de las dos aplicaciones debe quedar disponible para la otra sin exportaciones, importaciones ni bases duplicadas.

- Web conserva su arquitectura, interfaz y funcionamiento de navegador.
- Android conserva su arquitectura, interfaz, ajustes y funciones nativas.
- Los temas personalizados de Android siguen siendo exclusivos de Android.
- Las funciones exclusivas de una plataforma no obligan a la otra a imitar su interfaz.
- Los datos compartidos tienen una sola fuente de verdad: Supabase oficial `stzziwphennkzqhsenlo`.
- Supabase DEV `fhmnovnowavuzcieulkq` queda aislado para desarrollo y pruebas; nunca es una fuente alternativa de producción.

## Seguridad de entornos

Android debe tener variantes explícitas:
- `development`: solo DEV.
- `production`: solo Supabase oficial.

La variante de producción exige una publishable/anon key oficial inyectada al compilar; nunca se usa una service-role key en la APK. CI normal compila y prueba la variante development. No se cambia la configuración de Supabase oficial ni se despliega nada desde esta rama sin autorización expresa.

## Información compartida que debe tener una sola representación

- Identidad, autenticación, nombre público, username, perfil y estado de autorización.
- Catálogo, categorías, prerrequisitos e insignias.
- Solicitudes y acreditaciones de especialidades.
- Chat grupal, comunicados, reacciones, mensajes fijados, restricciones y distintivos.
- Fotografías de perfil.
- Notificaciones y preferencias/destinos de notificación.
- Datos y operaciones administrativas que cambian cuentas o contenido.

## Funciones Android que no se deben perder

La integración debe conservar y hacer funcionar, no ocultar ni eliminar:
- Sesiones de dispositivos, revocación y límites/controles administrativos.
- Sesión offline protegida y actualización al recuperar conexión.
- Notificaciones internas y push Android.
- Administración por roles, grupos y permisos por área.
- Suspensión, bloqueo, reactivación y protección de la cuenta administradora principal.
- Auditoría administrativa e historial.
- Revisión individual y por lote de registros, con notas visibles y privadas.
- Acreditación administrativa y retirada auditada de acreditaciones.
- Paneles, reportes, recursos/insignias, feedback y comunicados.
- Administración de distintivos del chat.
- Actualización verificable del catálogo e insignias.
- Sustitución y eliminación de foto de perfil, con las protecciones de servidor.

No se conserva una tabla paralela de acreditaciones si la solicitud aprobada ya representa la acreditación en Web. La solución debe ampliar el registro canónico de `specialty_requests` con estado de revocación auditado y adaptar ambas aplicaciones para leer la acreditación activa desde esa única fuente. Los niveles históricos de Web no se reintroducen en la lógica Android.

## Capacidades de Web que Android debe conservar

- Auth Web por correo/username y aprobación de cuenta.
- Solicitudes y revisión con validación de prerrequisitos en servidor.
- Catálogo oficial y relaciones de prerrequisitos.
- Chat comunitario, reacciones, mensajes, comunicados y distintivos.
- Perfiles y almacenamiento privado de fotos.

## Extensiones compartidas requeridas

La base oficial debe convertirse en un superset compatible, de forma aditiva y sin romper el contrato Web existente. La auditoría de DEV identifica estas extensiones a portar/adaptar:

- `app_device_sessions` y validación/revocación de sesiones.
- `app_notifications`, `app_push_tokens` y despacho push.
- `admin_role_permissions`, `admin_permission_overrides`, grupos y asignaciones protegidos.
- Auditoría administrativa privada.
- `admin_feedback`.
- Estado ampliado de cuenta y campos de autorización.
- Historial/notas privadas de revisión de registros.
- Estado de catálogo y manifiesto de hashes de insignias.
- Idempotencia de mensajes mediante `client_request_id`.
- Revocación de acreditaciones conservando el historial.

Las funciones RPC y Edge Functions deben conservar las firmas Web existentes cuando sea posible. Cuando haya que ampliarlas, se crean versiones compatibles y se migran ambos clientes; no se cambian silenciosamente contratos consumidos por Web.

## Modelo de acreditación

La fuente canónica es `specialty_requests`. Una solicitud aprobada y no revocada es una acreditación activa. La revocación añade metadatos de auditoría al registro aprobado y deja intacto el historial. Ambas aplicaciones deben filtrar la acreditación activa con la misma regla. No mantener una tabla duplicada de acreditaciones que pueda divergir.

## Reglas de implementación

1. No quitar ni esconder opciones funcionales de Android para simular compatibilidad.
2. No quitar ni esconder opciones funcionales de Web para simular compatibilidad.
3. Mantener los ajustes locales/exclusivos en su plataforma.
4. La seguridad se impone en Postgres/RPC/Edge Functions; la interfaz solo refleja permisos.
5. Ninguna aplicación utiliza tablas o funciones de DEV al operar contra el proyecto oficial.
6. No copiar usuarios ni datos de DEV a producción automáticamente.
7. No ejecutar migraciones ni cambiar políticas, funciones, buckets o configuración de Supabase oficial sin autorización.
8. Las migraciones preparadas se revisan y prueban en un entorno aislado antes de solicitar autorización de despliegue.
9. El resultado debe probarse con escrituras reales en ambos sentidos, incluyendo concurrencia, reintentos y reconexión offline.

## Estado de partida auditado

- La ejecución CI #1053 del commit `96e811f50b57a18ced8dcef4e66472a0817d3ab8` terminó en Success.
- Ese CI no validaba conexión al proyecto oficial.
- La rama previa `integration/block-11-phase-2-web-contract` tenía el proyecto DEV fijado en `app/build.gradle.kts` y documentación que confirmaba que Android seguía apuntando exclusivamente a DEV.
- La rama previa eliminó u ocultó varias funciones Android que dependen de tablas/RPC DEV. Esas eliminaciones no son aceptables bajo el objetivo actual y deben revertirse o reimplementarse contra el backend compartido.
- Se creó una rama de trabajo aislada `integration/shared-database-full-feature-preservation` en Android y otra con el mismo nombre en Web. No se fusionaron ni desplegaron.

## Criterio de finalización

No se considera integrado por el mero hecho de compilar. La finalización requiere:
- Las dos aplicaciones apuntando al mismo proyecto oficial en sus variantes de producción.
- Contratos compartidos compatibles y aditivos.
- Todas las funciones existentes conservadas.
- Cada dato compartido escrito desde una aplicación visible en la otra.
- Funciones exclusivas preservadas en su plataforma.
- Seguridad/RLS/RPC verificadas.
- Pruebas de sincronización bidireccional, concurrencia, reintentos y uso offline.


## Registro histórico de implementación — 4 de diciembre de 2026

### Subetapa 1A — Integración técnica

- [x] Crear variantes Android separadas para DEV y Supabase oficial.
- [x] Preparar en la rama Web las extensiones de backend para sesiones Android, permisos, notificaciones, feedback, auditoría y catálogo firmado.
- [x] Mantener `specialty_requests` como registro canónico de acreditaciones; no copiar `specialty_accreditations` de DEV.
- [x] Preparar Edge Functions para sesiones offline, manifiesto de insignias, push, fotos y administración.
- [x] Verificar que los 519 códigos de insignias del catálogo oficial coinciden exactamente con los 519 registros del manifiesto auditado de DEV, incluidos sus hashes y versión.
- [x] Corregir la inicialización de `app_catalog_state` para tomar la versión real del manifiesto, no un valor distinto.
- [x] Corregir el orden de creación/siembra del manifiesto en la migración de backend y retirar la siembra duplicada.
- [x] Añadir el campo SHA-256 nullable a `profile_photo_assets` para mantener compatibilidad con las filas y el campo `etag` ya utilizados por Web.
- [x] Corregir los errores de interfaz de `BadgeCache` detectados por CI en Android.
- [ ] Terminar de verificar todas las firmas RPC, tablas y Edge Functions contra los clientes Android y Web.
- [ ] Cerrar la compilación de ambas variantes y resolver cualquier fallo adicional.

### Subetapa 1B — Verificación técnica y cierre

- [ ] Validar estáticamente todas las migraciones, su orden y sus dependencias.
- [ ] Verificar políticas RLS, grants, funciones y firmas RPC sin alterar producción.
- [ ] Verificar configuración de las siete Edge Functions del backend de integración.
- [ ] Confirmar que las claves privadas requeridas se configuran como secretos de Supabase y nunca se incluyen en repositorios ni APK.
- [ ] Verificar compilación development y production, pruebas unitarias y firma de artefactos.
- [ ] Confirmar que no quedan referencias de ejecución al proyecto DEV en la variante production.
- [ ] Documentar dependencias restantes y dejar lista la integración para la Etapa 2.

### Secretos requeridos para desplegar las funciones (no añadir al repositorio)

Además de las variables gestionadas por Supabase (`SUPABASE_URL`, `SUPABASE_ANON_KEY` y `SUPABASE_SERVICE_ROLE_KEY`), las funciones requieren:

- `APK_CATALOG_PRIVATE_KEY`: firma del manifiesto de insignias; su clave pública debe coincidir con la fijada en Android.
- `OFFLINE_LEASE_PRIVATE_KEY`: firma de las autorizaciones offline; su clave pública debe coincidir con la fijada en Android.
- `FCM_SERVICE_ACCOUNT_JSON`: credencial de servidor Firebase para despacho push.

Las claves privadas no se almacenan en GitHub ni se incrustan en la APK. El despliegue de migraciones y Edge Functions en Supabase oficial queda reservado para la ventana de cambios productivos autorizada.

### Estado actual de producción — 6 de diciembre de 2026

- Supabase oficial `stzziwphennkzqhsenlo` está activo y contiene las migraciones compartidas aplicadas, incluida la revocación de acreditaciones exclusiva del administrador principal.
- Supérate Web está desplegada en Cloudflare Workers con el 100% del tráfico en la versión `2.0.0.700`. La UI Web de retirada de acreditaciones oculta esa acción a roles que no sean el administrador principal.
- La variante Android `production` apunta al mismo proyecto Supabase oficial. CI ya valida el manifiesto oficial, las claves públicas RSA, los recursos de marca y la configuración Firebase de cliente.
- La caché cifrada de acreditaciones se comparte entre las vistas de progreso y solicitudes; se calienta al iniciar una sesión autenticada y se actualiza al recuperar conectividad. La validación funcional final en dispositivo sigue pendiente.
- Supabase DEV `fhmnovnowavuzcieulkq` permanece aislado y no se elimina hasta cerrar la integración y confirmar que ninguna tarea depende de él.
- `FCM_SERVICE_ACCOUNT_JSON` sigue siendo un bloqueo de distribución: debe estar configurado y validado en los secretos de Edge Functions del proyecto oficial.
- La compilación exitosa no sustituye las pruebas funcionales de sincronización bidireccional ni las pruebas finales en dispositivo. La APK todavía no se ha publicado oficialmente.


### Evidencia de compilación más reciente

- Rama Android: `integration/shared-database-full-feature-preservation`
- Commit validado: `da1eefad08c811a7e74d8ec4a9f46ac909d8cae4`
- CI #1129 / run `47445488091`: **success**.
- Pasos verificados: catálogo y 519 insignias, branding oficial, pruebas unitarias, compilación development/production debug y release, verificación de firma y carga de artefactos.

Artefactos de validación generados (no son todavía la distribución final):

| Variante | Artefacto | SHA-256 |
|---|---|---|
| Development debug | `superate-debug-apk` | `891dc02978902069d1bcd5c27324489909d0c9b669a7a86ff4e538ff9c92d062` |
| Development release | `superate-release-apk` | `92c64b3126cacb6a3e90e5c886cfac9a4c7ac5e60cd2219db8763fa6fb366d61` |
| Production debug | `superate-production-debug-apk` | `90fb4a69dcafc0458ce99f13cfeb5ff2380658573e3d0e854ddea5f70a19de08` |
| Production release | `superate-production-release-apk` | `41293b97608dbaa9a279d235d56c77853bdaba9274cc68457bdd297ba5c11bc3` |

Los artefactos de CI caducan el 11 de diciembre de 2026. La variante production compila con la URL oficial, pero su funcionamiento real contra el backend integrado aún no está validado porque las migraciones y Edge Functions no se han desplegado en producción.


### Preservación de módulos Android

- La comparación del árbol Kotlin de esta rama con su rama base de integración no encontró archivos de pantalla eliminados.
- Se mantienen las pantallas de operaciones administrativas, permisos, estados de cuenta, perfiles de usuarios, registro, notificaciones y feedback, además de los módulos de operaciones internas.
- Se eliminó un texto residual que describía las acciones administrativas como cambios sobre «datos de desarrollo»; el mensaje ahora es neutral y correcto en ambas variantes.
- La cobertura estática de contratos verificó las 43 llamadas RPC del cliente Android contra funciones existentes o preparadas en el backend compartido.
