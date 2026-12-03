package com.superate.app.data.chat

import com.superate.app.BuildConfig
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.data.local.entity.ChatMessageCacheEntity
import com.superate.app.domain.chat.ChatBadge
import com.superate.app.domain.chat.ChatMessage
import com.superate.app.domain.chat.ChatMessagePage
import com.superate.app.domain.chat.ChatReaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

class ChatRemoteDataSource(
    private val authService: SupabaseAuthService
) {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY

    suspend fun loadMessages(beforeId: Long? = null, limit: Int = 40): ChatMessagePage =
        withContext(Dispatchers.IO) {
            require(limit in 1..100)
            val credentials = authService.chatSessionCredentials()
            val payload = JSONObject()
                .put("p_before_id", beforeId ?: JSONObject.NULL)
                .put("p_limit", limit)
            val raw = rpc("chat_list_messages", payload, credentials.accessToken)
            val response = JSONObject(raw)
            val rows = response.optJSONArray("messages") ?: JSONArray()
            val messages = List(rows.length()) { index ->
                parseMessage(rows.getJSONObject(index))
            }
            ChatMessagePage(
                messages = messages,
                nextOlderCursor = if (response.isNull("next_cursor")) null else response.optLong("next_cursor"),
                hasMore = response.optBoolean("has_more")
            )
        }

    suspend fun sendMessage(body: String, replyToId: Long? = null, clientRequestId: String): Long =
        withContext(Dispatchers.IO) {
            val credentials = authService.chatSessionCredentials()
            val result = rpc(
                "chat_send_message",
                JSONObject().put("p_body", body)
                    .put("p_reply_to_id", replyToId ?: JSONObject.NULL)
                    .put("p_client_request_id", clientRequestId),
                credentials.accessToken
            )
            result.trim().trim('"').toLongOrNull()
                ?: throw IllegalStateException("El servidor no devolvió el identificador del mensaje.")
        }

    suspend fun editMessage(messageId: Long, body: String): Boolean =
        rpcBoolean("chat_edit_message", JSONObject()
            .put("p_message_id", messageId).put("p_body", body))

    suspend fun deleteMessage(messageId: Long): Boolean =
        rpcBoolean("chat_delete_message", JSONObject().put("p_message_id", messageId))

    suspend fun toggleReaction(messageId: Long, emoji: String): Boolean =
        rpcBoolean("chat_toggle_reaction", JSONObject()
            .put("p_message_id", messageId).put("p_emoji", emoji))

    suspend fun markRead() = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc("chat_mark_read", JSONObject(), credentials.accessToken)
    }

    suspend fun unreadCount(): Long = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc("chat_unread_count", JSONObject(), credentials.accessToken)
            .trim().trim('"').toLongOrNull() ?: 0L
    }

    suspend fun setMessageFlags(messageId: Long, pinned: Boolean, announcement: Boolean): Boolean =
        rpcBoolean("chat_set_message_flags", JSONObject()
            .put("p_message_id", messageId)
            .put("p_pinned", pinned)
            .put("p_announcement", announcement))

    suspend fun setRestriction(
        targetUserId: String,
        mutedUntil: String?,
        blocked: Boolean,
        reason: String?
    ): Boolean = rpcBoolean(
        "chat_set_restriction",
        JSONObject()
            .put("p_target_user_id", targetUserId)
            .put("p_muted_until", mutedUntil ?: JSONObject.NULL)
            .put("p_blocked", blocked)
            .put("p_reason", reason ?: JSONObject.NULL)
    )

    private suspend fun rpcBoolean(function: String, payload: JSONObject): Boolean = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc(function, payload, credentials.accessToken).trim().toBooleanStrictOrNull()
            ?: throw IllegalStateException("Respuesta no válida del servidor.")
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
                throw IllegalStateException(detail.ifBlank { "El servidor rechazó la operación de chat ($code)." })
            }
            response
        } finally {
            connection.disconnect()
        }
    }

    private fun parseMessage(row: JSONObject): ChatMessage {
        val reactions = row.optJSONArray("reactions") ?: JSONArray()
        val badges = row.optJSONArray("badges") ?: JSONArray()
        return ChatMessage(
            id = row.getLong("id"),
            authorUserId = row.getString("author_user_id"),
            authorUsername = row.optString("author_username"),
            authorIsAdmin = row.optBoolean("author_is_admin"),
            body = nullableString(row, "body"),
            replyToId = if (row.isNull("reply_to_id")) null else row.optLong("reply_to_id"),
            isAnnouncement = row.optBoolean("is_announcement"),
            pinnedAt = nullableString(row, "pinned_at"),
            createdAt = row.getString("created_at"),
            editedAt = nullableString(row, "edited_at"),
            deletedAt = nullableString(row, "deleted_at"),
            deletedBy = nullableString(row, "deleted_by"),
            reactions = List(reactions.length()) { index ->
                val reaction = reactions.getJSONObject(index)
                ChatReaction(
                    emoji = reaction.getString("emoji"),
                    count = reaction.optInt("count"),
                    reactedByCurrentUser = reaction.optBoolean("reacted_by_current_user")
                )
            },
            badges = List(badges.length()) { index ->
                val badge = badges.getJSONObject(index)
                ChatBadge(badge.getString("name"), badge.getString("color"))
            }
        )
    }

    private fun nullableString(row: JSONObject, key: String): String? =
        if (row.isNull(key)) null else row.optString(key).takeIf { it.isNotBlank() && it != "null" }

    companion object {
        fun toCache(ownerUserId: String, message: ChatMessage): ChatMessageCacheEntity {
            val reactions = JSONArray().apply {
                message.reactions.forEach { reaction ->
                    put(JSONObject()
                        .put("emoji", reaction.emoji)
                        .put("count", reaction.count)
                        .put("reacted_by_current_user", reaction.reactedByCurrentUser))
                }
            }
            val badges = JSONArray().apply {
                message.badges.forEach { badge ->
                    put(JSONObject().put("name", badge.name).put("color", badge.colorHex))
                }
            }
            return ChatMessageCacheEntity(
                ownerUserId = ownerUserId,
                messageId = message.id,
                authorUserId = message.authorUserId,
                authorUsername = message.authorUsername,
                authorIsAdmin = message.authorIsAdmin,
                body = message.body,
                replyToId = message.replyToId,
                isAnnouncement = message.isAnnouncement,
                pinnedAt = message.pinnedAt,
                createdAt = message.createdAt,
                createdAtEpochMillis = runCatching { Instant.parse(message.createdAt).toEpochMilli() }.getOrDefault(0L),
                editedAt = message.editedAt,
                deletedAt = message.deletedAt,
                deletedBy = message.deletedBy,
                reactionsJson = reactions.toString(),
                badgesJson = badges.toString()
            )
        }

        fun fromCache(row: ChatMessageCacheEntity): ChatMessage {
            val reactions = JSONArray(row.reactionsJson)
            val badges = JSONArray(row.badgesJson)
            return ChatMessage(
                id = row.messageId,
                authorUserId = row.authorUserId,
                authorUsername = row.authorUsername,
                authorIsAdmin = row.authorIsAdmin,
                body = row.body,
                replyToId = row.replyToId,
                isAnnouncement = row.isAnnouncement,
                pinnedAt = row.pinnedAt,
                createdAt = row.createdAt,
                editedAt = row.editedAt,
                deletedAt = row.deletedAt,
                deletedBy = row.deletedBy,
                reactions = List(reactions.length()) { index ->
                    val item = reactions.getJSONObject(index)
                    ChatReaction(item.getString("emoji"), item.optInt("count"), item.optBoolean("reacted_by_current_user"))
                },
                badges = List(badges.length()) { index ->
                    val item = badges.getJSONObject(index)
                    ChatBadge(item.getString("name"), item.getString("color"))
                }
            )
        }
    }
}
