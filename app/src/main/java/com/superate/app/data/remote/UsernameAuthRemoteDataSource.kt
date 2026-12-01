package com.superate.app.data.remote

import com.superate.app.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserSession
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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Resolves a username server-side and imports the returned Supabase session into Auth.
 * The email address is never returned to or stored by the Android client.
 */
class UsernameAuthRemoteDataSource(
    private val supabase: SupabaseClient
) {
    private val httpClient = HttpClient(Android)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun signIn(username: String, password: String): String {
        val normalizedUsername = username.trim().lowercase()
        require(USERNAME_PATTERN.matches(normalizedUsername)) {
            "El nombre de usuario no tiene un formato válido."
        }
        require(password.isNotEmpty()) { "Introduce tu contraseña." }
        require(BuildConfig.SUPABASE_URL == DEVELOPMENT_PROJECT_URL) {
            "El inicio de sesión está limitado al backend aislado de desarrollo."
        }

        val response = httpClient.post("$DEVELOPMENT_PROJECT_URL/functions/v1/username-login") {
            header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            header(HttpHeaders.CacheControl, "no-store")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest(normalizedUsername, password)))
        }

        if (response.status == HttpStatusCode.TooManyRequests) {
            throw IllegalStateException("Demasiados intentos. Espera un minuto e inténtalo de nuevo.")
        }
        if (response.status != HttpStatusCode.OK) {
            throw IllegalArgumentException("Usuario o contraseña incorrectos, o cuenta sin aprobación.")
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

    suspend fun signOut() {
        supabase.auth.signOut()
    }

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
        const val DEVELOPMENT_PROJECT_URL = "https://fhmnovnowavuzcieulkq.supabase.co"
    }
}
