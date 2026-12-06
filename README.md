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
- Catálogo offline-first: Room/SQLCipher conserva las 519 especialidades, categorías, niveles y prerrequisitos; la APK incluye el catálogo inicial y las 519 insignias oficiales para funcionar sin red desde la primera instalación.
- CI valida los 519 JPEG empaquetados: código, formato, cobertura y SHA-256 antes de compilar.
- Insignias privadas en caché local, con hashes SHA-256, manifiesto RSA/SHA-256 firmado y reemplazo por lote recuperable ante interrupciones.
- Las operaciones privilegiadas se validarán en el servidor.
- La APK integrada y Supérate Web comparten el proyecto Supabase oficial como fuente de datos.

## Versionado

- Versión integrada actual: `2.0.0.700.05`.
- En las actualizaciones ordinarias solo aumenta el último bloque: la siguiente revisión será `2.0.0.700.06`.
- Android exige que `versionCode` sea un entero. La revisión actual `2.0.0.700.05` se codifica como `200070005`; la siguiente revisión ordinaria será `200070006`.
- Las compilaciones debug añaden el sufijo `-debug` y usan un identificador de aplicación separado.

## ABI

- `arm64-v8a`
- `armeabi-v7a`

## Identificador de aplicación confirmado

`com.superate.app`

Este identificador se verificó contra el APK de pruebas `2.0.0.700.04`. Debe conservarse para que Android reconozca las actualizaciones de esa instalación.

## Seguridad

- No guardar claves service-role, contraseñas, tokens privados ni secretos de firma en el repositorio.
- La variante `production` apunta al proyecto Supabase oficial compartido con Web y usa únicamente una clave anon/publicable; nunca contiene la service-role key. La variante `development` permanece separada para pruebas.
- Los manifiestos y las sesiones offline se validan con claves públicas fijadas en Android; las claves privadas de firma permanecen en secretos de Supabase y nunca se guardan en Git ni en la APK.
- CI comprueba las claves públicas de producción y su correspondencia con los servicios oficiales.
- Los cambios del esquema oficial se aplican mediante migraciones revisadas y versionadas; no se hacen modificaciones directas no registradas en producción.
- Las copias de seguridad seguirán siendo exclusivamente manuales.

## Presupuesto

El desarrollo debe mantenerse dentro del presupuesto aprobado de **0 USD**. No añadir servicios de pago ni activar recursos facturables.

## Compilación y pruebas

GitHub Actions ejecuta `testDebugUnitTest` y `assembleDebug`. Si ambos pasan, conserva el APK debug como artefacto temporal de CI durante siete días. Ese artefacto no es una publicación ni una versión firmada para distribución.
