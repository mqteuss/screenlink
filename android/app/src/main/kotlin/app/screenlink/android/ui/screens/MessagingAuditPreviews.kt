package app.screenlink.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.screenlink.android.model.AudioSettings
import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.CloudProfile
import app.screenlink.android.model.FriendEntry
import app.screenlink.android.model.FriendRequestEntry
import app.screenlink.android.model.FriendsUiState
import app.screenlink.android.model.HomeTab
import app.screenlink.android.model.LocalConversation
import app.screenlink.android.model.ReplyPreview
import app.screenlink.android.model.RoomMode
import app.screenlink.android.model.RoomParticipant
import app.screenlink.android.model.RoomProfile
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.model.ScreenShareSettings
import app.screenlink.android.model.VideoFps
import app.screenlink.android.model.VideoResolution
import app.screenlink.android.ui.theme.ScreenLinkColors
import app.screenlink.android.ui.theme.ScreenLinkTheme

private fun previewProfile(index: Int, prefix: String = "Contato") = CloudProfile(
    id = "user_$index",
    username = "${prefix.lowercase()}_$index",
    displayName = "$prefix $index",
    avatar = listOf("orbit", "nova", "pixel", "lumen", "byte", "echo")[index % 6],
    statusText = "Disponível",
    lastSeenAtMs = 1_700_000_000_000L
)

private fun previewLandingState(
    tab: HomeTab,
    incomingCount: Int = 0,
    unreadDms: Int = 3
): RoomUiState {
    val own = CloudProfile(
        id = "self_preview",
        username = "usuario_demo",
        displayName = "Usuário Demo",
        avatar = "orbit",
        statusText = "Disponível",
        lastSeenAtMs = 1_700_000_000_000L
    )
    val friends = listOf(
        FriendEntry("f1", previewProfile(1, "Ana"), online = true),
        FriendEntry("f2", previewProfile(2, "Bruno"), online = true),
        FriendEntry("f3", previewProfile(3, "Clara"), online = false)
    )
    val requests = (1..incomingCount).map { idx ->
        FriendRequestEntry(
            friendshipId = "req_$idx",
            incoming = true,
            profile = previewProfile(100 + idx, "Pedido")
        )
    }
    val conversations = listOf(
        LocalConversation(
            id = "dm_self_preview_user_1",
            kind = "dm",
            peerUserId = "user_1",
            title = "Ana 1",
            handle = "ana_1",
            avatar = "nova",
            lastMessageText = "Tudo pronto para a chamada de teste!",
            lastMessageAt = 1_700_000_120_000L,
            unreadCount = unreadDms,
            updatedAt = 1_700_000_120_000L
        ),
        LocalConversation(
            id = "dm_self_preview_user_2",
            kind = "dm",
            peerUserId = "user_2",
            title = "Bruno 2",
            handle = "bruno_2",
            avatar = "pixel",
            lastMessageText = "Te mando o link assim que entrar.",
            lastMessageAt = 1_700_000_060_000L,
            unreadCount = 0,
            updatedAt = 1_700_000_060_000L
        ),
        LocalConversation(
            id = "dm_self_preview_user_3",
            kind = "dm",
            peerUserId = "user_3",
            title = "Clara 3",
            handle = "clara_3",
            avatar = "lumen",
            lastMessageText = "Combinado para mais tarde.",
            lastMessageAt = 1_700_000_010_000L,
            unreadCount = 0,
            updatedAt = 1_700_000_010_000L
        )
    )
    return RoomUiState(
        mode = RoomMode.LANDING,
        homeTab = tab,
        profile = RoomProfile(name = own.displayName, avatar = own.avatar),
        conversations = conversations,
        friendsState = FriendsUiState(
            signedIn = true,
            ownProfile = own,
            friends = friends,
            incomingRequests = requests
        )
    )
}

