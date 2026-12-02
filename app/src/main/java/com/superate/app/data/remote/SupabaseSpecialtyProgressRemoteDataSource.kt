package com.superate.app.data.remote

import com.superate.app.BuildConfig
import com.superate.app.auth.SecureAuthStore
import com.superate.app.data.local.RoomSpecialtyProgressCache
import com.superate.app.data.local.entity.SpecialtyAccreditationEntity
import com.superate.app.data.local.entity.SpecialtyRequestEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * Authenticated REST/RPC adapter for the signed-in user's personal specialty state.
 * The server remains authoritative; this class never writes directly to protected tables.
 */
class SupabaseSpecialtyProgressRemoteDataSource(
    private val authStore: SecureAuthStore
) {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY

    suspend fun synchronize(cache: RoomSpecialtyProgressCache): Int = withContext(Dispatchers.IO) {
        val session = authStore.read() ?: throw IllegalStateException("No hay una sesión guardada.")
        check(!authStore.isOfflineMode()) {
            "La sincronización requiere conexión y una sesión validada por el servidor."
        }
        check(session.expiresAtEpochSeconds > System.currentTimeMillis() / 1000L) {
            "La sesión expiró. Conéctate de nuevo para renovarla antes de sincronizar."
        }

        val userId = session.userId
        val requests = getRows(
            "/rest/v1/specialty_requests?select=id,user_id,specialty_id,status,submitted_at,reviewed_at,reviewed_by,review_note&user_id=eq.$userId&order=submitted_at.desc",
            session.accessToken
        )
        val accreditations = getRows(
            "/rest/v1/specialty_accreditations?select=id,user_id,specialty_id,source_request_id,accredited_at,origin,approved_by,revoked_at,revoked_by,revocation_reason&user_id=eq.$userId&order=accredited_at.desc",
            session.accessToken
        )

        val requestEntities = requests.map { row ->
            require(row.getString("user_id") == userId) { "El servidor devolvió una solicitud de otra cuenta." }
            SpecialtyRequestEntity(
                requestId = row.getLong("id"),
                userId = userId,
                specialtyId = row.getLong("specialty_id"),
                status = row.getString("status"),
                submittedAtEpochMillis = parseEpochMillis(row.getString("submitted_at")),
                reviewedAtEpochMillis = row.optNullableString("reviewed_at")?.let(::parseEpochMillis),
                reviewedBy = row.optNullableString("reviewed_by"),
                reviewNote = row.optNullableString("review_note")
            )
        }

        val accreditationEntities = accreditations.map { row ->
            require(row.getString("user_id") == userId) { "El servidor devolvió una acreditación de otra cuenta." }
            SpecialtyAccreditationEntity(
                accreditationId = row.getString("id"),
                userId = userId,
                specialtyId = row.getLong("specialty_id"),
                sourceRequestId = if (row.isNull("source_request_id")) null else row.getLong("source_request_id"),
                accreditedAtEpochMillis = parseEpochMillis(row.getString("accredited_at")),
                origin = row.getString("origin"),
                approvedBy = row.optNullableString("approved_by"),
                revokedAtEpochMillis = row.optNullableString("revoked_at")?.let(::parseEpochMillis),
                revokedBy = row.optNullableString("revoked_by"),
                revocationReason = row.optNullableString("revocation_reason")
            )
        }

        cache.replaceSnapshot(userId, requestEntities, accreditationEntities)
        requestEntities.size + accreditationEntities.size
    }

    suspend fun submitRequests(specialtyIds: List<Long>): List<Long> = withContext(Dispatchers.IO) {
        require(specialtyIds.isNotEmpty()) { "Selecciona al menos una especialidad." }
        require(specialtyIds.size <= 20) { "Puedes enviar hasta 20 solicitudes a la vez." }
        require(specialtyIds.all { it > 0 } && specialtyIds.distinct().size == specialtyIds.size) {
            "La selección contiene identificadores inválidos o duplicados."
        }
        val session = authStore.read() ?: throw IllegalStateException("Inicia sesión para enviar solicitudes.")
        check(!authStore.isOfflineMode()) {
            "No se puede confirmar una solicitud sin conexión. La función offline se añadirá en el siguiente bloque."
        }
        check(session.expiresAtEpochSeconds > System.currentTimeMillis() / 1000L) {
            "La sesión expiró. Conéctate de nuevo para renovarla."
        }

        val body = JSONObject().put("p_specialty_ids", JSONArray(specialtyIds))
        val response = request("/rest/v1/rpc/submit_specialty_requests", "POST", body, session.accessToken)
        if (response.code !in 200..299) {
            throw IllegalStateException(serverError(response.body, "No se pudieron enviar las solicitudes."))
        }
        val ids = JSONArray(response.raw)
        List(ids.length()) { index -> ids.getLong(index) }
    }

    private fun getRows(path: String, bearer: String): List<JSONObject> {
        val response = request(path, "GET", JSONObject(), bearer)
        if (response.code !in 200..299) {
            throw IOException(serverError(response.body, "No se pudo sincronizar el estado de especialidades."))
        }
        val rows = JSONArray(response.raw)
        return List(rows.length()) { index -> rows.getJSONObject(index) }
    }

    private data class HttpResult(val code: Int, val body: JSONObject, val raw: String)

    private fun request(path: String, method: String, body: JSONObject, bearer: String): HttpResult {
        val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            doInput = true
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer $bearer")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            if (method != "GET") doOutput = true
        }
        return try {
            if (connection.doOutput) {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpResult(code, runCatching { JSONObject(raw) }.getOrElse { JSONObject() }, raw)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseEpochMillis(value: String): Long = Instant.parse(value).toEpochMilli()

    private fun JSONObject.optNullableString(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    private fun serverError(body: JSONObject, fallback: String): String {
        val message = body.optString("message").ifBlank { body.optString("hint") }
        return message.takeIf { it.isNotBlank() } ?: fallback
    }
}
