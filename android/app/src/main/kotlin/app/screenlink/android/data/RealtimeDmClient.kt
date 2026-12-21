package app.screenlink.android.data

import android.util.Log
import app.screenlink.android.protocol.ScreenLinkProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

data class DirectReplyPayload(
    val id: String,
    val senderName: String,
    val text: String
)

data class DirectMediaMetadata(
    val id: String,
    val kind: String, // "image" | "video" | "audio"
    val mime: String,
    val name: String,
    val size: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val totalChunks: Int,
    val thumbBase64: String? = null,
    val relayPath: String? = null,
    val relayKeyB64: String? = null,
    val relayIvB64: String? = null
)

data class IncomingDirectMessage(
    val id: String,
    val senderId: String,
    val senderName: String,
    val senderHandle: String,
    val senderAvatar: String,
    val recipientId: String,
    val text: String,
    val sentAt: Long,
    val replyTo: DirectReplyPayload? = null,
    val media: DirectMediaMetadata? = null
)

data class DirectMessageAck(
    val messageId: String,
    val senderId: String,
    val recipientId: String,
    val readIds: List<String> = emptyList()
)

data class DirectMediaChunk(
    val messageId: String,
    val mediaId: String,
    val senderId: String,
    val recipientId: String,
    val index: Int,
    val total: Int,
    val dataBase64: String
)

data class DirectMediaRequest(
    val messageId: String,
    val mediaId: String,
    val senderId: String,
    val recipientId: String
)

data class DirectReactionEvent(
    val messageId: String,
    val senderId: String,
    val recipientId: String,
    val emoji: String
)

data class DirectTypingEvent(
    val senderId: String,
    val recipientId: String,
    val typing: Boolean,
    val activity: String = "typing"
)

data class DirectAvatarUpdate(
    val senderId: String,
    val recipientId: String,
    val avatar: String,
    val updatedAt: Long
)

data class DirectAvatarRequest(
    val senderId: String,
    val recipientId: String
)

sealed interface ParsedBroadcastEvent {
    data class Dm(val message: IncomingDirectMessage) : ParsedBroadcastEvent
    data class Ack(val ack: DirectMessageAck) : ParsedBroadcastEvent
    data class MediaChunk(val chunk: DirectMediaChunk) : ParsedBroadcastEvent
    data class MediaReq(val req: DirectMediaRequest) : ParsedBroadcastEvent
    data class React(val reaction: DirectReactionEvent) : ParsedBroadcastEvent
    data class Typing(val typing: DirectTypingEvent) : ParsedBroadcastEvent
    data class Avatar(val update: DirectAvatarUpdate) : ParsedBroadcastEvent
    data class AvatarRequest(val req: DirectAvatarRequest) : ParsedBroadcastEvent
}