@Preview(
    name = "Lote 2 - DirectChat Landscape 640x360 Font 1.35x",
    widthDp = 640,
    heightDp = 360,
    fontScale = 1.35f,
    showBackground = true,
    backgroundColor = 0xFF000000
)
@Composable
fun PreviewLote2DirectChatCompactLandscape() {
    ScreenLinkTheme {
        val messages = listOf(
            ChatMessage(
                id = "m1",
                senderId = "peer_1",
                senderName = "Ana Demo",
                text = "Consegue testar o novo layout em modo paisagem?",
                sentAt = 1_700_000_000_000L
            ),
            ChatMessage(
                id = "m2",
                senderId = "self_1",
                senderName = "Você",
                text = "Sim! A lista não fica mais coberta pelo campo de mensagem.",
                sentAt = 1_700_000_030_000L,
                delivery = ChatDelivery.DELIVERED
            ),
            ChatMessage(
                id = "m3",
                senderId = "peer_1",
                senderName = "Ana Demo",
                text = "Ótimo, última mensagem totalmente visível acima do compositor.",
                sentAt = 1_700_000_060_000L
            )
        )
        DirectChatScreen(
            peerName = "Ana Demo",
            peerHandle = "ana_demo",
            peerAvatar = "nova",
            peerOnline = true,
            selfUserId = "self_1",
            messages = messages,
            initialReplyPreview = ReplyPreview(
                id = "m3",
                senderName = "Ana Demo",
                text = "Ótimo, última mensagem totalmente visível acima do compositor."
            ),
            onBack = {},
            onCallPeer = {},
            onSendMessage = { _, _ -> true },
            onClearConversation = {}
        )
    }
}

@Preview(
    name = "Lote 2 - Landing Conversas 320dp 20 Pedidos",
    widthDp = 320,
    heightDp = 640,
    showBackground = true,
    backgroundColor = 0xFF000000
)
@Composable
fun PreviewLote2LandingConversasNarrow20Requests() {
    ScreenLinkTheme {
        LandingScreen(
            state = previewLandingState(
                tab = HomeTab.CHATS,
                incomingCount = 20,
                unreadDms = 5
            ),
            onSelectHomeTab = {},
            onOpenDirectChat = { _, _, _, _ -> },
            onCreateRoom = {},
            onJoinRoom = {},
            onResumeRoom = {},
            onUpdateProfile = { _, _, _ -> },
            onUpdateServerOrigin = {},
            onSignIn = { _, _ -> },
            onSignUp = { _, _, _ -> },
            onSignOut = {},
            onClearAuthMessages = {},
            onCopyUsername = {},
            onSendFriendRequest = {},
            onAcceptFriendRequest = {},
            onRemoveFriendship = {},
            onInviteFriend = {},
            onDismissError = {}
        )
    }
}

@Preview(
    name = "Lote 2 - Landing Chamadas Single FAB",
    widthDp = 360,
    heightDp = 640,
    showBackground = true,
    backgroundColor = 0xFF000000
)
@Composable
fun PreviewLote2LandingChamadasSingleFab() {
    ScreenLinkTheme {
        LandingScreen(
            state = previewLandingState(
                tab = HomeTab.CALLS,
                unreadDms = 2
            ),
            onSelectHomeTab = {},
            onOpenDirectChat = { _, _, _, _ -> },
            onCreateRoom = {},
            onJoinRoom = {},
            onResumeRoom = {},
            onUpdateProfile = { _, _, _ -> },
            onUpdateServerOrigin = {},
            onSignIn = { _, _ -> },
            onSignUp = { _, _, _ -> },
            onSignOut = {},
            onClearAuthMessages = {},
            onCopyUsername = {},
            onSendFriendRequest = {},
            onAcceptFriendRequest = {},
            onRemoveFriendship = {},
            onInviteFriend = {},
            onDismissError = {}
        )
    }
}

