package app.screenlink.android.protocol

import app.screenlink.android.model.AVATAR_PRESETS
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.IceCandidateData
import app.screenlink.android.model.IceServerConfig
import app.screenlink.android.model.RoomEntry
import app.screenlink.android.model.RoomInvite
import app.screenlink.android.model.RoomParticipant
import app.screenlink.android.model.RoomProfile
import app.screenlink.android.model.SessionDescriptionData
import app.screenlink.android.model.VideoFps
import app.screenlink.android.model.VideoResolution
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URI
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Base64
import kotlin.math.max
import kotlin.math.min

sealed interface ServerEvent {
    data class RoomReady(
        val roomId: String,
        val joinCode: String,
        val invite: RoomInvite,
        val selfId: String,
        val leaderId: String,
        val maxParticipants: Int,
        val isOwner: Boolean,
        val resumed: Boolean,
        val resumeToken: String?,
        val iceServers: List<IceServerConfig>,
        val participants: List<RoomParticipant>
    ) : ServerEvent

    data class ParticipantJoined(val participant: RoomParticipant) : ServerEvent
    data class ParticipantLeft(val peerId: String) : ServerEvent
    data class ParticipantState(val participant: RoomParticipant) : ServerEvent
    data class LeaderChanged(val leaderId: String, val reclaimed: Boolean) : ServerEvent
    data class PeerOffer(val fromId: String, val sdp: SessionDescriptionData) : ServerEvent
    data class PeerAnswer(val fromId: String, val sdp: SessionDescriptionData) : ServerEvent
    data class PeerIceCandidate(val fromId: String, val candidate: IceCandidateData) : ServerEvent
    data class ChatFallback(val message: ChatMessage) : ServerEvent
    data class ChatAck(val fromId: String, val messageId: String) : ServerEvent
    data object RoomClosed : ServerEvent
    data class Pong(val at: Long) : ServerEvent
    data class Error(val code: String, val message: String) : ServerEvent
}

sealed interface DataChannelChatEvent {
    data class Message(val message: ChatMessage) : DataChannelChatEvent
    data class Ack(val messageId: String) : DataChannelChatEvent
    data class History(val messages: List<ChatMessage>) : DataChannelChatEvent
}

data class AdaptiveProfile(
    val bitrateFactor: Double,
    val scaleResolutionDownBy: Double,
    val frameRateFactor: Double
)

object ScreenLinkProtocol {
    const val DEFAULT_SERVER_ORIGIN = "https://screenlink-jgnx.onrender.com"
    const val MIN_BITRATE_MBPS = 0.5
    const val MAX_BITRATE_MBPS = 20.0
    const val P2P_TOTAL_UPLOAD_BUDGET_MBPS = 18.0
    const val MAX_AVATAR_DATA_URL_LENGTH = 120_000
    const val CHAT_LIMIT = 160

    val ADAPTIVE_PROFILES = listOf(
        AdaptiveProfile(1.0, 1.0, 1.0),
        AdaptiveProfile(0.72, 1.25, 0.85),
        AdaptiveProfile(0.48, 1.65, 0.67),
        AdaptiveProfile(0.30, 2.25, 0.50)
    )

