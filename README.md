# Supérate APK

Aplicación Android nativa de Supérate.

**Eslogan:** El límite está en seguir creciendo.

## Estado

Base técnica en desarrollo. La compilación de desarrollo y las pruebas automatizadas deben pasar antes de considerar validada esta base. Todavía no es una APK de distribución.

## Arquitectura

- Kotlin y Jetpack Compose.
- Android mínimo: API 28 (Android 9).
- Room para persistencia local y SQLCipher para cifrado de la base de datos.
- Clave de cifrado protegida mediante Android Keystore.
- Separación por capas: presentación, dominio, repositorios y fuentes de datos.
- Sincronización offline-first prevista con operaciones pendientes idempotentes.
- Las operaciones privilegiadas se validarán en el servidor.
- No se conecta ni modifica Supabase de producción durante esta etapa.

## Versionado

- Versión inicial visible de producción: `2.0.0.700.01`.
- En las actualizaciones ordinarias solo aumenta el último bloque: `2.0.0.700.02`, `2.0.0.700.03`, etc.
- Android exige que `versionCode` sea un entero. Se codifica la versión inicial como `200070001`; la siguiente revisión será `200070002`.
- Las compilaciones debug añaden el sufijo `-debug` y usan un identificador de aplicación separado.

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
- Las copias de seguridad seguirán siendo exclusivamente manuales.

## Presupuesto

El desarrollo debe mantenerse dentro del presupuesto aprobado de **0 USD**. No añadir servicios de pago ni activar recursos facturables.

## Compilación y pruebas

GitHub Actions ejecuta `testDebugUnitTest` y `assembleDebug`. Si ambos pasan, conserva el APK debug como artefacto temporal de CI durante siete días. Ese artefacto no es una publicación ni una versión firmada para distribución.
