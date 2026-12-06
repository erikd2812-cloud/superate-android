package com.superate.app.domain.chat

/**
 * A single message in Supérate's one shared group chat.
 * Deliberately contains no avatar, profile-photo, attachment, private-room,
 * or direct-message fields.
 */
data class ChatMessage(
    val id: Long,
    val authorUserId: String,
    val authorUsername: String,
    val authorIsAdmin: Boolean,
    val body: String?,
    val replyToId: Long?,
    val isAnnouncement: Boolean,
    val pinnedAt: String?,
    val createdAt: String,
    val editedAt: String?,
    val deletedAt: String?,
    val deletedBy: String?,
    val reactions: List<ChatReaction> = emptyList(),
    val badges: List<ChatBadge> = emptyList()
) {
    val isDeleted: Boolean get() = deletedAt != null
    val isEdited: Boolean get() = editedAt != null
    val isPinned: Boolean get() = pinnedAt != null
}

data class ChatReaction(
    val emoji: String,
    val count: Int,
    val reactedByCurrentUser: Boolean
)

data class ChatBadge(
    val name: String,
    val colorHex: String
)

/** Server-backed page; cursor is the last message id for the next older page. */
data class ChatMessagePage(
    val messages: List<ChatMessage>,
    val nextOlderCursor: Long?,
    val hasMore: Boolean
)


data class CommunityBadge(val id: Long, val name: String, val color: String)
data class CommunityBadgeAssignment(val userId: String, val badgeId: Long)
data class CommunityMember(
    val userId: String,
    val username: String,
    val mutedUntil: String?,
    val blockedAt: String?
)
