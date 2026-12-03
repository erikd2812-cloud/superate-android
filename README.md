# Supérate APK

Aplicación Android nativa de Supérate.

**Eslogan:** El límite está en seguir creciendo.

## Estado

Integración de las fases 3 y 4 en auditoría dentro de la Fase 5.1. No considerar esta rama una APK de distribución ni iniciar pruebas físicas/E2E hasta que la integración completa, el backend y el CI estén aprobados.

## Arquitectura

- Kotlin y Jetpack Compose; Android mínimo API 28 (Android 9), objetivo API 36.
- Room con SQLCipher para persistencia local cifrada; claves protegidas mediante Android Keystore.
- Catálogo offline-first: 519 especialidades, categorías, niveles, prerrequisitos y 519 insignias oficiales empaquetadas.
- Insignias privadas en caché local, validadas mediante hashes SHA-256 y manifiesto firmado RSA/SHA-256.
- Chat grupal con persistencia local de mensajes y sincronización Realtime. El chat no muestra fotografías de perfil.
- Bandeja de notificaciones y push mediante Firebase Cloud Messaging. Los avisos NEWS son exclusivamente in-app; la base de datos, la Edge Function y el cliente Android rechazan su entrega push.
- Panel administrativo con control de permisos por área, auditoría, gestión de usuarios, solicitudes, acreditaciones, sesiones, chat y reportes.
- Doce temas: Claro, Oscuro, Automático, Rosa, Magenta, Violeta, Verde, Amarillo, Naranja, Azul, Nocturno y Ártico.
- Logo maestro incluido en el paquete y copiado al almacenamiento privado local durante el arranque.
- La APK usa únicamente el proyecto Supabase DEV `fhmnovnowavuzcieulkq`; no modificar ni conectar Supérate Web ni Supabase de producción.

## Sesiones y modo sin conexión

- Sesiones online administradas por Supabase Auth y un registro de dispositivos en el servidor.
- Tras una sesión aprobada, el servidor emite una licencia offline firmada y vinculada al usuario, dispositivo, sesión de la APK y versión de autorización.
- La licencia se guarda cifrada con Android Keystore y se valida con firma RSA, reloj monotónico confiable y contador de arranque.
- Vigencia máxima: siete días; reiniciar el dispositivo invalida la licencia offline.
- El modo offline es de solo lectura salvo las solicitudes de especialidades, que pueden quedar en cola local para sincronizarse cuando vuelva la conexión.
- No se permite cerrar sesión ni revocar dispositivos sin conexión.
- Una cuenta suspendida o no aprobada permanece en modo de solo lectura.

## Versionado

- Versión visible objetivo: `2.0.0.700.03`.
- En las actualizaciones ordinarias solo aumenta el último bloque.
- `versionCode` Android inicial: `200070003`; la siguiente revisión será `200070004`.
- Las compilaciones debug usan un identificador de aplicación separado.

## ABI

- `arm64-v8a`
- `armeabi-v7a`

## Identificador

`com.superate.app`

## Supabase DEV y migraciones

- Proyecto exclusivo de desarrollo: `fhmnovnowavuzcieulkq`.
- Las 60 migraciones aplicadas en DEV están representadas por archivos SQL en `supabase/migrations`.
- `docs/supabase-dev-migration-ledger.json` conserva la instantánea de versiones y nombres del historial DEV.
- `scripts/verify_migration_history.py` valida que no falte ninguna migración ni haya versiones duplicadas.
- Cinco archivos históricos ausentes fueron reconstruidos desde definiciones vivas verificadas. Las claves de firma permanecen en Supabase Vault y no se guardan en Git.
- No volver a ejecutar migraciones ya aplicadas ni aplicar SQL manualmente sin una revisión específica.

## Seguridad y presupuesto

- No guardar service-role keys, contraseñas, tokens privados ni secretos de firma en el repositorio o en la APK.
- Las claves Firebase cliente se inyectan desde variables de GitHub; la cuenta de servicio FCM y el secreto del webhook permanecen en configuración segura del servidor.
- Las Edge Functions y tablas privadas aplican validación de identidad, sesión, rol y permisos.
- Copias de seguridad exclusivamente manuales.
- Presupuesto de desarrollo: **0 USD**. No añadir servicios de pago ni activar recursos facturables.

## CI

GitHub Actions verifica:

1. Los 519 archivos JPEG oficiales y sus hashes.
2. El logo maestro y el icono de lanzamiento.
3. La correspondencia exacta de las 59 migraciones con el historial DEV.
4. Pruebas unitarias Android.
5. APK Debug y APK Release; Release se verifica firmado cuando se configuran las credenciales de firma.

Los artefactos de CI son temporales y no constituyen una publicación. La APK final solo se declara lista tras completar Fase 5.1, Fase 5.2 y Fase 5.3.
