# Claves de seguridad — Supérate APK

Este procedimiento genera dos pares independientes dentro de un runner temporal de GitHub Actions:

1. **RSA offline lease**: la clave privada se configura únicamente como secreto de Supabase DEV `OFFLINE_LEASE_PRIVATE_KEY`; la clave pública DER Base64 se fija en Android y en la Edge Function.
2. **Android Release**: el keystore JKS se conserva como secreto `ANDROID_KEYSTORE_BASE64` en GitHub Actions y se utiliza para firmar las versiones Release.

No se reutiliza la clave del manifiesto de insignias. Nunca pegues claves privadas, keystore, contraseñas ni Base64 del keystore en el chat, issues, commits o archivos del repositorio.

## Generar el material

1. En GitHub abre **Actions**.
2. Selecciona **Generate Supérate security material**.
3. Pulsa **Run workflow** y elige la rama `feat/phase-2-authentication-accounts`.
4. Cuando termine, descarga el artefacto privado `superate-security-material`.
5. El artefacto caduca automáticamente después de un día. Contiene material privado; no lo compartas y elimina el artefacto después de configurar los secretos.

## Clave del lease offline — Supabase DEV

1. Abre `offline-lease-private-key.pem` dentro del artefacto.
2. En el proyecto Supabase DEV de la APK, abre **Project Settings → Edge Functions → Secrets**.
3. Crea el secreto `OFFLINE_LEASE_PRIVATE_KEY` y pega el PEM completo, incluidas las líneas BEGIN/END.
4. Abre `OFFLINE_LEASE_PUBLIC_KEY_DER_BASE64.txt`. Ese contenido no es secreto. Envíame únicamente esa línea pública para fijarla en el verificador Android y en la Edge Function.

No subas la clave privada a GitHub ni a SQL. No la pegues en esta conversación.

## Firma Release — GitHub Actions

En el repositorio `erikd2812-cloud/superate-android`, abre **Settings → Secrets and variables → Actions** y crea estos cuatro Repository secrets:

| Nombre | Contenido |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Contenido completo de `ANDROID_KEYSTORE_BASE64.txt` |
| `ANDROID_KEYSTORE_PASSWORD` | Valor de `ANDROID_KEYSTORE_PASSWORD` en `github-actions-secrets.txt` |
| `ANDROID_KEY_ALIAS` | Valor de `ANDROID_KEY_ALIAS` |
| `ANDROID_KEY_PASSWORD` | Valor de `ANDROID_KEY_PASSWORD` |

Conserva una copia segura del archivo `superate-release.jks` y de sus contraseñas fuera del repositorio. **Perder el keystore o sus contraseñas puede impedir actualizar las instalaciones ya firmadas con esa clave.**

## Verificación

Después de configurar el secreto Supabase, se despliega `issue-offline-lease` con `verify_jwt=true` y se comprueba una emisión firmada. Después de configurar los cuatro secretos de GitHub, CI debe construir el APK Release y validar su firma mediante `apksigner`.

El artefacto Release no se considera firmado ni distribuible hasta que esa verificación pase.
