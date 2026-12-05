package com.superate.app.data.remote

import android.content.Context
import com.superate.app.BuildConfig
import com.superate.app.core.security.EncryptedAuthStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** Private profile-photo transport. The service-role key is never present in this client. */
class ProfilePhotoRemoteDataSource(context: Context) {
    private val authStorage = EncryptedAuthStorage(context.applicationContext)
    private val httpClient = HttpClient(Android)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun upload(targetUserId: String, bytes: ByteArray, mimeType: String): ProfilePhotoUpdate {
        require(BuildConfig.SUPABASE_URL == PRODUCTION_PROJECT_URL) {
            "Las fotografías deben utilizar el backend oficial compartido."
        }
        require(bytes.isNotEmpty() && bytes.size <= MAX_PHOTO_BYTES) {
            "La fotografía debe pesar como máximo 5 MB."
        }
        require(mimeType in ALLOWED_MIME_TYPES) { "Formato de imagen no admitido." }

        val bearer = authorizationHeader()
        val response = httpClient.post("${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/profile-photo") {
            header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            header(HttpHeaders.Authorization, bearer)
            header(HttpHeaders.CacheControl, "no-store")
            header("x-target-user-id", targetUserId)
            contentType(ContentType.parse(mimeType))
            setBody(bytes)
        }
        if (response.status == HttpStatusCode.TooManyRequests) {
            throw IllegalStateException("Solo puedes cambiar tu fotografía una vez cada 30 días.")
        }
        if (response.status != HttpStatusCode.OK) {
            throw IllegalStateException(photoError(response.bodyAsText()))
        }
        return json.decodeFromString<ProfilePhotoUpdate>(response.bodyAsText())
    }

    suspend fun download(targetUserId: String): ByteArray {
        val bearer = authorizationHeader()
        val response = httpClient.get("${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/profile-photo?user_id=$targetUserId") {
            header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            header(HttpHeaders.Authorization, bearer)
            header(HttpHeaders.CacheControl, "no-store")
        }
        if (response.status == HttpStatusCode.NotFound) return ByteArray(0)
        if (response.status != HttpStatusCode.OK) {
            throw IllegalStateException(photoError(response.bodyAsText()))
        }
        return response.bodyAsBytes()
    }

    suspend fun delete(targetUserId: String): ProfilePhotoUpdate {
        val bearer = authorizationHeader()
        val response = httpClient.delete("${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/profile-photo") {
            header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            header(HttpHeaders.Authorization, bearer)
            header(HttpHeaders.CacheControl, "no-store")
            header("x-target-user-id", targetUserId)
        }
        if (response.status == HttpStatusCode.TooManyRequests) {
            throw IllegalStateException("Solo puedes cambiar tu fotografía una vez cada 30 días.")
        }
        if (response.status != HttpStatusCode.OK) {
            throw IllegalStateException(photoError(response.bodyAsText()))
        }
        return json.decodeFromString<ProfilePhotoUpdate>(response.bodyAsText())
    }

    private suspend fun authorizationHeader(): String {
        val session = authStorage.loadSession()
            ?: throw IllegalStateException("No existe una sesión autenticada para acceder a la fotografía.")
        return "Bearer ${session.accessToken}"
    }

    private fun photoError(body: String): String = when {
        body.contains("PHOTO_CHANGE_COOLDOWN") ->
            "Solo puedes cambiar tu fotografía una vez cada 30 días."
        body.contains("PHOTO_NOT_AUTHORIZED") ->
            "No tienes permiso para acceder a esta fotografía."
        body.contains("IMAGE_TOO_LARGE") ->
            "La fotografía no puede superar los 5 MB."
        body.contains("UNSUPPORTED_IMAGE_TYPE") ->
            "Usa una imagen JPG, PNG o WebP."
        else -> "No se pudo procesar la fotografía de perfil."
    }

    @Serializable
    data class ProfilePhotoUpdate(
        @SerialName("photo_key") val photoKey: String? = null,
        @SerialName("sha256") val sha256: String? = null,
        @SerialName("updated_at") val updatedAt: String? = null,
        val unchanged: Boolean = false
    )

    private companion object {
        const val PRODUCTION_PROJECT_URL = "https://stzziwphennkzqhsenlo.supabase.co"
        const val MAX_PHOTO_BYTES = 5 * 1024 * 1024
        val ALLOWED_MIME_TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}
