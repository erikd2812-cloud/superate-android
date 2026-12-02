package com.superate.app.domain.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageRulesTest {
    private fun message(
        author: String = "user-1",
        deletedAt: String? = null
    ) = ChatMessage(
        id = 10L,
        authorUserId = author,
        authorUsername = "usuario",
        authorIsAdmin = false,
        body = "Hola",
        replyToId = null,
        isAnnouncement = false,
        pinnedAt = null,
        createdAt = "2026-12-02T12:00:00Z",
        editedAt = null,
        deletedAt = deletedAt,
        deletedBy = null
    )

    @Test
    fun normalizeBodyTrimsSurroundingWhitespace() {
        assertEquals("Hola", ChatMessageRules.normalizeBody("  Hola  "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun normalizeBodyRejectsEmptyText() {
        ChatMessageRules.normalizeBody("   ")
    }

    @Test
    fun normalizeBodyRejectsMoreThanTwoThousandCharacters() {
        val error = runCatching { ChatMessageRules.normalizeBody("x".repeat(2001)) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun normalizeBodyAcceptsTwoThousandCharacters() {
        assertEquals(2000, ChatMessageRules.normalizeBody("x".repeat(2000)).length)
    }

    @Test
    fun onlyAuthorCanEditLiveMessage() {
        assertTrue(ChatMessageRules.canEdit(message(), "user-1"))
        assertFalse(ChatMessageRules.canEdit(message(), "user-2"))
        assertFalse(ChatMessageRules.canEdit(message(deletedAt = "2026-12-02T12:01:00Z"), "user-1"))
    }

    @Test
    fun moderatorCanDeleteAnotherLiveMessage() {
        assertTrue(ChatMessageRules.canDelete(message(), "user-1", canModerateChat = false))
        assertTrue(ChatMessageRules.canDelete(message(), "user-2", canModerateChat = true))
        assertFalse(ChatMessageRules.canDelete(message(), "user-2", canModerateChat = false))
        assertFalse(ChatMessageRules.canDelete(message(deletedAt = "2026-12-02T12:01:00Z"), "user-1", canModerateChat = true))
    }
}
