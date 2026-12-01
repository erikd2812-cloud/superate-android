package com.superate.app.auth

import android.os.Build
import com.superate.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

private const val EMAIL_CONFIRMATION_REDIRECT = "superate://auth?flow=confirmation"

class SupabaseAuthService(private val store: SecureAuthStore) {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY

    suspend fun register(fullName: String, username: String, email: String, password: String): String =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("email", email.trim().lowercase())
                .put("password", password)
                .put(
                    "data",
                    JSONObject()
                        .put("name", fullName.trim())
                        .put("public_name", fullName.trim())
                        .put("username", username.trim().lowercase())
                )
            val redirect = URLEncoder.encode(EMAIL_CONFIRMATION_REDIRECT, "UTF-8")
            val result = request("/auth/v1/signup?redirect_to=$redirect", "POST", body, null)
            if (result.code !in 200..299) {
                throw IllegalStateException(registrationError(result.body))
            }
            "Registro recibido. Tu cuenta queda pendiente de aprobación administrativa. Si se requiere verificar el correo, revisa tu bandeja de entrada."
        }

    suspend fun login(username: String, password: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("username", username.trim().lowercase())
            .put("password", password)
        val login = request("/functions/v1/username-login", "POST", body, null)
        if (login.code !in 200..299) {
            throw IllegalStateException(
                when (login.code) {
                    429 -> "Demasiados intentos. Espera un minuto antes de volver a intentarlo."
                    503 -> "El servicio de autenticación no está disponible temporalmente."
                    else -> "Usuario, contraseña o autorización incorrectos. Si acabas de registrarte, espera la aprobación."
                }
            )
        }

        val accessToken = login.body.getString("access_token")
        val refreshToken = login.body.getString("refresh_token")
        val expiresIn = login.body.optLong("expires_in", 3600L)
        val sessionId = UUID.randomUUID().toString()
        val deviceId = store.deviceId()
        val deviceLabel = "Android ${Build.MANUFACTURER} ${Build.MODEL}".take(80)

        val registerBody = JSONObject()
            .put("p_session_id", sessionId)
            .put("p_device_id", deviceId)
            .put("p_device_label", deviceLabel)
        val registration = request("/rest/v1/rpc/register_device_session", "POST", registerBody, accessToken)
        if (registration.code !in 200..299) {
            // Do not retain a usable local session if server-side device authorization failed.
            request("/auth/v1/logout", "POST", JSONObject(), accessToken)
            throw IllegalStateException(deviceSessionError(registration.body))
        }

        store.save(
            StoredAuthSession(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtEpochSeconds = System.currentTimeMillis() / 1000L + expiresIn,
                sessionId = sessionId
            )
        )
        "Sesión iniciada y dispositivo autorizado."
    }

    suspend fun logout(): String = withContext(Dispatchers.IO) {
        val session = store.read()
        if (session != null) {
            val revoked = request(
                "/rest/v1/rpc/revoke_device_session",
                "POST",
                JSONObject().put("p_session_id", session.sessionId),
                session.accessToken
            )
            if (revoked.code !in 200..299) {
                throw IllegalStateException("No se pudo revocar la sesión en el servidor. Se conserva la sesión local para evitar dejar un dispositivo autorizado sin control.")
            }
            request("/auth/v1/logout", "POST", JSONObject(), session.accessToken)
        }
        store.clear()
        "Sesión cerrada."
    }

    suspend fun confirmEmail(accessToken: String): String = withContext(Dispatchers.IO) {
        val result = request("/auth/v1/user", "GET", JSONObject(), accessToken)
        if (result.code !in 200..299) {
            throw IllegalStateException("No se pudo confirmar el correo. El enlace puede haber caducado; solicita uno nuevo.")
        }
        if (result.body.optString("email_confirmed_at").isBlank()) {
            throw IllegalStateException("Supabase todavía no confirma el correo. Abre el enlace original del mensaje e inténtalo otra vez.")
        }
        "Correo confirmado. Tu solicitud de cuenta sigue pendiente de aprobación administrativa."
    }

    suspend fun updatePassword(accessToken: String, newPassword: String): String = withContext(Dispatchers.IO) {
        val result = request(
            "/auth/v1/user",
            "PUT",
            JSONObject().put("password", newPassword),
            accessToken
        )
        if (result.code !in 200..299) {
            throw IllegalStateException("No se pudo actualizar la contraseña. Solicita un nuevo enlace de recuperación e inténtalo otra vez.")
        }
        "Contraseña actualizada. Ya puedes iniciar sesión con tu nueva contraseña."
    }

    suspend fun recover(identifier: String): String = withContext(Dispatchers.IO) {
        val result = request(
            "/functions/v1/username-recovery",
            "POST",
            JSONObject().put("identifier", identifier.trim()),
            null
        )
        if (result.code !in 200..299) {
            throw IllegalStateException(
                if (result.code == 429) "Has realizado demasiados intentos. Espera un momento."
                else "No fue posible procesar la solicitud ahora. Inténtalo más tarde."
            )
        }
        result.body.optString(
            "message",
            "Si la cuenta existe y está habilitada, recibirás instrucciones para recuperar el acceso."
        )
    }

    private data class HttpResult(val code: Int, val body: JSONObject)

    private fun request(path: String, method: String, body: JSONObject, bearer: String?): HttpResult {
        val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            doInput = true
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
            if (method != "GET") doOutput = true
        }
        return try {
            if (connection.doOutput) {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpResult(code, runCatching { JSONObject(text) }.getOrElse { JSONObject() })
        } finally {
            connection.disconnect()
        }
    }

    private fun registrationError(body: JSONObject): String {
        val message = body.optString("msg", body.optString("message", body.optString("error_description", "")))
        return when {
            message.contains("already registered", true) || message.contains("already been registered", true) ->
                "Ese correo ya está registrado."
            message.contains("username", true) && (message.contains("duplicate", true) || message.contains("unique", true)) ->
                "Ese nombre de usuario ya está en uso."
            message.contains("password", true) -> "La contraseña no cumple los requisitos del servidor."
            else -> "No se pudo enviar el registro. Revisa los datos e inténtalo de nuevo."
        }
    }

    private fun deviceSessionError(body: JSONObject): String {
        val message = body.optString("message", body.optString("details", ""))
        return when {
            message.contains("DEVICE_SESSION_LIMIT_REACHED", true) ->
                "Has alcanzado el límite de dispositivos autorizados. Primero debes elegir uno para desconectarlo."
            message.contains("approved", true) || message.contains("autorización", true) ->
                "La cuenta todavía no está aprobada o no tiene permiso para iniciar sesión."
            else -> "La autenticación fue correcta, pero el servidor no pudo autorizar este dispositivo. No se guardó la sesión."
        }
    }
}
