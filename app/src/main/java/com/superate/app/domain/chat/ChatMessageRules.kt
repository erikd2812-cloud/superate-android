package com.superate.app.domain.chat

object ChatMessageRules {
    const val MAX_BODY_LENGTH = 2000
    /**
     * Chat is text-only. Empty or whitespace-only messages are rejected.
     * The server remains authoritative for length, account state, restrictions,
     * reply validity, and permissions.
     */
    fun normalizeBody(body: String): String {
        val normalized = body.trim()
        require(normalized.isNotEmpty()) { "Escribe un mensaje antes de enviarlo." }
        require(normalized.length <= MAX_BODY_LENGTH) { "El mensaje no puede superar los 2000 caracteres." }
        return normalized
    }

    fun canEdit(message: ChatMessage, currentUserId: String): Boolean =
        !message.isDeleted && message.authorUserId == currentUserId

    /**
     * The admin permission must be resolved by the backend. This helper only
     * reflects the effective permission already returned by the server.
     */
    fun canDelete(
        message: ChatMessage,
        currentUserId: String,
        canModerateChat: Boolean
    ): Boolean = !message.isDeleted &&
        (message.authorUserId == currentUserId || canModerateChat)
}
