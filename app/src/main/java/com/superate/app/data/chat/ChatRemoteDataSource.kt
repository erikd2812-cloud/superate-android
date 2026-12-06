package com.superate.app.data.chat

import com.superate.app.BuildConfig
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.data.local.entity.ChatMessageCacheEntity
import com.superate.app.domain.chat.ChatBadge
import com.superate.app.domain.chat.CommunityBadge
import com.superate.app.domain.chat.CommunityBadgeAssignment
import com.superate.app.domain.chat.CommunityMember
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
            val cursor = beforeId?.let { "&id=lt.$it" }.orEmpty()
            val messageRows = JSONArray(restGet(
                "/rest/v1/community_messages?select=id,author_user_id,author_username,author_is_admin,body,reply_to_id,is_announcement,pinned_at,created_at,edited_at,deleted_at,deleted_by&order=id.desc&limit=$limit$cursor",
                credentials.accessToken
            ))
            val ids = List(messageRows.length()) { index -> messageRows.getJSONObject(index).getLong("id") }
            val reactionsByMessage = mutableMapOf<Long, MutableList<JSONObject>>()
            val badgesByUser = mutableMapOf<String, MutableList<ChatBadge>>()

            if (ids.isNotEmpty()) {
                val idFilter = ids.joinToString(",")
                val reactionRows = JSONArray(restGet(
                    "/rest/v1/community_message_reactions?select=message_id,user_id,emoji&message_id=in.($idFilter)",
                    credentials.accessToken
                ))
                for (index in 0 until reactionRows.length()) {
                    val row = reactionRows.getJSONObject(index)
                    reactionsByMessage.getOrPut(row.getLong("message_id")) { mutableListOf() }.add(row)
                }

                val authorIds = (0 until messageRows.length())
                    .map { messageRows.getJSONObject(it).getString("author_user_id") }
                    .distinct()
                if (authorIds.isNotEmpty()) {
                    val authorFilter = authorIds.joinToString(",")
                    val assignments = JSONArray(restGet(
                        "/rest/v1/community_user_badges?select=user_id,badge_id&user_id=in.($authorFilter)",
                        credentials.accessToken
                    ))
                    val badgeIds = (0 until assignments.length())
                        .map { assignments.getJSONObject(it).getLong("badge_id") }
                        .distinct()
                    if (badgeIds.isNotEmpty()) {
                        val badgeRows = JSONArray(restGet(
                            "/rest/v1/community_badges?select=id,name,color&id=in.(${badgeIds.joinToString(",")})",
                            credentials.accessToken
                        ))
                        val badgeById = (0 until badgeRows.length()).associate { index ->
                            val badge = badgeRows.getJSONObject(index)
                            badge.getLong("id") to ChatBadge(badge.getString("name"), badge.getString("color"))
                        }
                        for (index in 0 until assignments.length()) {
                            val assignment = assignments.getJSONObject(index)
                            val badge = badgeById[assignment.getLong("badge_id")] ?: continue
                            badgesByUser.getOrPut(assignment.getString("user_id")) { mutableListOf() }.add(badge)
                        }
                    }
                }
            }

            val messages = List(messageRows.length()) { index ->
                val row = messageRows.getJSONObject(index)
                val messageId = row.getLong("id")
                val grouped = reactionsByMessage[messageId].orEmpty().groupBy { it.getString("emoji") }
                val reactionSummary = JSONArray().apply {
                    grouped.forEach { (emoji, entries) ->
                        put(JSONObject()
                            .put("emoji", emoji)
                            .put("count", entries.size)
                            .put("reacted_by_current_user", entries.any { it.optString("user_id") == "${credentials.userId}" }))
                    }
                }
                val parsed = JSONObject(row.toString())
                    .put("reactions", reactionSummary)
                    .put("badges", JSONArray().apply {
                        badgesByUser[row.getString("author_user_id")].orEmpty().forEach { badge ->
                            put(JSONObject().put("name", badge.name).put("color", badge.colorHex))
                        }
                    })
                parseMessage(parsed)
            }.reversed()

            ChatMessagePage(
                messages = messages,
                nextOlderCursor = if (messageRows.length() == limit) ids.lastOrNull() else null,
                hasMore = messageRows.length() == limit
            )
        }

    suspend fun sendMessage(body: String, replyToId: Long? = null, clientRequestId: String, isAnnouncement: Boolean = false): Long =
        withContext(Dispatchers.IO) {
            val credentials = authService.chatSessionCredentials()
            val raw = rpc(
                "community_send_message",
                JSONObject()
                    .put("p_body", body)
                    .put("p_reply_to_id", replyToId ?: JSONObject.NULL)
                    .put("p_is_announcement", isAnnouncement)
                    .put("p_client_request_id", clientRequestId),
                credentials.accessToken
            )
            val message = runCatching { JSONObject(raw) }.getOrNull()
                ?: runCatching { JSONArray(raw).optJSONObject(0) }.getOrNull()
                ?: throw IllegalStateException("El servidor no devolvió el mensaje.")
            message.getLong("id")
        }

    suspend fun editMessage(messageId: Long, body: String): Boolean = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc("community_edit_message", JSONObject().put("p_message_id", messageId).put("p_body", body), credentials.accessToken)
        true
    }

    suspend fun deleteMessage(messageId: Long): Boolean = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc("community_delete_message", JSONObject().put("p_message_id", messageId), credentials.accessToken)
        true
    }

    suspend fun toggleReaction(messageId: Long, emoji: String): Boolean = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc(
            "community_toggle_reaction",
            JSONObject().put("p_message_id", messageId).put("p_emoji", emoji),
            credentials.accessToken
        ).trim().toBooleanStrictOrNull()
            ?: throw IllegalStateException("Respuesta no válida al guardar la reacción.")
    }

    suspend fun markRead() = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc("community_mark_chat_read", JSONObject(), credentials.accessToken)
    }

    suspend fun unreadCount(): Long = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        rpc("community_get_unread_count", JSONObject(), credentials.accessToken)
            .trim().trim('"').toLongOrNull() ?: 0L
    }

    @Suppress("UNUSED_PARAMETER")
    suspend fun setMessageFlags(messageId: Long, pinned: Boolean, announcement: Boolean): Boolean {
        val credentials = authService.chatSessionCredentials()
        rpc(
            "community_set_message_flags",
            JSONObject()
                .put("p_message_id", messageId)
                .put("p_pinned", pinned)
                .put("p_announcement", announcement),
            credentials.accessToken
        )
        return true
    }

    suspend fun setRestriction(
        targetUserId: String,
        mutedUntil: String?,
        blocked: Boolean,
        reason: String?
    ): Boolean = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        val action = when {
            blocked -> "block"
            mutedUntil != null -> "mute"
            else -> {
                val encodedId = java.net.URLEncoder.encode(targetUserId, "UTF-8")
                val rows = JSONArray(restGet(
                    "/rest/v1/community_chat_restrictions?select=blocked_at&user_id=eq.$encodedId",
                    credentials.accessToken
                ))
                if (!rows.isNull(0) && !rows.optJSONObject(0).isNull("blocked_at")) "unblock" else "unmute"
            }
        }
        rpc(
            "community_set_user_restriction",
            JSONObject()
                .put("p_user_id", targetUserId)
                .put("p_action", action)
                .put("p_muted_until", mutedUntil ?: JSONObject.NULL)
                .put("p_reason", reason ?: JSONObject.NULL),
            credentials.accessToken
        )
        true
    }

    suspend fun loadCommunityMembers(): List<CommunityMember> = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        val rows = JSONArray(rpc("community_get_members", JSONObject(), credentials.accessToken))
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            CommunityMember(
                userId = row.getString("user_id"),
                username = row.optString("username"),
                mutedUntil = nullableString(row, "muted_until"),
                blockedAt = nullableString(row, "blocked_at")
            )
        }
    }

    suspend fun loadCommunityBadges(): List<CommunityBadge> = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        val rows = JSONArray(restGet(
            "/rest/v1/community_badges?select=id,name,color&order=name.asc",
            credentials.accessToken
        ))
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            CommunityBadge(row.getLong("id"), row.getString("name"), row.getString("color"))
        }
    }

    suspend fun loadCommunityBadgeAssignments(): List<CommunityBadgeAssignment> = withContext(Dispatchers.IO) {
        val credentials = authService.chatSessionCredentials()
        val rows = JSONArray(restGet(
            "/rest/v1/community_user_badges?select=user_id,badge_id",
            credentials.accessToken
        ))
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            CommunityBadgeAssignment(row.getString("user_id"), row.getLong("badge_id"))
        }
    }

    suspend fun createCommunityBadge(name: String, color: String) = withContext(Dispatchers.IO) {
        require(name.trim().length in 2..30 && color.matches(Regex("^#[0-9A-Fa-f]{6}$")))
        val credentials = authService.chatSessionCredentials()
        rpc("community_create_badge", JSONObject().put("p_name", name.trim()).put("p_color", color), credentials.accessToken)
    }

    suspend fun updateCommunityBadge(id: Long, name: String, color: String) = withContext(Dispatchers.IO) {
        require(id > 0 && name.trim().length in 2..30 && color.matches(Regex("^#[0-9A-Fa-f]{6}$")))
        val credentials = authService.chatSessionCredentials()
        rpc(
            "community_update_badge",
            JSONObject().put("p_badge_id", id).put("p_name", name.trim()).put("p_color", color),
            credentials.accessToken
        )
    }

    suspend fun deleteCommunityBadge(id: Long) = withContext(Dispatchers.IO) {
        require(id > 0)
        val credentials = authService.chatSessionCredentials()
        rpc("community_delete_badge", JSONObject().put("p_badge_id", id), credentials.accessToken)
    }

    suspend fun assignCommunityBadge(userId: String, badgeId: Long) = withContext(Dispatchers.IO) {
        require(badgeId > 0)
        val credentials = authService.chatSessionCredentials()
        rpc(
            "community_assign_badge",
            JSONObject().put("p_user_id", userId).put("p_badge_id", badgeId),
            credentials.accessToken
        )
    }

    suspend fun unassignCommunityBadge(userId: String, badgeId: Long) = withContext(Dispatchers.IO) {
        require(badgeId > 0)
        val credentials = authService.chatSessionCredentials()
        rpc(
            "community_unassign_badge",
            JSONObject().put("p_user_id", userId).put("p_badge_id", badgeId),
            credentials.accessToken
        )
    }

    private fun restGet(path: String, accessToken: String): String {
        val connection = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = connection.responseCode
            val response = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(response).optString("message") }.getOrNull().orEmpty()
                throw IllegalStateException(detail.ifBlank { "Supabase rechazó la consulta del chat (HTTP $code)." })
            }
            response
        } finally {
            connection.disconnect()
        }
    }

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
