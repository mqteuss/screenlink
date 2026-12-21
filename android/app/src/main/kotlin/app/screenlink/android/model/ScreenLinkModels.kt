package app.screenlink.android.model

import androidx.compose.runtime.Immutable
import app.screenlink.android.data.AvailableAppUpdate

enum class HomeTab {
    CHATS,
    CALLS
}

enum class RoomMode {
    LANDING,
    CONNECTING,
    CONNECTED,
    ERROR
}

enum class ChatDelivery {
    PENDING,
    RECOVERING,
    SENT,
    DELIVERED,
    READ,
    FAILED
}

enum class PeerActivity {
    TYPING,
    RECORDING
}

enum class MediaKind {
    IMAGE,
    VIDEO,
    AUDIO
}

enum class MediaStatus {
    READY,
    TRANSFERRING,
    MISSING
}

@Immutable
data class MediaAttachment(
    val id: String,
    val kind: MediaKind,
    val mime: String,
    val localPath: String? = null,
    val name: String = "",
    val size: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val thumbBase64: String? = null,
    val status: MediaStatus = MediaStatus.READY,
    val totalChunks: Int = 0,
    val relayPath: String = "",
    val relayKeyB64: String = "",
    val relayIvB64: String = ""
)

@Immutable
data class ReplyPreview(
    val id: String,
    val senderName: String,
    val text: String
)

enum class VideoResolution(val label: String, val height: Int, val width: Int, val baseBitrateBps: Int) {
    P360("360p", 360, 640, 900_000),
    P480("480p", 480, 854, 1_600_000),
    P720("720p", 720, 1280, 3_600_000),
    P1080("1080p", 1080, 1920, 7_000_000)
}

enum class VideoFps(val value: Int) {
    FPS15(15),
    FPS30(30),
    FPS45(45),
    FPS60(60)
}

@Immutable
data class AvatarPreset(
    val id: String,
    val label: String,
    val colorStart: Long,
    val colorEnd: Long
)

val AVATAR_PRESETS: List<AvatarPreset> = listOf(
    AvatarPreset("orbit", "Órbita", 0xFF8EE6ED, 0xFF387F99),
    AvatarPreset("nova", "Nova", 0xFFFFCF91, 0xFF9C5E7E),
    AvatarPreset("pixel", "Pixel", 0xFFA9D18E, 0xFF397266),
    AvatarPreset("lumen", "Lumen", 0xFFDBB5FF, 0xFF6656AC),
    AvatarPreset("byte", "Byte", 0xFFFFD0D0, 0xFFA55367),
    AvatarPreset("echo", "Echo", 0xFFBFD0FF, 0xFF91A9EF)
)

@Immutable
data class RoomProfile(
    val name: String = "Você",
    val avatar: String = "orbit",
    val status: String = "Disponível",
    val device: String = "mobile"
)

@Immutable
data class RoomParticipant(
    val id: String,
    val name: String,
    val avatar: String,
    val status: String,
    val device: String,
    val joinedAt: Long,
    val sharing: Boolean,
    val microphoneEnabled: Boolean,
    val connected: Boolean
)

@Immutable
data class RoomInvite(
    val roomId: String,
    val token: String
)

sealed interface RoomEntry {
    data class Invite(val invite: RoomInvite) : RoomEntry
    data class Code(val code: String) : RoomEntry
}

@Immutable
data class OwnedRoomSession(
    val invite: RoomInvite,
    val ownerKey: String,
    val participantId: String? = null,
    val maxParticipants: Int = 8
)

@Immutable
data class ActiveSession(
    val invite: RoomInvite,
    val joinCode: String = "",
    val joinByCode: Boolean = false,
    val ownerKey: String? = null,
    val participantId: String? = null,
    val resumeToken: String? = null,
    val maxParticipants: Int = 8
)

@Immutable
data class IceServerConfig(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null
)

@Immutable
data class SessionDescriptionData(
    val type: String,
    val sdp: String
)

@Immutable
data class IceCandidateData(
    val candidate: String,
    val sdpMid: String?,
    val sdpMLineIndex: Int?
)

@Immutable
data class ChatMessage(
    val id: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val sentAt: Long,
    val system: Boolean = false,
    val delivery: ChatDelivery? = null,
    val media: MediaAttachment? = null,
    val replyTo: ReplyPreview? = null,
    val reactions: Map<String, List<String>> = emptyMap()
)

