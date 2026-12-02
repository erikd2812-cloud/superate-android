package com.superate.app.data.notifications

import com.superate.app.BuildConfig
import com.superate.app.auth.SupabaseAuthService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppNotification(
    val id: String,
    val type: String,
    val title: String,
    val body: String,
    val targetType: String,
    val targetId: String,
    val createdAt: String,
    val readAt: String?
)

class NotificationRemoteDataSource(
    private val authService: SupabaseAuthService
) {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY

    suspend fun loadLatest(limit: Int = 50): List<AppNotification> = withContext(Dispatchers.IO) {
        require(limit in 1..100)
        val credentials = authService.chatSessionCredentials()
        val raw = rpc(
            "list_my_notifications",
            JSONObject().put("p_limit", limit).put("p_before", JSONObject.NULL),
            credentials.accessToken
        )
        val rows = JSONArray(raw)
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            AppNotification(
                id = row.getString("notification_id"),
                type = row.getString("notification_type"),
                title = row.getString("title"),
                body = row.getString("body"),
                targetType = row.getString("target_type"),
                targetId = row.getString("target_id"),
                createdAt = row.getString("created_at"),
                readAt = if (row.isNull("read_at")) null else row.optString("read_at")
            )
        }
    }

    suspend fun unreadCount(): Int = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc("count_my_unread_notifications", JSONObject(), credentials.accessToken)
            .trim().trim('"').toIntOrNull()
            ?: throw IllegalStateException("El servidor devolvió un contador de notificaciones no válido.")
    }

    suspend fun markRead(notificationId: String): Boolean = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc(
            "mark_notification_read",
            JSONObject().put("p_notification_id", notificationId),
            credentials.accessToken
        ).trim().toBooleanStrictOrNull()
            ?: throw IllegalStateException("El servidor devolvió un estado de lectura no válido.")
    }

    suspend fun markAllRead(): Int = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc("mark_all_notifications_read", JSONObject(), credentials.accessToken)
            .trim().trim('"').toIntOrNull()
            ?: throw IllegalStateException("El servidor devolvió un resultado no válido.")
    }

    suspend fun registerPushToken(token: String) = withContext(Dispatchers.IO) {
        require(token.length in 20..4096)
        val credentials = authService.chatSessionCredentials()
        rpc(
            "register_my_push_token",
            JSONObject().put("p_token", token),
            credentials.accessToken
        )
    }

    suspend fun unregisterPushToken(token: String) = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc(
            "unregister_my_push_token",
            JSONObject().put("p_token", token),
            credentials.accessToken
        )
    }

    private fun rpc(function: String, payload: JSONObject, accessToken: String): String {
        val connection = (URL("$baseUrl/rest/v1/rpc/$function").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 25_000
            doOutput = true
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val response = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching {
                    JSONObject(response).optString("message")
                        .ifBlank { JSONObject(response).optString("details") }
                }.getOrNull().orEmpty()
                throw IllegalStateException(detail.ifBlank { "El servidor rechazó la operación de notificaciones ($code)." })
            }
            response
        } finally {
            connection.disconnect()
        }
    }
}