    private val ROOM_ID_REGEX = Regex("^[A-Za-z0-9_-]{12,64}$")
    private val TOKEN_REGEX = Regex("^[A-Za-z0-9_-]{32,128}$")
    private val SHORT_CODE_REGEX = Regex("^[A-Z2-9]{6,8}$")
    private val EMBEDDED_URL_REGEX = Regex("https?://[^\\s<>\"'\\)\\]]+", RegexOption.IGNORE_CASE)
    private val EMBEDDED_CODE_REGEX = Regex("(?:c[oó]digo|code|sala)\\s*[:#\\-]?\\s*([A-Z2-9]{6,8})\\b", RegexOption.IGNORE_CASE)
    private val CHAT_ID_REGEX = Regex("^[a-zA-Z0-9._:-]{1,200}$")
    private val DATA_URL_AVATAR_REGEX = Regex("^data:image/(?:jpeg|jpg|png|webp);base64,[A-Za-z0-9+/=]+$", RegexOption.IGNORE_CASE)
    private val secureRandom = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun randomBase64Url(byteLength: Int): String {
        val bytes = ByteArray(byteLength)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun createPrivateInvite(): RoomInvite = RoomInvite(
        roomId = randomBase64Url(12),
        token = randomBase64Url(32)
    )

    fun createOwnerKey(): String = randomBase64Url(32)

    fun normalizeServerOrigin(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return DEFAULT_SERVER_ORIGIN
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return runCatching {
            val uri = URI(withScheme)
            val scheme = uri.scheme?.lowercase() ?: return DEFAULT_SERVER_ORIGIN
            if (scheme != "http" && scheme != "https") return DEFAULT_SERVER_ORIGIN
            val host = uri.host ?: return DEFAULT_SERVER_ORIGIN
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            "$scheme://$host$portPart"
        }.getOrDefault(DEFAULT_SERVER_ORIGIN)
    }

    fun websocketUrl(serverOrigin: String): String {
        val origin = normalizeServerOrigin(serverOrigin)
        return when {
            origin.startsWith("https://", true) -> "wss://${origin.substring(8)}/ws"
            origin.startsWith("http://", true) -> "ws://${origin.substring(7)}/ws"
            else -> "wss://screenlink-jgnx.onrender.com/ws"
        }
    }

    fun inviteUrl(invite: RoomInvite, serverOrigin: String = DEFAULT_SERVER_ORIGIN): String {
        val origin = normalizeServerOrigin(serverOrigin)
        return "$origin/#room=${invite.roomId}&key=${invite.token}"
    }

    fun parseInviteHash(hashOrQuery: String): RoomInvite? {
        val cleaned = hashOrQuery.trim().removePrefix("#").removePrefix("?")
        if (cleaned.isBlank()) return null
        val params = mutableMapOf<String, String>()
        for (pair in cleaned.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val key = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrNull()?.trim() ?: continue
            val value = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull()?.trim() ?: continue
            params[key] = value
        }
        val roomId = params["room"] ?: return null
        val token = params["key"] ?: return null
        if (!ROOM_ID_REGEX.matches(roomId) || !TOKEN_REGEX.matches(token)) return null
        return RoomInvite(roomId = roomId, token = token)
    }

    fun parseRoomEntry(raw: String): RoomEntry? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null

        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            val invite = runCatching {
                val uri = URI(trimmed)
                parseInviteHash(uri.rawFragment ?: uri.rawQuery ?: "")
            }.getOrNull()
            return invite?.let { RoomEntry.Invite(it) }
        }

        // Suporta colar a mensagem completa de compartilhamento (ex.: texto do WhatsApp com link)
        for (match in EMBEDDED_URL_REGEX.findAll(trimmed)) {
            val candidateUrl = match.value.trimEnd('.', ',', ';', '!', '?')
            val invite = runCatching {
                val uri = URI(candidateUrl)
                parseInviteHash(uri.rawFragment ?: uri.rawQuery ?: "")
            }.getOrNull()
            if (invite != null) return RoomEntry.Invite(invite)
        }

        val compactCode = trimmed.uppercase().replace(Regex("\\s+"), "")
        if (SHORT_CODE_REGEX.matches(compactCode)) {
            return RoomEntry.Code(compactCode)
        }

        EMBEDDED_CODE_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.uppercase()?.let { extracted ->
            if (SHORT_CODE_REGEX.matches(extracted)) {
                return RoomEntry.Code(extracted)
            }
        }

        val parts = trimmed.removePrefix("#").split('.')
        if (parts.size == 2 && ROOM_ID_REGEX.matches(parts[0]) && TOKEN_REGEX.matches(parts[1])) {
            return RoomEntry.Invite(RoomInvite(roomId = parts[0], token = parts[1]))
        }

        val directHash = parseInviteHash(trimmed)
        if (directHash != null) return RoomEntry.Invite(directHash)