@Immutable
data class LocalConversation(
    val id: String,
    val kind: String,
    val peerUserId: String? = null,
    val title: String,
    val handle: String = "",
    val avatar: String = "orbit",
    val lastMessageText: String = "",
    val lastMessageAt: Long = 0L,
    val unreadCount: Int = 0,
    val updatedAt: Long = 0L
)

@Immutable
data class ScreenShareSettings(
    val automaticQuality: Boolean = true,
    val resolution: VideoResolution = VideoResolution.P720,
    val fps: VideoFps = VideoFps.FPS30,
    val adaptiveBitrate: Boolean = true,
    val manualBitrateMbps: Float = 4.0f,
    val includeSystemAudio: Boolean = true
) {
    val effectiveResolution: VideoResolution
        get() = if (automaticQuality) VideoResolution.P720 else resolution

    val effectiveFps: VideoFps
        get() = if (automaticQuality) VideoFps.FPS30 else fps
}

@Immutable
data class AudioSettings(
    val outputVolume: Int = 100,
    val echoCancellation: Boolean = true,
    val noiseSuppression: Boolean = true,
    val autoGainControl: Boolean = true,
    val interfaceSoundsEnabled: Boolean = true,
    val keepScreenAwake: Boolean = true
)

@Immutable
data class CloudProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val avatar: String,
    val statusText: String,
    val lastSeenAtMs: Long
)

@Immutable
data class FriendEntry(
    val friendshipId: String,
    val profile: CloudProfile,
    val online: Boolean
)

@Immutable
data class FriendRequestEntry(
    val friendshipId: String,
    val incoming: Boolean,
    val profile: CloudProfile
)

@Immutable
data class IncomingRoomInvite(
    val id: String,
    val senderId: String,
    val senderProfile: CloudProfile?,
    val roomId: String,
    val roomToken: String,
    val joinCode: String,
    val createdAtMs: Long = 0,
    val expiresAtMs: Long = 0
)

enum class RoomInviteSendStatus { SENDING, SENT, RETRY }

@Immutable
data class FriendsUiState(
    val signedIn: Boolean = false,
    val ownProfile: CloudProfile? = null,
    val friends: List<FriendEntry> = emptyList(),
    val incomingRequests: List<FriendRequestEntry> = emptyList(),
    val outgoingRequests: List<FriendRequestEntry> = emptyList(),
    val incomingInvites: List<IncomingRoomInvite> = emptyList(),
    val roomInviteSendStatus: Map<String, RoomInviteSendStatus> = emptyMap(),
    val incomingRoomInviteBusyIds: Set<String> = emptySet(),
    val incomingRoomInviteJoinedIds: Set<String> = emptySet(),
    val incomingRoomInviteErrors: Map<String, String> = emptyMap(),
    val authBusy: Boolean = false,
    val authError: String = "",
    val authNotice: String = "",
    val requestFeedback: String = "",
    val requestFeedbackIsError: Boolean = false
)

@Immutable
data class NetworkTelemetry(
    val rttMs: Int? = null,
    val packetLoss: Double? = null,
    val codec: String? = null,
    val outboundFps: Int? = null,
    val outboundResolution: String? = null,
    val networkLevel: Int = 0
)

@Immutable
data class ConversationStorageSummary(
    val id: String,
    val title: String,
    val handle: String,
    val avatar: String,
    val kind: String,
    val messageCount: Int,
    val mediaCount: Int,
    val mediaBytes: Long
)

@Immutable
data class LocalStorageStats(
    val dbPath: String,
    val mediaDirPath: String,
    val dbBytes: Long,
    val photoCount: Int,
    val photoBytes: Long,
    val videoCount: Int,
    val videoBytes: Long,
    val audioCount: Int = 0,
    val audioBytes: Long = 0L,
    val messageCount: Int,
    val conversationCount: Int,
    val conversations: List<ConversationStorageSummary>
) {
    val totalMediaCount: Int get() = photoCount + videoCount + audioCount
    val totalMediaBytes: Long get() = photoBytes + videoBytes + audioBytes
    val totalBytes: Long get() = dbBytes + totalMediaBytes
}

