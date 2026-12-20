package app.screenlink.android

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.screenlink.android.data.AccountScopePolicy
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.PeerActivity
import app.screenlink.android.model.RoomMode
import app.screenlink.android.ui.motion.LocalScreenBackEnabled
import app.screenlink.android.ui.motion.ScreenLinkBackTransition
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import app.screenlink.android.ui.screens.DirectChatScreen
import app.screenlink.android.ui.screens.IncomingInviteOverlay
import app.screenlink.android.ui.screens.LandingScreen
import app.screenlink.android.ui.screens.RoomScreen
import app.screenlink.android.ui.screens.SettingsScreen
import app.screenlink.android.ui.theme.ScreenLinkColors
import app.screenlink.android.ui.theme.ScreenLinkTheme
import app.screenlink.android.viewmodel.RoomViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: RoomViewModel by viewModels()
    private var pendingScreenShareToken: Long? = null

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.enableMicrophoneAfterPermission()
        } else {
            Toast.makeText(this, "Permissão de microfone negada.", Toast.LENGTH_SHORT).show()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val token = pendingScreenShareToken
        if (!viewModel.validateScreenShareConsent(token)) {
            pendingScreenShareToken = null
            viewModel.cancelScreenSharePreparation(token)
            return@registerForActivityResult
        }
        launchMediaProjectionPrompt(token!!)
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val token = pendingScreenShareToken
        pendingScreenShareToken = null
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null && viewModel.validateScreenShareConsent(token)) {
            viewModel.startScreenShareWithProjection(data, token)
        } else {
            viewModel.cancelScreenSharePreparation(token)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null && savedInstanceState.containsKey(KEY_PENDING_SCREEN_SHARE_TOKEN)) {
            val savedToken = savedInstanceState.getLong(KEY_PENDING_SCREEN_SHARE_TOKEN, -1L)
            pendingScreenShareToken = savedToken.takeIf { it > 0L }
        }

        viewModel.handleIncomingDeepLink(intent?.dataString)

        setContent {
            ScreenLinkTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val localScreenTrack by viewModel.localScreenTrack.collectAsStateWithLifecycle()
                val remoteScreenTracks by viewModel.remoteScreenTracks.collectAsStateWithLifecycle()

                LaunchedEffect(state.mode, state.audioSettings.keepScreenAwake) {
                    if (state.mode == RoomMode.CONNECTED && state.audioSettings.keepScreenAwake) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                LaunchedEffect(state.isFullscreen) {
                    applyFullscreenBars(state.isFullscreen)
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = ScreenLinkColors.SurfaceTertiary,
                    contentColor = ScreenLinkColors.TextPrimary
                ) {
                    val reducedMotion = rememberReducedMotionEnabled()
                    val currentAccountKey = state.friendsState.ownProfile?.id ?: viewModel.currentAccountUserId.orEmpty()
                    // Account-scoped exit snapshot prevents abrupt blank frame when activeDmConversationId clears
                    // during the short DM exit transition, and is discarded immediately on account change.
                    var lastDmExitSnapshot by remember(currentAccountKey) { mutableStateOf<DmExitSnapshot?>(null) }

                    val inRoom = state.mode != RoomMode.LANDING
                    val nonRoomDestination = when {
                        state.settingsOpen -> ScreenDestination.SETTINGS
                        state.activeDmConversationId != null -> ScreenDestination.DIRECT_CHAT
                        else -> ScreenDestination.LANDING
                    }

                    val activeConvIdForSnapshot = state.activeDmConversationId
                    if (!inRoom && !state.settingsOpen && activeConvIdForSnapshot != null) {
                        val conv = state.conversations.firstOrNull { it.id == activeConvIdForSnapshot }
                        val peerId = conv?.peerUserId ?: AccountScopePolicy.extractPeerUserIdFromConversationId(activeConvIdForSnapshot).orEmpty()
                        val friend = state.friendsState.friends.firstOrNull { it.profile.id == peerId }
                        val snapshot = DmExitSnapshot(
                            conversationId = activeConvIdForSnapshot,
                            peerId = peerId,
                            peerName = friend?.profile?.displayName ?: conv?.title ?: "Conversa",
                            peerHandle = friend?.profile?.username ?: conv?.handle.orEmpty(),
                            peerAvatar = friend?.profile?.avatar ?: conv?.avatar ?: "orbit",
                            peerOnline = friend?.online ?: false,
                            isMuted = activeConvIdForSnapshot in state.mutedConversationIds,
                            selfUserId = currentAccountKey,
                            messages = state.activeDmMessages
                        )
                        SideEffect { lastDmExitSnapshot = snapshot }
                    }

                    LaunchedEffect(inRoom) {
                        if (inRoom) lastDmExitSnapshot = null
                    }

                    val backDestination = when (nonRoomDestination) {
                        ScreenDestination.SETTINGS -> if (state.activeDmConversationId == null) {
                            ScreenDestination.LANDING
                        } else {
                            ScreenDestination.DIRECT_CHAT
                        }
                        ScreenDestination.DIRECT_CHAT -> ScreenDestination.LANDING
                        ScreenDestination.LANDING -> null
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                    if (inRoom) {
                        // Room is isolated from full-screen AnimatedContent so WebRtcVideoView / SurfaceViewRenderer
                        // is never duplicated or animated, and Mic / Leave controls respond immediately.
                        RoomScreen(
                            state = state,
                            localScreenTrack = localScreenTrack,
                            remoteScreenTracks = remoteScreenTracks,
                            eglBaseContext = viewModel.eglBaseContext,
                            onToggleMicrophone = { handleToggleMicrophone() },
                            onToggleScreenShare = { handleToggleScreenShare(state.sharingScreen) },
                            onToggleSpeakerphone = { viewModel.toggleSpeakerphone() },
                            onTogglePlaybackMute = { viewModel.togglePlaybackMute() },
                            onSetOutputVolume = { viewModel.setOutputVolume(it) },
                            onSetParticipantVolume = { peerId, percent -> viewModel.setParticipantVolume(peerId, percent) },
                            onSetScreenVolume = { peerId, percent -> viewModel.setScreenVolume(peerId, percent) },
                            onUpdateVoiceProcessing = { echo, noise, agc ->
                                viewModel.updateVoiceProcessing(echo, noise, agc)
                            },
                            onSetInterfaceSounds = { viewModel.setInterfaceSoundsEnabled(it) },
                            onTestInterfaceSound = { viewModel.testInterfaceSound() },
                            onSetKeepScreenAwake = { viewModel.setKeepScreenAwake(it) },
                            onUpdateProfile = { name, avatar, status -> viewModel.updateProfile(name, avatar, status) },
                            onSignIn = { email, pwd -> viewModel.signInAccount(email, pwd) },
                            onSignUp = { email, pwd, handle -> viewModel.signUpAccount(email, pwd, handle) },
                            onSignOut = { viewModel.signOutAccount() },
                            onClearAuthMessages = { viewModel.clearAuthMessages() },
                            onCopyUsername = { handle ->
                                copyToClipboard("Usuário", "@$handle")
                                viewModel.triggerCopiedFeedback("username")
                            },
                            onSendFriendRequest = { handle -> viewModel.sendFriendRequest(handle) },
                            onAcceptFriendRequest = { id -> viewModel.acceptFriendRequest(id) },
                            onRemoveFriendship = { id -> viewModel.removeFriendship(id) },
                            onInviteFriend = { id -> viewModel.inviteFriendToRoom(id) },
                            onCopyCode = { code ->
                                copyToClipboard("Código da sala", code)
                                viewModel.triggerCopiedFeedback("code")
                            },
                            onCopyLink = {
                                viewModel.currentInviteLink()?.let { link ->
                                    copyToClipboard("Link da sala", link)
                                    viewModel.triggerCopiedFeedback("link")
                                }
                            },
                            onShareInvite = { shareCurrentInvite() },
                            onFocusScreen = { peerId -> viewModel.setFocusedScreen(peerId) },
                            onToggleFullscreen = { viewModel.setFullscreen(!state.isFullscreen) },
                            onSendChat = { text -> viewModel.sendChatMessage(text) },
                            onRetryChat = { messageId -> viewModel.retryRoomChatMessage(messageId) },
                            onChatSheetVisibilityChanged = { open -> viewModel.setChatSheetOpen(open) },
                            onUpdateQuality = { auto, res, fps, adaptive, manualMbps ->
                                viewModel.updateScreenSettings(
                                    automaticQuality = auto,
                                    resolution = res,
                                    fps = fps,
                                    adaptiveBitrate = adaptive,
                                    manualBitrateMbps = manualMbps
                                )
                            },
                            onLeaveRoom = { closeForAll -> viewModel.leaveRoom(closeForAll) },
                            onRetry = { viewModel.retryConnection() },
                            onClearError = { viewModel.clearError() }
                        )
                    } else {
                        key(currentAccountKey) {
                        ScreenLinkBackTransition(
                            destination = nonRoomDestination,
                            backDestination = backDestination,
                            routeIdentity = state.activeDmConversationId,
                            keepBackDestinationWarm = backDestination == ScreenDestination.LANDING,
                            reducedMotion = reducedMotion,
                            isBack = { from, to -> from.order > to.order },
                            onBack = { source, target ->
                                val now = viewModel.uiState.value
                                val account = now.friendsState.ownProfile?.id
                                    ?: viewModel.currentAccountUserId.orEmpty()
                                val sameContext = now.mode == RoomMode.LANDING &&
                                    account == currentAccountKey &&
                                    now.activeDmConversationId == state.activeDmConversationId
                                when {
                                    !sameContext -> false
                                    source == ScreenDestination.SETTINGS && now.settingsOpen &&
                                        (target == ScreenDestination.DIRECT_CHAT) ==
                                        (now.activeDmConversationId != null) -> {
                                        viewModel.closeSettings()
                                        true
                                    }
                                    source == ScreenDestination.DIRECT_CHAT && !now.settingsOpen &&
                                        now.activeDmConversationId != null -> {
                                        viewModel.closeDirectChat()
                                        true
                                    }
                                    else -> false
                                }
                            },
                            onSettled = { destination ->
                                if (destination == ScreenDestination.LANDING) lastDmExitSnapshot = null
                            }
                        ) { destination ->
                            when (destination) {
                                ScreenDestination.DIRECT_CHAT -> {
                                    val chatVisible = LocalScreenBackEnabled.current
                                    val activeConvId = state.activeDmConversationId
                                    val snapshot = lastDmExitSnapshot
                                    if (activeConvId != null) {
                                        key(activeConvId) {
                                        val initialDraft = remember(currentAccountKey, activeConvId) {
                                            viewModel.getDirectComposerDraft(currentAccountKey, activeConvId)
                                        }
                                        val draftUpdates = remember(currentAccountKey, activeConvId) {
                                            viewModel.observeDirectComposerDraft(currentAccountKey, activeConvId)
                                        }
                                        val conv = state.conversations.firstOrNull { it.id == activeConvId }
                                        val peerId = conv?.peerUserId ?: AccountScopePolicy.extractPeerUserIdFromConversationId(activeConvId).orEmpty()
                                        val friend = state.friendsState.friends.firstOrNull { it.profile.id == peerId }
                                        DirectChatScreen(
                                            peerName = friend?.profile?.displayName ?: conv?.title ?: "Conversa",
                                            peerHandle = friend?.profile?.username ?: conv?.handle.orEmpty(),
                                            peerAvatar = friend?.profile?.avatar ?: conv?.avatar ?: "orbit",
                                            peerOnline = friend?.online ?: false,
                                            peerActivity = state.peerActivities[peerId],
                                            isMuted = activeConvId in state.mutedConversationIds,
                                            selfUserId = currentAccountKey,
                                            messages = state.activeDmMessages,
                                            hasOlderMessages = state.directHasOlderMessages,
                                            loadingOlderMessages = state.directLoadingOlderMessages,
                                            hasNewerMessages = state.directHasNewerMessages,
                                            searchResults = state.directSearchResults,
                                            searchTotalMatches = state.directSearchTotalMatches,
                                            searchHasMore = state.directSearchHasMore,
                                            searchLoading = state.directSearchLoading,
                                            mediaTransferProgress = state.mediaTransferProgress,
                                            errorMessage = state.errorMessage,
                                            statusNotice = state.statusNotice,
                                            onDismissError = { viewModel.clearError() },
                                            onBack = { viewModel.closeDirectChat() },
                                            onCallPeer = { viewModel.inviteFriendToRoom(peerId) },
                                            onSendMessage = { text, replyTo -> viewModel.sendDirectMessage(text, replyTo) },
                                             onSendMediaBatch = { uris, caption, replyTo, onAccepted ->
                                                 viewModel.sendDirectMediaBatch(uris, caption, replyTo, activeConvId, onAccepted)
                                             },
                                            onSendAudio = { file, durationMs, replyTo ->
                                                viewModel.sendDirectAudio(file, durationMs, replyTo, activeConvId)
                                            },
                                            onRetryFailedMessage = viewModel::retryFailedDirectMessage,
                                            onRequestMissingMedia = { messageId, mediaId ->
                                                viewModel.requestMissingMedia(messageId, mediaId, peerId)
                                            },
                                            onToggleReaction = { messageId, emoji ->
                                                viewModel.toggleDirectReaction(messageId, emoji)
                                            },
                                            onDeleteMessage = { messageId ->
                                                viewModel.deleteDirectMessage(messageId)
                                            },
                                            onLoadOlderMessages = { viewModel.loadOlderDirectMessages() },
                                            onJumpToLatestMessages = { viewModel.jumpToLatestDirectMessages() },
                                            onSearchMessages = { query -> viewModel.searchDirectMessages(query) },
                                            onLoadMoreSearchResults = { viewModel.loadMoreDirectSearchResults() },
                                            onJumpToMessage = { messageId -> viewModel.jumpToDirectMessage(messageId) },
                                            onActivityChanged = { activity ->
                                                if (activity != null && chatVisible) {
                                                    viewModel.notifyDirectTyping(typing = true, activity = activity)
                                                } else if (activity == null) {
                                                    viewModel.notifyDirectTyping(typing = false)
                                                }
                                            },
                                            initialDraft = initialDraft,
                                             draftUpdates = draftUpdates,
                                            onDraftChanged = { draft ->
                                                viewModel.updateDirectComposerDraft(currentAccountKey, activeConvId, draft)
                                            },
                                            onLatestVisibleMessageChanged = { id ->
                                                viewModel.reportDirectReadViewport(currentAccountKey, activeConvId, id)
                                            },
                                            onToggleMute = { viewModel.toggleMuteConversation(activeConvId) },
                                            onClearMedia = { viewModel.clearConversationMedia(activeConvId) },
                                            onClearConversation = { viewModel.clearDirectConversation(activeConvId) }
                                        )
                                        }
                                    } else if (snapshot != null && snapshot.selfUserId == currentAccountKey) {
                                        key(snapshot.conversationId) {
                                            DirectChatScreen(
                                                peerName = snapshot.peerName,
                                                peerHandle = snapshot.peerHandle,
                                                peerAvatar = snapshot.peerAvatar,
                                                peerOnline = snapshot.peerOnline,
                                                isMuted = snapshot.isMuted,
                                                selfUserId = snapshot.selfUserId,
                                                messages = snapshot.messages,
                                                onBack = {},
                                                onCallPeer = {},
                                                onSendMessage = { _, _ -> false },
                                                onClearConversation = {}
                                            )
                                        }
                                    }
                                }

                                ScreenDestination.SETTINGS -> {
                                    SettingsScreen(
                                        state = state,
                                        onBack = { viewModel.closeSettings() },
                                        onUpdateProfile = { name, avatar, status ->
                                            viewModel.updateProfile(name, avatar, status)
                                        },
                                        onPickProfilePhoto = { uri ->
                                            viewModel.updateProfilePhoto(uri)
                                        },
                                        onRemoveProfilePhoto = {
                                            viewModel.removeProfilePhoto()
                                        },
                                        onSignIn = { email, pwd -> viewModel.signInAccount(email, pwd) },
                                        onSignUp = { email, pwd, handle -> viewModel.signUpAccount(email, pwd, handle) },
                                        onSignOut = { viewModel.signOutAccount() },
                                        onClearAuthMessages = { viewModel.clearAuthMessages() },
                                        onRefreshStorage = { viewModel.refreshStorageStats() },
                                        onExportMediaToGallery = { viewModel.exportMediaToPublicFolderAsync() },
                                        onShowNotice = { msg -> viewModel.showStatusNotice(msg) },
                                        onClearConversationMedia = { convId -> viewModel.clearConversationMedia(convId) },
                                        onClearConversation = { convId -> viewModel.clearDirectConversation(convId) },
                                        onClearAllMedia = { viewModel.clearAllLocalMedia() },
                                        onVacuumDatabase = { viewModel.vacuumLocalDatabase() },
                                        onClearAllLocalData = { viewModel.clearAllLocalData() },
                                        onUpdateAudioSettings = { vol, echo, noise, agc, sounds, awake ->
                                            viewModel.updateAudioSettings(
                                                outputVolume = vol,
                                                echoCancellation = echo,
                                                noiseSuppression = noise,
                                                autoGainControl = agc,
                                                interfaceSoundsEnabled = sounds,
                                                keepScreenAwake = awake
                                            )
                                        },
                                        onTestInterfaceSound = { viewModel.testInterfaceSound() },
                                        onUpdateScreenSettings = { auto, res, fps, adaptive, manualMbps, sysAudio ->
                                            viewModel.updateScreenSettings(
                                                automaticQuality = auto,
                                                resolution = res,
                                                fps = fps,
                                                adaptiveBitrate = adaptive,
                                                manualBitrateMbps = manualMbps,
                                                includeSystemAudio = sysAudio
                                            )
                                        },
                                        onUpdateServerOrigin = { origin -> viewModel.updateServerOrigin(origin) },
                                        onCheckForUpdate = { viewModel.checkForAppUpdate(manual = true) },
                                        onDownloadUpdate = { viewModel.downloadAndInstallUpdate(this@MainActivity) }
                                    )
                                }

                                ScreenDestination.LANDING -> {
                                    LandingScreen(
                                        state = state,
                                        onSelectHomeTab = { tab -> viewModel.setHomeTab(tab) },
                                        onOpenDirectChat = { peerId, displayName, handle, avatar ->
                                            viewModel.openDirectChat(peerId, displayName, handle, avatar)
                                        },
                                        onCreateRoom = { viewModel.createRoom() },
                                        onJoinRoom = { input -> viewModel.joinRoom(input) },
                                        onResumeRoom = { viewModel.resumeSavedRoom() },
                                        onUpdateProfile = { name, avatar, status ->
                                            viewModel.updateProfile(name, avatar, status)
                                        },
                                        onPickProfilePhoto = { uri ->
                                            viewModel.updateProfilePhoto(uri)
                                        },
                                        onRemoveProfilePhoto = {
                                            viewModel.removeProfilePhoto()
                                        },
                                        onUpdateServerOrigin = { origin ->
                                            viewModel.updateServerOrigin(origin)
                                        },
                                        onSignIn = { email, pwd -> viewModel.signInAccount(email, pwd) },
                                        onSignUp = { email, pwd, handle -> viewModel.signUpAccount(email, pwd, handle) },
                                        onSignOut = { viewModel.signOutAccount() },
                                        onClearAuthMessages = { viewModel.clearAuthMessages() },
                                        onCopyUsername = { handle ->
                                            copyToClipboard("Usuário", "@$handle")
                                            viewModel.triggerCopiedFeedback("username")
                                        },
                                        onSendFriendRequest = { handle -> viewModel.sendFriendRequest(handle) },
                                        onAcceptFriendRequest = { id -> viewModel.acceptFriendRequest(id) },
                                        onRemoveFriendship = { id -> viewModel.removeFriendship(id) },
                                        onInviteFriend = { id -> viewModel.inviteFriendToRoom(id) },
                                        onDismissError = { viewModel.clearError() },
                                        onOpenSettings = { viewModel.openSettings() },
                                        onDownloadUpdate = { viewModel.downloadAndInstallUpdate(this@MainActivity) },
                                        onDismissUpdateBanner = { viewModel.dismissUpdateBanner() }
                                    )
                                }
                            }
                        }
                        }
                    }

                    // Retain queued invites in state without covering or interrupting the active call.
                    val visibleInvite = state.friendsState.incomingInvites
                        .firstOrNull()?.takeIf { state.mode == RoomMode.LANDING && state.session == null }
                    val visibleInviteId = visibleInvite?.id
                    IncomingInviteOverlay(
                        invite = visibleInvite,
                        onAccept = { viewModel.acceptIncomingInvite(it) },
                        onDecline = { viewModel.declineIncomingInvite(it) },
                        modifier = Modifier.align(Alignment.TopCenter),
                        busy = visibleInviteId != null && visibleInviteId in state.friendsState.incomingRoomInviteBusyIds,
                        joined = visibleInviteId != null && visibleInviteId in state.friendsState.incomingRoomInviteJoinedIds,
                        error = visibleInviteId?.let(state.friendsState.incomingRoomInviteErrors::get)
                    )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingScreenShareToken?.let { outState.putLong(KEY_PENDING_SCREEN_SHARE_TOKEN, it) }
    }

    override fun onResume() {
        super.onResume()
        viewModel.setDirectReadingForeground(true)
        viewModel.onAppForeground()
    }

    override fun onPause() {
        viewModel.setDirectReadingForeground(false)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncomingDeepLink(intent.dataString)
    }

    private fun handleToggleMicrophone() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        viewModel.toggleMicrophone(hasAudioPermission = true)
    }

    private fun handleToggleScreenShare(currentlySharing: Boolean) {
        if (currentlySharing) {
            pendingScreenShareToken = null
            viewModel.stopScreenShare()
            return
        }
        val token = viewModel.beginScreenSharePreparation() ?: return
        pendingScreenShareToken = token
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotif = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!hasNotif) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        launchMediaProjectionPrompt(token)
    }

    private fun launchMediaProjectionPrompt(token: Long) {
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            pendingScreenShareToken = null
            viewModel.cancelScreenSharePreparation(token)
            Toast.makeText(this, "MediaProjection indisponível neste dispositivo.", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
        }.onFailure {
            pendingScreenShareToken = null
            viewModel.cancelScreenSharePreparation(token)
            Toast.makeText(this, "Não foi possível abrir o seletor de tela.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun shareCurrentInvite() {
        val link = viewModel.currentInviteLink()
        val code = viewModel.uiState.value.joinCode
        val shareText = buildString {
            append("Entre na minha chamada no ScreenLink")
            if (code.isNotBlank()) append(" (código: $code)")
            if (!link.isNullOrBlank()) append("\n$link")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        startActivity(Intent.createChooser(intent, "Convidar para o ScreenLink"))
    }

    private fun applyFullscreenBars(fullscreen: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (fullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    companion object {
        private const val KEY_PENDING_SCREEN_SHARE_TOKEN = "pending_screen_share_token"
    }
}

private data class DmExitSnapshot(
    val conversationId: String,
    val peerId: String,
    val peerName: String,
    val peerHandle: String,
    val peerAvatar: String,
    val peerOnline: Boolean,
    val isMuted: Boolean,
    val selfUserId: String,
    val messages: List<ChatMessage>
)

private enum class ScreenDestination(val order: Int) {
    LANDING(0),
    DIRECT_CHAT(1),
    SETTINGS(2)
}
