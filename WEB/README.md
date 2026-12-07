# Supérate Web

Aplicación web independiente en estructura y ejecución, alojada dentro del repositorio único `superate-android`.

## Aislamiento

- Todo el código Web vive en `WEB/`; no comparte módulos, recursos, dependencias ni configuración Gradle con la APK.
- La aplicación Android permanece en `app/`; sus archivos y su funcionamiento no forman parte de esta implementación.
- El navegador se comunica exclusivamente con la API del Cloudflare Worker. Los componentes visuales no consultan Supabase directamente.
- El Worker será la única frontera de autenticación, autorización, validación y acceso a datos para todos los módulos Web.

## Stack

- React + TypeScript + Vite.
- Cloudflare Vite plugin y Wrangler para el Worker.
- Contratos TypeScript compartidos entre cliente y Worker en `shared/contracts.ts`.
- Cliente HTTP único en `src/api.ts`.
- Lucide para iconografía.

## Contrato API inicial

- `GET /api/health`: estado del servicio y fase de integración.
- `GET /api/auth/session`: contrato de consulta de sesión; devuelve `authenticated: false` mientras la autenticación real no esté habilitada.
- Las respuestas y errores están tipados en `shared/contracts.ts`.
- Las pantallas deben llamar a `src/api.ts`; no crear clientes Supabase por módulo ni solicitudes directas desde componentes.

La sesión de Fase 2-A es provisional y no autentica usuarios. La integración real de Supabase Auth, autorización y operaciones de datos corresponde a Fase 2-B.

## Desarrollo y validación

Desde esta carpeta:

```bash
npm install
npm run dev
npm run check
npm run build
```

## Secretos y configuración

No se incluyen credenciales en el repositorio. Las variables y secretos de Supabase se configurarán en Cloudflare cuando comience la integración real de Fase 2-B. Las claves privadas o de servicio, si fueran necesarias, permanecerán exclusivamente en el entorno del Worker y nunca se enviarán al navegador.

## Estado de Fase 2-A

Estructura física, navegación inicial, sistema visual, temas claro/oscuro, cliente API único, contratos compartidos y rutas base del Worker preparados. No hay conexión real a Supabase, autenticación real, operaciones de datos ni despliegue de producción en esta fase.