fun formatStorageBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> {
            val kb = safe / 1024.0
            if (kb >= 100.0) "${kb.toInt()} KB" else String.format(java.util.Locale.US, "%.1f KB", kb)
        }
        safe < 1024L * 1024L * 1024L -> {
            val mb = safe / (1024.0 * 1024.0)
            if (mb >= 100.0) "${mb.toInt()} MB" else String.format(java.util.Locale.US, "%.1f MB", mb)
        }
        else -> String.format(java.util.Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
    }
}

@Immutable
data class AppUpdateUiState(
    val checking: Boolean = false,
    val available: AvailableAppUpdate? = null,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val downloadedFilePath: String? = null,
    val statusMessage: String = "",
    val dismissed: Boolean = false,
    val updateCheckError: String? = null,
    val updateOfferUnverified: Boolean = false
)

@Immutable
data class RoomUiState(
    val mode: RoomMode = RoomMode.LANDING,
    val homeTab: HomeTab = HomeTab.CHATS,
    val serverOrigin: String = "https://screenlink-jgnx.onrender.com",
    val profile: RoomProfile = RoomProfile(),
    val savedOwnerSession: OwnedRoomSession? = null,
    val session: ActiveSession? = null,
    val selfId: String = "",
    val leaderId: String = "",
    val participants: List<RoomParticipant> = emptyList(),
    val signalingConnected: Boolean = false,
    val connectedPeerCount: Int = 0,
    val turnAvailable: Boolean = false,
    val microphoneEnabled: Boolean = false,
    val speakerphoneEnabled: Boolean = true,
    val audioRouteLabel: String = "Alto-falante",
    val playbackMuted: Boolean = false,
    val audioSettings: AudioSettings = AudioSettings(),
    val participantVolumes: Map<String, Int> = emptyMap(),
    val screenVolumes: Map<String, Int> = emptyMap(),
    val sharingScreen: Boolean = false,
    val screenSharePending: Boolean = false,
    val screenSettings: ScreenShareSettings = ScreenShareSettings(),
    val telemetry: NetworkTelemetry = NetworkTelemetry(),
    val chatMessages: List<ChatMessage> = emptyList(),
    val locallyAuthoredRoomMessageIds: Set<String> = emptySet(),
    val unreadMessages: Int = 0,
    val conversations: List<LocalConversation> = emptyList(),
    val mutedConversationIds: Set<String> = emptySet(),
    val activeDmConversationId: String? = null,
    val activeDmMessages: List<ChatMessage> = emptyList(),
    val directHasOlderMessages: Boolean = false,
    val directLoadingOlderMessages: Boolean = false,
    val directHasNewerMessages: Boolean = false,
    val directSearchResults: List<ChatMessage> = emptyList(),
    val directSearchTotalMatches: Int = 0,
    val directSearchHasMore: Boolean = false,
    val directSearchLoading: Boolean = false,
    val peerActivities: Map<String, PeerActivity> = emptyMap(),
    val mediaTransferProgress: Map<String, Float> = emptyMap(),
    val focusedScreenPeerId: String? = null,
    val isFullscreen: Boolean = false,
    val copiedFeedback: String? = null,
    val friendsState: FriendsUiState = FriendsUiState(),
    val settingsOpen: Boolean = false,
    val storageStats: LocalStorageStats? = null,
    val appUpdateState: AppUpdateUiState = AppUpdateUiState(),
    val errorMessage: String = "",
    val statusNotice: String = ""
) {
    val isOwner: Boolean get() = !session?.ownerKey.isNullOrBlank()
    val joinCode: String get() = session?.joinCode?.uppercase().orEmpty()
    val connectedParticipants: List<RoomParticipant> get() = participants.filter { it.connected }
    val remoteParticipants: List<RoomParticipant> get() = connectedParticipants.filter { it.id != selfId }
    val sharingParticipants: List<RoomParticipant> get() = connectedParticipants.filter { it.sharing }
    val remoteSharingParticipants: List<RoomParticipant> get() = remoteParticipants.filter { it.sharing }
    val totalUnreadDms: Int get() = conversations.filter { it.kind == "dm" }.sumOf { it.unreadCount }
    val typingPeerIds: Set<String> get() = peerActivities.keys
}