class RealtimeDmClient(
    private val scope: CoroutineScope,
    private val onIncomingDm: (IncomingDirectMessage) -> Unit,
    private val onDmAck: (DirectMessageAck) -> Unit,
    private val onMediaChunk: (DirectMediaChunk) -> Unit = {},
    private val onMediaReq: (DirectMediaRequest) -> Unit = {},
    private val onReaction: (DirectReactionEvent) -> Unit = {},
    private val onTyping: (DirectTypingEvent) -> Unit = {},
    private val onAvatarUpdate: (DirectAvatarUpdate) -> Unit = {},
    private val onAvatarRequest: (DirectAvatarRequest) -> Unit = {}
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val refCounter = AtomicLong(1L)

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var activeUserId: String? = null

    @Volatile
    private var intentionallyClosed = false

    private var reconnectAttempt = 0
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null

    fun connect(userId: String) {
        if (userId.isBlank()) return
        if (activeUserId == userId && socket != null && !intentionallyClosed) return
        intentionallyClosed = false
        activeUserId = userId
        reconnectAttempt = 0
        reconnectJob?.cancel()
        openSocket(userId)
    }

    fun disconnect() {
        intentionallyClosed = true
        activeUserId = null
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        val current = socket
        socket = null
        runCatching { current?.close(1000, "Signed out") }
    }

    fun release() {
        disconnect()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    suspend fun sendDm(
        recipientId: String,
        message: IncomingDirectMessage,
        accessToken: String?
    ): Boolean = withContext(Dispatchers.IO) {
        if (recipientId.isBlank() || accessToken.isNullOrBlank()) return@withContext false
        val topic = inboxTopic(recipientId)
        val payload = buildDmPayload(recipientId, message)
        sendBroadcastEvent(topic = topic, event = EVENT_DM, payload = payload, accessToken = accessToken)
    }

    suspend fun sendAck(
        recipientId: String,
        messageId: String,
        senderId: String,
        accessToken: String?,
        readIds: List<String> = emptyList()
    ): Boolean = withContext(Dispatchers.IO) {
        if (recipientId.isBlank() || messageId.isBlank() || accessToken.isNullOrBlank()) return@withContext false
        val topic = inboxTopic(recipientId)
        val payload = buildJsonObject {
            put("messageId", messageId)
            put("senderId", senderId)
            put("recipientId", recipientId)
            if (readIds.isNotEmpty()) put("readIds", JsonArray(readIds.take(64).map { JsonPrimitive(it) }))
        }
        sendBroadcastEvent(topic = topic, event = EVENT_DM_ACK, payload = payload, accessToken = accessToken)
    }

    suspend fun sendMediaChunk(
        recipientId: String,
        chunk: DirectMediaChunk,
        accessToken: String?
    ): Boolean = withContext(Dispatchers.IO) {
        if (recipientId.isBlank() || chunk.mediaId.isBlank() || accessToken.isNullOrBlank()) return@withContext false
        val topic = inboxTopic(recipientId)
        val payload = buildJsonObject {
            put("messageId", chunk.messageId)
            put("mediaId", chunk.mediaId)
            put("senderId", chunk.senderId)
            put("recipientId", recipientId)
            put("index", chunk.index)
            put("total", chunk.total)
            put("dataBase64", chunk.dataBase64)
        }
        sendBroadcastEvent(topic = topic, event = EVENT_DM_MEDIA_CHUNK, payload = payload, accessToken = accessToken)
    }

    suspend fun sendMediaRequest(
        recipientId: String,
        messageId: String,
        mediaId: String,
        senderId: String,
        accessToken: String?
    ): Boolean = withContext(Dispatchers.IO) {
        if (recipientId.isBlank() || mediaId.isBlank() || accessToken.isNullOrBlank()) return@withContext false
        val topic = inboxTopic(recipientId)
        val payload = buildJsonObject {
            put("messageId", messageId)
            put("mediaId", mediaId)
            put("senderId", senderId)
            put("recipientId", recipientId)
        }
        sendBroadcastEvent(topic = topic, event = EVENT_DM_MEDIA_REQ, payload = payload, accessToken = accessToken)
    }

    suspend fun sendReaction(
        recipientId: String,
        messageId: String,
        senderId: String,
        emoji: String,
        accessToken: String?
    ): Boolean = withContext(Dispatchers.IO) {
        if (recipientId.isBlank() || messageId.isBlank() || emoji.isBlank() || accessToken.isNullOrBlank()) return@withContext false
        val topic = inboxTopic(recipientId)
        val payload = buildReactionPayload(recipientId, messageId, senderId, emoji)
        sendBroadcastEvent(topic = topic, event = EVENT_DM_REACT, payload = payload, accessToken = accessToken)
    }

    suspend fun sendTyping(
        recipientId: String,
        senderId: String,
        typing: Boolean,
        activity: String = "typing",
        accessToken: String?
    ): Boolean = withContext(Dispatchers.IO) {
        if (recipientId.isBlank() || senderId.isBlank() || accessToken.isNullOrBlank()) return@withContext false
        val topic = inboxTopic(recipientId)
        val safeActivity = if (activity.equals("recording", ignoreCase = true)) "recording" else "typing"
        val payload = buildJsonObject {
            put("senderId", senderId)
            put("recipientId", recipientId)
            put("typing", typing)
            put("activity", safeActivity)
        }
        sendBroadcastEvent(topic = topic, event = EVENT_DM_TYPING, payload = payload, accessToken = accessToken)
    }

    suspend fun sendAvatarBroadcast(
        recipientId: String,
        senderId: String,
        avatar: String,
        updatedAt: Long = System.currentTimeMillis(),
        accessToken: String?
    ): Boolean = withContext(Dispatchers.IO) {
        if (recipientId.isBlank() || senderId.isBlank() || accessToken.isNullOrBlank()) return@withContext false
        val topic = inboxTopic(recipientId)
        val payload = buildAvatarPayload(recipientId, senderId, avatar, updatedAt)
        sendBroadcastEvent(topic = topic, event = EVENT_DM_AVATAR, payload = payload, accessToken = accessToken)
    }

    suspend fun sendAvatarRequest(
        recipientId: String,
        senderId: String,
        accessToken: String?
    ): Boolean = withContext(Dispatchers.IO) {
        if (recipientId.isBlank() || senderId.isBlank() || accessToken.isNullOrBlank()) return@withContext false
        val topic = inboxTopic(recipientId)
        val payload = buildJsonObject {
            put("senderId", senderId)
            put("recipientId", recipientId)
        }
        sendBroadcastEvent(topic = topic, event = EVENT_DM_AVATAR_REQ, payload = payload, accessToken = accessToken)
    }

    private fun sendBroadcastEvent(
        topic: String,
        event: String,
        payload: JsonObject,
        accessToken: String
    ): Boolean {
        val bodyJson = buildBroadcastBody(topic, event, payload)
        val primaryUrl = "$SUPABASE_URL/realtime/v1/api/broadcast"
        val primaryCode = postJson(primaryUrl, bodyJson, accessToken)
        if (primaryCode in 200..299) return true
        if (primaryCode == 404) {
            val encodedTopic = URLEncoder.encode(topic, "UTF-8")
            val fallbackUrl = "$SUPABASE_URL/realtime/v1/api/broadcast/$encodedTopic/events/$event"
            val fallbackCode = postJson(fallbackUrl, payload.toString(), accessToken)
            return fallbackCode in 200..299
        }
        Log.w(TAG, "Broadcast $event failed with HTTP $primaryCode")
        return false
    }

    private fun postJson(url: String, jsonBody: String, accessToken: String): Int {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("apikey", SUPABASE_PUBLISHABLE_KEY)
                .header("Authorization", "Bearer $accessToken")
                .header("Content-Type", "application/json")
                .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            client.newCall(req).execute().use { resp -> resp.code }
        }.getOrElse { err ->
            Log.w(TAG, "POST $url failed: ${err.message}")
            0
        }
    }

    private fun openSocket(userId: String) {
        heartbeatJob?.cancel()
        val previous = socket
        socket = null
        runCatching { previous?.close(1000, "Replacing DM socket") }

        val wsUrl = "$SUPABASE_WS_URL?apikey=$SUPABASE_PUBLISHABLE_KEY&vsn=1.0.0"
        val request = Request.Builder().url(wsUrl).build()
        val topic = phoenixTopic(userId)

        val createdSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (intentionallyClosed || socket !== webSocket) {
                    webSocket.close(1000, "Stale socket")
                    return
                }
                reconnectAttempt = 0
                val joinFrame = buildJsonObject {
                    put("topic", topic)
                    put("event", "phx_join")
                    put("payload", buildJsonObject {
                        put("config", buildJsonObject {
                            put("broadcast", buildJsonObject {
                                put("self", false)
                                put("ack", false)
                            })
                        })
                    })
                    put("ref", refCounter.getAndIncrement().toString())
                }.toString()
                webSocket.send(joinFrame)
                startHeartbeatLoop(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (intentionallyClosed || socket !== webSocket) return
                when (val parsed = parseIncomingBroadcastFrame(text)) {
                    is ParsedBroadcastEvent.Dm -> onIncomingDm(parsed.message)
                    is ParsedBroadcastEvent.Ack -> onDmAck(parsed.ack)
                    is ParsedBroadcastEvent.MediaChunk -> onMediaChunk(parsed.chunk)
                    is ParsedBroadcastEvent.MediaReq -> onMediaReq(parsed.req)
                    is ParsedBroadcastEvent.React -> onReaction(parsed.reaction)
                    is ParsedBroadcastEvent.Typing -> onTyping(parsed.typing)
                    is ParsedBroadcastEvent.Avatar -> onAvatarUpdate(parsed.update)
                    is ParsedBroadcastEvent.AvatarRequest -> onAvatarRequest(parsed.req)
                    null -> Unit
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                handleClosed(webSocket, userId)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "DM WS failure: ${t.message}")
                if (intentionallyClosed || socket !== webSocket) return
                handleClosed(webSocket, userId)
            }
        })
        socket = createdSocket
    }

    private fun startHeartbeatLoop(webSocket: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && socket === webSocket && !intentionallyClosed) {
                delay(HEARTBEAT_INTERVAL_MS)
                if (socket === webSocket && !intentionallyClosed) {
                    val hb = buildJsonObject {
                        put("topic", "phoenix")
                        put("event", "heartbeat")
                        put("payload", buildJsonObject {})
                        put("ref", refCounter.getAndIncrement().toString())
                    }.toString()
                    webSocket.send(hb)
                }
            }
        }
    }

    private fun handleClosed(webSocket: WebSocket, userId: String) {
        if (socket === webSocket) {
            socket = null
            heartbeatJob?.cancel()
        }
        if (intentionallyClosed || activeUserId != userId) return
        val delayMs = min(15_000L, 1_000L * (1L shl min(reconnectAttempt, 4)))
        reconnectAttempt += 1
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!intentionallyClosed && socket == null && activeUserId == userId) {
                openSocket(userId)
            }
        }
    }

    companion object {
        private const val TAG = "ScreenLinkDmRealtime"
        const val SUPABASE_URL = "https://xpvlhnjjgkxcxmxeklwk.supabase.co"
        const val SUPABASE_WS_URL = "wss://xpvlhnjjgkxcxmxeklwk.supabase.co/realtime/v1/websocket"
        const val SUPABASE_PUBLISHABLE_KEY = "sb_publishable_G57g91oRy8d5smLbacs1HQ_bxv5uA3E"
        const val EVENT_DM = "dm"
        const val EVENT_DM_ACK = "dm-ack"
        const val EVENT_DM_MEDIA_CHUNK = "dm-media-chunk"
        const val EVENT_DM_MEDIA_REQ = "dm-media-req"
        const val EVENT_DM_REACT = "dm-react"
        const val EVENT_DM_TYPING = "dm-typing"
        const val EVENT_DM_AVATAR = "dm-avatar"
        const val EVENT_DM_AVATAR_REQ = "dm-avatar-req"
        const val MEDIA_CHUNK_BYTES = 48 * 1024
        const val MEDIA_CHUNK_DELAY_MS = 35L
        val MEDIA_RELAY_PATH_REGEX = Regex("^[A-Za-z0-9_-]{8,64}/[A-Za-z0-9_-]{8,64}/[A-Za-z0-9_-]{1,128}\\.bin$")
        private const val HEARTBEAT_INTERVAL_MS = 25_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private val SUPPORTED_EVENTS = setOf(
            EVENT_DM,
            EVENT_DM_ACK,
            EVENT_DM_MEDIA_CHUNK,
            EVENT_DM_MEDIA_REQ,
            EVENT_DM_REACT,
            EVENT_DM_TYPING,
            EVENT_DM_AVATAR,
            EVENT_DM_AVATAR_REQ
        )

        fun inboxTopic(userId: String): String = "screenlink-dm-inbox:$userId"
        fun phoenixTopic(userId: String): String = "realtime:${inboxTopic(userId)}"

        fun buildBroadcastBody(topic: String, event: String, payload: JsonObject): String {
            return buildJsonObject {
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("topic", topic)
                        put("event", event)
                        put("payload", payload)
                    })
                })
            }.toString()
        }

        fun buildDmPayload(recipientId: String, message: IncomingDirectMessage): JsonObject {
            return buildJsonObject {
                put("id", message.id)
                put("senderId", message.senderId)
                put("senderName", message.senderName)
                put("senderHandle", message.senderHandle)
                put("senderAvatar", message.senderAvatar)
                put("recipientId", recipientId)
                put("text", message.text)
                put("sentAt", message.sentAt)
                message.replyTo?.let { reply ->
                    put("replyTo", buildJsonObject {
                        put("id", reply.id)
                        put("senderName", reply.senderName)
                        put("text", reply.text)
                    })
                }
                message.media?.let { media ->
                    put("media", buildJsonObject {
                        put("id", media.id)
                        put("kind", media.kind)
                        put("mime", media.mime)
                        put("name", media.name)
                        put("size", media.size)
                        put("width", media.width)
                        put("height", media.height)
                        put("durationMs", media.durationMs)
                        put("totalChunks", media.totalChunks)
                        if (!media.thumbBase64.isNullOrBlank()) {
                            put("thumbBase64", media.thumbBase64)
                        }
                        val validRelayPath = media.relayPath?.takeIf { MEDIA_RELAY_PATH_REGEX.matches(it) }
                        if (validRelayPath != null && !media.relayKeyB64.isNullOrBlank() && !media.relayIvB64.isNullOrBlank()) {
                            put("relayPath", validRelayPath)
                            put("relayKeyB64", media.relayKeyB64)
                            put("relayIvB64", media.relayIvB64)
                        }
                    })
                }
            }
        }

        fun buildReactionPayload(
            recipientId: String,
            messageId: String,
            senderId: String,
            emoji: String
        ): JsonObject = buildJsonObject {
            put("messageId", messageId)
            put("senderId", senderId)
            put("recipientId", recipientId)
            put("emoji", emoji)
        }

        fun buildAvatarPayload(
            recipientId: String,
            senderId: String,
            avatar: String,
            updatedAt: Long = System.currentTimeMillis()
        ): JsonObject = buildJsonObject {
            put("senderId", senderId)
            put("recipientId", recipientId)
            put("avatar", ScreenLinkProtocol.normalizeAvatar(avatar))
            put("updatedAt", updatedAt)
        }

        fun parseIncomingBroadcastFrame(rawJson: String): ParsedBroadcastEvent? {
            val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
            val outerEvent = root.str("event") ?: return null
            val outerPayload = runCatching { root["payload"]?.jsonObject }.getOrNull() ?: return null

            val eventName: String
            val data: JsonObject
            if (outerEvent == "broadcast") {
                eventName = outerPayload.str("event") ?: return null
                data = runCatching { outerPayload["payload"]?.jsonObject }.getOrNull() ?: return null
            } else if (outerEvent in SUPPORTED_EVENTS) {
                eventName = outerEvent
                data = outerPayload
            } else {
                return null
            }
            return parseEventPayload(eventName, data)
        }

        fun parseEventPayload(eventName: String, data: JsonObject): ParsedBroadcastEvent? {
            return when (eventName) {
                EVENT_DM -> {
                    val id = data.str("id")?.takeIf { it.isNotBlank() } ?: return null
                    val senderId = data.str("senderId")?.takeIf { it.isNotBlank() } ?: return null
                    val mediaObj = runCatching { data["media"]?.jsonObject }.getOrNull()
                    val media = mediaObj?.let { m ->
                        val mediaId = m.str("id")?.takeIf { it.isNotBlank() } ?: return@let null
                        val kindRaw = m.str("kind")?.lowercase() ?: "image"
                        val kind = when (kindRaw) {
                            "video" -> "video"
                            "audio" -> "audio"
                            else -> "image"
                        }
                        val defaultMime = when (kind) {
                            "video" -> "video/mp4"
                            "audio" -> "audio/mp4"
                            else -> "image/jpeg"
                        }
                        val relayPath = m.str("relayPath")?.trim()?.takeIf { MEDIA_RELAY_PATH_REGEX.matches(it) }
                        val relayKeyB64 = if (relayPath != null) m.str("relayKeyB64")?.takeIf { it.isNotBlank() } else null
                        val relayIvB64 = if (relayPath != null) m.str("relayIvB64")?.takeIf { it.isNotBlank() } else null
                        DirectMediaMetadata(
                            id = mediaId,
                            kind = kind,
                            mime = m.str("mime").orEmpty().ifBlank { defaultMime },
                            name = m.str("name").orEmpty(),
                            size = m.longFlexible("size") ?: 0L,
                            width = m.intFlexible("width") ?: 0,
                            height = m.intFlexible("height") ?: 0,
                            durationMs = m.longFlexible("durationMs") ?: 0L,
                            totalChunks = m.intFlexible("totalChunks") ?: 0,
                            thumbBase64 = m.str("thumbBase64")?.takeIf { it.isNotBlank() },
                            relayPath = if (relayPath != null && relayKeyB64 != null && relayIvB64 != null) relayPath else null,
                            relayKeyB64 = if (relayPath != null && relayKeyB64 != null && relayIvB64 != null) relayKeyB64 else null,
                            relayIvB64 = if (relayPath != null && relayKeyB64 != null && relayIvB64 != null) relayIvB64 else null
                        )
                    }
                    val text = data.str("text").orEmpty()
                    if (text.isBlank() && media == null) return null

                    val replyObj = runCatching { data["replyTo"]?.jsonObject }.getOrNull()
                    val replyTo = replyObj?.let { r ->
                        val replyId = r.str("id")?.takeIf { it.isNotBlank() } ?: return@let null
                        DirectReplyPayload(
                            id = replyId,
                            senderName = r.str("senderName").orEmpty(),
                            text = r.str("text").orEmpty()
                        )
                    }

                    val senderName = data.str("senderName").orEmpty().ifBlank { "Amigo" }
                    val senderHandle = data.str("senderHandle").orEmpty()
                    val senderAvatar = data.str("senderAvatar").orEmpty().ifBlank { "orbit" }
                    val recipientId = data.str("recipientId").orEmpty()
                    val sentAt = data.longFlexible("sentAt") ?: System.currentTimeMillis()
                    ParsedBroadcastEvent.Dm(
                        IncomingDirectMessage(
                            id = id,
                            senderId = senderId,
                            senderName = senderName,
                            senderHandle = senderHandle,
                            senderAvatar = senderAvatar,
                            recipientId = recipientId,
                            text = text,
                            sentAt = sentAt,
                            replyTo = replyTo,
                            media = media
                        )
                    )
                }

                EVENT_DM_ACK -> {
                    val messageId = data.str("messageId")?.takeIf { it.isNotBlank() } ?: return null
                    val senderId = data.str("senderId").orEmpty()
                    val recipientId = data.str("recipientId").orEmpty()
                    ParsedBroadcastEvent.Ack(
                        DirectMessageAck(
                            messageId = messageId,
                            senderId = senderId,
                            recipientId = recipientId,
                            readIds = (data["readIds"] as? JsonArray)?.take(64)?.mapNotNull {
                                (it as? JsonPrimitive)?.contentOrNull?.takeIf { id -> id.length in 1..128 }
                            }.orEmpty()
                        )
                    )
                }

                EVENT_DM_MEDIA_CHUNK -> {
                    val messageId = data.str("messageId")?.takeIf { it.isNotBlank() } ?: return null
                    val mediaId = data.str("mediaId")?.takeIf { it.isNotBlank() } ?: return null
                    val senderId = data.str("senderId")?.takeIf { it.isNotBlank() } ?: return null
                    val index = data.intFlexible("index") ?: return null
                    val total = data.intFlexible("total") ?: return null
                    val dataBase64 = data.str("dataBase64")?.takeIf { it.isNotBlank() } ?: return null
                    if (index < 0 || total <= 0 || index >= total) return null
                    ParsedBroadcastEvent.MediaChunk(
                        DirectMediaChunk(
                            messageId = messageId,
                            mediaId = mediaId,
                            senderId = senderId,
                            recipientId = data.str("recipientId").orEmpty(),
                            index = index,
                            total = total,
                            dataBase64 = dataBase64
                        )
                    )
                }

                EVENT_DM_MEDIA_REQ -> {
                    val messageId = data.str("messageId")?.takeIf { it.isNotBlank() } ?: return null
                    val mediaId = data.str("mediaId")?.takeIf { it.isNotBlank() } ?: return null
                    val senderId = data.str("senderId")?.takeIf { it.isNotBlank() } ?: return null
                    ParsedBroadcastEvent.MediaReq(
                        DirectMediaRequest(
                            messageId = messageId,
                            mediaId = mediaId,
                            senderId = senderId,
                            recipientId = data.str("recipientId").orEmpty()
                        )
                    )
                }

                EVENT_DM_REACT -> {
                    val messageId = data.str("messageId")?.takeIf { it.isNotBlank() } ?: return null
                    val senderId = data.str("senderId")?.takeIf { it.isNotBlank() } ?: return null
                    val emoji = data.str("emoji")?.takeIf { it.isNotBlank() } ?: return null
                    ParsedBroadcastEvent.React(
                        DirectReactionEvent(
                            messageId = messageId,
                            senderId = senderId,
                            recipientId = data.str("recipientId").orEmpty(),
                            emoji = emoji
                        )
                    )
                }

                EVENT_DM_TYPING -> {
                    val senderId = data.str("senderId")?.takeIf { it.isNotBlank() } ?: return null
                    val typing = data.boolFlexible("typing") ?: return null
                    val activity = if (data.str("activity")?.equals("recording", ignoreCase = true) == true) {
                        "recording"
                    } else {
                        "typing"
                    }
                    ParsedBroadcastEvent.Typing(
                        DirectTypingEvent(
                            senderId = senderId,
                            recipientId = data.str("recipientId").orEmpty(),
                            typing = typing,
                            activity = activity
                        )
                    )
                }

                EVENT_DM_AVATAR -> {
                    val senderId = data.str("senderId")?.takeIf { it.isNotBlank() } ?: return null
                    val rawAvatar = data.str("avatar")?.trim()?.takeIf { it.isNotBlank() } ?: return null
                    val normalized = ScreenLinkProtocol.normalizeAvatar(rawAvatar)
                    if (rawAvatar.startsWith("data:image/", ignoreCase = true) && normalized == "orbit") {
                        return null
                    }
                    ParsedBroadcastEvent.Avatar(
                        DirectAvatarUpdate(
                            senderId = senderId,
                            recipientId = data.str("recipientId").orEmpty(),
                            avatar = normalized,
                            updatedAt = data.longFlexible("updatedAt") ?: System.currentTimeMillis()
                        )
                    )
                }

                EVENT_DM_AVATAR_REQ -> {
                    val senderId = data.str("senderId")?.takeIf { it.isNotBlank() } ?: return null
                    ParsedBroadcastEvent.AvatarRequest(
                        DirectAvatarRequest(
                            senderId = senderId,
                            recipientId = data.str("recipientId").orEmpty()
                        )
                    )
                }

                else -> null
            }
        }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.longFlexible(key: String): Long? {
            val prim = this[key] as? JsonPrimitive ?: return null
            return prim.longOrNull
                ?: prim.doubleOrNull?.toLong()
                ?: prim.contentOrNull?.toLongOrNull()
        }

        private fun JsonObject.intFlexible(key: String): Int? {
            val prim = this[key] as? JsonPrimitive ?: return null
            return prim.intOrNull
                ?: prim.longOrNull?.toInt()
                ?: prim.doubleOrNull?.toInt()
                ?: prim.contentOrNull?.toIntOrNull()
        }

        private fun JsonObject.boolFlexible(key: String): Boolean? {
            val prim = this[key] as? JsonPrimitive ?: return null
            return prim.booleanOrNull
                ?: prim.contentOrNull?.lowercase()?.let {
                    when (it) {
                        "true" -> true
                        "false" -> false
                        else -> null
                    }
                }
        }
    }
}
