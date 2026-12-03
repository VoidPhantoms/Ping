package com.voidphantoms.ping.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Builds the HTTPS handshake URL consumed by OkHttp's WebSocket implementation.
 * OkHttp performs the HTTP(S)-to-WebSocket protocol upgrade internally.
 * Do not turn this URL into wss:// before calling toHttpUrl(): HttpUrl accepts
 * only http:// and https:// URLs.
 */
internal fun buildPingRealtimeHandshakeUrl(
    projectUrl: String,
    publishableKey: String
): HttpUrl {
    require(publishableKey.isNotBlank()) { "The Supabase publishable key is missing." }

    val base = projectUrl.trim().toHttpUrl()
    require(base.scheme == "https") {
        "Realtime requires the HTTPS Supabase Project URL."
    }
    require(base.encodedPath == "/" && base.encodedQuery == null && base.encodedFragment == null) {
        "Use the Supabase Project URL only, without /rest/v1, /auth/v1, or another endpoint path."
    }

    return base.newBuilder()
        .addPathSegments("realtime/v1/websocket")
        .addQueryParameter("apikey", publishableKey)
        .addQueryParameter("vsn", "1.0.0")
        .build()
}

/** Supabase Realtime v1 Phoenix protocol subscription with automatic reconnect. */
class PingRealtime(
    private val projectUrl: String,
    private val publishableKey: String,
    private val accessTokenProvider: () -> String,
    private val conversationId: String,
    private val userId: String,
    private val onMessage: (JSONObject) -> Unit,
    private val onTyping: (String, Boolean) -> Unit,
    private val onConnection: (Boolean) -> Unit
) : AutoCloseable {
    private val http = OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).build()
    private val topic = "realtime:conversation:$conversationId"
    private val refs = AtomicLong(1)
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var closed = false
    @Volatile private var retrySeconds = 1L
    @Volatile private var activeJoinRef: String? = null
    @Volatile private var activeAccessToken: String = ""

    init {
        connect()
        scheduler.scheduleAtFixedRate({
            if (!closed) {
                val heartbeat = JSONObject().put("topic", "phoenix").put("event", "heartbeat")
                    .put("payload", JSONObject()).put("ref", refs.getAndIncrement().toString())
                socket?.send(heartbeat.toString())
            }
        }, 20, 25, TimeUnit.SECONDS)
    }

    @Synchronized
    private fun connect() {
        if (closed) return

        // Keep the URL HTTPS here. OkHttp's newWebSocket() performs the WSS upgrade.
        val handshakeUrl = buildPingRealtimeHandshakeUrl(projectUrl, publishableKey)
        val currentToken = accessTokenProvider()
        if (currentToken.isBlank()) {
            onConnection(false)
            scheduleReconnect()
            return
        }

        activeAccessToken = currentToken
        val request = Request.Builder().url(handshakeUrl)
            .header("Authorization", "Bearer $currentToken")
            .build()

        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                onConnection(false)
                val config = JSONObject()
                    .put("broadcast", JSONObject().put("ack", false).put("self", false))
                    .put("presence", JSONObject().put("key", userId))
                    .put("private", true)
                    .put("postgres_changes", org.json.JSONArray().put(
                        JSONObject().put("event", "INSERT").put("schema", "public")
                            .put("table", "messages").put("filter", "conversation_id=eq.$conversationId")
                    ))
                val joinRef = refs.getAndIncrement().toString()
                activeJoinRef = joinRef
                val join = JSONObject()
                    .put("topic", topic)
                    .put("event", "phx_join")
                    .put("payload", JSONObject().put("config", config).put("access_token", currentToken))
                    .put("ref", joinRef)
                    .put("join_ref", joinRef)
                webSocket.send(join.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val root = JSONObject(text)
                    when (root.optString("event")) {
                        "phx_reply" -> {
                            val payload = root.optJSONObject("payload")
                            if (root.optString("topic") == topic && payload?.optString("status") == "ok") {
                                retrySeconds = 1
                                onConnection(true)
                            } else if (root.optString("topic") == topic) {
                                onConnection(false)
                                webSocket.close(1011, "Realtime channel join failed")
                            }
                        }
                        "phx_error", "phx_close" -> {
                            activeJoinRef = null
                            onConnection(false)
                            webSocket.close(1011, "Realtime channel closed")
                        }
                        "postgres_changes" -> {
                            val payload = root.optJSONObject("payload") ?: return
                            val data = payload.optJSONObject("data")
                            val record = data?.optJSONObject("record") ?: payload.optJSONObject("record")
                            if (record != null) this@PingRealtime.onMessage(record)
                        }
                        "broadcast" -> {
                            val payload = root.optJSONObject("payload") ?: return
                            if (payload.optString("event") == "typing") {
                                val data = payload.optJSONObject("payload") ?: return
                                val from = data.optString("user_id")
                                if (from.isNotBlank() && from != userId) {
                                    onTyping(data.optString("display_name", "Someone"), data.optBoolean("is_typing"))
                                }
                            }
                        }
                        "system" -> {
                            val payload = root.optJSONObject("payload")
                            if (payload?.optString("status") == "ok") onConnection(true)
                        }
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                activeJoinRef = null
                onConnection(false)
                scheduleReconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                activeJoinRef = null
                onConnection(false)
                scheduleReconnect()
            }
        })
    }

    fun refreshAccessToken() {
        val latest = accessTokenProvider()
        val join = activeJoinRef ?: return
        if (latest.isBlank() || latest == activeAccessToken) return
        val update = JSONObject()
            .put("topic", topic)
            .put("event", "access_token")
            .put("payload", JSONObject().put("access_token", latest))
            .put("ref", refs.getAndIncrement().toString())
            .put("join_ref", join)
        if (socket?.send(update.toString()) == true) activeAccessToken = latest
    }

    fun sendTyping(displayName: String, typing: Boolean) {
        refreshAccessToken()
        val join = activeJoinRef ?: return
        val payload = JSONObject()
            .put("topic", topic)
            .put("event", "broadcast")
            .put("payload", JSONObject().put("type", "broadcast").put("event", "typing").put("payload",
                JSONObject().put("user_id", userId).put("display_name", displayName).put("is_typing", typing)))
            .put("ref", refs.getAndIncrement().toString())
            .put("join_ref", join)
        socket?.send(payload.toString())
    }

    private fun scheduleReconnect() {
        if (closed) return
        val delay = retrySeconds.coerceAtMost(30)
        retrySeconds = (retrySeconds * 2).coerceAtMost(30)
        scheduler.schedule({ connect() }, delay, TimeUnit.SECONDS)
    }

    override fun close() {
        if (closed) return
        closed = true
        socket?.close(1000, "screen closed")
        socket = null
        scheduler.shutdownNow()
        http.dispatcher.cancelAll()
        http.connectionPool.evictAll()
        http.dispatcher.executorService.shutdown()
        onConnection(false)
    }
}
