# Claves de seguridad — Supérate APK

## Entornos y claves de backend

La variante Android `production` utiliza el proyecto Supabase oficial compartido con Supérate Web: `stzziwphennkzqhsenlo`. Las claves privadas de servidor permanecen exclusivamente en **Project Settings → Edge Functions → Secrets** de ese proyecto.

| Secreto | Uso | Estado de validación |
|---|---|---|
| `APK_CATALOG_PRIVATE_KEY` | Firma RSA del manifiesto de insignias | La comprobación CI del manifiesto de producción pasa. |
| `OFFLINE_LEASE_PRIVATE_KEY` | Firma RSA de autorizaciones offline | La comprobación CI de la clave pública de producción pasa. |
| `FCM_SERVICE_ACCOUNT_JSON` | Credencial de servidor para Firebase Cloud Messaging del proyecto `superate-apk` | Pendiente de configuración/validación; bloquea la distribución con push operativo. |

No copies estos valores a GitHub, SQL, archivos del repositorio, APK ni a esta conversación. Nunca compartas una clave privada o el JSON de una cuenta de servicio en el chat.

La variante `development` conserva su proyecto DEV separado. No debe usarse como backend de una compilación distribuible.

## Firma Android Release

El keystore JKS se conserva como secreto en GitHub Actions del repositorio `erikd2812-cloud/superate-android`. Se requieren estos cuatro Repository secrets:

| Nombre | Contenido |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Contenido Base64 del keystore JKS |
| `ANDROID_KEYSTORE_PASSWORD` | Contraseña del keystore |
| `ANDROID_KEY_ALIAS` | Alias de la clave de firma |
| `ANDROID_KEY_PASSWORD` | Contraseña de la clave |

Conserva una copia segura del archivo `superate-release.jks` y de sus contraseñas fuera del repositorio. **Perder o reemplazar el keystore puede impedir actualizar las instalaciones firmadas con esa identidad.** No regeneres ni sustituyas el keystore para una compilación de distribución.

## Verificación obligatoria antes de publicar

1. La variante production debe compilar apuntando al proyecto Supabase oficial.
2. CI debe validar el manifiesto de catálogo y las claves públicas RSA de producción.
3. La compilación Release debe estar firmada con el keystore de distribución establecido.
4. `apksigner` debe verificar la firma y el certificado SHA-256 debe coincidir con la identidad de distribución aprobada.
5. El paquete debe ser `com.superate.app` y la versión/código deben ser los aprobados.
6. La comprobación FCM debe autenticar la cuenta de servicio del proyecto `superate-apk` mediante `validate_only`, sin enviar mensajes.

El artefacto Release no se considera distribuible hasta que todas estas comprobaciones pasen. No se deben pegar secretos en el chat para resolver fallos de configuración; los secretos se cargan directamente en el panel de Supabase o GitHub indicado.
