# Supérate APK

Aplicación Android nativa de Supérate.

**Eslogan:** El límite está en seguir creciendo.

## Estado

Proyecto inicial creado. Esta base todavía no representa una versión funcional del producto ni se ha validado mediante una compilación de APK.

## Arquitectura acordada

- Kotlin y Jetpack Compose.
- Android mínimo: API 28 (Android 9).
- Supabase como backend compartido con Supérate Web.
- Room como persistencia local; la integración de cifrado se incorporará antes de almacenar datos reales.
- Separación por capas: presentación, dominio, repositorios y fuentes de datos.
- Sincronización offline-first con operaciones pendientes idempotentes.
- Las operaciones privilegiadas se validarán en el servidor.

## ABI

- `arm64-v8a`
- `armeabi-v7a`

## Identificador provisional

`com.superate.app`

El identificador de paquete debe confirmarse antes de distribuir la primera APK; cambiarlo después afecta la identidad de instalación y las actualizaciones.

## Seguridad

- No guardar claves service-role, contraseñas, tokens privados ni secretos de firma en el repositorio.
- Las claves públicas de cliente se configurarán mediante el mecanismo de build apropiado cuando se integre Supabase.
- No se conectará ni modificará el proyecto Supabase de producción durante el bootstrap.

## Presupuesto

El desarrollo debe mantenerse dentro del presupuesto aprobado de **0 USD**. No añadir servicios de pago ni activar recursos facturables.

## Compilación

La configuración utiliza Gradle Kotlin DSL y Java 17. El wrapper y la validación de compilación se incorporarán/ejecutarán cuando exista un entorno de build verificable.
