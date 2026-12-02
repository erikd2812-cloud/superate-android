# Fase 3 — Funciones principales

## Rama de trabajo
`feat/phase-3-core-features`, basada en el último commit de la rama de Fase 2. Los PR #8 y #9 permanecen abiertos y sin fusionar.

## Alcance funcional acordado
1. Catálogo de especialidades conectado al progreso personal.
2. Solicitudes individuales o en lote de hasta 20 especialidades; cada especialidad crea una solicitud independiente.
3. Validación de prerrequisitos antes del envío, sin duplicados y sin volver a solicitar una especialidad ya acreditada o con solicitud pendiente/aprobada.
4. Consulta de solicitudes con estado, fecha de envío y motivo/nota de rechazo.
5. Acreditaciones personales con fecha, origen y responsable cuando exista.
6. Perfil de usuario y fotografía de perfil compartida vía Supabase Storage, con copia local cifrada para disponibilidad offline.
7. Funcionamiento offline con catálogo y datos personales cacheados, cola local de operaciones permitidas y sincronización posterior.
8. Las operaciones que cambian autorizaciones, aprueban/rechazan solicitudes o acreditan especialidades requieren conexión y validación del servidor.

## Reglas de seguridad y negocio
- Supabase DEV exclusivo de la APK durante desarrollo; no tocar Supérate Web ni su proyecto.
- La APK nunca contiene service-role ni secretos de servidor.
- El backend vuelve a validar cuenta aprobada, sesión/dispositivo activo, prerrequisitos, duplicados y permisos. La validación local mejora la experiencia, pero nunca sustituye la validación del servidor.
- Solicitudes múltiples se envían al RPC del servidor como una única operación transaccional, que genera un registro individual por especialidad.
- Rechazo requiere motivo obligatorio en el flujo administrativo.
- Acreditación directa administrativa exige permiso y conexión.
- Las fotografías se almacenan cifradas en caché local; no aparecen en el chat grupal.
- Recursos gráficos oficiales de especialidades permanecen empaquetados y se leen exclusivamente desde almacenamiento local.

## Entregas
- 3.1 Progreso personal y solicitudes.
- 3.2 Flujo de acreditación y trazabilidad.
- 3.3 Perfil y fotografía.
- 3.4 Caché offline de datos personales y sincronización segura.
- 3.5 Integración de navegación y cierre técnico.

## Validación
Durante el desarrollo se permiten revisión estática, compilación CI y pruebas unitarias automatizadas. Las pruebas reales, físicas en Android y de integración extremo a extremo quedan aplazadas hasta la ronda final anterior a la migración completa a producción.
