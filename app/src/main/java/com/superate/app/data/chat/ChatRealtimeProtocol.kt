package com.superate.app.data.chat

/**
 * Correlates Phoenix replies with the active channel join. Heartbeat replies
 * and replies from stale sockets must never mark the subscription connected.
 */
internal object ChatRealtimeProtocol {
    fun isJoinReply(messageRef: String?, expectedJoinRef: String?, status: String?): Boolean =
        expectedJoinRef != null && messageRef == expectedJoinRef && status == "ok"

    fun isJoinRejected(messageRef: String?, expectedJoinRef: String?, status: String?): Boolean =
        expectedJoinRef != null && messageRef == expectedJoinRef && status == "error"
}
