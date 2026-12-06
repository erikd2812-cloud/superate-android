# Supérate APK

Aplicación Android nativa de Supérate.

**Eslogan:** El límite está en seguir creciendo.

## Estado

Integración Android nativa con el backend compartido de Supérate Web. La APK no se considera lista para distribución hasta completar compilación final y pruebas funcionales.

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
- La aplicación se conecta al proyecto Supabase oficial compartido con Supérate Web.

## Versionado

- Versión inicial visible de producción: `2.0.0.700.03`.
- En las actualizaciones ordinarias solo aumenta el último bloque: `2.0.0.700.02`, `2.0.0.700.03`, etc.
- Android exige que `versionCode` sea un entero. Se codifica la versión inicial como `200070003`; la siguiente revisión será `200070004`.
- Las compilaciones debug añaden el sufijo `-debug` y usan un identificador de aplicación separado.

## ABI

- `arm64-v8a`
- `armeabi-v7a`

## Identificador provisional

`com.superate.app`

El identificador de paquete debe confirmarse antes de distribuir la primera APK; cambiarlo después afecta la identidad de instalación y las actualizaciones.

## Seguridad

- No guardar claves service-role, contraseñas, tokens privados ni secretos de firma en el repositorio.
- La APK apunta al proyecto Supabase oficial y usa exclusivamente claves públicas anon/publicable; nunca contiene la service-role key.
- Las claves privadas RSA de producción se generan y guardan cifradas en Supabase Vault; solo las Edge Functions, mediante RPC restringidas a `service_role`, pueden leerlas. Nunca se guardan en Git ni en la APK.
- Las claves públicas de verificación de manifiestos y licencias están fijadas en Android y corresponden a pares privados independientes de producción guardados en Supabase Vault.
- La APK integrada utiliza el proyecto Supabase oficial compartido con Supérate Web.
- Las copias de seguridad seguirán siendo exclusivamente manuales.

## Presupuesto

El desarrollo debe mantenerse dentro del presupuesto aprobado de **0 USD**. No añadir servicios de pago ni activar recursos facturables.

## Compilación y pruebas

GitHub Actions ejecuta validaciones de catálogo y `testDebugUnitTest` sin ensamblar APK ni subir artefactos. La única APK se genera al finalizar la auditoría, para la etapa de pruebas.
