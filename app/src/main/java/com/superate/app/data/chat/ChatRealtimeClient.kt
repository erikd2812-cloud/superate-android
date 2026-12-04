package com.superate.app.data.chat

import com.superate.app.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Supabase Realtime v2 client with token refresh on reconnect. */
class ChatRealtimeClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    fun start(
        tokenProvider: suspend () -> String,
        onChange: () -> Unit,
        onConnectionState: (Boolean) -> Unit = {}
    ): Closeable {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ref = AtomicInteger(1)
        var activeSocket: WebSocket? = null

        scope.launch {
            var retrySeconds = 1L
            while (isActive) {
                val closed = CompletableDeferred<Unit>()
                try {
                    val token = tokenProvider()
                    val encodedKey = URLEncoder.encode(BuildConfig.SUPABASE_ANON_KEY, "UTF-8")
                    val url = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/realtime/v1/websocket?apikey=$encodedKey&vsn=1.0.0"
                    val request = Request.Builder().url(url).build()
                    val socket = client.newWebSocket(request, object : WebSocketListener() {
                        private var heartbeatJob: Job? = null
                        private var expectedJoinRef: String? = null

                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            onConnectionState(false)
                            val joinRef = ref.getAndIncrement().toString()
                            expectedJoinRef = joinRef
                            val changes = JSONArray()
                                .put(JSONObject().put("event", "*").put("schema", "public").put("table", "community_messages"))
                                .put(JSONObject().put("event", "*").put("schema", "public").put("table", "community_message_reactions"))
                                .put(JSONObject().put("event", "*").put("schema", "public").put("table", "community_badges"))
                                .put(JSONObject().put("event", "*").put("schema", "public").put("table", "community_user_badges"))
                            val config = JSONObject()
                                .put("broadcast", JSONObject().put("ack", false).put("self", false))
                                .put("presence", JSONObject().put("key", ""))
                                .put("postgres_changes", changes)
                                .put("private", false)
                            val join = JSONObject()
                                .put("topic", "realtime:superate-group-chat")
                                .put("event", "phx_join")
                                .put("payload", JSONObject().put("config", config).put("access_token", token))
                                .put("ref", joinRef)
                                .put("join_ref", joinRef)
                            webSocket.send(join.toString())

                            heartbeatJob = scope.launch {
                                while (isActive) {
                                    delay(25_000)
                                    val heartbeatRef = ref.getAndIncrement().toString()
                                    webSocket.send(
                                        JSONObject()
                                            .put("topic", "phoenix")
                                            .put("event", "heartbeat")
                                            .put("payload", JSONObject())
                                            .put("ref", heartbeatRef)
                                            .toString()
                                    )
                                }
                            }
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            val message = runCatching { JSONObject(text) }.getOrNull() ?: return
                            when (message.optString("event")) {
                                "phx_reply" -> {
                                    val status = message.optJSONObject("payload")?.optString("status")
                                    val isJoinReply = ChatRealtimeProtocol.isJoinReply(
                                        messageRef = message.optString("ref").takeIf { it.isNotBlank() },
                                        expectedJoinRef = expectedJoinRef,
                                        status = status
                                    )
                                    val isJoinRejected = ChatRealtimeProtocol.isJoinRejected(
                                        messageRef = message.optString("ref").takeIf { it.isNotBlank() },
                                        expectedJoinRef = expectedJoinRef,
                                        status = status
                                    )
                                    if (isJoinReply) {
                                        retrySeconds = 1L
                                        onConnectionState(true)
                                    } else if (isJoinRejected) {
                                        onConnectionState(false)
                                        webSocket.close(4001, "Realtime subscription rejected")
                                    }
                                }
                                "postgres_changes" -> onChange()
                            }
                        }

                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            heartbeatJob?.cancel()
                            onConnectionState(false)
                            webSocket.close(code, reason)
                            if (!closed.isCompleted) closed.complete(Unit)
                        }

                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            heartbeatJob?.cancel()
                            onConnectionState(false)
                            if (!closed.isCompleted) closed.complete(Unit)
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            heartbeatJob?.cancel()
                            onConnectionState(false)
                            if (!closed.isCompleted) closed.complete(Unit)
                        }
                    })
                    activeSocket = socket
                    closed.await()
                } catch (_: Exception) {
                    onConnectionState(false)
                }
                if (isActive) {
                    delay(retrySeconds * 1000L)
                    retrySeconds = (retrySeconds * 2L).coerceAtMost(30L)
                }
            }
        }

        return Closeable {
            scope.cancel()
            activeSocket?.close(1000, "Chat screen closed")
        }
    }
}
