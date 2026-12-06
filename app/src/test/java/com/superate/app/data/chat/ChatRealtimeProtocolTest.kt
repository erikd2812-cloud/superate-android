package com.superate.app.data.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRealtimeProtocolTest {
    @Test
    fun acceptsOnlySuccessfulReplyForCurrentJoinReference() {
        assertTrue(ChatRealtimeProtocol.isJoinReply("17", "17", "ok"))
    }

    @Test
    fun ignoresSuccessfulHeartbeatReply() {
        assertFalse(ChatRealtimeProtocol.isJoinReply("18", "17", "ok"))
    }

    @Test
    fun ignoresReplyWithoutExpectedJoinReference() {
        assertFalse(ChatRealtimeProtocol.isJoinReply("17", null, "ok"))
        assertFalse(ChatRealtimeProtocol.isJoinReply(null, "17", "ok"))
    }

    @Test
    fun identifiesRejectionOnlyForCurrentJoin() {
        assertTrue(ChatRealtimeProtocol.isJoinRejected("17", "17", "error"))
        assertFalse(ChatRealtimeProtocol.isJoinRejected("18", "17", "error"))
    }
}