@Preview(
    name = "Lote 2 - Room Controls Portrait 360x640",
    widthDp = 360,
    heightDp = 640,
    showBackground = true,
    backgroundColor = 0xFF000000
)
@Preview(
    name = "Lote 2 - Room Controls Landscape 640x360",
    widthDp = 640,
    heightDp = 360,
    showBackground = true,
    backgroundColor = 0xFF000000
)
@Composable
fun PreviewLote2RoomControlsCompact() {
    ScreenLinkTheme {
        val sampleRoomState = RoomUiState(
            mode = RoomMode.CONNECTED,
            selfId = "self_1",
            microphoneEnabled = true,
            sharingScreen = false,
            playbackMuted = true,
            unreadMessages = 4,
            participants = listOf(
                RoomParticipant("self_1", "Usuário Demo", "orbit", "Disponível", "mobile", 0L, false, true, true),
                RoomParticipant("peer_1", "Ana Demo", "nova", "Disponível", "desktop", 0L, true, true, true)
            )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ScreenLinkColors.SurfaceTertiary)
                .padding(16.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CallDock(
                    state = sampleRoomState,
                    moreOpen = false,
                    chatOpen = false,
                    onToggleMicrophone = {},
                    onToggleScreenShare = {},
                    onOpenChat = {},
                    onOpenMore = {},
                    onHangupClick = {}
                )
            }
        }
    }
}

@Preview(
    name = "Lote 2 - Settings Controls Font 1.3x",
    widthDp = 360,
    heightDp = 760,
    fontScale = 1.3f,
    showBackground = true,
    backgroundColor = 0xFF000000
)
@Composable
fun PreviewLote2SettingsControls() {
    ScreenLinkTheme {
        val sampleSettingsState = RoomUiState(
            profile = RoomProfile(name = "Usuário Demo", avatar = "orbit"),
            audioSettings = AudioSettings(
                outputVolume = 80,
                echoCancellation = true,
                noiseSuppression = true,
                autoGainControl = false,
                interfaceSoundsEnabled = true,
                keepScreenAwake = true
            ),
            screenSettings = ScreenShareSettings(
                automaticQuality = false,
                resolution = VideoResolution.P720,
                fps = VideoFps.FPS30,
                adaptiveBitrate = false,
                manualBitrateMbps = 4.5f,
                includeSystemAudio = true
            )
        )
        SettingsScreen(
            state = sampleSettingsState,
            onBack = {},
            onUpdateProfile = { _, _, _ -> },
            onSignIn = { _, _ -> },
            onSignUp = { _, _, _ -> },
            onSignOut = {},
            onClearAuthMessages = {},
            onRefreshStorage = {},
            onExportMediaToGallery = {},
            onShowNotice = {},
            onClearConversationMedia = {},
            onClearConversation = {},
            onClearAllMedia = {},
            onVacuumDatabase = {},
            onClearAllLocalData = {},
            onUpdateAudioSettings = { _, _, _, _, _, _ -> },
            onTestInterfaceSound = {},
            onUpdateScreenSettings = { _, _, _, _, _, _ -> },
            onUpdateServerOrigin = {}
        )
    }
}

@Preview(
    name = "AMOLED Audit - Room Dock Light & Dark Video 320dp",
    widthDp = 320,
    heightDp = 420,
    fontScale = 1.35f,
    showBackground = true,
    backgroundColor = 0xFF000000
)
@Composable
fun PreviewAmoledRoomControlsContrast() {
    ScreenLinkTheme {
        val micOffPendingState = RoomUiState(
            mode = RoomMode.CONNECTED,
            selfId = "self_1",
            microphoneEnabled = false,
            sharingScreen = false,
            screenSharePending = true,
            playbackMuted = true,
            unreadMessages = 12,
            participants = listOf(
                RoomParticipant("self_1", "Usuário Demo", "orbit", "Disponível", "mobile", 0L, false, false, true)
            )
        )
        Column(modifier = Modifier.fillMaxSize()) {
            // Light video backdrop simulation
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color(0xFFF2F2F2))
                    .padding(12.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                CallDock(
                    state = micOffPendingState,
                    moreOpen = false,
                    chatOpen = false,
                    onToggleMicrophone = {},
                    onToggleScreenShare = {},
                    onOpenChat = {},
                    onOpenMore = {},
                    onHangupClick = {}
                )
            }
            // Dark / AMOLED fullscreen video backdrop simulation
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .background(ScreenLinkColors.SurfaceAmoled)
                    .padding(12.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                CallDock(
                    state = micOffPendingState.copy(screenSharePending = false, sharingScreen = true),
                    moreOpen = false,
                    chatOpen = true,
                    onToggleMicrophone = {},
                    onToggleScreenShare = {},
                    onOpenChat = {},
                    onOpenMore = {},
                    onHangupClick = {}
                )
            }
        }
    }
}
