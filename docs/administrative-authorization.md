# Supérate APK — Roles y permisos administrativos (bloque 5)

## Alcance de esta fase

Este documento y el motor de dominio Kotlin definen el contrato de autorización del cliente Android. No crean tablas, políticas RLS, Edge Functions, migraciones ni conexiones con Supabase. La autorización definitiva de operaciones privilegiadas seguirá siendo responsabilidad del servidor cuando se ejecute el bloque 9.

## Niveles

- **Sin acceso**: no puede consultar ni ejecutar acciones del área.
- **Consulta**: lectura.
- **Gestión**: operaciones ordinarias del área.
- **Administración**: control completo del área, sujeto a límites globales y validación del servidor.

Las comprobaciones son jerárquicas: Administración incluye Gestión y Consulta; Gestión incluye Consulta.

## Áreas

1. Usuarios.
2. Registros.
3. Especialidades.
4. Acreditaciones.
5. Chat.
6. Comunicaciones.
7. Notificaciones.
8. Sesiones y dispositivos.
9. Informes.
10. Recursos.
11. Auditoría.
12. Errores y sugerencias.

## Roles base

| Rol | Responsabilidad |
|---|---|
| Usuario | Funciones ordinarias; sin privilegios administrativos |
| Consulta | Lectura de información autorizada |
| Moderación | Revisar registros, moderar chat y consultar auditoría |
| Comunicaciones | Gestionar comunicaciones, notificaciones y recursos asociados |
| Gestión de especialidades | Mantener especialidades y gestionar acreditaciones |
| Administración operativa | Operación administrativa amplia; auditoría solo lectura |
| Administrador principal | Control total y único rol reservado al UUID estable del administrador principal |

Los permisos efectivos del rol son una base. Las excepciones individuales solo pueden denegar o reducir el nivel; nunca elevarlo por encima del rol. Las denegaciones explícitas prevalecen.

## Delegación y protección

- Solo el administrador principal puede asignar o retirar Administración operativa y el rol Administrador principal.
- Administración operativa puede asignar Usuario, Consulta, Moderación, Comunicaciones y Gestión de especialidades.
- Nadie puede modificar su propio rol.
- El usuario identificado por el UUID principal no puede ser degradado, suspendido mediante la delegación ordinaria ni reemplazado por otra cuenta.
- El rol Administrador principal no se concede mediante una selección ordinaria de roles.
- Identidad principal vacía o inconsistente implica denegación (fail closed).

## Reglas de seguridad

- El cliente aplica estas reglas para ocultar/inhabilitar funciones y evitar acciones accidentales; no es una frontera de seguridad.
- El servidor debe volver a comprobar identidad, estado de cuenta, rol, permiso, versión de autorización y estado del recurso en cada operación privilegiada.
- Aprobaciones, rechazos, acreditaciones, gestión de roles, sesiones y cambios sensibles deben ser transaccionales y auditables en servidor.
- Las operaciones administrativas no se aceptan offline. La caché offline puede mostrar datos previamente autorizados, pero nunca convertir una acción privilegiada pendiente en una acción aprobada localmente.
- Cada cambio futuro de rol/permisos incrementará la versión de autorización y revocará concesiones anteriores según la política del servidor.
- Las fotografías de perfil no se incorporan al chat grupal por este bloque.
- No se programan copias automáticas; los respaldos siguen siendo exclusivamente manuales.

## Matriz de permisos base

| Área | Consulta | Moderación | Comunicaciones | Gestión especialidades | Administración operativa | Administrador principal |
|---|---:|---:|---:|---:|---:|---:|
| Usuarios | Consulta | Consulta | Consulta | Consulta | Administración | Administración |
| Registros | — | Gestión | — | — | Administración | Administración |
| Especialidades | Consulta | — | — | Administración | Administración | Administración |
| Acreditaciones | Consulta | — | — | Gestión | Administración | Administración |
| Chat | Consulta | Gestión | Gestión | — | Administración | Administración |
| Comunicaciones | Consulta | Consulta | Administración | — | Administración | Administración |
| Notificaciones | Consulta | Consulta | Gestión | — | Administración | Administración |
| Sesiones | — | — | — | — | Administración | Administración |
| Informes | Consulta | Consulta | Consulta | Consulta | Administración | Administración |
| Recursos | Consulta | — | Gestión | Gestión | Administración | Administración |
| Auditoría | — | Consulta | — | — | Consulta | Administración |
| Errores y sugerencias | — | — | — | — | Administración | Administración |

La matriz se aplica con los límites individuales y las protecciones de identidad descritas arriba. No representa permisos de base de datos ni sustituye RLS.

## Criterios de aceptación del bloque

- Catálogo de roles y áreas estable, con permisos predeterminados explícitos.
- Evaluación fail-closed y jerarquía de niveles probada.
- Denegación individual prevalece sobre el rol.
- Las excepciones no elevan permisos.
- El administrador principal queda ligado a un UUID estable y no puede ser suplantado ni degradado.
- Delegación de roles restringida y probada.
- Pruebas unitarias y compilación Android satisfactorias.
- Sin cambios de backend, Supabase, Supérate Web ni costes.


El área técnica `FEEDBACK` se reserva para el módulo aprobado de errores y sugerencias. Solo Administración operativa y Administrador principal tienen acceso base; los overrides individuales pueden reducir ese acceso, nunca ampliarlo.
