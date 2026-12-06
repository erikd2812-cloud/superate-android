package com.superate.app.data.remote

import com.superate.app.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.postgrest.postgrest
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.post
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Resolves a username server-side and imports the returned Supabase session into Auth.
 * The email address is never returned to or stored by the Android client.
 */
class PasswordUpdatedButGlobalRevocationFailedException(cause: Throwable) :
    IllegalStateException("La contraseña se actualizó, pero no se pudo confirmar el cierre de las demás sesiones.", cause)

class UsernameAuthRemoteDataSource(
    private val supabase: SupabaseClient
) {
    private val httpClient = HttpClient(Android)
    private val json = Json { ignoreUnknownKeys = true }

    @OptIn(kotlin.time.ExperimentalTime::class)
    suspend fun signIn(username: String, password: String): String {
        val normalizedUsername = username.trim().lowercase()
        require(USERNAME_PATTERN.matches(normalizedUsername)) {
            "El nombre de usuario no tiene un formato válido."
        }
        require(password.isNotEmpty()) { "Introduce tu contraseña." }
        require(BuildConfig.SUPABASE_URL == PRODUCTION_PROJECT_URL) {
            "El inicio de sesión está limitado al backend oficial compartido."
        }

        val response = try {
            httpClient.post("${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/username-login") {
                header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                header(HttpHeaders.CacheControl, "no-store")
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(LoginRequest(normalizedUsername, password)))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw IllegalStateException("No se pudo conectar con el servicio de autenticación.", error)
        }

        when (response.status) {
            HttpStatusCode.TooManyRequests ->
                throw IllegalStateException("Demasiados intentos. Espera un minuto e inténtalo de nuevo.")
            HttpStatusCode.Unauthorized ->
                throw IllegalArgumentException("Usuario o contraseña incorrectos, o cuenta sin aprobación.")
            HttpStatusCode.OK -> Unit
            else -> throw IllegalStateException("El servicio de autenticación no está disponible.")
        }

        val tokens = json.decodeFromString<SessionTokens>(response.bodyAsText())
        val session = UserSession(
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            expiresIn = tokens.expiresIn,
            tokenType = tokens.tokenType
        )

        return try {
            supabase.auth.importSession(session)
            supabase.auth.retrieveUserForCurrentSession(updateSession = true).id
        } catch (error: Exception) {
            supabase.auth.clearSession()
            throw IllegalStateException("No se pudo establecer la sesión de forma segura.", error)
        }
    }

    /** Creates an Auth account; the database trigger creates its user_access row as pending. */
    suspend fun signUp(
        fullName: String,
        username: String,
        email: String,
        password: String
    ) {
        val normalizedUsername = username.trim().lowercase()
        require(USERNAME_PATTERN.matches(normalizedUsername)) {
            "El nombre de usuario no tiene un formato válido."
        }
        require(fullName.trim().length >= 2) { "Introduce tu nombre completo." }
        require(email.isNotBlank() && password.isNotEmpty()) { "Completa los datos requeridos." }
        require(BuildConfig.SUPABASE_URL == PRODUCTION_PROJECT_URL) {
            "El registro está limitado al backend oficial compartido."
        }

        supabase.auth.signUpWith(Email) {
            this.email = email.trim().lowercase()
            this.password = password
            data = buildJsonObject {
                put("name", fullName.trim())
                put("username", normalizedUsername)
            }
        }
    }

    /** Sends a privacy-preserving recovery request through the isolated dev Edge Function. */
    suspend fun requestPasswordRecovery(identifier: String) {
        val normalized = identifier.trim().lowercase()
        require(normalized.length in 3..254) { "Introduce un nombre de usuario o correo válido." }
        require(
            normalized.matches(Regex("^[a-z0-9_]{3,20}$")) ||
                normalized.matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))
        ) { "Introduce un nombre de usuario o correo válido." }
        require(BuildConfig.SUPABASE_URL == PRODUCTION_PROJECT_URL) {
            "La recuperación está limitada al backend oficial compartido."
        }

        val response = try {
            httpClient.post("${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/username-recovery") {
                header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                header(HttpHeaders.CacheControl, "no-store")
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(RecoveryRequest(normalized)))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw IllegalStateException("No se pudo conectar con el servicio de recuperación.", error)
        }

        when (response.status) {
            HttpStatusCode.TooManyRequests ->
                throw IllegalStateException("Demasiados intentos. Espera un minuto e inténtalo de nuevo.")
            HttpStatusCode.OK -> Unit
            else -> throw IllegalStateException("El servicio de recuperación no está disponible.")
        }
    }

    /** Changes the password only after Supabase has established a recovery session. */
    suspend fun updatePassword(newPassword: String) {
        require(newPassword.length >= 8) { "La contraseña debe tener al menos 8 caracteres." }
        supabase.auth.updateUser {
            password = newPassword
        }
        try {
            // Revoke the app's device bindings before invalidating Supabase refresh sessions.
            // This also blocks still-unexpired access JWTs on every previously registered device.
            supabase.postgrest.rpc("revoke_all_device_sessions", buildJsonObject {})
            supabase.auth.signOut(SignOutScope.GLOBAL)
        } catch (error: Exception) {
            // Do not leave the recovery session active on this device if global revocation fails.
            runCatching { supabase.auth.signOut() }
            throw PasswordUpdatedButGlobalRevocationFailedException(error)
        }
    }

    suspend fun signOut() {
        supabase.auth.signOut()
    }

    @Serializable
    private data class RecoveryRequest(
        val identifier: String
    )

    @Serializable
    private data class LoginRequest(
        val username: String,
        val password: String
    )

    @Serializable
    private data class SessionTokens(
        @SerialName("access_token") val accessToken: String,
        @SerialName("refresh_token") val refreshToken: String,
        @SerialName("expires_in") val expiresIn: Long,
        @SerialName("token_type") val tokenType: String
    )

    private companion object {
        val USERNAME_PATTERN = Regex("^[a-z0-9_]{3,20}$")
        const val PRODUCTION_PROJECT_URL = "https://stzziwphennkzqhsenlo.supabase.co"
    }
}