        return null
    }

    fun normalizeName(value: String): String =
        value.replace(Regex("[\\u0000-\\u001f\\u007f]"), "").trim().take(28).ifBlank { "Você" }

    fun normalizeStatus(value: String): String =
        value.replace(Regex("[\\u0000-\\u001f\\u007f]"), "").trim().take(64).ifBlank { "Disponível" }

    fun normalizeAvatar(value: String): String {
        val trimmed = value.trim()
        if (AVATAR_PRESETS.any { it.id == trimmed }) return trimmed
        if (trimmed.length <= MAX_AVATAR_DATA_URL_LENGTH &&
            DATA_URL_AVATAR_REGEX.matches(trimmed)
        ) {
            return trimmed
        }
        return "orbit"
    }

    fun normalizeChatText(value: String): String =
        value.replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(Regex("[\\u0000-\\u0008\\u000b\\u000c\\u000e-\\u001f\\u007f]"), "")
            .trim()
            .take(1_000)

    fun recommendedBitrateMbps(resolution: VideoResolution, fps: VideoFps): Double {
        val raw = resolution.baseBitrateBps.toDouble() * (fps.value.toDouble() / 30.0) / 1_000_000.0
        return min(MAX_BITRATE_MBPS, max(MIN_BITRATE_MBPS, raw))
    }

    fun adaptiveTargetBitrateMbps(
        resolution: VideoResolution,
        fps: VideoFps,
        peerCount: Int,
        networkLevel: Int
    ): Double {
        val profile = ADAPTIVE_PROFILES[networkLevel.coerceIn(0, ADAPTIVE_PROFILES.lastIndex)]
        val perPeerBudget = max(0.75, P2P_TOTAL_UPLOAD_BUDGET_MBPS / max(1, peerCount).toDouble())
        val base = min(recommendedBitrateMbps(resolution, fps), perPeerBudget)
        return max(MIN_BITRATE_MBPS, base * profile.bitrateFactor)
    }

    fun buildPing(atMs: Long = System.currentTimeMillis()): String =
        buildJsonObject {
            put("type", "ping")
            put("at", atMs)
        }.toString()

    fun buildCreateGroupRoom(
        invite: RoomInvite,
        ownerKey: String,
        participantId: String?,
        profile: RoomProfile,
        maxParticipants: Int
    ): String = buildJsonObject {
        put("type", "create-group-room")
        put("roomId", invite.roomId)
        put("token", invite.token)
        put("ownerKey", ownerKey)
        if (!participantId.isNullOrBlank()) put("participantId", participantId)
        put("profile", profileJson(profile))
        put("maxParticipants", maxParticipants.coerceIn(2, 8))
    }.toString()

    fun buildJoinGroupRoom(
        invite: RoomInvite,
        participantId: String?,
        resumeToken: String?,
        profile: RoomProfile
    ): String = buildJsonObject {
        put("type", "join-group-room")
        put("roomId", invite.roomId)
        put("token", invite.token)
        if (!participantId.isNullOrBlank()) put("participantId", participantId)
        if (!resumeToken.isNullOrBlank()) put("resumeToken", resumeToken)
        put("profile", profileJson(profile))
    }.toString()

    fun buildJoinGroupRoomCode(
        code: String,
        participantId: String?,
        resumeToken: String?,
        profile: RoomProfile
    ): String = buildJsonObject {
        put("type", "join-group-room-code")
        put("code", code.trim().uppercase())
        if (!participantId.isNullOrBlank()) put("participantId", participantId)
        if (!resumeToken.isNullOrBlank()) put("resumeToken", resumeToken)
        put("profile", profileJson(profile))
    }.toString()

    fun buildParticipantState(
        profile: RoomProfile,
        sharing: Boolean,
        microphoneEnabled: Boolean
    ): String = buildJsonObject {
        put("type", "participant-state")
        put("profile", profileJson(profile))
        put("sharing", sharing)
        put("microphoneEnabled", microphoneEnabled)
    }.toString()

    fun buildPeerSdpSignal(targetId: String, kind: String, sdp: SessionDescriptionData): String =
        buildJsonObject {
            put("type", "peer-signal")
            put("targetId", targetId)
            put("kind", kind)
            put("sdp", buildJsonObject {
                put("type", sdp.type)
                put("sdp", sdp.sdp)
            })
        }.toString()

    fun buildPeerIceCandidateSignal(targetId: String, candidate: IceCandidateData): String =
        buildJsonObject {
            put("type", "peer-signal")
            put("targetId", targetId)
            put("kind", "ice-candidate")
            put("candidate", buildJsonObject {
                put("candidate", candidate.candidate)
                if (candidate.sdpMid != null) put("sdpMid", candidate.sdpMid)
                if (candidate.sdpMLineIndex != null) put("sdpMLineIndex", candidate.sdpMLineIndex)
            })
        }.toString()

    fun buildChatFallback(message: ChatMessage): String = buildJsonObject {
        put("type", "chat-fallback")
        put("message", chatWireJson(message))
    }.toString()

    fun buildChatAck(targetId: String, messageId: String): String = buildJsonObject {
        put("type", "chat-ack")
        put("targetId", targetId)
        put("messageId", messageId)
    }.toString()

    fun buildDataChannelMessage(message: ChatMessage): String = chatWireJson(message).toString()

    fun buildDataChannelAck(messageId: String): String = buildJsonObject {
        put("type", "chat-ack")
        put("messageId", messageId)
    }.toString()

    fun buildDataChannelHistory(messages: List<ChatMessage>): String = buildJsonObject {
        put("type", "chat-history")
        put("messages", buildJsonArray {
            for (msg in messages.takeLast(CHAT_LIMIT)) add(chatWireJson(msg))
        })
    }.toString()

    fun buildLeaveGroupRoom(): String = """{"type":"leave-group-room"}"""
    fun buildCloseGroupRoom(): String = """{"type":"close-group-room"}"""

    fun parseServerEvent(raw: String): ServerEvent? {
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        return when (obj.str("type")) {
            "room-ready" -> {
                val roomId = obj.str("roomId") ?: return null
                val inviteObj = obj["invite"]?.jsonObject
                val invite = RoomInvite(
                    roomId = inviteObj?.str("roomId") ?: roomId,
                    token = inviteObj?.str("token") ?: ""
                )
                val selfId = obj.str("selfId") ?: return null
                val leaderId = obj.str("leaderId") ?: selfId
                ServerEvent.RoomReady(
                    roomId = roomId,
                    joinCode = obj.str("joinCode") ?: "",
                    invite = invite,
                    selfId = selfId,
                    leaderId = leaderId,
                    maxParticipants = obj.int("maxParticipants") ?: 8,
                    isOwner = obj.bool("isOwner") ?: false,
                    resumed = obj.bool("resumed") ?: false,
                    resumeToken = obj.str("resumeToken"),
                    iceServers = parseIceServers(obj["iceServers"]),
                    participants = parseParticipants(obj["participants"])
                )
            }
            "participant-joined" -> {
                val p = obj["participant"]?.let(::parseParticipant) ?: return null
                ServerEvent.ParticipantJoined(p)
            }
            "participant-left" -> {
                val peerId = obj.str("peerId") ?: return null
                ServerEvent.ParticipantLeft(peerId)
            }
            "participant-state" -> {
                val p = obj["participant"]?.let(::parseParticipant) ?: return null
                ServerEvent.ParticipantState(p)
            }
            "leader-changed" -> {
                val leaderId = obj.str("leaderId") ?: return null
                ServerEvent.LeaderChanged(leaderId, obj.bool("reclaimed") ?: false)
            }
            "peer-signal" -> {
                val fromId = obj.str("fromId") ?: return null
                when (val kind = obj.str("kind")) {
                    "offer", "answer" -> {
                        val sdpObj = obj["sdp"]?.jsonObject ?: return null
                        val sdpType = sdpObj.str("type") ?: kind
                        val sdpBody = sdpObj.str("sdp") ?: return null
                        val desc = SessionDescriptionData(sdpType, sdpBody)
                        if (kind == "offer") ServerEvent.PeerOffer(fromId, desc)
                        else ServerEvent.PeerAnswer(fromId, desc)
                    }
                    "ice-candidate" -> {
                        val candObj = obj["candidate"]?.jsonObject ?: return null
                        val candidateStr = candObj.str("candidate") ?: return null
                        ServerEvent.PeerIceCandidate(
                            fromId = fromId,
                            candidate = IceCandidateData(
                                candidate = candidateStr,
                                sdpMid = candObj.str("sdpMid"),
                                sdpMLineIndex = candObj.int("sdpMLineIndex")
                            )
                        )
                    }
                    else -> null
                }
            }
            "chat-fallback" -> {
                val msg = obj["message"]?.let { parseChatWire(it, null, null) } ?: return null
                ServerEvent.ChatFallback(msg)
            }
            "chat-ack" -> {
                val fromId = obj.str("fromId") ?: return null
                val messageId = obj.str("messageId")?.takeIf { CHAT_ID_REGEX.matches(it) } ?: return null
                ServerEvent.ChatAck(fromId, messageId)
            }
            "room-closed" -> ServerEvent.RoomClosed
            "pong" -> ServerEvent.Pong(obj.long("at") ?: System.currentTimeMillis())
            "error" -> ServerEvent.Error(
                code = obj.str("code") ?: "UNKNOWN",
                message = obj.str("message") ?: "Erro na conexão com a sala."
            )
            else -> null
        }
    }

    fun parseDataChannelPayload(raw: String, fallbackSenderId: String, fallbackSenderName: String): DataChannelChatEvent? {
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        return when (obj.str("type")) {
            "chat-ack" -> {
                val id = obj.str("messageId")?.takeIf { CHAT_ID_REGEX.matches(it) } ?: return null
                DataChannelChatEvent.Ack(id)
            }
            "chat-history" -> {
                val arr = obj["messages"] as? JsonArray ?: return null
                val list = arr.mapNotNull { elem ->
                    val parsed = parseChatWire(elem, fallbackSenderId, fallbackSenderName)
                    parsed?.takeIf { it.senderId == fallbackSenderId }
                }
                DataChannelChatEvent.History(list)
            }
            "chat-message" -> {
                val msg = obj["message"]?.let { parseChatWire(it, fallbackSenderId, fallbackSenderName) } ?: return null
                DataChannelChatEvent.Message(msg)
            }
            else -> {
                val msg = parseChatWire(obj, fallbackSenderId, fallbackSenderName) ?: return null
                DataChannelChatEvent.Message(msg)
            }
        }
    }

    private fun profileJson(profile: RoomProfile): JsonObject = buildJsonObject {
        put("name", normalizeName(profile.name))
        put("avatar", normalizeAvatar(profile.avatar))
        put("status", normalizeStatus(profile.status))
        put("device", "mobile")
    }

    private fun chatWireJson(message: ChatMessage): JsonObject = buildJsonObject {
        put("id", message.id)
        put("senderId", message.senderId)
        put("senderName", message.senderName)
        put("text", message.text)
        put("sentAt", message.sentAt)
    }

    private fun parseChatWire(element: JsonElement, forcedSenderId: String?, forcedSenderName: String?): ChatMessage? {
        val obj = runCatching { element.jsonObject }.getOrNull() ?: return null
        val id = obj.str("id")?.takeIf { CHAT_ID_REGEX.matches(it) } ?: return null
        val text = normalizeChatText(obj.str("text") ?: return null)
        if (text.isBlank()) return null
        val senderId = forcedSenderId ?: obj.str("senderId")?.takeIf { CHAT_ID_REGEX.matches(it) } ?: return null
        val senderName = forcedSenderName ?: normalizeName(obj.str("senderName") ?: "Participante")
        val now = System.currentTimeMillis()
        val rawTs = obj.long("sentAt") ?: now
        val sentAt = if (rawTs > 0 && kotlin.math.abs(rawTs - now) <= 86_400_000L) rawTs else now
        return ChatMessage(
            id = id,
            senderId = senderId,
            senderName = senderName,
            text = text,
            sentAt = sentAt
        )
    }

    private fun parseIceServers(element: JsonElement?): List<IceServerConfig> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val urlsElement = obj["urls"] ?: return@mapNotNull null
            val urls = when (urlsElement) {
                is JsonPrimitive -> listOfNotNull(urlsElement.contentOrNull?.takeIf { it.isNotBlank() })
                is JsonArray -> urlsElement.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { u -> u.isNotBlank() } }
                else -> emptyList()
            }
            if (urls.isEmpty()) return@mapNotNull null
            IceServerConfig(
                urls = urls,
                username = obj.str("username"),
                credential = obj.str("credential")
            )
        }
    }

    private fun parseParticipants(element: JsonElement?): List<RoomParticipant> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull(::parseParticipant)
    }

    private fun parseParticipant(element: JsonElement): RoomParticipant? {
        val obj = runCatching { element.jsonObject }.getOrNull() ?: return null
        val id = obj.str("id") ?: return null
        return RoomParticipant(
            id = id,
            name = normalizeName(obj.str("name") ?: "Participante"),
            avatar = normalizeAvatar(obj.str("avatar") ?: "orbit"),
            status = normalizeStatus(obj.str("status") ?: "Disponível"),
            device = obj.str("device") ?: "desktop",
            joinedAt = obj.long("joinedAt") ?: System.currentTimeMillis(),
            sharing = obj.bool("sharing") ?: false,
            microphoneEnabled = obj.bool("microphoneEnabled") ?: false,
            connected = obj.bool("connected") ?: true
        )
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull
}
