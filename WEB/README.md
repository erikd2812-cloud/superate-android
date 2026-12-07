# Supérate Web

Aplicación web independiente en estructura y ejecución, alojada dentro del repositorio único `superate-android`.

## Aislamiento

- Todo el código Web vive en `WEB/`; no comparte módulos, recursos, dependencias ni configuración Gradle con la APK.
- La aplicación Android permanece en `app/` y sus archivos no se modifican desde esta fase.
- La Web no consulta Supabase directamente desde el navegador. Las futuras operaciones pasarán por la API del Worker y sus controles de autorización.
- La integración real de autenticación, permisos, datos y operaciones compartidas se completa en Fase 2-B. En 2-A solo queda preparado el contrato inicial de servicios.

## Stack de la Web

- React + TypeScript + Vite.
- Cloudflare Vite plugin y Wrangler para desarrollo/compilación del Worker y despliegue.
- API Worker separada del cliente visual.
- Lucide para iconografía.

## Desarrollo local

Desde esta carpeta:

```bash
npm install
npm run dev
```

Validación:

```bash
npm run check
npm run build
```

## Configuración y secretos

No se incluyen claves privadas ni credenciales en el repositorio. Los secretos y variables de entorno se configurarán fuera del código cuando se conecte la API a Supabase durante Fase 2-B.

## Estado de Fase 2-A

Estructura física, navegación inicial, sistema visual, tema claro/oscuro, capa API, contrato de sesión y endpoint de salud preparados. No hay operaciones de datos reales ni autenticación habilitada todavía.
