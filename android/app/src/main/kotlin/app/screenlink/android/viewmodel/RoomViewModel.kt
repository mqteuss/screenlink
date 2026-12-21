package app.screenlink.android.viewmodel

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.screenlink.android.data.STICKER_NAME
import app.screenlink.android.data.STICKER_SIZE
import app.screenlink.android.data.stickerDirectory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.screenlink.android.BuildConfig
import app.screenlink.android.alerts.AlertRoute
import app.screenlink.android.alerts.SocialAlertPolicy
import app.screenlink.android.alerts.SocialAlerts
import app.screenlink.android.audio.CallSoundCue
import app.screenlink.android.audio.CallSoundPlayer
import app.screenlink.android.data.AccountScopePolicy
import app.screenlink.android.data.AppUpdateManager
import app.screenlink.android.data.ConversationMeta
import app.screenlink.android.data.DirectAvatarRequest
import app.screenlink.android.data.DirectAvatarUpdate
import app.screenlink.android.data.DirectMediaChunk
import app.screenlink.android.data.DirectMediaMetadata
import app.screenlink.android.data.DirectMediaRequest
import app.screenlink.android.data.DirectMessageAck
import app.screenlink.android.data.DirectReactionEvent
import app.screenlink.android.data.DirectReplyPayload
import app.screenlink.android.data.DirectTypingEvent
import app.screenlink.android.data.E2eeCrypto
import app.screenlink.android.data.IncomingDirectMessage
import app.screenlink.android.data.LocalE2eeDevice
import app.screenlink.android.data.LocalMessageDatabase
import app.screenlink.android.data.MessageHistoryPaginator
import app.screenlink.android.data.MessagePageCursor
import app.screenlink.android.data.MessagePageResult
import app.screenlink.android.data.ParsedBroadcastEvent
import app.screenlink.android.data.ProfilePreferences
import app.screenlink.android.data.RealtimeDmClient
import app.screenlink.android.data.SupabaseRepository
import app.screenlink.android.data.UpdateCheckResult
import app.screenlink.android.data.UpdateInstallResult
import app.screenlink.android.model.ActiveSession
import app.screenlink.android.model.AppUpdateUiState
import app.screenlink.android.model.AudioSettings
import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.FriendEntry
import app.screenlink.android.model.FriendsUiState
import app.screenlink.android.model.HomeTab
import app.screenlink.android.model.IncomingRoomInvite
import app.screenlink.android.model.RoomInviteSendStatus
import app.screenlink.android.model.LocalConversation
import app.screenlink.android.model.MediaAttachment
import app.screenlink.android.model.MediaKind
import app.screenlink.android.model.MediaStatus
import app.screenlink.android.model.OwnedRoomSession
import app.screenlink.android.model.PeerActivity
import app.screenlink.android.model.ReplyPreview
import app.screenlink.android.model.RoomEntry
import app.screenlink.android.model.RoomMode
import app.screenlink.android.model.RoomParticipant
import app.screenlink.android.model.RoomProfile
import app.screenlink.android.model.ScreenShareSettings
import app.screenlink.android.model.VideoFps
import app.screenlink.android.model.VideoResolution
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.model.formatStorageBytes
import app.screenlink.android.protocol.DataChannelChatEvent
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.protocol.ServerEvent
import app.screenlink.android.service.CallForegroundService
import app.screenlink.android.webrtc.SignalingClient
import app.screenlink.android.webrtc.CaptureStartResult
import app.screenlink.android.webrtc.DefaultNetworkRecovery
import app.screenlink.android.webrtc.WebRtcManager
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.webrtc.EglBase
import org.webrtc.VideoTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class RoomViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val preferences = ProfilePreferences(appContext)
    private val supabaseRepo = SupabaseRepository(appContext)
    private val localDb = LocalMessageDatabase(appContext)
    private val appUpdateManager = AppUpdateManager(appContext)
    private var updaterInstallJob: Job? = null
    private val soundPlayer = CallSoundPlayer(appContext)
    private val socialAlerts = SocialAlerts(appContext)
    private val alertSessionStartedMs = System.currentTimeMillis()
    private val initialAudioSettings = preferences.loadAudioSettings()
    private val initialScreenSettings = preferences.loadScreenSettings()

    private val _uiState = MutableStateFlow(
        RoomUiState(
            serverOrigin = preferences.loadServerOrigin(),
            profile = preferences.loadProfile(),
            savedOwnerSession = preferences.loadOwnedSession(),
            audioSettings = initialAudioSettings,
            screenSettings = initialScreenSettings,
            mutedConversationIds = preferences.loadMutedConversations(),
            friendsState = FriendsUiState(signedIn = supabaseRepo.isSignedIn)
        )
    )
    val uiState: StateFlow<RoomUiState> = _uiState.asStateFlow()

    private val participantsMap = LinkedHashMap<String, RoomParticipant>()
    private val roomChatTracker = RoomChatDeliveryTracker()
    private var roomChatHistoryRevision = 0L
    private val roomChatTimeoutJobs = ConcurrentHashMap<String, Job>()
    private val roomChatWriteJobs = ConcurrentHashMap<String, Job>()
    private val directReadVisibility = DirectReadVisibility()
    private val directInboxUpdates = Mutex()
    private val directComposerDrafts = DirectComposerDrafts()
    private var directReadJob: Job? = null
    private val screenShareGuard = ScreenShareSessionGuard()
    private var screenShareStartJob: Job? = null
    @Volatile
    private var activeDirectOlderCursor: MessagePageCursor? = null
    @Volatile
    private var activeDirectSearchCursor: MessagePageCursor? = null
    @Volatile
    private var activeDirectSearchQuery: String = ""
    @Volatile
    private var directLoadToken: Long = 0L
    @Volatile
    private var directSearchToken: Long = 0L
    @Volatile
    private var lastActiveAccountScope: String? = null
    private val seenIncomingInviteIds = LinkedHashSet<String>()
    private val pendingInviteQueue = PendingRoomInviteQueue()
    private val answeredRoomInviteIds = LinkedHashSet<String>()
    private var inviteAccountEpoch = 0L
    private var pendingSocialInviteJoin: PendingSocialInviteJoin? = null
    @Volatile
    private var activeSessionGeneration: Long = 0L
    private var copyFeedbackJob: Job? = null
    private var noticeJob: Job? = null
    private var friendsPollingJob: Job? = null
    private val typingClearJobs = ConcurrentHashMap<String, Job>()
    private val incomingMediaBuffers = ConcurrentHashMap<String, IncomingMediaBuffer>()
    private val mediaMetaById = ConcurrentHashMap<String, PendingIncomingMediaMeta>()
    private val mediaRequestTimeoutJobs = ConcurrentHashMap<String, Job>()
    private val mediaRequestConversationIds = ConcurrentHashMap<String, String>()
    private val localPeerAvatars = ConcurrentHashMap<String, String>()
    private val avatarBroadcastedToPeers = ConcurrentHashMap.newKeySet<String>()
    private val avatarRequestedPeers = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var lastTypingSentAtMs = 0L
    @Volatile
    private var lastTypingSentValue = false
    @Volatile
    private var lastActivitySentValue: PeerActivity = PeerActivity.TYPING
    @Volatile
    private var lastTypingRecipientId: String? = null
    @Volatile
    private var localE2eeDevice: LocalE2eeDevice = preferences.loadOrCreateE2eeDevice()
    private val drainingRelay = AtomicBoolean(false)
    private val e2eeJson = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile
    private var chatSheetOpen = false
    private val roomConnectionDeadline = RoomConnectionDeadline(SystemClock::elapsedRealtime)
    private var roomConnectionDeadlineJob: Job? = null
    @Volatile
    private var hasJoinedRoom = false
    @Volatile
    private var callSoundConnectedPlayed = false

    private class IncomingMediaBuffer(
        @Volatile var messageId: String,
        @Volatile var senderId: String,
        @Volatile var total: Int,
        val chunks: ConcurrentHashMap<Int, ByteArray> = ConcurrentHashMap(),
        @Volatile var assembling: Boolean = false
    )

    private data class PendingIncomingMediaMeta(
        val messageId: String,
        val conversationId: String,
        val senderId: String,
        val mime: String,
        val totalChunks: Int
    )

    private data class PreparedMedia(
        val kind: MediaKind,
        val mime: String,
        val name: String,
        val bytes: ByteArray,
        val width: Int,
        val height: Int,
        val durationMs: Long,
        val thumbBase64: String?
    )

    private val dmClient = RealtimeDmClient(
        scope = viewModelScope,
        onIncomingDm = { dm ->
            viewModelScope.launch(Dispatchers.Main) { handleIncomingDm(dm) }
            val deviceId = localE2eeDevice.deviceId
            viewModelScope.launch(Dispatchers.IO) {
                supabaseRepo.deleteRelayRowByMessageId(deviceId, dm.id)
            }
        },
        onDmAck = { ack ->
            viewModelScope.launch(Dispatchers.Main) { handleDmAck(ack) }
        },
        onMediaChunk = { chunk ->
            viewModelScope.launch(Dispatchers.IO) { handleIncomingMediaChunk(chunk) }
        },
        onMediaReq = { req ->
            viewModelScope.launch(Dispatchers.IO) { handleIncomingMediaReq(req) }
        },
        onReaction = { reaction ->
            viewModelScope.launch(Dispatchers.Main) { handleIncomingReaction(reaction) }
        },
        onTyping = { typing ->
            viewModelScope.launch(Dispatchers.Main) { handleIncomingTyping(typing) }
        },
        onAvatarUpdate = { update ->
            viewModelScope.launch(Dispatchers.Main) { handleIncomingAvatar(update) }
        },
        onAvatarRequest = { req ->
            viewModelScope.launch(Dispatchers.Main) { handleIncomingAvatarRequest(req) }
        }
    )

    private val signalingClient = SignalingClient(
        scope = viewModelScope,
        callbackDispatcher = Dispatchers.Main.immediate,
        onConnected = ::handleSignalingConnected,
        onEvent = ::handleServerEvent,
        onDisconnected = { _, _ -> handleRoomTransportDisconnected() },
        onError = {
            if (!hasJoinedRoom && _uiState.value.mode == RoomMode.CONNECTING) {
                _uiState.update { it.copy(statusNotice = "Sem resposta do servidor. Tentando novamente.") }
            }
        }
    )

    private val webRtcManager = WebRtcManager(
        context = appContext,
        scope = viewModelScope,
        onLocalOffer = { peerId, sdp ->
            _uiState.value.signalingConnected && signalingClient.send(ScreenLinkProtocol.buildPeerSdpSignal(peerId, "offer", sdp))
        },
        onLocalAnswer = { peerId, sdp ->
            signalingClient.send(ScreenLinkProtocol.buildPeerSdpSignal(peerId, "answer", sdp))
        },
        onLocalIceCandidate = { peerId, candidate ->
            signalingClient.send(ScreenLinkProtocol.buildPeerIceCandidateSignal(peerId, candidate))
        },
        onDataChannelOpen = { peerId ->
            viewModelScope.launch(Dispatchers.Main) {
                sendOwnHistoryToPeer(peerId)
                retryRecoveringRoomMessages(setOf(peerId))
            }
        },
        onDataChannelMessage = { peerId, payload ->
            viewModelScope.launch(Dispatchers.Main) {
                handleDataChannelPayload(peerId, payload)
            }
        },
        onPeerConnectionCountChanged = { count ->
            viewModelScope.launch(Dispatchers.Main) {
                _uiState.update { it.copy(connectedPeerCount = count) }
            }
        },
        onScreenShareStoppedExternally = {
            stopScreenShare()
        },
        onTelemetryUpdated = { telemetry ->
            viewModelScope.launch(Dispatchers.Main) {
                _uiState.update { it.copy(telemetry = telemetry) }
            }
        }
    )

    val eglBaseContext: EglBase.Context get() = webRtcManager.eglBase.eglBaseContext
    val localScreenTrack: StateFlow<VideoTrack?> get() = webRtcManager.localScreenTrack
    val remoteScreenTracks: StateFlow<Map<String, VideoTrack>> get() = webRtcManager.remoteScreenTracks
    val currentAccountUserId: String? get() = supabaseRepo.currentUserId

    private val defaultNetworkManager = appContext.getSystemService(ConnectivityManager::class.java)
    private val defaultNetworkRecovery = DefaultNetworkRecovery<Network>()
    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            viewModelScope.launch(Dispatchers.Main.immediate) { defaultNetworkRecovery.lost(network) }
        }

        override fun onAvailable(network: Network) {
            viewModelScope.launch(Dispatchers.Main.immediate) {
                if (!defaultNetworkRecovery.available(network)) return@launch
                val state = _uiState.value
                if (!hasJoinedRoom || state.session == null || state.mode != RoomMode.CONNECTED) return@launch
                if (failExpiredRoomConnection()) return@launch
                // Do not wait for an old TCP socket to notice a changed/dead default route.
                // Existing session credentials and the logical recovery budget remain unchanged.
                handleRoomTransportDisconnected()
                openRoomSignaling(replaceSocket = true)
            }
        }
    }

    init {
        runCatching { defaultNetworkManager?.registerDefaultNetworkCallback(defaultNetworkCallback) }
        webRtcManager.setOutputVolume(initialAudioSettings.outputVolume)
        webRtcManager.updateVoiceProcessing(
            echoCancellation = initialAudioSettings.echoCancellation,
            noiseSuppression = initialAudioSettings.noiseSuppression,
            autoGainControl = initialAudioSettings.autoGainControl
        )
        webRtcManager.updateScreenSettings(initialScreenSettings)
        viewModelScope.launch {
            CallForegroundService.stopShareRequests.collect {
                stopScreenShare()
            }
        }
        lastActiveAccountScope = currentAccountScope()
        if (supabaseRepo.isSignedIn && lastActiveAccountScope != null) {
            reloadConversations()
            bootstrapSignedInSocial()
        } else {
            _uiState.update { it.copy(conversations = emptyList()) }
        }
        checkForAppUpdate(manual = false)
    }

    private fun currentAccountScope(): String? {
        val candidate = supabaseRepo.currentUserId ?: _uiState.value.friendsState.ownProfile?.id
        return candidate?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun currentRoomOwnerScope(): String =
        AccountScopePolicy.resolveRoomOwnerScope(currentAccountScope())

    private fun resetAccountScopedUiState(nextAccountId: String?) {
        val ownerChanged = AccountScopePolicy.shouldResetAccountSession(lastActiveAccountScope, nextAccountId)
        if (ownerChanged) {
            roomChatHistoryRevision++
            roomChatTracker.clear()
            roomChatTimeoutJobs.values.forEach { it.cancel() }
            roomChatTimeoutJobs.clear()
        }
        socialAlerts.clearAll()
        directReadVisibility.clearViewport()
        directComposerDrafts.clear()
        directReadJob?.cancel()
        directReadJob = null
        typingClearJobs.values.forEach { it.cancel() }
        typingClearJobs.clear()
        mediaRequestTimeoutJobs.values.forEach { it.cancel() }
        mediaRequestTimeoutJobs.clear()
        mediaRequestConversationIds.clear()
        incomingMediaBuffers.clear()
        mediaMetaById.clear()
        seenIncomingInviteIds.clear()
        pendingInviteQueue.discardAll()
        inviteAccountEpoch += 1L
        pendingSocialInviteJoin = null
        answeredRoomInviteIds.clear()
        updateInviteState {
            it.copy(
                roomInviteSendStatus = emptyMap(),
                incomingInvites = emptyList(),
                incomingRoomInviteBusyIds = emptySet(),
                incomingRoomInviteJoinedIds = emptySet(),
                incomingRoomInviteErrors = emptyMap()
            )
        }
        localPeerAvatars.clear()
        avatarBroadcastedToPeers.clear()
        avatarRequestedPeers.clear()
        lastTypingSentAtMs = 0L
        lastTypingSentValue = false
        lastTypingRecipientId = null
        resetDirectHistoryState()
        lastActiveAccountScope = nextAccountId?.trim()?.takeIf { it.isNotBlank() }
        _uiState.update { state ->
            state.copy(
                conversations = emptyList(),
                chatMessages = if (ownerChanged) emptyList() else state.chatMessages,
                locallyAuthoredRoomMessageIds = if (ownerChanged) emptySet() else state.locallyAuthoredRoomMessageIds,
                unreadMessages = if (ownerChanged) 0 else state.unreadMessages,
                activeDmConversationId = null,
                activeDmMessages = emptyList(),
                directHasOlderMessages = false,
                directLoadingOlderMessages = false,
                directHasNewerMessages = false,
                directSearchResults = emptyList(),
                directSearchTotalMatches = 0,
                directSearchHasMore = false,
                directSearchLoading = false,
                peerActivities = emptyMap(),
                mediaTransferProgress = emptyMap(),
                storageStats = null
            )
        }
    }

    private fun resetDirectHistoryState() {
        activeDirectOlderCursor = null
        activeDirectSearchCursor = null
        activeDirectSearchQuery = ""
        directLoadToken += 1L
        directSearchToken += 1L
    }

    fun checkForAppUpdate(manual: Boolean) {
        if (_uiState.value.appUpdateState.checking || _uiState.value.appUpdateState.downloading ||
            updaterInstallJob?.isActive == true
        ) return
        _uiState.update { state ->
            state.copy(
                appUpdateState = state.appUpdateState.copy(
                    checking = true,
                    statusMessage = "Verificando atualizações…"
                )
            )
        }
        viewModelScope.launch {
            val result = appUpdateManager.checkForUpdate(BuildConfig.VERSION_NAME)
            _uiState.update { state ->
                val current = state.appUpdateState
                when (result) {
                    is UpdateCheckResult.Available -> {
                        val found = result.update
                        val isSameOffer = current.available == found
                        val nextDownloadedPath = if (isSameOffer) current.downloadedFilePath else null
                        state.copy(
                            appUpdateState = current.copy(
                                checking = false,
                                available = found,
                                downloadedFilePath = nextDownloadedPath,
                                dismissed = !manual && isSameOffer && current.dismissed,
                                updateCheckError = null,
                                updateOfferUnverified = false,
                                statusMessage = when {
                                    nextDownloadedPath != null -> "Atualização pronta para instalar"
                                    else -> "Nova versão v${found.version} disponível"
                                }
                            )
                        )
                    }
                    is UpdateCheckResult.UpToDate -> {
                        state.copy(
                            appUpdateState = current.copy(
                                checking = false,
                                available = null,
                                downloadedFilePath = null,
                                updateCheckError = null,
                                updateOfferUnverified = false,
                                statusMessage = "Seu ScreenLink está atualizado. Nenhum download necessário."
                            )
                        )
                    }
                    is UpdateCheckResult.Unavailable -> {
                        val preserveOffer = current.available != null
                        state.copy(
                            appUpdateState = current.copy(
                                checking = false,
                                updateCheckError = result.reason,
                                updateOfferUnverified = preserveOffer,
                                statusMessage = "Não foi possível consultar as atualizações. Tente novamente."
                            )
                        )
                    }
                    is UpdateCheckResult.InvalidRelease -> {
                        val preserveOffer = current.available != null
                        state.copy(
                            appUpdateState = current.copy(
                                checking = false,
                                updateCheckError = result.reason,
                                updateOfferUnverified = preserveOffer,
                                statusMessage = "A publicação não pôde ser confirmada. Tente novamente mais tarde."
                            )
                        )
                    }
                }
            }
        }
    }

    fun downloadAndInstallUpdate(context: Context) {
        val currentUpdate = _uiState.value.appUpdateState
        if (currentUpdate.checking || currentUpdate.downloading || currentUpdate.updateOfferUnverified || updaterInstallJob?.isActive == true) return
        val appCtx = context.applicationContext
        val existingPath = currentUpdate.downloadedFilePath
        if (!existingPath.isNullOrBlank()) {
            val existingFile = File(existingPath)
            if (existingFile.isFile && existingFile.length() > 0L) {
                updaterInstallJob = viewModelScope.launch {
                    handleUpdateInstallResult(appUpdateManager.launchInstaller(appCtx, existingFile))
                }
                return
            }
        }
        val available = currentUpdate.available ?: return
        _uiState.update { state ->
            state.copy(
                appUpdateState = state.appUpdateState.copy(
                    downloading = true,
                    progress = 0f,
                    dismissed = false,
                    statusMessage = "Baixando v${available.version}…"
                )
            )
        }
        updaterInstallJob = viewModelScope.launch {
            val apkFile = appUpdateManager.downloadApk(available.downloadUrl) { progress ->
                _uiState.update { state ->
                    state.copy(
                        appUpdateState = state.appUpdateState.copy(
                            progress = progress.coerceIn(0f, 1f)
                        )
                    )
                }
            }
            if (apkFile == null || !apkFile.isFile || apkFile.length() <= 0L) {
                _uiState.update { state ->
                    state.copy(
                        appUpdateState = state.appUpdateState.copy(
                            downloading = false,
                            progress = 0f,
                            statusMessage = "Falha ao baixar atualização. Tente novamente."
                        )
                    )
                }
                return@launch
            }
            _uiState.update { state ->
                state.copy(
                    appUpdateState = state.appUpdateState.copy(
                        downloading = false,
                        progress = 1f,
                        downloadedFilePath = apkFile.absolutePath,
                        statusMessage = "Atualização pronta para instalar"
                    )
                )
            }
            handleUpdateInstallResult(appUpdateManager.launchInstaller(appCtx, apkFile))
        }
    }

    private fun handleUpdateInstallResult(result: UpdateInstallResult) {
        val message = when (result) {
            UpdateInstallResult.LAUNCHED -> "Abrindo instalador…"
            UpdateInstallResult.NEEDS_UNKNOWN_SOURCES_PERMISSION ->
                "Permita instalar apps desta fonte e toque em Instalar novamente."
            UpdateInstallResult.INCOMPATIBLE_PACKAGE ->
                "O pacote baixado não corresponde a este aplicativo."
            UpdateInstallResult.INCOMPATIBLE_SIGNATURE ->
                "O pacote baixado tem assinatura incompatível com esta instalação. Use uma atualização da mesma origem."
            UpdateInstallResult.VERSION_NOT_NEWER ->
                "O pacote baixado não é mais novo que a versão instalada."
            UpdateInstallResult.INVALID_APK ->
                "O arquivo de atualização é inválido ou está corrompido."
            UpdateInstallResult.FAILED -> "Não foi possível verificar o pacote ou abrir o instalador."
        }
        val discardOffer = result == UpdateInstallResult.INCOMPATIBLE_PACKAGE ||
            result == UpdateInstallResult.INCOMPATIBLE_SIGNATURE ||
            result == UpdateInstallResult.VERSION_NOT_NEWER
        val shouldClearDownloaded = discardOffer || result == UpdateInstallResult.INVALID_APK
        _uiState.update { state ->
            state.copy(
                appUpdateState = state.appUpdateState.copy(
                    available = if (discardOffer) null else state.appUpdateState.available,
                    downloadedFilePath = if (shouldClearDownloaded) null else state.appUpdateState.downloadedFilePath,
                    updateOfferUnverified = !discardOffer && state.appUpdateState.updateOfferUnverified,
                    statusMessage = message
                )
            )
        }
        if (result == UpdateInstallResult.NEEDS_UNKNOWN_SOURCES_PERMISSION || shouldClearDownloaded) {
            showStatusNotice(message)
        }
    }

    fun dismissUpdateBanner() {
        _uiState.update { state ->
            state.copy(
                appUpdateState = state.appUpdateState.copy(dismissed = true)
            )
        }
    }

    fun setHomeTab(tab: HomeTab) {
        _uiState.update { it.copy(homeTab = tab) }
    }

    private fun reloadConversations() {
        val ownerId = currentAccountScope()
        if (ownerId == null) {
            resetDirectHistoryState()
            _uiState.update { state ->
                state.copy(
                    conversations = emptyList(),
                    activeDmConversationId = null,
                    activeDmMessages = emptyList(),
                    directHasOlderMessages = false,
                    directLoadingOlderMessages = false,
                    directHasNewerMessages = false,
                    directSearchResults = emptyList(),
                    directSearchTotalMatches = 0,
                    directSearchHasMore = false,
                    directSearchLoading = false
                )
            }
            return
        }
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { localDb.listConversations(ownerId) }
            if (currentAccountScope() != ownerId) return@launch
            for (conv in list) {
                val peerId = conv.peerUserId ?: continue
                if (conv.avatar.startsWith("data:image/", ignoreCase = true)) {
                    localPeerAvatars[peerId] = conv.avatar
                }
            }
            _uiState.update { state ->
                state.copy(
                    conversations = list,
                    friendsState = state.friendsState.copy(
                        friends = state.friendsState.friends.map(::mergePeerAvatar)
                    )
                )
            }
        }
    }

    private fun mergePeerAvatar(friend: FriendEntry): FriendEntry {
        val cached = localPeerAvatars[friend.profile.id]
        return if (!cached.isNullOrBlank() && cached.startsWith("data:image/", ignoreCase = true)) {
            friend.copy(profile = friend.profile.copy(avatar = cached))
        } else {
            friend
        }
    }

    fun getDirectComposerDraft(ownerId: String, conversationId: String): DirectComposerDraft {
        if (currentAccountScope() != ownerId || lastActiveAccountScope != ownerId) return DirectComposerDraft()
        return directComposerDrafts.get(DirectConversationKey(ownerId, conversationId))
    }

    fun observeDirectComposerDraft(ownerId: String, conversationId: String): StateFlow<DirectComposerDraft> {
        if (currentAccountScope() != ownerId || lastActiveAccountScope != ownerId) {
            return MutableStateFlow(DirectComposerDraft()).asStateFlow()
        }
        return directComposerDrafts.observe(DirectConversationKey(ownerId, conversationId))
    }

    fun updateDirectComposerDraft(ownerId: String, conversationId: String, draft: DirectComposerDraft) {
        if (currentAccountScope() != ownerId || lastActiveAccountScope != ownerId) return
        directComposerDrafts.set(DirectConversationKey(ownerId, conversationId), draft)
    }

    fun setDirectReadingForeground(foreground: Boolean) {
        directReadVisibility.foreground = foreground
        if (foreground) reconcileDirectRead()
    }

    fun reportDirectReadViewport(ownerId: String, conversationId: String, latestVisibleMessageId: String?) {
        if (currentAccountScope() != ownerId || _uiState.value.activeDmConversationId != conversationId) return
        directReadVisibility.report(DirectConversationKey(ownerId, conversationId), latestVisibleMessageId)
        reconcileDirectRead()
    }

    private fun directReadCandidate(): DirectReadCandidate? {
        val state = _uiState.value
        val ownerId = currentAccountScope() ?: return null
        val conversationId = state.activeDmConversationId ?: return null
        return directReadVisibility.candidate(
            key = DirectConversationKey(ownerId, conversationId),
            routeVisible = state.mode == RoomMode.LANDING && !state.settingsOpen,
            hasNewerMessages = state.directHasNewerMessages,
            latestMessageId = state.activeDmMessages.lastOrNull { !it.system }?.id,
            expectedUnread = state.conversations.firstOrNull { it.id == conversationId }?.unreadCount ?: 0
        )
    }

    private fun reconcileDirectRead() {
        val candidate = directReadCandidate() ?: return
        if (directReadJob?.isActive == true) return
        directReadJob = viewModelScope.launch {
            val key = candidate.key
            try {
                // Serialize the DB write and the badge update with incoming DM persistence.
                directInboxUpdates.withLock {
                    val marked = withContext(Dispatchers.IO) {
                        directReadCandidate() == candidate && localDb.markConversationReadIfLatest(
                            ownerAccountId = key.ownerId,
                            conversationId = key.conversationId,
                            visibleLatestId = candidate.latestMessageId,
                            expectedUnread = candidate.expectedUnread
                        )
                    }
                    if (marked && currentAccountScope() == key.ownerId) {
                        socialAlerts.clearMessage(key.conversationId)
                        _uiState.update { state ->
                            state.copy(conversations = state.conversations.map { conversation ->
                                if (conversation.id == key.conversationId && conversation.unreadCount == candidate.expectedUnread) {
                                    conversation.copy(unreadCount = 0)
                                } else conversation
                            })
                        }
                    }
                }
            } catch (failure: android.database.sqlite.SQLiteException) {
                android.util.Log.w("ScreenLink", "Unable to update direct-chat read state", failure)
            }
            // A new laid-out message or newly visible route may supersede this candidate.
            directReadJob = null
            if (directReadCandidate()?.let { it != candidate } == true) reconcileDirectRead()
        }
    }

    fun openDirectChat(
        peerUserId: String,
        displayName: String,
        handle: String,
        avatar: String
    ) {
        val ownerId = currentAccountScope() ?: return
        if (peerUserId.isBlank()) return
        val convId = AccountScopePolicy.scopedConversationId(ownerId, peerUserId)
        val sameConv = _uiState.value.activeDmConversationId == convId
        if (!sameConv) directReadVisibility.clearViewport()
        resetDirectHistoryState()
        val token = directLoadToken
        _uiState.update { state ->
            state.copy(
                activeDmConversationId = convId,
                activeDmMessages = if (sameConv) state.activeDmMessages else emptyList(),
                directHasOlderMessages = false,
                directLoadingOlderMessages = false,
                directHasNewerMessages = false,
                directSearchResults = emptyList(),
                directSearchTotalMatches = 0,
                directSearchHasMore = false,
                directSearchLoading = false
            )
        }
        viewModelScope.launch {
            val (page, convs) = withContext(Dispatchers.IO) {
                localDb.upsertConversation(
                    ownerAccountId = ownerId,
                    id = convId,
                    kind = "dm",
                    peerUserId = peerUserId,
                    title = displayName,
                    handle = handle,
                    avatar = avatar
                )
                localDb.getMessagesPage(
                    ownerAccountId = ownerId,
                    conversationId = convId,
                    limit = MessageHistoryPaginator.DEFAULT_PAGE_SIZE
                ) to localDb.listConversations(ownerId)
            }
            if (currentAccountScope() != ownerId) return@launch
            if (directLoadToken != token || _uiState.value.activeDmConversationId != convId) {
                _uiState.update { state -> state.copy(conversations = convs) }
                return@launch
            }
            activeDirectOlderCursor = page.nextCursor
            _uiState.update { state ->
                state.copy(
                    activeDmMessages = page.messages,
                    directHasOlderMessages = page.hasMore,
                    directLoadingOlderMessages = false,
                    directHasNewerMessages = false,
                    conversations = convs
                )
            }
        }
    }

    fun loadOlderDirectMessages() {
        val state = _uiState.value
        val ownerId = currentAccountScope() ?: return
        val convId = state.activeDmConversationId ?: return
        val cursor = activeDirectOlderCursor ?: return
        if (state.directLoadingOlderMessages || !state.directHasOlderMessages) return

        val token = directLoadToken
        _uiState.update { it.copy(directLoadingOlderMessages = true) }
        viewModelScope.launch {
            val page = withContext(Dispatchers.IO) {
                localDb.getMessagesPage(
                    ownerAccountId = ownerId,
                    conversationId = convId,
                    limit = MessageHistoryPaginator.DEFAULT_PAGE_SIZE,
                    beforeCursor = cursor
                )
            }
            if (currentAccountScope() != ownerId || directLoadToken != token || _uiState.value.activeDmConversationId != convId) {
                return@launch
            }
            activeDirectOlderCursor = page.nextCursor
            _uiState.update { current ->
                if (current.activeDmConversationId != convId) {
                    current
                } else {
                    val (merged, _) = MessageHistoryPaginator.mergeOlderPage(current.activeDmMessages, page.messages)
                    current.copy(
                        activeDmMessages = merged,
                        directHasOlderMessages = page.hasMore,
                        directLoadingOlderMessages = false
                    )
                }
            }
        }
    }

    fun jumpToLatestDirectMessages() {
        val ownerId = currentAccountScope() ?: return
        val convId = _uiState.value.activeDmConversationId ?: return
        directLoadToken += 1L
        val token = directLoadToken
        activeDirectOlderCursor = null
        _uiState.update { it.copy(directLoadingOlderMessages = false) }
        viewModelScope.launch {
            val page = withContext(Dispatchers.IO) {
                localDb.getMessagesPage(
                    ownerAccountId = ownerId,
                    conversationId = convId,
                    limit = MessageHistoryPaginator.DEFAULT_PAGE_SIZE
                )
            }
            if (currentAccountScope() != ownerId || directLoadToken != token || _uiState.value.activeDmConversationId != convId) {
                return@launch
            }
            activeDirectOlderCursor = page.nextCursor
            _uiState.update { current ->
                if (current.activeDmConversationId != convId) {
                    current
                } else {
                    current.copy(
                        activeDmMessages = page.messages,
                        directHasOlderMessages = page.hasMore,
                        directLoadingOlderMessages = false,
                        directHasNewerMessages = false
                    )
                }
            }
        }
    }

    fun searchDirectMessages(query: String) {
        val trimmed = query.trim()
        val ownerId = currentAccountScope()
        val convId = _uiState.value.activeDmConversationId
        directSearchToken += 1L
        val token = directSearchToken
        activeDirectSearchQuery = trimmed
        activeDirectSearchCursor = null
        if (ownerId == null || convId == null || trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
                    directSearchResults = emptyList(),
                    directSearchTotalMatches = 0,
                    directSearchHasMore = false,
                    directSearchLoading = false
                )
            }
            return
        }
        _uiState.update { it.copy(directSearchLoading = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                localDb.searchMessages(
                    ownerAccountId = ownerId,
                    conversationId = convId,
                    query = trimmed,
                    limit = MessageHistoryPaginator.DEFAULT_SEARCH_PAGE_SIZE
                )
            }
            if (currentAccountScope() != ownerId || directSearchToken != token || _uiState.value.activeDmConversationId != convId) {
                return@launch
            }
            activeDirectSearchCursor = result.nextCursor
            _uiState.update { current ->
                if (current.activeDmConversationId != convId) {
                    current
                } else {
                    current.copy(
                        directSearchResults = result.messages,
                        directSearchTotalMatches = result.totalMatches,
                        directSearchHasMore = result.hasMore,
                        directSearchLoading = false
                    )
                }
            }
        }
    }

    fun loadMoreDirectSearchResults() {
        val state = _uiState.value
        val ownerId = currentAccountScope() ?: return
        val convId = state.activeDmConversationId ?: return
        val cursor = activeDirectSearchCursor ?: return
        val query = activeDirectSearchQuery
        if (query.isEmpty() || state.directSearchLoading || !state.directSearchHasMore) return

        val token = directSearchToken
        _uiState.update { it.copy(directSearchLoading = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                localDb.searchMessages(
                    ownerAccountId = ownerId,
                    conversationId = convId,
                    query = query,
                    limit = MessageHistoryPaginator.DEFAULT_SEARCH_PAGE_SIZE,
                    beforeCursor = cursor
                )
            }
            if (currentAccountScope() != ownerId || directSearchToken != token || _uiState.value.activeDmConversationId != convId) {
                return@launch
            }
            activeDirectSearchCursor = result.nextCursor
            _uiState.update { current ->
                if (current.activeDmConversationId != convId) {
                    current
                } else {
                    val existingIds = current.directSearchResults.mapTo(HashSet()) { it.id }
                    val appended = result.messages.filter { it.id !in existingIds }
                    current.copy(
                        directSearchResults = current.directSearchResults + appended,
                        directSearchTotalMatches = result.totalMatches,
                        directSearchHasMore = result.hasMore,
                        directSearchLoading = false
                    )
                }
            }
        }
    }

    fun jumpToDirectMessage(messageId: String) {
        if (messageId.isBlank()) return
        val state = _uiState.value
        val ownerId = currentAccountScope() ?: return
        val convId = state.activeDmConversationId ?: return
        if (state.activeDmMessages.any { it.id == messageId }) {
            return
        }
        directLoadToken += 1L
        val token = directLoadToken
        _uiState.update { it.copy(directLoadingOlderMessages = false) }
        viewModelScope.launch {
            val around = withContext(Dispatchers.IO) {
                localDb.getMessagesAround(
                    ownerAccountId = ownerId,
                    conversationId = convId,
                    targetMessageId = messageId,
                    beforeLimit = MessageHistoryPaginator.DEFAULT_AROUND_BEFORE,
                    afterLimit = MessageHistoryPaginator.DEFAULT_AROUND_AFTER
                )
            }
            if (!around.found) return@launch
            if (currentAccountScope() != ownerId || directLoadToken != token || _uiState.value.activeDmConversationId != convId) {
                return@launch
            }
            activeDirectOlderCursor = around.olderCursor
            _uiState.update { current ->
                if (current.activeDmConversationId != convId) {
                    current
                } else {
                    current.copy(
                        activeDmMessages = around.messages,
                        directHasOlderMessages = around.hasOlder,
                        directLoadingOlderMessages = false,
                        directHasNewerMessages = around.hasNewer
                    )
                }
            }
        }
    }

    fun closeDirectChat() {
        directReadVisibility.clearViewport()
        notifyDirectTyping(false)
        resetDirectHistoryState()
        _uiState.update {
            it.copy(
                activeDmConversationId = null,
                activeDmMessages = emptyList(),
                directHasOlderMessages = false,
                directLoadingOlderMessages = false,
                directHasNewerMessages = false,
                directSearchResults = emptyList(),
                directSearchTotalMatches = 0,
                directSearchHasMore = false,
                directSearchLoading = false
            )
        }
        reloadConversations()
    }

    fun notifyDirectTyping(typing: Boolean, activity: PeerActivity = PeerActivity.TYPING) {
        val state = _uiState.value
        val convId = state.activeDmConversationId ?: return
        val selfId = currentAccountScope() ?: return
        val conv = state.conversations.firstOrNull { it.id == convId }
        val peerUserId = conv?.peerUserId ?: AccountScopePolicy.extractPeerUserIdFromConversationId(convId) ?: return
        val now = System.currentTimeMillis()
        if (typing) {
            if (
                lastTypingRecipientId == peerUserId &&
                lastTypingSentValue &&
                lastActivitySentValue == activity &&
                (now - lastTypingSentAtMs) < 2_000L
            ) {
                return
            }
        } else {
            if (!lastTypingSentValue && lastTypingRecipientId == peerUserId) {
                return
            }
        }
        lastTypingSentAtMs = now
        lastTypingSentValue = typing
        lastActivitySentValue = activity
        lastTypingRecipientId = peerUserId
        viewModelScope.launch {
            val token = supabaseRepo.currentAccessToken()
            dmClient.sendTyping(
                recipientId = peerUserId,
                senderId = selfId,
                typing = typing,
                activity = if (activity == PeerActivity.RECORDING) "recording" else "typing",
                accessToken = token
            )
        }
    }

    suspend fun sendDirectMessage(rawText: String, replyTo: ReplyPreview? = null): Boolean {
        val text = ScreenLinkProtocol.normalizeChatText(rawText)
        val state = _uiState.value
        val convId = state.activeDmConversationId ?: return false
        val selfId = currentAccountScope() ?: return false
        if (text.isBlank()) return false

        val conv = state.conversations.firstOrNull { it.id == convId }
        val peerUserId = conv?.peerUserId ?: AccountScopePolicy.extractPeerUserIdFromConversationId(convId) ?: return false
        val friendProfile = state.friendsState.friends.firstOrNull { it.profile.id == peerUserId }?.profile
        val ownCloud = state.friendsState.ownProfile
        val senderName = ownCloud?.displayName?.ifBlank { state.profile.name } ?: state.profile.name
        val senderHandle = ownCloud?.username.orEmpty()
        val senderAvatar = if (state.profile.avatar.startsWith("data:image/", ignoreCase = true)) {
            "orbit"
        } else {
            ownCloud?.avatar?.ifBlank { state.profile.avatar } ?: state.profile.avatar
        }
        val now = System.currentTimeMillis()
        val messageId = "$selfId-$now-${ScreenLinkProtocol.randomBase64Url(4)}"

        val initialMessage = ChatMessage(
            id = messageId,
            senderId = selfId,
            senderName = senderName,
            text = text,
            sentAt = now,
            delivery = ChatDelivery.PENDING,
            replyTo = replyTo
        )
        val meta = ConversationMeta(
            kind = "dm",
            peerUserId = peerUserId,
            title = friendProfile?.displayName ?: conv?.title ?: "Amigo",
            handle = friendProfile?.username ?: conv?.handle.orEmpty(),
            avatar = friendProfile?.avatar ?: conv?.avatar ?: "orbit"
        )

        val wasViewingOlderWindow = state.directHasNewerMessages
        var latestPage: MessagePageResult? = null
        var savedConvs: List<LocalConversation> = state.conversations

        // Persist locally as PENDING BEFORE clearing draft or showing in chat
        val persistedResult = DirectMessageSendCoordinator.persistPendingText(
            message = initialMessage,
            persistLocal = { pendingMessage ->
                withContext(Dispatchers.IO) {
                    localDb.saveMessage(
                        ownerAccountId = selfId,
                        conversationId = convId,
                        message = pendingMessage,
                        incrementUnread = false,
                        conversationMeta = meta
                    )
                    latestPage = if (wasViewingOlderWindow) {
                        localDb.getMessagesPage(selfId, convId, limit = MessageHistoryPaginator.DEFAULT_PAGE_SIZE)
                    } else {
                        null
                    }
                    savedConvs = localDb.listConversations(selfId)
                }
            }
        )
        val persistedMessage = persistedResult.getOrElse { err ->
            _uiState.update {
                it.copy(errorMessage = err.message ?: "Não foi possível salvar a mensagem localmente.")
            }
            return false
        }

        notifyDirectTyping(false)

        if (currentAccountScope() != selfId) return true
        val pageSnapshot = latestPage
        if (pageSnapshot != null && _uiState.value.activeDmConversationId == convId) {
            activeDirectOlderCursor = pageSnapshot.nextCursor
        }
        _uiState.update { current ->
            if (current.activeDmConversationId == convId) {
                if (pageSnapshot != null) {
                    current.copy(
                        activeDmMessages = pageSnapshot.messages,
                        directHasOlderMessages = pageSnapshot.hasMore,
                        directLoadingOlderMessages = false,
                        directHasNewerMessages = false,
                        conversations = savedConvs
                    )
                } else {
                    current.copy(
                        activeDmMessages = MessageHistoryPaginator.mergeLiveMessage(
                            current = current.activeDmMessages,
                            incoming = persistedMessage,
                            viewingOlderWindow = current.directHasNewerMessages
                        ),
                        conversations = savedConvs
                    )
                }
            } else {
                current.copy(conversations = savedConvs)
            }
        }

        viewModelScope.launch {
            val outgoingDm = IncomingDirectMessage(
                id = messageId,
                senderId = selfId,
                senderName = senderName,
                senderHandle = senderHandle,
                senderAvatar = senderAvatar,
                recipientId = peerUserId,
                text = text,
                sentAt = now,
                replyTo = replyTo?.let { DirectReplyPayload(it.id, it.senderName, it.text) }
            )
            val dmPayload = RealtimeDmClient.buildDmPayload(peerUserId, outgoingDm)
            val token = supabaseRepo.currentAccessToken()
            val liveDeferred = async(Dispatchers.IO) {
                dmClient.sendDm(recipientId = peerUserId, message = outgoingDm, accessToken = token)
            }
            val queueDeferred = async(Dispatchers.IO) {
                enqueueE2eeEnvelope(
                    recipientId = peerUserId,
                    messageId = messageId,
                    kind = RealtimeDmClient.EVENT_DM,
                    payload = dmPayload
                )
            }
            DirectMessageSendCoordinator.finishNetworkDispatch(
                messageId = messageId,
                dispatchLive = { liveDeferred.await() },
                dispatchQueue = { queueDeferred.await() },
                updateDelivery = { id, delivery ->
                    markMessageDeliveryAndClearProgress(
                        convId = convId,
                        messageId = id,
                        delivery = delivery
                    )
                }
            )
        }
        return true
    }

    suspend fun sendDirectMedia(uri: Uri, caption: String = "", replyTo: ReplyPreview? = null): Boolean =
        sendDirectMediaBatch(listOf(uri), caption, replyTo) == 1

    private val activeDirectMediaBatches = ConcurrentHashMap.newKeySet<Pair<String, String>>()
    private val directMediaDispatchJobs = ConcurrentHashMap<Pair<String, String>, Job>()

    /**
     * Sends each selected file as one existing DM media message.
     * The result/progress counts the locally committed prefix, not remote deliveries.
     */
    suspend fun sendDirectMediaBatch(
        uris: List<Uri>,
        caption: String,
        replyTo: ReplyPreview?,
        expectedConversationId: String? = null,
        onAccepted: (Int) -> Unit = {}
    ): Int {
        val state = _uiState.value
        val convId = state.activeDmConversationId ?: return 0
        val selfId = currentAccountScope() ?: return 0
        if (expectedConversationId != null && convId != expectedConversationId) return 0
        val selection = uris.toList()
        if (selection.isEmpty()) return 0
        if (selection.size > DirectMediaBatchPolicy.MAX_ITEMS) {
            _uiState.update { it.copy(errorMessage = "Selecione até 8 fotos ou vídeos por vez.") }
            return 0
        }
        val conv = state.conversations.firstOrNull { it.id == convId }
        val peerUserId = conv?.peerUserId
            ?: AccountScopePolicy.extractPeerUserIdFromConversationId(convId)
            ?: return 0
        val friend = state.friendsState.friends.firstOrNull { it.profile.id == peerUserId }?.profile
        val senderName = state.friendsState.ownProfile?.displayName?.ifBlank { state.profile.name } ?: state.profile.name
        val meta = ConversationMeta(
            kind = "dm",
            peerUserId = peerUserId,
            title = friend?.displayName ?: conv?.title ?: "Amigo",
            handle = friend?.username ?: conv?.handle.orEmpty(),
            avatar = friend?.avatar ?: conv?.avatar ?: "orbit"
        )
        val batchKey = selfId to convId
        if (!activeDirectMediaBatches.add(batchKey)) return 0
        val committed = mutableListOf<ChatMessage>()
        val normalizedCaption = ScreenLinkProtocol.normalizeChatText(caption)
        return try {
            DirectMediaBatchPolicy.acceptPrefix(
                items = selection,
                firstSentAt = System.currentTimeMillis(),
                caption = normalizedCaption,
                reply = replyTo,
                persist = { planned ->
                    if (!isCurrentDirectMediaBatch(selfId, convId)) {
                        null
                    } else {
                        try {
                            persistDirectMediaItem(
                                planned = planned,
                                ownerId = selfId,
                                convId = convId,
                                senderName = senderName,
                                meta = meta,
                                onCommitted = { message ->
                                    committed.add(message)
                                    if (currentAccountScope() == selfId && lastActiveAccountScope == selfId) {
                                        directComposerDrafts.consumeAcceptedMedia(
                                            DirectConversationKey(selfId, convId),
                                            listOf(planned.item.toString()),
                                            caption,
                                            replyTo,
                                            consumeCaption = committed.size == 1
                                        )
                                    }
                                    runCatching { onAccepted(committed.size) }
                                }
                            )
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (err: Exception) {
                            if (isCurrentDirectMediaBatch(selfId, convId)) {
                                val reason = when (err) {
                                    is IllegalArgumentException, is IllegalStateException ->
                                        err.message?.takeIf { it.isNotBlank() }
                                    else -> null
                                } ?: "Não foi possível guardar este arquivo no aparelho."
                                val status = if (selection.size > 1) {
                                    "Arquivo ${committed.size + 1} de ${selection.size}: $reason"
                                } else reason
                                _uiState.update { it.copy(errorMessage = status) }
                            }
                            null
                        }
                    }
                },
                refreshAfterCommit = { message -> showCommittedDirectMedia(selfId, convId, message) }
            )
        } finally {
            try {
                if (committed.isNotEmpty()) {
                    enqueueDirectMediaDispatch(selfId, convId, peerUserId, committed.toList())
                    if (isCurrentDirectMediaBatch(selfId, convId)) notifyDirectTyping(false)
                }
            } finally {
                activeDirectMediaBatches.remove(batchKey)
            }
        }
    }

    private fun isCurrentDirectMediaBatch(ownerId: String, conversationId: String): Boolean =
        currentAccountScope() == ownerId && _uiState.value.activeDmConversationId == conversationId

    private suspend fun persistDirectMediaItem(
        planned: DirectMediaBatchPolicy.Planned<Uri>,
        ownerId: String,
        convId: String,
        senderName: String,
        meta: ConversationMeta,
        onCommitted: (ChatMessage) -> Unit
    ): ChatMessage? {
        var writtenFile: File? = null
        var rowCommitted = false
        try {
            val message = withContext(Dispatchers.IO) {
                if (!isCurrentDirectMediaBatch(ownerId, convId)) return@withContext null
                val prepared = prepareMediaFromUri(planned.item).getOrThrow()
                check(prepared.bytes.isNotEmpty()) { "O arquivo selecionado está vazio." }
                if (!isCurrentDirectMediaBatch(ownerId, convId)) return@withContext null

                val messageId = "$ownerId-${planned.sentAt}-${ScreenLinkProtocol.randomBase64Url(4)}"
                val mediaId = "m-${planned.sentAt}-${ScreenLinkProtocol.randomBase64Url(6)}"
                val savedFile = localDb.saveMediaBytes(mediaId, prepared.bytes, prepared.mime)
                writtenFile = savedFile
                ChatMessage(
                    id = messageId,
                    senderId = ownerId,
                    senderName = senderName,
                    text = planned.caption,
                    sentAt = planned.sentAt,
                    delivery = ChatDelivery.PENDING,
                    replyTo = planned.reply,
                    media = MediaAttachment(
                        id = mediaId,
                        kind = prepared.kind,
                        mime = prepared.mime,
                        localPath = savedFile.absolutePath,
                        name = prepared.name,
                        size = prepared.bytes.size.toLong(),
                        width = prepared.width,
                        height = prepared.height,
                        durationMs = prepared.durationMs,
                        thumbBase64 = prepared.thumbBase64,
                        status = MediaStatus.READY,
                        totalChunks = directMediaChunkCount(prepared.bytes.size)
                    )
                )
            } ?: return null
            return DirectMediaBatchPolicy.commitWithReceipt(
                commit = {
                    withContext(Dispatchers.IO) {
                        if (!isCurrentDirectMediaBatch(ownerId, convId)) return@withContext null
                        check(localDb.saveMessage(ownerId, convId, message, false, meta)) {
                            "Não foi possível registrar este arquivo no aparelho."
                        }
                        rowCommitted = true
                        message
                    }
                },
                emitReceipt = onCommitted
            )
        } finally {
            // A canceled preparation can leave only a provisional copy; never remove a committed file.
            if (!rowCommitted) writtenFile?.let { file ->
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { runCatching { file.delete() } }
            }
        }
    }

    private suspend fun showCommittedDirectMedia(ownerId: String, convId: String, message: ChatMessage) {
        if (!isCurrentDirectMediaBatch(ownerId, convId)) return
        val page = if (_uiState.value.directHasNewerMessages) {
            withContext(Dispatchers.IO) {
                localDb.getMessagesPage(ownerId, convId, limit = MessageHistoryPaginator.DEFAULT_PAGE_SIZE)
            }
        } else null
        if (!isCurrentDirectMediaBatch(ownerId, convId)) return
        if (page != null) activeDirectOlderCursor = page.nextCursor
        _uiState.update { current ->
            if (current.activeDmConversationId != convId) {
                current
            } else if (page != null) {
                current.copy(
                    activeDmMessages = page.messages,
                    directHasOlderMessages = page.hasMore,
                    directLoadingOlderMessages = false,
                    directHasNewerMessages = false
                )
            } else {
                current.copy(
                    activeDmMessages = MessageHistoryPaginator.mergeLiveMessage(
                        current = current.activeDmMessages,
                        incoming = message,
                        viewingOlderWindow = current.directHasNewerMessages
                    )
                )
            }
        }
    }

    /** One lane per conversation holds only message metadata until each file is needed. */
    private fun enqueueDirectMediaDispatch(
        ownerId: String,
        convId: String,
        peerUserId: String,
        savedMessages: List<ChatMessage>
    ) {
        val key = ownerId to convId
        val previous = directMediaDispatchJobs[key]
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            if (currentAccountScope() == ownerId) {
                val conversations = withContext(Dispatchers.IO) {
                    runCatching { localDb.listConversations(ownerId) }.getOrNull()
                }
                if (conversations != null && currentAccountScope() == ownerId) {
                    _uiState.update { it.copy(conversations = conversations) }
                }
            }
            previous?.join()
            for ((index, message) in savedMessages.withIndex()) {
                if (currentAccountScope() != ownerId) {
                    failUnsentDirectMedia(ownerId, savedMessages.drop(index))
                    break
                }
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        val attachment = checkNotNull(message.media)
                        val file = checkNotNull(localDb.getMediaFile(attachment.localPath))
                        check(file.length() in 1L..MAX_VIDEO_BYTES.toLong())
                        file.readBytes().also { check(it.isNotEmpty() && it.size <= MAX_VIDEO_BYTES) }
                    }
                    val finished = dispatchPersistedDirectMessage(
                        ownerId, convId, peerUserId, message, bytes, isRetry = false
                    )
                    if (!finished) {
                        failUnsentDirectMedia(ownerId, savedMessages.drop(index))
                        break
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (currentAccountScope() != ownerId) {
                        failUnsentDirectMedia(ownerId, savedMessages.drop(index))
                        break
                    }
                    runCatching { markMessageDeliveryAndClearProgress(convId, message.id, ChatDelivery.FAILED, ownerId) }
                }
            }
        }
        directMediaDispatchJobs[key] = job
        job.invokeOnCompletion { directMediaDispatchJobs.remove(key, job) }
        job.start()
    }

    private suspend fun failUnsentDirectMedia(ownerId: String, messages: List<ChatMessage>) {
        // Keep the old account's rows retryable without mutating the new account's visible state.
        withContext(Dispatchers.IO) {
            for (message in messages) {
                runCatching {
                    if (localDb.getMessageById(ownerId, message.id)?.delivery == ChatDelivery.PENDING) {
                        localDb.updateMessageDelivery(ownerId, message.id, ChatDelivery.FAILED)
                    }
                }
            }
        }
    }

    private val activeDirectVoiceSaves = mutableMapOf<Pair<String, String>, kotlinx.coroutines.Deferred<Boolean>>()

    suspend fun sendDirectAudio(
        file: File,
        durationMs: Long,
        replyTo: ReplyPreview?,
        expectedConversationId: String
    ): Boolean {
        val selfId = currentAccountScope() ?: return false
        if (_uiState.value.activeDmConversationId != expectedConversationId) return false
        val key = selfId to file.absolutePath
        val save = activeDirectVoiceSaves[key] ?: viewModelScope.async(start = CoroutineStart.LAZY) {
            try {
                persistDirectAudio(file, durationMs, replyTo, selfId, expectedConversationId)
            } finally {
                activeDirectVoiceSaves.remove(key)
            }
        }.also {
            activeDirectVoiceSaves[key] = it
            it.start()
        }
        return save.await()
    }

    private suspend fun persistDirectAudio(
        file: File,
        durationMs: Long,
        replyTo: ReplyPreview?,
        selfId: String,
        convId: String
    ): Boolean {
        val state = _uiState.value
        if (currentAccountScope() != selfId || state.activeDmConversationId != convId) return false
        val conv = state.conversations.firstOrNull { it.id == convId }
        val peerUserId = conv?.peerUserId
            ?: AccountScopePolicy.extractPeerUserIdFromConversationId(convId)
            ?: return false
        val fileKey = file.nameWithoutExtension.takeIf { key ->
            key.isNotBlank() && key.length <= 80 && key.all { it.isLetterOrDigit() || it == '-' || it == '_' }
        } ?: return false
        val messageId = "$selfId-voice-$fileKey"
        val mediaId = "a-$fileKey"
        val friendProfile = state.friendsState.friends.firstOrNull { it.profile.id == peerUserId }?.profile
        val senderName = state.friendsState.ownProfile?.displayName?.ifBlank { state.profile.name } ?: state.profile.name
        val meta = ConversationMeta(
            kind = "dm",
            peerUserId = peerUserId,
            title = friendProfile?.displayName ?: conv?.title ?: "Amigo",
            handle = friendProfile?.username ?: conv?.handle.orEmpty(),
            avatar = friendProfile?.avatar ?: conv?.avatar ?: "orbit"
        )
        var committedMedia: File? = null
        var rowCommitted = false
        var alreadyPersisted = false
        val persisted = DirectMessageSendCoordinator.persistPendingMedia(
            prepareMedia = {
                withContext(Dispatchers.IO) {
                    val privateDraftDir = File(appContext.filesDir, "voice-drafts").canonicalFile
                    check(file.canonicalFile.parentFile == privateDraftDir)
                    val existing = localDb.getMessageById(selfId, messageId)
                    if (existing != null && existing.senderId == selfId && existing.media?.id == mediaId) {
                        // The UI can disappear just after a successful insert. Do not create another row.
                        alreadyPersisted = true
                        existing to ByteArray(0)
                    } else {
                        check(file.isFile && file.length() in 1L..MAX_AUDIO_BYTES.toLong()) {
                            "Não foi possível ler o áudio gravado, ou ele excede 6 MB."
                        }
                        val bytes = file.readBytes()
                        check(bytes.isNotEmpty() && bytes.size <= MAX_AUDIO_BYTES)
                        null to bytes
                    }
                }
            },
            persistMediaAndMessage = { (existing, bytes) ->
                existing ?: withContext(Dispatchers.IO) {
                    val savedFile = localDb.saveMediaBytes(mediaId, bytes, "audio/mp4")
                    committedMedia = savedFile
                    val message = ChatMessage(
                        id = messageId,
                        senderId = selfId,
                        senderName = senderName,
                        text = "",
                        sentAt = System.currentTimeMillis(),
                        delivery = ChatDelivery.PENDING,
                        replyTo = replyTo,
                        media = MediaAttachment(
                            id = mediaId,
                            kind = MediaKind.AUDIO,
                            mime = "audio/mp4",
                            localPath = savedFile.absolutePath,
                            name = "audio.m4a",
                            size = bytes.size.toLong(),
                            durationMs = durationMs.coerceIn(0L, MAX_AUDIO_DURATION_MS),
                            totalChunks = directMediaChunkCount(bytes.size)
                        )
                    )
                    check(localDb.saveMessage(selfId, convId, message, false, meta)) {
                        "Não foi possível salvar a mensagem de áudio."
                    }
                    rowCommitted = true
                    message
                }
            },
            cleanupOnFailure = {
                if (!rowCommitted) {
                    committedMedia?.let { copy -> withContext(Dispatchers.IO) { runCatching { copy.delete() } } }
                }
            }
        )
        val (prepared, message) = persisted.getOrElse { err ->
            if (err is kotlinx.coroutines.CancellationException) throw err
            if (currentAccountScope() == selfId && _uiState.value.activeDmConversationId == convId) {
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Não foi possível salvar o áudio. Tente enviá-lo novamente.")
                }
            }
            return false
        }

        // The original draft is not deleted until both the app-owned copy and database row exist.
        withContext(Dispatchers.IO) { runCatching { file.delete() } }
        if (alreadyPersisted) return true
        if (currentAccountScope() != selfId) return true
        if (_uiState.value.activeDmConversationId == convId) {
            notifyDirectTyping(false)
        }

        // A conversation-refresh failure must not turn a committed recording into another send.
        val viewingOlder = state.directHasNewerMessages
        val latestPage = withContext(Dispatchers.IO) {
            if (viewingOlder) runCatching {
                localDb.getMessagesPage(selfId, convId, limit = MessageHistoryPaginator.DEFAULT_PAGE_SIZE)
            }.getOrNull() else null
        }
        val savedConvs = withContext(Dispatchers.IO) {
            runCatching { localDb.listConversations(selfId) }.getOrDefault(state.conversations)
        }
        if (currentAccountScope() != selfId) return true
        if (latestPage != null && _uiState.value.activeDmConversationId == convId) {
            activeDirectOlderCursor = latestPage.nextCursor
        }
        _uiState.update { current ->
            if (current.activeDmConversationId != convId) {
                current.copy(conversations = savedConvs)
            } else if (latestPage != null) {
                current.copy(
                    conversations = savedConvs,
                    activeDmMessages = latestPage.messages,
                    directHasOlderMessages = latestPage.hasMore,
                    directLoadingOlderMessages = false,
                    directHasNewerMessages = false
                )
            } else {
                current.copy(
                    conversations = savedConvs,
                    activeDmMessages = MessageHistoryPaginator.mergeLiveMessage(
                        current = current.activeDmMessages,
                        incoming = message,
                        viewingOlderWindow = current.directHasNewerMessages
                    )
                )
            }
        }
        viewModelScope.launch {
            try {
                dispatchPersistedDirectMessage(selfId, convId, peerUserId, message, prepared.second, isRetry = false)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                markMessageDeliveryAndClearProgress(convId, message.id, ChatDelivery.FAILED, selfId)
            }
        }
        return true
    }

    private val activeDirectRetries = mutableSetOf<Pair<String, String>>()

    fun retryFailedDirectMessage(messageId: String) {
        val state = _uiState.value
        val convId = state.activeDmConversationId ?: return
        val ownerId = currentAccountScope() ?: return
        val conv = state.conversations.firstOrNull { it.id == convId }
        val peerUserId = conv?.peerUserId
            ?: AccountScopePolicy.extractPeerUserIdFromConversationId(convId)
            ?: return
        val visible = state.activeDmMessages.firstOrNull { it.id == messageId }
        if (DirectMessageSendCoordinator.prepareManualRetry(visible, ownerId) == null) return
        val gateKey = ownerId to messageId
        if (!activeDirectRetries.add(gateKey)) return
        viewModelScope.launch {
            var retryStarted = false
            try {
                val candidate = withContext(Dispatchers.IO) {
                    val stored = localDb.getMessageById(ownerId, messageId)
                    val retry = DirectMessageSendCoordinator.prepareManualRetry(stored, ownerId)
                        ?: return@withContext null
                    val bytes = retry.media?.let { media ->
                        val file = localDb.getMediaFile(media.localPath)
                            ?: error("A mídia original não está mais disponível neste aparelho.")
                        check(file.length() in 1L..MAX_VIDEO_BYTES.toLong()) { "Tamanho de mídia inválido." }
                        file.readBytes().also { check(it.isNotEmpty() && it.size <= MAX_VIDEO_BYTES) }
                    }
                    retry to bytes
                } ?: return@launch
                if (currentAccountScope() != ownerId || _uiState.value.activeDmConversationId != convId) return@launch
                val current = _uiState.value.activeDmMessages.firstOrNull { it.id == messageId }
                if (DirectMessageSendCoordinator.prepareManualRetry(current, ownerId) == null) return@launch
                markMessageDeliveryAndClearProgress(convId, messageId, ChatDelivery.PENDING, ownerId)
                retryStarted = true
                if (currentAccountScope() != ownerId) return@launch
                val latestDelivery = withContext(Dispatchers.IO) {
                    localDb.getMessageById(ownerId, messageId)?.delivery
                }
                if (latestDelivery != ChatDelivery.PENDING) return@launch
                dispatchPersistedDirectMessage(ownerId, convId, peerUserId, candidate.first, candidate.second, isRetry = true)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                if (retryStarted && currentAccountScope() == ownerId) {
                    runCatching { markMessageDeliveryAndClearProgress(convId, messageId, ChatDelivery.FAILED, ownerId) }
                }
                if (currentAccountScope() == ownerId && _uiState.value.activeDmConversationId == convId) {
                    showStatusNotice(err.message ?: "Não foi possível reenviar a mensagem.")
                }
            } finally {
                activeDirectRetries.remove(gateKey)
            }
        }
    }

    private fun directMediaChunkCount(byteCount: Int): Int =
        max(1, (byteCount + RealtimeDmClient.MEDIA_CHUNK_BYTES - 1) / RealtimeDmClient.MEDIA_CHUNK_BYTES)

    private suspend fun dispatchPersistedDirectMessage(
        ownerId: String,
        convId: String,
        peerUserId: String,
        message: ChatMessage,
        mediaBytes: ByteArray?,
        isRetry: Boolean
    ): Boolean = kotlinx.coroutines.supervisorScope {
        if (currentAccountScope() != ownerId) return@supervisorScope false
        val state = _uiState.value
        val profile = state.friendsState.ownProfile
        val avatar = if (state.profile.avatar.startsWith("data:image/", ignoreCase = true)) {
            "orbit"
        } else {
            profile?.avatar?.ifBlank { state.profile.avatar } ?: state.profile.avatar
        }
        val mediaMetadata = message.media?.let { media ->
            val bytes = checkNotNull(mediaBytes)
            val relayResult = withContext(Dispatchers.IO) {
                if (currentAccountScope() != ownerId) return@withContext null
                runCatching {
                    val encrypted = E2eeCrypto.encryptMediaBytes(media.id, bytes)
                    // Do not overwrite a prior encrypted relay object if that attempt did reach a peer.
                    val relayObjectId = if (isRetry) {
                        "${media.id}-${ScreenLinkProtocol.randomBase64Url(6)}"
                    } else media.id
                    val path = supabaseRepo.uploadEncryptedMediaRelay(peerUserId, relayObjectId, encrypted.encryptedBytes)
                    if (path != null) Triple(path, encrypted.relayKeyB64, encrypted.relayIvB64) else null
                }.getOrNull()
            }
            DirectMediaMetadata(
                id = media.id,
                kind = when (media.kind) {
                    MediaKind.VIDEO -> "video"
                    MediaKind.AUDIO -> "audio"
                    MediaKind.IMAGE -> "image"
                },
                mime = media.mime,
                name = media.name,
                size = bytes.size.toLong(),
                width = media.width,
                height = media.height,
                durationMs = media.durationMs,
                totalChunks = directMediaChunkCount(bytes.size),
                thumbBase64 = media.thumbBase64,
                relayPath = relayResult?.first,
                relayKeyB64 = relayResult?.second,
                relayIvB64 = relayResult?.third
            )
        }
        if (currentAccountScope() != ownerId) return@supervisorScope false
        val outgoing = IncomingDirectMessage(
            id = message.id,
            senderId = ownerId,
            senderName = message.senderName,
            senderHandle = profile?.username.orEmpty(),
            senderAvatar = avatar,
            recipientId = peerUserId,
            text = message.text,
            sentAt = message.sentAt,
            replyTo = message.replyTo?.let { DirectReplyPayload(it.id, it.senderName, it.text) },
            media = mediaMetadata
        )
        val payload = RealtimeDmClient.buildDmPayload(peerUserId, outgoing)
        val token = supabaseRepo.currentAccessToken()
        val live = async(Dispatchers.IO) {
            currentAccountScope() == ownerId && dmClient.sendDm(peerUserId, outgoing, token)
        }
        val queue = async(Dispatchers.IO) {
            currentAccountScope() == ownerId && enqueueE2eeEnvelope(
                recipientId = peerUserId,
                messageId = message.id,
                kind = RealtimeDmClient.EVENT_DM,
                payload = payload,
                expectedOwnerId = ownerId
            )
        }
        DirectMessageSendCoordinator.finishNetworkDispatch(
            messageId = message.id,
            dispatchLive = { live.await() },
            dispatchQueue = { queue.await() },
            updateDelivery = { id, delivery -> markMessageDeliveryAndClearProgress(convId, id, delivery, ownerId) }
        )
        currentAccountScope() == ownerId
    }

    private suspend fun markMessageDeliveryAndClearProgress(
        convId: String,
        messageId: String,
        delivery: ChatDelivery,
        ownerId: String? = currentAccountScope()
    ) {
        if (ownerId == null || currentAccountScope() != ownerId) return
        withContext(Dispatchers.IO) {
            localDb.updateMessageDelivery(ownerId, messageId, delivery)
        }
        if (currentAccountScope() != ownerId) return
        _uiState.update { current ->
            current.copy(
                mediaTransferProgress = current.mediaTransferProgress - messageId,
                activeDmMessages = if (current.activeDmConversationId == convId) {
                    current.activeDmMessages.map { msg ->
                        if (msg.id == messageId) {
                            msg.copy(
                                delivery = DirectMessageDeliveryPolicy.resolveNextDelivery(msg.delivery, delivery)
                            )
                        } else {
                            msg
                        }
                    }
                } else {
                    current.activeDmMessages
                }
            )
        }
    }

    private suspend fun streamMediaChunks(
        recipientId: String,
        messageId: String,
        mediaId: String,
        senderId: String,
        bytes: ByteArray,
        onProgress: ((Float) -> Unit)? = null
    ): Boolean {
        val chunkSize = RealtimeDmClient.MEDIA_CHUNK_BYTES
        val total = max(1, (bytes.size + chunkSize - 1) / chunkSize)
        val encoder = Base64.getEncoder()
        var allOk = true
        for (index in 0 until total) {
            val start = index * chunkSize
            val end = min(bytes.size, start + chunkSize)
            val slice = bytes.copyOfRange(start, end)
            val b64 = encoder.encodeToString(slice)
            val token = supabaseRepo.currentAccessToken()
            val sent = dmClient.sendMediaChunk(
                recipientId = recipientId,
                chunk = DirectMediaChunk(
                    messageId = messageId,
                    mediaId = mediaId,
                    senderId = senderId,
                    recipientId = recipientId,
                    index = index,
                    total = total,
                    dataBase64 = b64
                ),
                accessToken = token
            )
            if (!sent) {
                allOk = false
                break
            }
            onProgress?.invoke(((index + 1).toFloat() / total.toFloat()).coerceIn(0f, 1f))
            if (index < total - 1) {
                delay(RealtimeDmClient.MEDIA_CHUNK_DELAY_MS)
            }
        }
        return allOk
    }

    fun requestMissingMedia(messageId: String, mediaId: String, peerUserId: String) {
        val selfId = currentAccountScope() ?: return
        if (messageId.isBlank() || mediaId.isBlank() || peerUserId.isBlank()) return
        val convId = AccountScopePolicy.scopedConversationId(selfId, peerUserId)
        mediaRequestConversationIds[messageId] = convId
        viewModelScope.launch {
            val targetMessage = _uiState.value.activeDmMessages.firstOrNull { it.id == messageId }
                ?: withContext(Dispatchers.IO) { localDb.getMessageById(selfId, messageId) }
            withContext(Dispatchers.IO) {
                localDb.updateMessageMediaStatus(selfId, messageId, MediaStatus.TRANSFERRING)
            }
            if (currentAccountScope() != selfId) return@launch
            _uiState.update { state ->
                state.copy(
                    activeDmMessages = if (state.activeDmConversationId == convId) {
                        state.activeDmMessages.map { msg ->
                            if (msg.id == messageId && msg.media != null) {
                                msg.copy(media = msg.media.copy(status = MediaStatus.TRANSFERRING))
                            } else {
                                msg
                            }
                        }
                    } else {
                        state.activeDmMessages
                    },
                    mediaTransferProgress = state.mediaTransferProgress + (messageId to 0.05f)
                )
            }

            val media = targetMessage?.media
            val hasRelay = media != null &&
                media.relayPath.isNotBlank() &&
                media.relayKeyB64.isNotBlank() &&
                media.relayIvB64.isNotBlank()
            if (hasRelay) {
                val relayPath = media.relayPath
                val encryptedBytes = supabaseRepo.downloadEncryptedMediaRelay(relayPath) { p ->
                    val scaled = (0.05f + p * 0.85f).coerceIn(0.05f, 0.92f)
                    _uiState.update { s ->
                        s.copy(mediaTransferProgress = s.mediaTransferProgress + (messageId to scaled))
                    }
                }
                if (encryptedBytes != null) {
                    val plainBytes = withContext(Dispatchers.IO) {
                        E2eeCrypto.decryptMediaBytes(mediaId, encryptedBytes, media.relayKeyB64, media.relayIvB64)
                    }
                    if (plainBytes != null) {
                        val (savedFile, refreshedConvs) = withContext(Dispatchers.IO) {
                            val file = localDb.saveMediaBytes(mediaId, plainBytes, media.mime)
                            localDb.updateMessageMedia(selfId, messageId, file.absolutePath, MediaStatus.READY, plainBytes.size.toLong())
                            file to localDb.listConversations(selfId)
                        }
                        if (currentAccountScope() != selfId) return@launch
                        // Immediately hard-delete encrypted blob from Supabase Storage relay
                        viewModelScope.launch(Dispatchers.IO) {
                            supabaseRepo.deleteEncryptedMediaRelay(relayPath)
                        }
                        mediaRequestTimeoutJobs.remove(messageId)?.cancel()
                        mediaRequestConversationIds.remove(messageId)
                        _uiState.update { state ->
                            state.copy(
                                conversations = refreshedConvs,
                                activeDmMessages = if (state.activeDmConversationId == convId) {
                                    state.activeDmMessages.map { msg ->
                                        if (msg.id == messageId && msg.media != null) {
                                            msg.copy(
                                                media = msg.media.copy(
                                                    localPath = savedFile.absolutePath,
                                                    status = MediaStatus.READY,
                                                    size = plainBytes.size.toLong(),
                                                    relayPath = "",
                                                    relayKeyB64 = "",
                                                    relayIvB64 = ""
                                                )
                                            )
                                        } else {
                                            msg
                                        }
                                    }
                                } else {
                                    state.activeDmMessages
                                },
                                mediaTransferProgress = state.mediaTransferProgress - messageId
                            )
                        }
                        viewModelScope.launch(Dispatchers.IO) {
                            val token = supabaseRepo.currentAccessToken()
                            dmClient.sendAck(
                                recipientId = peerUserId,
                                messageId = messageId,
                                senderId = selfId,
                                accessToken = token
                            )
                        }
                        return@launch
                    }
                }
            }

            // Fallback to live P2P/Broadcast chunk request when relay is absent/expired
            scheduleMediaRequestTimeout(messageId, convId)
            val token = supabaseRepo.currentAccessToken()
            val sent = dmClient.sendMediaRequest(
                recipientId = peerUserId,
                messageId = messageId,
                mediaId = mediaId,
                senderId = selfId,
                accessToken = token
            )
            if (!sent) {
                revertTimedOutMediaRequest(messageId, convId)
            }
        }
    }

    private fun scheduleMediaRequestTimeout(messageId: String, convId: String) {
        mediaRequestTimeoutJobs.remove(messageId)?.cancel()
        mediaRequestTimeoutJobs[messageId] = viewModelScope.launch {
            delay(MEDIA_REQUEST_TIMEOUT_MS)
            revertTimedOutMediaRequest(messageId, convId)
        }
    }

    private suspend fun revertTimedOutMediaRequest(messageId: String, convId: String) {
        mediaRequestTimeoutJobs.remove(messageId)?.cancel()
        mediaRequestConversationIds.remove(messageId)
        val ownerId = currentAccountScope() ?: return
        val reverted = withContext(Dispatchers.IO) {
            val existing = localDb.getMessageById(ownerId, messageId)
            if (existing?.media?.status == MediaStatus.READY) {
                return@withContext false
            }
            localDb.updateMessageMediaStatus(ownerId, messageId, MediaStatus.MISSING)
            true
        }
        if (!reverted || currentAccountScope() != ownerId) return
        _uiState.update { state ->
            state.copy(
                activeDmMessages = if (state.activeDmConversationId == convId) {
                    state.activeDmMessages.map { msg ->
                        if (msg.id == messageId && msg.media != null) {
                            msg.copy(media = msg.media.copy(status = MediaStatus.MISSING))
                        } else {
                            msg
                        }
                    }
                } else {
                    state.activeDmMessages
                },
                mediaTransferProgress = state.mediaTransferProgress - messageId
            )
        }
        showStatusNotice("Amigo offline — tente baixar quando ele estiver online.")
    }

    fun toggleDirectReaction(messageId: String, emoji: String) {
        val selfId = currentAccountScope() ?: return
        val state = _uiState.value
        val convId = state.activeDmConversationId ?: return
        val conv = state.conversations.firstOrNull { it.id == convId }
        val peerUserId = conv?.peerUserId ?: AccountScopePolicy.extractPeerUserIdFromConversationId(convId) ?: return
        viewModelScope.launch {
            val newReactions = withContext(Dispatchers.IO) {
                localDb.toggleReaction(selfId, messageId, emoji, selfId)
            }
            if (currentAccountScope() != selfId) return@launch
            _uiState.update { current ->
                if (current.activeDmConversationId == convId) {
                    current.copy(
                        activeDmMessages = current.activeDmMessages.map { msg ->
                            if (msg.id == messageId) msg.copy(reactions = newReactions) else msg
                        }
                    )
                } else {
                    current
                }
            }
            val token = supabaseRepo.currentAccessToken()
            val reactPayload = RealtimeDmClient.buildReactionPayload(peerUserId, messageId, selfId, emoji)
            val reactMessageId = "react-$messageId-$selfId-${System.currentTimeMillis()}"
            launch(Dispatchers.IO) {
                dmClient.sendReaction(
                    recipientId = peerUserId,
                    messageId = messageId,
                    senderId = selfId,
                    emoji = emoji,
                    accessToken = token
                )
            }
            launch(Dispatchers.IO) {
                enqueueE2eeEnvelope(
                    recipientId = peerUserId,
                    messageId = reactMessageId,
                    kind = RealtimeDmClient.EVENT_DM_REACT,
                    payload = reactPayload
                )
            }
        }
    }

    fun deleteDirectMessage(messageId: String) {
        val ownerId = currentAccountScope() ?: return
        viewModelScope.launch {
            val (convId, convs) = withContext(Dispatchers.IO) {
                val affected = localDb.deleteMessage(ownerId, messageId)
                affected to localDb.listConversations(ownerId)
            }
            if (currentAccountScope() != ownerId) return@launch
            _uiState.update { state ->
                val removedFromSearch = state.directSearchResults.any { it.id == messageId }
                state.copy(
                    conversations = convs,
                    activeDmMessages = if (state.activeDmConversationId == convId) {
                        state.activeDmMessages.filterNot { it.id == messageId }
                    } else {
                        state.activeDmMessages
                    },
                    directSearchResults = if (removedFromSearch) {
                        state.directSearchResults.filterNot { it.id == messageId }
                    } else {
                        state.directSearchResults
                    },
                    directSearchTotalMatches = if (removedFromSearch) {
                        (state.directSearchTotalMatches - 1).coerceAtLeast(0)
                    } else {
                        state.directSearchTotalMatches
                    },
                    mediaTransferProgress = state.mediaTransferProgress - messageId
                )
            }
        }
    }

    private fun handleIncomingDm(dm: IncomingDirectMessage) {
        viewModelScope.launch {
            persistIncomingDm(dm)
        }
    }

    private suspend fun persistIncomingDm(dm: IncomingDirectMessage) {
        val selfId = currentAccountScope() ?: return
        if (dm.recipientId != selfId || selfId != lastActiveAccountScope || dm.senderId.isBlank() || dm.senderId == selfId) return
        val normalizedText = ScreenLinkProtocol.normalizeChatText(dm.text)
        val dmMedia = dm.media
        if (normalizedText.isBlank() && dmMedia == null) return

        val convId = AccountScopePolicy.scopedConversationId(selfId, dm.senderId)
        val attachment = dmMedia?.let { m ->
            MediaAttachment(
                id = m.id,
                kind = when {
                    m.kind.equals("video", ignoreCase = true) -> MediaKind.VIDEO
                    m.kind.equals("audio", ignoreCase = true) -> MediaKind.AUDIO
                    else -> MediaKind.IMAGE
                },
                mime = m.mime,
                localPath = null,
                name = m.name,
                size = m.size,
                width = m.width,
                height = m.height,
                durationMs = m.durationMs,
                thumbBase64 = m.thumbBase64,
                status = MediaStatus.MISSING,
                totalChunks = m.totalChunks,
                relayPath = m.relayPath.orEmpty(),
                relayKeyB64 = m.relayKeyB64.orEmpty(),
                relayIvB64 = m.relayIvB64.orEmpty()
            )
        }
        val replyTo = dm.replyTo?.let { r ->
            ReplyPreview(id = r.id, senderName = r.senderName, text = r.text)
        }
        val message = ChatMessage(
            id = dm.id,
            senderId = dm.senderId,
            senderName = dm.senderName,
            text = normalizedText,
            sentAt = dm.sentAt,
            system = false,
            delivery = null,
            media = attachment,
            replyTo = replyTo
        )
        val meta = ConversationMeta(
            kind = "dm",
            peerUserId = dm.senderId,
            title = dm.senderName,
            handle = dm.senderHandle,
            avatar = dm.senderAvatar
        )

        if (dmMedia != null) {
            mediaMetaById[dmMedia.id] = PendingIncomingMediaMeta(
                messageId = dm.id,
                conversationId = convId,
                senderId = dm.senderId,
                mime = dmMedia.mime,
                totalChunks = max(1, dmMedia.totalChunks)
            )
        }

        // Clear typing indicator for sender since they sent a message
        typingClearJobs.remove(dm.senderId)?.cancel()

        directInboxUpdates.withLock {
            val (inserted, convs) = withContext(Dispatchers.IO) {
                val wasInserted = localDb.saveMessage(
                    ownerAccountId = selfId,
                    conversationId = convId,
                    message = message,
                    incrementUnread = true,
                    conversationMeta = meta
                )
                wasInserted to localDb.listConversations(selfId)
            }
            withContext(Dispatchers.Main) {
                if (currentAccountScope() != selfId) return@withContext
                _uiState.update { state ->
                    val isViewingConv = state.activeDmConversationId == convId
                    val updatedMessages = if (isViewingConv) {
                        MessageHistoryPaginator.mergeLiveMessage(
                            current = state.activeDmMessages,
                            incoming = message,
                            viewingOlderWindow = state.directHasNewerMessages
                        )
                    } else {
                        state.activeDmMessages
                    }
                    state.copy(
                        peerActivities = state.peerActivities - dm.senderId,
                        conversations = convs,
                        activeDmMessages = updatedMessages
                    )
                }
                reconcileDirectRead()
                val state = _uiState.value
                if (lastActiveAccountScope == selfId && state.friendsState.signedIn) {
                    val route = SocialAlertPolicy.route(inserted, convId in state.mutedConversationIds,
                        directReadVisibility.foreground, state.activeDmConversationId == convId &&
                            state.mode == RoomMode.LANDING && !state.settingsOpen, socialAlerts.optedIn)
                    when (route) {
                        AlertRoute.IN_APP_SOUND -> if (socialAlerts.mayPlayInsideApp(false)) playCue(CallSoundCue.DIRECT_MESSAGE)
                        AlertRoute.SYSTEM -> socialAlerts.postMessage(convId,
                            state.audioSettings.interfaceSoundsEnabled && state.audioSettings.outputVolume > 0)
                        AlertRoute.NONE -> Unit
                    }
                }
            }
        }
        if (currentAccountScope() != selfId) return
        val token = supabaseRepo.currentAccessToken()
        dmClient.sendAck(
            recipientId = dm.senderId,
            messageId = dm.id,
            senderId = selfId,
            accessToken = token
        )
    }

    private suspend fun handleIncomingMediaChunk(chunk: DirectMediaChunk) {
        val selfId = supabaseRepo.currentUserId ?: return
        if (chunk.senderId == selfId) return
        val rawBase64 = chunk.dataBase64.substringAfter("base64,", chunk.dataBase64).replace("\\s+".toRegex(), "")
        val decoded = runCatching { Base64.getDecoder().decode(rawBase64) }.getOrNull() ?: return

        val buffer = incomingMediaBuffers.compute(chunk.mediaId) { _, existing ->
            existing ?: IncomingMediaBuffer(
                messageId = chunk.messageId,
                senderId = chunk.senderId,
                total = chunk.total
            )
        } ?: return

        buffer.total = max(buffer.total, chunk.total)
        if (buffer.messageId.isBlank()) buffer.messageId = chunk.messageId
        buffer.chunks[chunk.index] = decoded

        val progress = (buffer.chunks.size.toFloat() / max(1, buffer.total).toFloat()).coerceIn(0f, 1f)
        val meta = mediaMetaById[chunk.mediaId]
        val trackedMessageId = meta?.messageId ?: buffer.messageId
        val convId = meta?.conversationId
            ?: mediaRequestConversationIds[trackedMessageId]
            ?: currentAccountScope()?.let { AccountScopePolicy.scopedConversationId(it, chunk.senderId) }
            ?: return
        if (buffer.chunks.size < buffer.total) {
            scheduleMediaRequestTimeout(trackedMessageId, convId)
        }
        _uiState.update { state ->
            state.copy(mediaTransferProgress = state.mediaTransferProgress + (trackedMessageId to progress))
        }

        if (buffer.chunks.size >= buffer.total) {
            tryAssembleIncomingMedia(chunk.mediaId, buffer)
        }
    }

    private suspend fun tryAssembleIncomingMedia(mediaId: String, buffer: IncomingMediaBuffer) {
        val meta = mediaMetaById[mediaId]
        val messageId = meta?.messageId ?: buffer.messageId
        val senderId = meta?.senderId ?: buffer.senderId
        val expectedTotal = max(meta?.totalChunks ?: 0, buffer.total)
        if (expectedTotal <= 0 || buffer.chunks.size < expectedTotal) return
        synchronized(buffer) {
            if (buffer.assembling) return
            buffer.assembling = true
        }
        val selfId = currentAccountScope() ?: return
        val out = ByteArrayOutputStream()
        for (i in 0 until expectedTotal) {
            val part = buffer.chunks[i]
            if (part == null) {
                synchronized(buffer) { buffer.assembling = false }
                return
            }
            out.write(part)
        }
        val assembled = out.toByteArray()
        val mime = meta?.mime ?: "application/octet-stream"
        val file = localDb.saveMediaBytes(mediaId, assembled, mime)
        localDb.updateMessageMedia(selfId, messageId, file.absolutePath, MediaStatus.READY, assembled.size.toLong())

        incomingMediaBuffers.remove(mediaId)
        mediaMetaById.remove(mediaId)
        mediaRequestTimeoutJobs.remove(messageId)?.cancel()
        mediaRequestConversationIds.remove(messageId)

        val convId = meta?.conversationId ?: AccountScopePolicy.scopedConversationId(selfId, senderId)
        val refreshedMsg = if (_uiState.value.activeDmConversationId == convId) {
            localDb.getMessageById(selfId, messageId)
        } else {
            null
        }
        val refreshedConvs = localDb.listConversations(selfId)
        if (currentAccountScope() != selfId) return

        withContext(Dispatchers.Main) {
            _uiState.update { state ->
                state.copy(
                    conversations = refreshedConvs,
                    activeDmMessages = if (refreshedMsg != null && state.activeDmConversationId == convId) {
                        state.activeDmMessages.map { msg ->
                            if (msg.id == messageId) refreshedMsg else msg
                        }
                    } else {
                        state.activeDmMessages
                    },
                    mediaTransferProgress = state.mediaTransferProgress - messageId
                )
            }
        }
    }

    private suspend fun handleIncomingMediaReq(req: DirectMediaRequest) {
        val selfId = currentAccountScope() ?: return
        if (req.senderId == selfId || req.senderId.isBlank()) return
        val file = localDb.findLocalMediaFileByMediaId(selfId, req.mediaId) ?: return
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return
        streamMediaChunks(
            recipientId = req.senderId,
            messageId = req.messageId,
            mediaId = req.mediaId,
            senderId = selfId,
            bytes = bytes
        )
    }

    private fun handleIncomingReaction(event: DirectReactionEvent) {
        viewModelScope.launch {
            persistIncomingReaction(event)
        }
    }

    private suspend fun persistIncomingReaction(event: DirectReactionEvent) {
        val selfId = currentAccountScope() ?: return
        if (event.senderId == selfId) return
        val newReactions = withContext(Dispatchers.IO) {
            localDb.toggleReaction(selfId, event.messageId, event.emoji, event.senderId)
        }
        if (currentAccountScope() != selfId) return
        withContext(Dispatchers.Main) {
            _uiState.update { state ->
                if (state.activeDmMessages.any { it.id == event.messageId }) {
                    state.copy(
                        activeDmMessages = state.activeDmMessages.map { msg ->
                            if (msg.id == event.messageId) msg.copy(reactions = newReactions) else msg
                        }
                    )
                } else {
                    state
                }
            }
        }
    }

    private fun handleIncomingTyping(event: DirectTypingEvent) {
        val selfId = supabaseRepo.currentUserId ?: return
        if (event.senderId == selfId) return
        typingClearJobs.remove(event.senderId)?.cancel()
        if (event.typing) {
            val activity = if (event.activity.equals("recording", ignoreCase = true)) {
                PeerActivity.RECORDING
            } else {
                PeerActivity.TYPING
            }
            _uiState.update { state ->
                state.copy(peerActivities = state.peerActivities + (event.senderId to activity))
            }
            typingClearJobs[event.senderId] = viewModelScope.launch {
                delay(3_500L)
                _uiState.update { state ->
                    state.copy(peerActivities = state.peerActivities - event.senderId)
                }
                typingClearJobs.remove(event.senderId)
            }
        } else {
            _uiState.update { state ->
                state.copy(peerActivities = state.peerActivities - event.senderId)
            }
        }
    }

    private fun handleIncomingAvatar(update: DirectAvatarUpdate) {
        viewModelScope.launch {
            persistIncomingAvatar(update)
        }
    }

    private suspend fun persistIncomingAvatar(update: DirectAvatarUpdate) {
        val selfId = currentAccountScope() ?: return
        if (update.senderId.isBlank() || update.senderId == selfId) return
        val normalized = ScreenLinkProtocol.normalizeAvatar(update.avatar)
        if (normalized.startsWith("data:image/", ignoreCase = true)) {
            localPeerAvatars[update.senderId] = normalized
        } else {
            localPeerAvatars.remove(update.senderId)
        }
        val convId = AccountScopePolicy.scopedConversationId(selfId, update.senderId)
        val convs = withContext(Dispatchers.IO) {
            localDb.updateConversationAvatar(selfId, convId, normalized)
            localDb.listConversations(selfId)
        }
        if (currentAccountScope() != selfId) return
        withContext(Dispatchers.Main) {
            _uiState.update { state ->
                state.copy(
                    conversations = convs,
                    friendsState = state.friendsState.copy(
                        friends = state.friendsState.friends.map { friend ->
                            if (friend.profile.id == update.senderId) {
                                friend.copy(profile = friend.profile.copy(avatar = normalized))
                            } else {
                                friend
                            }
                        }
                    )
                )
            }
        }
    }

    private fun handleIncomingAvatarRequest(req: DirectAvatarRequest) {
        val selfId = supabaseRepo.currentUserId ?: return
        if (req.senderId.isBlank() || req.senderId == selfId) return
        val ownAvatar = _uiState.value.profile.avatar
        if (!ownAvatar.startsWith("data:image/", ignoreCase = true)) return
        viewModelScope.launch {
            val token = supabaseRepo.currentAccessToken()
            dmClient.sendAvatarBroadcast(
                recipientId = req.senderId,
                senderId = selfId,
                avatar = ownAvatar,
                accessToken = token
            )
        }
    }

    private fun broadcastOwnAvatarToFriends(avatar: String) {
        val selfId = supabaseRepo.currentUserId ?: return
        val friends = _uiState.value.friendsState.friends
        if (friends.isEmpty()) return
        val updatedAt = System.currentTimeMillis()
        val isCustom = avatar.startsWith("data:image/", ignoreCase = true)
        viewModelScope.launch {
            val token = supabaseRepo.currentAccessToken()
            val avatarMessageId = "avatar-$selfId-$updatedAt"
            for (friend in friends) {
                if (isCustom && friend.online) {
                    avatarBroadcastedToPeers.add(friend.profile.id)
                }
                val avatarPayload = RealtimeDmClient.buildAvatarPayload(
                    recipientId = friend.profile.id,
                    senderId = selfId,
                    avatar = avatar,
                    updatedAt = updatedAt
                )
                if (!token.isNullOrBlank()) {
                    launch(Dispatchers.IO) {
                        dmClient.sendAvatarBroadcast(
                            recipientId = friend.profile.id,
                            senderId = selfId,
                            avatar = avatar,
                            updatedAt = updatedAt,
                            accessToken = token
                        )
                    }
                }
                launch(Dispatchers.IO) {
                    enqueueE2eeEnvelope(
                        recipientId = friend.profile.id,
                        messageId = avatarMessageId,
                        kind = RealtimeDmClient.EVENT_DM_AVATAR,
                        payload = avatarPayload
                    )
                }
            }
        }
    }

    fun updateProfilePhoto(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                encodeProfilePhotoDataUrl(uri)
            }
            val dataUrl = result.getOrElse { err ->
                showStatusNotice(err.message ?: "Não foi possível carregar a foto.")
                return@launch
            }
            val current = _uiState.value.profile
            val updated = current.copy(avatar = dataUrl)
            preferences.saveProfile(updated)
            _uiState.update { it.copy(profile = updated) }
            val selfId = _uiState.value.selfId
            if (selfId.isNotBlank()) {
                participantsMap[selfId]?.let { participant ->
                    participantsMap[selfId] = participant.copy(avatar = updated.avatar)
                    publishParticipants()
                }
                sendSelfMediaState()
            }
            avatarBroadcastedToPeers.clear()
            if (supabaseRepo.isSignedIn) {
                broadcastOwnAvatarToFriends(dataUrl)
            }
            showStatusNotice("Foto de perfil atualizada")
        }
    }

    fun removeProfilePhoto() {
        val current = _uiState.value.profile
        val updated = current.copy(avatar = "orbit")
        preferences.saveProfile(updated)
        _uiState.update { it.copy(profile = updated) }
        val selfId = _uiState.value.selfId
        if (selfId.isNotBlank()) {
            participantsMap[selfId]?.let { participant ->
                participantsMap[selfId] = participant.copy(avatar = "orbit")
                publishParticipants()
            }
            sendSelfMediaState()
        }
        avatarBroadcastedToPeers.clear()
        if (supabaseRepo.isSignedIn) {
            broadcastOwnAvatarToFriends("orbit")
        }
        showStatusNotice("Foto de perfil removida")
    }

    private fun encodeProfilePhotoDataUrl(uri: Uri): Result<String> = runCatching {
        val resolver = appContext.contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, boundsOpts)
        }
        val srcW = boundsOpts.outWidth.coerceAtLeast(1)
        val srcH = boundsOpts.outHeight.coerceAtLeast(1)
        var sampleSize = 1
        while (min(srcW / sampleSize, srcH / sampleSize) > PROFILE_PHOTO_DIM * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOpts)
        } ?: throw IllegalStateException("Não foi possível ler a imagem selecionada.")

        val rotated = rotateBitmapIfNeeded(uri, decoded)
        val side = min(rotated.width, rotated.height).coerceAtLeast(1)
        val cropX = ((rotated.width - side) / 2).coerceAtLeast(0)
        val cropY = ((rotated.height - side) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(rotated, cropX, cropY, side, side)
        val square = if (side != PROFILE_PHOTO_DIM) {
            Bitmap.createScaledBitmap(cropped, PROFILE_PHOTO_DIM, PROFILE_PHOTO_DIM, true)
        } else {
            cropped
        }

        val out = ByteArrayOutputStream()
        square.compress(Bitmap.CompressFormat.JPEG, PROFILE_PHOTO_QUALITY, out)
        var bytes = out.toByteArray()
        if (bytes.size > PROFILE_PHOTO_MAX_BYTES) {
            out.reset()
            square.compress(Bitmap.CompressFormat.JPEG, PROFILE_PHOTO_FALLBACK_QUALITY, out)
            bytes = out.toByteArray()
        }
        if (bytes.size > PROFILE_PHOTO_MAX_BYTES) {
            out.reset()
            square.compress(Bitmap.CompressFormat.JPEG, 50, out)
            bytes = out.toByteArray()
        }

        if (square !== cropped) square.recycle()
        if (cropped !== rotated) cropped.recycle()
        if (rotated !== decoded) rotated.recycle()
        decoded.recycle()

        val dataUrl = "data:image/jpeg;base64,${Base64.getEncoder().encodeToString(bytes)}"
        if (dataUrl.length > ScreenLinkProtocol.MAX_AVATAR_DATA_URL_LENGTH) {
            throw IllegalArgumentException("Foto muito grande. Escolha outra imagem.")
        }
        dataUrl
    }

    private fun prepareMediaFromUri(selected: Uri): Result<PreparedMedia> = runCatching {
        val original = selected.fragment == "sl-original"
        val uri = if (original) selected.buildUpon().fragment(null).build() else selected
        if (uri.scheme == "file" && uri.lastPathSegment?.endsWith(".webp") == true) {
            val file = File(checkNotNull(uri.path)).canonicalFile
            val directory = stickerDirectory(appContext, checkNotNull(currentAccountScope()))
            require(file.parentFile == directory.canonicalFile)
            val bytes = file.readBytes()
            val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            val thumb = Bitmap.createScaledBitmap(bitmap, 96, 96, true)
            val encoded = ByteArrayOutputStream()
            thumb.compress(Bitmap.CompressFormat.PNG, 100, encoded)
            val preview = "data:image/png;base64," + Base64.getEncoder().encodeToString(encoded.toByteArray())
            return@runCatching PreparedMedia(MediaKind.IMAGE, "image/webp", STICKER_NAME, bytes,
                STICKER_SIZE, STICKER_SIZE, 0L, preview)
        }
        val resolver = appContext.contentResolver
        val rawMime = resolver.getType(uri).orEmpty().lowercase()
        val displayName = resolveDisplayName(uri)
        val isVideo = rawMime.startsWith("video/") ||
            displayName.endsWith(".mp4", ignoreCase = true) ||
            displayName.endsWith(".mov", ignoreCase = true) ||
            displayName.endsWith(".webm", ignoreCase = true)

        if (isVideo) {
            val outMime = rawMime.ifBlank { "video/mp4" }
            val out = ByteArrayOutputStream()
            resolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_VIDEO_BYTES) {
                        throw IllegalArgumentException("Vídeo muito grande (máx. 12 MB)")
                    }
                    out.write(buf, 0, read)
                }
            } ?: throw IllegalStateException("Não foi possível ler o vídeo selecionado.")
            val bytes = out.toByteArray()

            var durationMs = 0L
            var width = 0
            var height = 0
            var thumbBase64: String? = null
            val retriever = MediaMetadataRetriever()
            try {
                runCatching {
                    retriever.setDataSource(appContext, uri)
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
                    if (rotation == 90 || rotation == 270) width = height.also { height = width }
                    val frame = retriever.getFrameAtTime(0L)
                    if (frame != null) {
                        val thumb = scaleDownBitmap(frame, THUMB_MAX_DIM)
                        thumbBase64 = encodeBitmapThumbDataUrl(thumb)
                        if (thumb !== frame) thumb.recycle()
                        frame.recycle()
                    }
                }
            } finally {
                runCatching { retriever.release() }
            }

            PreparedMedia(
                kind = MediaKind.VIDEO,
                mime = outMime,
                name = displayName.ifBlank { "video.mp4" },
                bytes = bytes,
                width = width,
                height = height,
                durationMs = durationMs,
                thumbBase64 = thumbBase64
            )
        } else {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, boundsOpts)
            }
            val srcW = boundsOpts.outWidth.coerceAtLeast(1)
            val srcH = boundsOpts.outHeight.coerceAtLeast(1)
            var sampleSize = 1
            while ((srcW / sampleSize) > IMAGE_MAX_DIM * 2 || (srcH / sampleSize) > IMAGE_MAX_DIM * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOpts)
            } ?: throw IllegalStateException("Não foi possível ler a imagem selecionada.")

            val rotated = rotateBitmapIfNeeded(uri, decoded)
            val scaled = scaleDownBitmap(rotated, IMAGE_MAX_DIM)
            val keep = original && rawMime in setOf("image/jpeg", "image/png", "image/webp")
            val swapped = rotated.width == decoded.height && rotated.height == decoded.width && decoded.width != decoded.height
            val outWidth = if (keep) (if (swapped) srcH else srcW) else scaled.width
            val outHeight = if (keep) (if (swapped) srcW else srcH) else scaled.height

            val photoBytes = if (keep) {
                checkNotNull(resolver.openInputStream(uri)).use { input ->
                    val bytes = ByteArrayOutputStream()
                    val buffer = ByteArray(16384)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        require(bytes.size() + read <= MAX_VIDEO_BYTES) { "Foto acima de 12 MB. Selecione qualidade reduzida." }
                        bytes.write(buffer, 0, read)
                    }
                    bytes.toByteArray()
                }
            } else ByteArrayOutputStream().use {
                check(scaled.compress(Bitmap.CompressFormat.JPEG, IMAGE_JPEG_QUALITY, it))
                it.toByteArray()
            }

            val thumb = scaleDownBitmap(scaled, THUMB_MAX_DIM)
            val thumbDataUrl = encodeBitmapThumbDataUrl(thumb)

            if (thumb !== scaled) thumb.recycle()
            if (scaled !== rotated) scaled.recycle()
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()

            PreparedMedia(
                kind = MediaKind.IMAGE,
                mime = if (keep) rawMime else "image/jpeg",
                name = if (keep) displayName else displayName.ifBlank { "foto.jpg" }.substringBeforeLast('.') + ".jpg",
                bytes = photoBytes,
                width = outWidth,
                height = outHeight,
                durationMs = 0L,
                thumbBase64 = thumbDataUrl
            )
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else ""
            }.orEmpty()
        }.getOrDefault("")
    }

    private fun rotateBitmapIfNeeded(uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleDownBitmap(source: Bitmap, maxDim: Int): Bitmap {
        val w = source.width
        val h = source.height
        val longest = max(w, h)
        if (longest <= maxDim || longest <= 0) return source
        val ratio = maxDim.toFloat() / longest.toFloat()
        val targetW = (w * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (h * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    private fun encodeBitmapThumbDataUrl(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, THUMB_JPEG_QUALITY, out)
        val b64 = Base64.getEncoder().encodeToString(out.toByteArray())
        return "data:image/jpeg;base64,$b64"
    }

    private fun handleDmAck(ack: DirectMessageAck) {
        val ownerId = currentAccountScope() ?: return
        if (ack.recipientId != ownerId || ack.senderId.isBlank() || ack.senderId == ownerId) return
        val convId = AccountScopePolicy.scopedConversationId(ownerId, ack.senderId)
        val read = ack.readIds.isNotEmpty()
        val ids = if (read) ack.readIds.toSet() else setOf(ack.messageId)
        val target = if (read) ChatDelivery.READ else ChatDelivery.DELIVERED
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (read) localDb.applyReadReceipt(ownerId, convId, ack.readIds)
                else localDb.updateMessageDelivery(ownerId, ack.messageId, target)
            }
            if (currentAccountScope() != ownerId) return@launch
            _uiState.update { state ->
                if (state.activeDmConversationId == convId) {
                    state.copy(
                        activeDmMessages = state.activeDmMessages.map { msg ->
                            if (msg.senderId == ownerId && msg.id in ids) {
                                msg.copy(delivery = DirectMessageDeliveryPolicy.resolveNextDelivery(msg.delivery, target))
                            } else msg
                        }
                    )
                } else {
                    state
                }
            }
        }
    }

    suspend fun reportVisibleMessages(owner: String, peer: String, ids: List<String>): Boolean {
        val state = _uiState.value
        if (owner != currentAccountScope() || !directReadVisibility.foreground || state.settingsOpen ||
            state.mode != RoomMode.LANDING || state.activeDmConversationId != AccountScopePolicy.scopedConversationId(owner, peer)
        ) return false
        val visible = state.activeDmMessages.filter { it.id in ids && it.senderId == peer && !it.system }.map { it.id }.take(64)
        if (visible.isEmpty()) return false
        return dmClient.sendAck(peer, visible.first(), owner, supabaseRepo.currentAccessToken(), visible)
    }

    fun toggleMuteConversation(conversationId: String) {
        if (conversationId.isBlank()) return
        val current = _uiState.value.mutedConversationIds
        val nowMuted = conversationId !in current
        val updated = if (nowMuted) current + conversationId else current - conversationId
        if (nowMuted) {
            socialAlerts.clearMessage(conversationId)
            val owner = currentAccountScope()
            if (owner != null) _uiState.value.friendsState.incomingInvites
                .filter { AccountScopePolicy.scopedConversationId(owner, it.senderId) == conversationId }
                .forEach { socialAlerts.clearInvite(it.id) }
        }
        preferences.saveMutedConversations(updated)
        _uiState.update { it.copy(mutedConversationIds = updated) }
        showStatusNotice(if (nowMuted) "Conversa silenciada." else "Som ativado.")
    }

    fun clearDirectConversation(conversationId: String) {
        val ownerId = currentAccountScope() ?: return
        viewModelScope.launch {
            val shouldRefreshStats = _uiState.value.settingsOpen
            val (convs, stats) = withContext(Dispatchers.IO) {
                localDb.clearConversation(ownerId, conversationId)
                val updatedConvs = localDb.listConversations(ownerId)
                val updatedStats = if (shouldRefreshStats) localDb.getStorageStats(ownerId) else null
                updatedConvs to updatedStats
            }
            if (currentAccountScope() != ownerId) return@launch
            if (_uiState.value.activeDmConversationId == conversationId) {
                resetDirectHistoryState()
            }
            _uiState.update { state ->
                val clearedActive = state.activeDmConversationId == conversationId
                state.copy(
                    conversations = convs,
                    storageStats = stats ?: state.storageStats,
                    activeDmMessages = if (clearedActive) emptyList() else state.activeDmMessages,
                    directHasOlderMessages = if (clearedActive) false else state.directHasOlderMessages,
                    directLoadingOlderMessages = if (clearedActive) false else state.directLoadingOlderMessages,
                    directHasNewerMessages = if (clearedActive) false else state.directHasNewerMessages,
                    directSearchResults = if (clearedActive) emptyList() else state.directSearchResults,
                    directSearchTotalMatches = if (clearedActive) 0 else state.directSearchTotalMatches,
                    directSearchHasMore = if (clearedActive) false else state.directSearchHasMore,
                    directSearchLoading = if (clearedActive) false else state.directSearchLoading
                )
            }
            if (shouldRefreshStats) {
                showStatusNotice("Conversa limpa localmente.")
            }
        }
    }

    fun openSettings() {
        _uiState.update { it.copy(settingsOpen = true) }
        refreshStorageStats()
    }

    fun closeSettings() {
        _uiState.update { it.copy(settingsOpen = false) }
    }

    fun refreshStorageStats() {
        val ownerId = currentAccountScope().orEmpty()
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) { localDb.getStorageStats(ownerId) }
            if (currentAccountScope().orEmpty() != ownerId) return@launch
            _uiState.update { it.copy(storageStats = stats) }
        }
    }

    fun showStatusNotice(message: String) {
        if (message.isBlank()) return
        noticeJob?.cancel()
        _uiState.update { it.copy(statusNotice = message) }
        noticeJob = viewModelScope.launch {
            delay(3_200L)
            _uiState.update { if (it.statusNotice == message) it.copy(statusNotice = "") else it }
        }
    }

    fun clearConversationMedia(conversationId: String) {
        val ownerId = currentAccountScope() ?: return
        viewModelScope.launch {
            val (result, convs, stats) = withContext(Dispatchers.IO) {
                val pair = localDb.clearConversationMedia(ownerId, conversationId)
                val updatedConvs = localDb.listConversations(ownerId)
                val updatedStats = localDb.getStorageStats(ownerId)
                Triple(pair, updatedConvs, updatedStats)
            }
            if (currentAccountScope() != ownerId) return@launch
            _uiState.update { state ->
                state.copy(
                    conversations = convs,
                    storageStats = stats,
                    activeDmMessages = if (state.activeDmConversationId == conversationId) {
                        state.activeDmMessages.map { msg ->
                            val media = msg.media
                            if (media != null) {
                                msg.copy(media = media.copy(localPath = null, status = MediaStatus.MISSING, size = 0L))
                            } else {
                                msg
                            }
                        }
                    } else {
                        state.activeDmMessages
                    }
                )
            }
            val (removed, freed) = result
            val message = if (removed > 0) {
                val noun = if (removed == 1) "mídia removida" else "mídias removidas"
                "$removed $noun (${formatStorageBytes(freed)} liberados)"
            } else {
                "Nenhuma mídia local nesta conversa."
            }
            showStatusNotice(message)
        }
    }

    fun clearAllLocalMedia() {
        val ownerId = currentAccountScope() ?: return
        viewModelScope.launch {
            val (result, convs, stats) = withContext(Dispatchers.IO) {
                val pair = localDb.clearAllMedia(ownerId)
                val updatedConvs = localDb.listConversations(ownerId)
                val updatedStats = localDb.getStorageStats(ownerId)
                Triple(pair, updatedConvs, updatedStats)
            }
            if (currentAccountScope() != ownerId) return@launch
            _uiState.update { state ->
                state.copy(
                    conversations = convs,
                    storageStats = stats,
                    activeDmMessages = state.activeDmMessages.map { msg ->
                        val media = msg.media
                        if (media != null) {
                            msg.copy(media = media.copy(localPath = null, status = MediaStatus.MISSING, size = 0L))
                        } else {
                            msg
                        }
                    }
                )
            }
            val (removed, freed) = result
            val message = if (removed > 0) {
                val noun = if (removed == 1) "mídia removida" else "mídias removidas"
                "$removed $noun (${formatStorageBytes(freed)} liberados)"
            } else {
                "Nenhuma mídia local para remover."
            }
            showStatusNotice(message)
        }
    }

    fun clearAllLocalData() {
        val ownerId = currentAccountScope() ?: return
        roomChatHistoryRevision++
        viewModelScope.launch {
            incomingMediaBuffers.clear()
            mediaMetaById.clear()
            mediaRequestTimeoutJobs.values.forEach { it.cancel() }
            mediaRequestTimeoutJobs.clear()
            mediaRequestConversationIds.clear()
            roomChatTimeoutJobs.values.forEach { it.cancel() }
            roomChatTimeoutJobs.clear()
            roomChatTracker.clear()
            val acceptedRoomWrites = roomChatWriteJobs.values.toList()
            acceptedRoomWrites.forEach { it.join() }
            val (convs, stats) = withContext(Dispatchers.IO) {
                localDb.clearAllLocalData(ownerId)
                localDb.listConversations(ownerId) to localDb.getStorageStats(ownerId)
            }
            if (currentAccountScope() != ownerId) return@launch
            resetDirectHistoryState()
            _uiState.update { state ->
                state.copy(
                    conversations = convs,
                    chatMessages = emptyList(),
                    locallyAuthoredRoomMessageIds = emptySet(),
                    unreadMessages = 0,
                    storageStats = stats,
                    activeDmConversationId = null,
                    activeDmMessages = emptyList(),
                    directHasOlderMessages = false,
                    directLoadingOlderMessages = false,
                    directHasNewerMessages = false,
                    directSearchResults = emptyList(),
                    directSearchTotalMatches = 0,
                    directSearchHasMore = false,
                    directSearchLoading = false,
                    mediaTransferProgress = emptyMap()
                )
            }
            showStatusNotice("Todos os dados locais desta conta foram apagados.")
        }
    }

    fun vacuumLocalDatabase() {
        val ownerId = currentAccountScope().orEmpty()
        viewModelScope.launch {
            val (freed, stats) = withContext(Dispatchers.IO) {
                val beforeBytes = localDb.getStorageStats(ownerId).dbBytes
                localDb.vacuumDatabase()
                val afterStats = localDb.getStorageStats(ownerId)
                (beforeBytes - afterStats.dbBytes).coerceAtLeast(0L) to afterStats
            }
            if (currentAccountScope().orEmpty() != ownerId) return@launch
            _uiState.update { it.copy(storageStats = stats) }
            val notice = if (freed > 0L) {
                "Banco compactado (${formatStorageBytes(freed)} liberados)"
            } else {
                "Banco de dados já está otimizado."
            }
            showStatusNotice(notice)
        }
    }

    fun exportMediaToPublicFolderAsync() {
        viewModelScope.launch {
            exportMediaToPublicFolder()
        }
    }

    suspend fun exportMediaToPublicFolder(): Int {
        val ownerId = currentAccountScope() ?: return 0
        val report = withContext(Dispatchers.IO) {
            val files = localDb.listLocalMediaFiles(ownerId)
            val resolver = appContext.contentResolver
            GalleryMediaExportCoordinator.runExport(
                items = files,
                apiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            ) { (file, mime, displayName) ->
                val isVideo = mime.startsWith("video/", ignoreCase = true)
                val isAudio = mime.startsWith("audio/", ignoreCase = true)
                val collection = when {
                    isVideo -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    isAudio -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    else -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                }
                val relativePath = when {
                    isVideo -> "${Environment.DIRECTORY_MOVIES}/ScreenLink"
                    isAudio -> "${Environment.DIRECTORY_MUSIC}/ScreenLink"
                    else -> "${Environment.DIRECTORY_PICTURES}/ScreenLink"
                }

                val exists = runCatching {
                    resolver.query(
                        collection,
                        arrayOf(MediaStore.MediaColumns._ID),
                        "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                        arrayOf(displayName, "$relativePath/"),
                        null
                    )?.use { cursor -> cursor.moveToFirst() } ?: false
                }.getOrDefault(false)

                if (exists) {
                    return@runExport GalleryExportItemOutcome.ALREADY_EXISTS
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val insertedUri = runCatching { resolver.insert(collection, values) }.getOrNull()
                    ?: return@runExport GalleryExportItemOutcome.FAILED

                val copied = runCatching {
                    resolver.openOutputStream(insertedUri)?.use { output ->
                        file.inputStream().use { input -> input.copyTo(output) }
                    } ?: error("OutputStream unavailable")
                    val finalize = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(insertedUri, finalize, null, null)
                    true
                }.getOrDefault(false)

                if (copied) {
                    GalleryExportItemOutcome.EXPORTED
                } else {
                    runCatching { resolver.delete(insertedUri, null, null) }
                    GalleryExportItemOutcome.FAILED
                }
            }
        }

        showStatusNotice(GalleryMediaExportCoordinator.formatNotice(report))
        return report.exported
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    fun onAppForeground() {
        failExpiredRoomConnection()
        if (!supabaseRepo.isSignedIn) return
        val uid = supabaseRepo.currentUserId
        if (!uid.isNullOrBlank()) {
            dmClient.connect(uid)
        }
        viewModelScope.launch {
            val device = ensureLocalE2eeDevice()
            supabaseRepo.registerE2eeDevice(device.deviceId, device.publicKeySpki)
            drainPendingRelayQueue()
            supabaseRepo.touchHeartbeat()
            refreshFriendsNow()
        }
    }

    private fun ensureLocalE2eeDevice(): LocalE2eeDevice {
        val loaded = preferences.loadOrCreateE2eeDevice()
        localE2eeDevice = loaded
        return loaded
    }

    private suspend fun enqueueE2eeEnvelope(
        recipientId: String,
        messageId: String,
        kind: String,
        payload: JsonObject,
        expectedOwnerId: String? = null
    ): Boolean {
        val selfId = supabaseRepo.currentUserId ?: return false
        if (expectedOwnerId != null && selfId != expectedOwnerId) return false
        if (recipientId.isBlank() || messageId.isBlank()) return false
        val devices = supabaseRepo.fetchRecipientE2eeDevices(recipientId)
        if (devices.isEmpty() || (expectedOwnerId != null && supabaseRepo.currentUserId != expectedOwnerId)) return false
        val plaintextJson = buildJsonObject {
            put("kind", kind)
            put("payload", payload)
        }.toString()
        val rows = devices.mapNotNull { device ->
            runCatching {
                val env = E2eeCrypto.encryptEnvelope(
                    senderId = selfId,
                    recipientId = recipientId,
                    recipientDeviceId = device.deviceId,
                    recipientPublicKeySpki = device.publicKeySpki,
                    messageId = messageId,
                    plaintextJson = plaintextJson
                )
                buildJsonObject {
                    put("sender_id", selfId)
                    put("recipient_id", recipientId)
                    put("recipient_device_id", device.deviceId)
                    put("message_id", messageId)
                    put("epk_spki", env.epkSpki)
                    put("iv_b64", env.ivB64)
                    put("ciphertext_b64", env.ciphertextB64)
                }
            }.getOrNull()
        }
        if (rows.isEmpty() || (expectedOwnerId != null && supabaseRepo.currentUserId != expectedOwnerId)) return false
        return supabaseRepo.enqueueEncryptedRelayRows(rows)
    }

    private suspend fun drainPendingRelayQueue() {
        val selfId = supabaseRepo.currentUserId ?: return
        if (!drainingRelay.compareAndSet(false, true)) return
        try {
            val device = ensureLocalE2eeDevice()
            val rows = supabaseRepo.fetchPendingRelayRows(device.deviceId)
            if (rows.isEmpty()) return

            val processedIds = ArrayList<String>(rows.size)
            for (row in rows) {
                if (row.recipientId != selfId || row.recipientDeviceId != device.deviceId) {
                    continue
                }
                val plaintext = E2eeCrypto.decryptEnvelope(
                    senderId = row.senderId,
                    recipientId = row.recipientId,
                    recipientDeviceId = row.recipientDeviceId,
                    messageId = row.messageId,
                    epkSpki = row.epkSpki,
                    ivB64 = row.ivB64,
                    ciphertextB64 = row.ciphertextB64,
                    privateKeyPkcs8 = device.privateKeyPkcs8
                )
                if (plaintext.isNullOrBlank()) {
                    processedIds.add(row.id)
                    continue
                }

                val envelope = runCatching { e2eeJson.parseToJsonElement(plaintext).jsonObject }.getOrNull()
                val kind = (envelope?.get("kind") as? JsonPrimitive)?.contentOrNull
                val payload = runCatching { envelope?.get("payload")?.jsonObject }.getOrNull()
                if (kind == null || payload == null) {
                    processedIds.add(row.id)
                    continue
                }

                when (val parsed = RealtimeDmClient.parseEventPayload(kind, payload)) {
                    is ParsedBroadcastEvent.Dm -> {
                        if (parsed.message.senderId == row.senderId) {
                            persistIncomingDm(parsed.message)
                        }
                        processedIds.add(row.id)
                    }

                    is ParsedBroadcastEvent.React -> {
                        if (parsed.reaction.senderId == row.senderId) {
                            persistIncomingReaction(parsed.reaction)
                        }
                        processedIds.add(row.id)
                    }

                    is ParsedBroadcastEvent.Avatar -> {
                        if (parsed.update.senderId == row.senderId) {
                            persistIncomingAvatar(parsed.update)
                        }
                        processedIds.add(row.id)
                    }

                    else -> processedIds.add(row.id)
                }
            }
            if (processedIds.isNotEmpty()) {
                supabaseRepo.deleteRelayRowsByIds(processedIds)
            }
        } finally {
            drainingRelay.set(false)
        }
    }

    private fun bootstrapSignedInSocial() {
        val initialUserId = supabaseRepo.currentUserId?.trim()?.takeIf { it.isNotBlank() }
        if (AccountScopePolicy.shouldResetAccountSession(lastActiveAccountScope, initialUserId)) {
            resetAccountScopedUiState(initialUserId)
        }
        initialUserId?.let { dmClient.connect(it) }
        reloadConversations()
        viewModelScope.launch {
            val local = _uiState.value.profile
            val cloud = supabaseRepo.ensureOwnProfile(
                displayName = local.name,
                avatar = local.avatar,
                statusText = local.status
            )
            if (cloud != null) {
                if (AccountScopePolicy.shouldResetAccountSession(lastActiveAccountScope, cloud.id)) {
                    resetAccountScopedUiState(cloud.id)
                    reloadConversations()
                }
                dmClient.connect(cloud.id)
                val resolvedAvatar = if (local.avatar.startsWith("data:image/", ignoreCase = true)) {
                    local.avatar
                } else {
                    ScreenLinkProtocol.normalizeAvatar(cloud.avatar)
                }
                val synced = RoomProfile(
                    name = ScreenLinkProtocol.normalizeName(cloud.displayName),
                    avatar = resolvedAvatar,
                    status = ScreenLinkProtocol.normalizeStatus(cloud.statusText),
                    device = "mobile"
                )
                preferences.saveProfile(synced)
                _uiState.update { state ->
                    state.copy(
                        profile = synced,
                        friendsState = state.friendsState.copy(signedIn = true, ownProfile = cloud)
                    )
                }
            }
            val device = ensureLocalE2eeDevice()
            supabaseRepo.registerE2eeDevice(device.deviceId, device.publicKeySpki)
            drainPendingRelayQueue()
            supabaseRepo.touchHeartbeat()
            refreshFriendsNow()
            startFriendsPolling()
        }
    }

    private fun startFriendsPolling() {
        friendsPollingJob?.cancel()
        friendsPollingJob = viewModelScope.launch {
            var tick = 0
            while (supabaseRepo.isSignedIn) {
                delay(4_000L)
                if (!supabaseRepo.isSignedIn) break
                tick += 1
                if (tick % 6 == 0) {
                    drainPendingRelayQueue()
                }
                if (tick % 11 == 0) {
                    supabaseRepo.touchHeartbeat()
                }
                refreshFriendsNow()
            }
        }
    }

    private suspend fun refreshFriendsNow() {
        val ownerId = currentAccountScope() ?: return
        val epoch = inviteAccountEpoch
        val snap = supabaseRepo.fetchFriendsSnapshot() ?: return
        if (!isInviteAccountCurrent(ownerId, epoch)) return
        val inviteIds = snap.incomingInvites.mapTo(mutableSetOf()) { it.id }
        socialAlerts.retainInvites(inviteIds - answeredRoomInviteIds)
        for (inv in snap.incomingInvites) {
            if (!seenIncomingInviteIds.add(inv.id)) continue
            val state = _uiState.value
            val ttl = SocialAlertPolicy.inviteAlertLifetime(inv.createdAtMs, inv.expiresAtMs,
                System.currentTimeMillis(), alertSessionStartedMs)
            val peerConv = AccountScopePolicy.scopedConversationId(ownerId, inv.senderId)
            val route = SocialAlertPolicy.route(ttl > 0 && inv.id !in answeredRoomInviteIds &&
                inv.senderId != ownerId && lastActiveAccountScope == ownerId,
                peerConv in state.mutedConversationIds, directReadVisibility.foreground,
                alreadyReading = false, optedIn = socialAlerts.optedIn)
            when (route) {
                AlertRoute.IN_APP_SOUND -> if (socialAlerts.mayPlayInsideApp(true)) playCue(CallSoundCue.INCOMING_INVITE)
                AlertRoute.SYSTEM -> socialAlerts.postInvite(inv.id, ttl,
                    state.audioSettings.interfaceSoundsEnabled && state.audioSettings.outputVolume > 0)
                AlertRoute.NONE -> Unit
            }
        }
        val syncedConversations = withContext(Dispatchers.IO) {
            localDb.syncFriendConversationMetadata(ownerId, snap.friends)
            localDb.listConversations(ownerId)
        }
        if (!isInviteAccountCurrent(ownerId, epoch)) return
        for (conv in syncedConversations) {
            val peerId = conv.peerUserId ?: continue
            if (conv.avatar.startsWith("data:image/", ignoreCase = true)) {
                localPeerAvatars[peerId] = conv.avatar
            }
        }
        val mergedFriends = snap.friends.map(::mergePeerAvatar)
        _uiState.update { state ->
            state.copy(
                conversations = syncedConversations,
                friendsState = state.friendsState.copy(
                    signedIn = supabaseRepo.isSignedIn,
                    friends = mergedFriends,
                    incomingRequests = snap.incomingRequests,
                    outgoingRequests = snap.outgoingRequests,
                    incomingInvites = snap.incomingInvites.filterNot { it.id in answeredRoomInviteIds }
                )
            )
        }
        val selfId = supabaseRepo.currentUserId
        if (!selfId.isNullOrBlank()) {
            val onlineIds = mergedFriends.filter { it.online }.map { it.profile.id }.toSet()
            avatarBroadcastedToPeers.retainAll(onlineIds)
            avatarRequestedPeers.retainAll(onlineIds)
            val ownAvatar = _uiState.value.profile.avatar
            val hasOwnPhoto = ownAvatar.startsWith("data:image/", ignoreCase = true)
            val peersToSendAvatar = if (hasOwnPhoto) {
                onlineIds.filter { avatarBroadcastedToPeers.add(it) }
            } else {
                emptyList()
            }
            val peersToRequestAvatar = mergedFriends.filter { friend ->
                friend.online &&
                    !friend.profile.avatar.startsWith("data:image/", ignoreCase = true) &&
                    avatarRequestedPeers.add(friend.profile.id)
            }.map { it.profile.id }
            if (peersToSendAvatar.isNotEmpty() || peersToRequestAvatar.isNotEmpty()) {
                val token = supabaseRepo.currentAccessToken()
                if (!token.isNullOrBlank()) {
                    for (peerId in peersToSendAvatar) {
                        dmClient.sendAvatarBroadcast(
                            recipientId = peerId,
                            senderId = selfId,
                            avatar = ownAvatar,
                            accessToken = token
                        )
                    }
                    for (peerId in peersToRequestAvatar) {
                        dmClient.sendAvatarRequest(
                            recipientId = peerId,
                            senderId = selfId,
                            accessToken = token
                        )
                    }
                }
            }
        }
    }

    fun clearAuthMessages() {
        _uiState.update { state ->
            state.copy(
                friendsState = state.friendsState.copy(authError = "", authNotice = "")
            )
        }
    }

    fun signInAccount(email: String, password: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(friendsState = it.friendsState.copy(authBusy = true, authError = "", authNotice = "")) }
            val result = supabaseRepo.signIn(email, password)
            _uiState.update { state ->
                state.copy(
                    friendsState = state.friendsState.copy(
                        authBusy = false,
                        signedIn = result.signedIn,
                        authError = result.error.orEmpty()
                    )
                )
            }
            if (result.signedIn) bootstrapSignedInSocial()
        }
    }

    fun signUpAccount(email: String, password: String, username: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(friendsState = it.friendsState.copy(authBusy = true, authError = "", authNotice = "")) }
            val local = _uiState.value.profile
            val result = supabaseRepo.signUp(
                email = email,
                password = password,
                username = username,
                displayName = if (local.name != "Você") local.name else username,
                avatar = local.avatar,
                statusText = local.status
            )
            _uiState.update { state ->
                state.copy(
                    friendsState = state.friendsState.copy(
                        authBusy = false,
                        signedIn = result.signedIn,
                        authError = result.error.orEmpty(),
                        authNotice = if (result.needsEmailConfirmation) {
                            "Conta criada! Confirme seu e-mail para entrar."
                        } else ""
                    )
                )
            }
            if (result.signedIn) bootstrapSignedInSocial()
        }
    }

    fun signOutAccount() {
        friendsPollingJob?.cancel()
        friendsPollingJob = null
        dmClient.disconnect()
        resetAccountScopedUiState(null)
        _uiState.update {
            it.copy(
                friendsState = FriendsUiState(signedIn = false),
                conversations = emptyList(),
                activeDmConversationId = null,
                activeDmMessages = emptyList(),
                peerActivities = emptyMap(),
                storageStats = null
            )
        }
        viewModelScope.launch {
            supabaseRepo.signOut()
            resetAccountScopedUiState(null)
            _uiState.update {
                it.copy(
                    friendsState = FriendsUiState(signedIn = false),
                    conversations = emptyList(),
                    activeDmConversationId = null,
                    activeDmMessages = emptyList(),
                    peerActivities = emptyMap(),
                    storageStats = null
                )
            }
        }
    }

    fun sendFriendRequest(rawUsername: String) {
        viewModelScope.launch {
            val res = supabaseRepo.sendFriendRequestByUsername(rawUsername)
            _uiState.update { state ->
                state.copy(
                    friendsState = state.friendsState.copy(
                        requestFeedback = res.message,
                        requestFeedbackIsError = !res.ok
                    )
                )
            }
            if (res.ok) refreshFriendsNow()
        }
    }

    fun acceptFriendRequest(friendshipId: String) {
        viewModelScope.launch {
            if (supabaseRepo.acceptFriendRequest(friendshipId)) {
                refreshFriendsNow()
            }
        }
    }

    fun removeFriendship(friendshipId: String) {
        viewModelScope.launch {
            if (supabaseRepo.removeFriendship(friendshipId)) {
                refreshFriendsNow()
            }
        }
    }

    fun inviteFriendToRoom(friendId: String) {
        val recipientId = friendId.trim().takeIf { it.isNotEmpty() } ?: return
        val accountId = currentAccountScope()?.takeIf { supabaseRepo.isSignedIn } ?: run {
            showStatusNotice("Entre na conta para convidar amigos.")
            return
        }
        val state = _uiState.value
        if (!SocialRoomInvitePolicy.canSend(state.friendsState.roomInviteSendStatus[recipientId])) return

        val activeSession = state.session
        val currentCreationGen = pendingInviteQueue.activeCreationGeneration()
        when {
            state.mode == RoomMode.CONNECTED && activeSession != null && activeSession.invite.token.isNotBlank() -> {
                setRoomInviteSendStatus(recipientId, RoomInviteSendStatus.SENDING)
                sendRoomInvite(recipientId, activeSession, accountId, activeSessionGeneration)
            }
            state.mode == RoomMode.CONNECTING && state.isOwner && currentCreationGen == activeSessionGeneration -> {
                if (pendingInviteQueue.enqueueForGeneration(activeSessionGeneration, recipientId)) {
                    setRoomInviteSendStatus(recipientId, RoomInviteSendStatus.SENDING)
                }
            }
            SocialRoomInvitePolicy.canJoin(state.mode, state.session != null) -> {
                createRoom(initialPendingFriendId = recipientId)
            }
            else -> showStatusNotice("Esta chamada ainda não pode enviar convites. Aguarde ou copie o link da sala quando estiver disponível.")
        }
    }

    private fun updateInviteState(transform: (FriendsUiState) -> FriendsUiState) {
        _uiState.update { it.copy(friendsState = transform(it.friendsState)) }
    }

    private fun setRoomInviteSendStatus(friendId: String, status: RoomInviteSendStatus?) {
        updateInviteState {
            it.copy(roomInviteSendStatus = if (status == null) {
                it.roomInviteSendStatus - friendId
            } else {
                it.roomInviteSendStatus + (friendId to status)
            })
        }
    }

    private fun markUnconfirmedOutgoingInvitesRetry() {
        updateInviteState {
            it.copy(roomInviteSendStatus = it.roomInviteSendStatus
                .filterValues { status -> status != RoomInviteSendStatus.SENT }
                .mapValues { (_, status) ->
                    if (status == RoomInviteSendStatus.SENDING) RoomInviteSendStatus.RETRY else status
                })
        }
    }

    private fun isInviteAccountCurrent(accountId: String, epoch: Long): Boolean =
        inviteAccountEpoch == epoch && supabaseRepo.isSignedIn && currentAccountScope() == accountId

    private suspend fun confirmedInviteRequest(request: suspend () -> Boolean): Boolean = try {
        request()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private fun sendRoomInvite(recipientId: String, session: ActiveSession, accountId: String, generation: Long) {
        val epoch = inviteAccountEpoch
        fun isCurrent(): Boolean {
            val state = _uiState.value
            return isInviteAccountCurrent(accountId, epoch) && activeSessionGeneration == generation &&
                state.session?.invite?.roomId == session.invite.roomId && state.mode != RoomMode.ERROR
        }
        viewModelScope.launch {
            if (!isCurrent()) return@launch
            val confirmed = confirmedInviteRequest {
                supabaseRepo.sendDirectRoomInvite(
                    recipientId = recipientId,
                    roomId = session.invite.roomId,
                    roomToken = session.invite.token,
                    joinCode = session.joinCode,
                    expectedAccountId = accountId
                )
            }
            if (!isCurrent() || _uiState.value.friendsState.roomInviteSendStatus[recipientId] != RoomInviteSendStatus.SENDING) {
                return@launch
            }
            setRoomInviteSendStatus(recipientId, SocialRoomInvitePolicy.sendResult(confirmed))
            if (!confirmed) {
                showStatusNotice("Não foi possível confirmar o envio do convite. Tente de novo.")
                return@launch
            }
            showStatusNotice("Convite enviado.")
            delay(3_500L)
            if (isCurrent() && _uiState.value.friendsState.roomInviteSendStatus[recipientId] == RoomInviteSendStatus.SENT) {
                setRoomInviteSendStatus(recipientId, null)
            }
        }
    }

    fun acceptIncomingInvite(invite: IncomingRoomInvite) {
        val accountId = currentAccountScope()?.takeIf { supabaseRepo.isSignedIn } ?: return
        val state = _uiState.value
        val friends = state.friendsState
        if (friends.incomingInvites.none { it.id == invite.id } ||
            invite.id in friends.incomingRoomInviteBusyIds || invite.id in answeredRoomInviteIds
        ) return

        if (invite.id in friends.incomingRoomInviteJoinedIds) {
            // This device already reached RoomReady for the invite. Retry only the response.
            respondToIncomingInvite(invite.id, accepted = true, accountId = accountId)
            return
        }
        if (!SocialRoomInvitePolicy.canJoin(state.mode, state.session != null)) {
            showStatusNotice("Saia da chamada atual antes de entrar pelo convite. O convite continua disponível.")
            return
        }
        if (invite.roomId.isBlank() || invite.roomToken.isBlank()) {
            updateInviteState {
                it.copy(incomingRoomInviteErrors = it.incomingRoomInviteErrors +
                    (invite.id to "Este convite está incompleto. Peça um novo convite."))
            }
            return
        }
        startSession(
            session = ActiveSession(invite = app.screenlink.android.model.RoomInvite(invite.roomId, invite.roomToken)),
            incomingSocialInviteId = invite.id
        )
    }

    fun declineIncomingInvite(invite: IncomingRoomInvite) {
        val accountId = currentAccountScope()?.takeIf { supabaseRepo.isSignedIn } ?: return
        val friends = _uiState.value.friendsState
        if (friends.incomingInvites.none { it.id == invite.id } ||
            invite.id in friends.incomingRoomInviteJoinedIds || pendingSocialInviteJoin?.inviteId == invite.id
        ) return
        respondToIncomingInvite(invite.id, accepted = false, accountId = accountId)
    }

    private fun respondToIncomingInvite(inviteId: String, accepted: Boolean, accountId: String) {
        val friends = _uiState.value.friendsState
        if (inviteId in friends.incomingRoomInviteBusyIds || inviteId in answeredRoomInviteIds) return
        if (accepted && inviteId !in friends.incomingRoomInviteJoinedIds) return
        val epoch = inviteAccountEpoch
        updateInviteState {
            it.copy(
                incomingRoomInviteBusyIds = it.incomingRoomInviteBusyIds + inviteId,
                incomingRoomInviteErrors = it.incomingRoomInviteErrors - inviteId
            )
        }
        viewModelScope.launch {
            if (!isInviteAccountCurrent(accountId, epoch)) return@launch
            val confirmed = confirmedInviteRequest {
                supabaseRepo.respondToRoomInvite(inviteId, if (accepted) "accepted" else "declined", accountId)
            }
            if (!isInviteAccountCurrent(accountId, epoch)) return@launch
            if (confirmed) {
                answeredRoomInviteIds.add(inviteId)
                socialAlerts.clearInvite(inviteId)
            }
            val message = if (accepted) {
                "Você entrou na chamada, mas a confirmação do convite falhou. Você pode confirmá-lo depois, sem entrar novamente."
            } else {
                "Não foi possível recusar o convite. Tente de novo."
            }
            updateInviteState {
                it.copy(
                    incomingInvites = if (confirmed) it.incomingInvites.filterNot { row -> row.id == inviteId } else it.incomingInvites,
                    incomingRoomInviteBusyIds = it.incomingRoomInviteBusyIds - inviteId,
                    incomingRoomInviteJoinedIds = if (confirmed) it.incomingRoomInviteJoinedIds - inviteId else it.incomingRoomInviteJoinedIds,
                    incomingRoomInviteErrors = if (confirmed) it.incomingRoomInviteErrors - inviteId
                    else it.incomingRoomInviteErrors + (inviteId to message)
                )
            }
            if (!confirmed && _uiState.value.mode != RoomMode.LANDING) showStatusNotice(message)
        }
    }

    private fun confirmSocialInviteAfterRoomReady(roomId: String) {
        val pending = pendingSocialInviteJoin ?: return
        val accountId = currentAccountScope() ?: return
        if (!pending.matches(accountId, inviteAccountEpoch, activeSessionGeneration, roomId)) return
        pendingSocialInviteJoin = null
        updateInviteState {
            it.copy(incomingRoomInviteJoinedIds = it.incomingRoomInviteJoinedIds + pending.inviteId)
        }
        respondToIncomingInvite(pending.inviteId, accepted = true, accountId = accountId)
    }

    private fun playCue(cue: CallSoundCue, force: Boolean = false) {
        val audio = _uiState.value.audioSettings
        soundPlayer.play(
            cue = cue,
            volumePercent = audio.outputVolume,
            enabled = audio.interfaceSoundsEnabled,
            force = force
        )
    }

    fun triggerCopiedFeedback(kind: String) {
        copyFeedbackJob?.cancel()
        _uiState.update { it.copy(copiedFeedback = kind) }
        copyFeedbackJob = viewModelScope.launch {
            delay(1_800L)
            _uiState.update { if (it.copiedFeedback == kind) it.copy(copiedFeedback = null) else it }
        }
    }

    fun handleIncomingDeepLink(url: String?) {
        if (url.isNullOrBlank()) return
        val entry = ScreenLinkProtocol.parseRoomEntry(url) ?: return
        val activeSession = _uiState.value.session
        if (activeSession != null) {
            val sameRoom = when (entry) {
                is RoomEntry.Invite -> entry.invite.roomId == activeSession.invite.roomId
                is RoomEntry.Code -> entry.code.equals(activeSession.joinCode, ignoreCase = true)
            }
            if (!sameRoom) {
                _uiState.update {
                    it.copy(errorMessage = "Você já está em uma chamada. Saia desta sala para entrar no novo convite.")
                }
            }
            return
        }
        when (entry) {
            is RoomEntry.Invite -> joinWithInvite(entry.invite)
            is RoomEntry.Code -> joinWithCode(entry.code)
        }
    }

    fun updateProfile(name: String, avatar: String, status: String) {
        val previousAvatar = _uiState.value.profile.avatar
        val updated = RoomProfile(
            name = ScreenLinkProtocol.normalizeName(name),
            avatar = ScreenLinkProtocol.normalizeAvatar(avatar),
            status = ScreenLinkProtocol.normalizeStatus(status),
            device = "mobile"
        )
        preferences.saveProfile(updated)
        _uiState.update { it.copy(profile = updated) }
        val selfId = _uiState.value.selfId
        if (selfId.isNotBlank()) {
            participantsMap[selfId]?.let { current ->
                participantsMap[selfId] = current.copy(
                    name = updated.name,
                    avatar = updated.avatar,
                    status = updated.status
                )
                publishParticipants()
            }
            sendSelfMediaState()
        }
        if (previousAvatar != updated.avatar && supabaseRepo.isSignedIn) {
            avatarBroadcastedToPeers.clear()
            broadcastOwnAvatarToFriends(updated.avatar)
        }
        if (supabaseRepo.isSignedIn) {
            viewModelScope.launch {
                val saved = supabaseRepo.syncOwnProfile(updated.name, updated.avatar, updated.status)
                if (saved != null) {
                    _uiState.update { it.copy(friendsState = it.friendsState.copy(ownProfile = saved)) }
                }
            }
        }
    }

    fun updateServerOrigin(rawOrigin: String) {
        val normalized = ScreenLinkProtocol.normalizeServerOrigin(rawOrigin)
        preferences.saveServerOrigin(normalized)
        _uiState.update { it.copy(serverOrigin = normalized) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = "", statusNotice = "") }
    }

    fun createRoom(maxParticipants: Int = 8, initialPendingFriendId: String? = null) {
        val invite = ScreenLinkProtocol.createPrivateInvite()
        val ownerKey = ScreenLinkProtocol.createOwnerKey()
        val owned = OwnedRoomSession(
            invite = invite,
            ownerKey = ownerKey,
            maxParticipants = maxParticipants.coerceIn(2, 8)
        )
        preferences.saveOwnedSession(owned)
        startSession(
            session = ActiveSession(
                invite = invite,
                ownerKey = ownerKey,
                maxParticipants = owned.maxParticipants
            ),
            isRoomCreation = true,
            initialPendingFriendId = initialPendingFriendId
        )
    }

    fun resumeSavedRoom() {
        val saved = preferences.loadOwnedSession() ?: return
        startSession(
            ActiveSession(
                invite = saved.invite,
                ownerKey = saved.ownerKey,
                participantId = saved.participantId,
                maxParticipants = saved.maxParticipants
            )
        )
    }

    fun joinRoom(rawEntry: String): Boolean {
        val entry = ScreenLinkProtocol.parseRoomEntry(rawEntry)
        if (entry == null) {
            _uiState.update { it.copy(errorMessage = "Cole um código (ex.: ABC234) ou link de sala válido.") }
            return false
        }
        when (entry) {
            is RoomEntry.Invite -> joinWithInvite(entry.invite)
            is RoomEntry.Code -> joinWithCode(entry.code)
        }
        return true
    }

    private fun joinWithInvite(invite: app.screenlink.android.model.RoomInvite) {
        startSession(ActiveSession(invite = invite))
    }

    private fun joinWithCode(code: String) {
        startSession(
            ActiveSession(
                invite = app.screenlink.android.model.RoomInvite(roomId = code, token = ""),
                joinCode = code,
                joinByCode = true
            )
        )
    }

    private fun startSession(
        session: ActiveSession,
        isRoomCreation: Boolean = false,
        initialPendingFriendId: String? = null,
        incomingSocialInviteId: String? = null
    ) {
        activeSessionGeneration = if (isRoomCreation) {
            pendingInviteQueue.beginRoomCreation().also { gen ->
                if (!initialPendingFriendId.isNullOrBlank()) {
                    pendingInviteQueue.enqueueForGeneration(gen, initialPendingFriendId)
                }
            }
        } else {
            pendingInviteQueue.beginOtherSession()
        }
        pendingSocialInviteJoin = incomingSocialInviteId?.let { inviteId ->
            currentAccountScope()?.let { accountId ->
                PendingSocialInviteJoin(inviteId, session.invite.roomId, accountId, inviteAccountEpoch, activeSessionGeneration)
            }
        }
        hasJoinedRoom = false
        callSoundConnectedPlayed = false
        screenShareStartJob?.cancel()
        screenShareStartJob = null
        screenShareGuard.invalidateSession()
        participantsMap.clear()
        roomChatTimeoutJobs.values.forEach { it.cancel() }
        roomChatTimeoutJobs.clear()
        roomChatTracker.clear()
        webRtcManager.leaveCallCleanup()

        _uiState.update {
            it.copy(
                mode = RoomMode.CONNECTING,
                settingsOpen = false,
                session = session,
                selfId = "",
                leaderId = "",
                participants = emptyList(),
                participantVolumes = emptyMap(),
                screenVolumes = emptyMap(),
                signalingConnected = false,
                connectedPeerCount = 0,
                chatMessages = emptyList(),
                locallyAuthoredRoomMessageIds = emptySet(),
                unreadMessages = 0,
                focusedScreenPeerId = null,
                isFullscreen = false,
                microphoneEnabled = false,
                sharingScreen = false,
                screenSharePending = false,
                copiedFeedback = null,
                errorMessage = "",
                statusNotice = "",
                friendsState = it.friendsState.copy(
                    roomInviteSendStatus = initialPendingFriendId?.let { friendId ->
                        mapOf(friendId to RoomInviteSendStatus.SENDING)
                    }.orEmpty(),
                    incomingRoomInviteErrors = if (incomingSocialInviteId == null) it.friendsState.incomingRoomInviteErrors
                    else it.friendsState.incomingRoomInviteErrors - incomingSocialInviteId
                ),
                savedOwnerSession = preferences.loadOwnedSession()
            )
        }
        clearRoomConnectionDeadline()
        beginRoomConnectionDeadline(RoomConnectionDeadline.Phase.JOINING)
        openRoomSignaling(replaceSocket = false)
    }

    private fun beginRoomConnectionDeadline(phase: RoomConnectionDeadline.Phase) {
        val previous = roomConnectionDeadline.active
        val attempt = roomConnectionDeadline.begin(phase)
        if (previous === attempt) return
        roomConnectionDeadlineJob?.cancel()
        roomConnectionDeadlineJob = viewModelScope.launch {
            while (true) {
                val remaining = roomConnectionDeadline.remainingMs(attempt) ?: break
                if (remaining == 0L) {
                    failExpiredRoomConnection()
                    break
                }
                delay(remaining)
            }
        }
    }

    private fun clearRoomConnectionDeadline() {
        roomConnectionDeadline.reset()
        roomConnectionDeadlineJob?.cancel()
        roomConnectionDeadlineJob = null
    }

    private fun failExpiredRoomConnection(): Boolean {
        val expired = roomConnectionDeadline.takeExpired() ?: return false
        val message = if (expired.phase == RoomConnectionDeadline.Phase.RECOVERING) {
            "Não deu para recuperar a chamada. Verifique a conexão e tente novamente."
        } else {
            "A sala demorou para responder. Verifique a conexão ou o código e tente novamente."
        }
        finishRoomConnectionFailure(message)
        return true
    }

    private fun openRoomSignaling(replaceSocket: Boolean) {
        val state = _uiState.value
        runCatching {
            if (!replaceSocket || !signalingClient.reconnectNow(force = true)) {
                signalingClient.connect(state.serverOrigin)
            }
        }.onFailure {
            finishRoomConnectionFailure("Não foi possível conectar ao servidor da sala. Confira o endereço e tente novamente.")
        }
    }

    private fun handleRoomTransportDisconnected() {
        val state = _uiState.value
        if (state.session == null || state.mode == RoomMode.ERROR || state.mode == RoomMode.LANDING) return
        if (failExpiredRoomConnection()) return
        beginRoomConnectionDeadline(
            if (hasJoinedRoom) RoomConnectionDeadline.Phase.RECOVERING else RoomConnectionDeadline.Phase.JOINING
        )
        webRtcManager.onRoomSignalingUnavailable()
        val recoveringIds = roomChatTracker.onSignalingDisconnected()
        for (msgId in recoveringIds) updateChatDelivery(msgId, ChatDelivery.RECOVERING)
        if (!hasJoinedRoom) cancelScreenSharePreparationInternal()
        _uiState.update {
            it.copy(
                signalingConnected = false,
                mode = if (hasJoinedRoom) RoomMode.CONNECTED else RoomMode.CONNECTING,
                statusNotice = if (hasJoinedRoom) "Tentando recuperar a chamada." else it.statusNotice
            )
        }
    }

    fun retryConnection() {
        val state = _uiState.value
        if (state.session == null || state.mode == RoomMode.LANDING || state.signalingConnected) return
        if (failExpiredRoomConnection()) return
        beginRoomConnectionDeadline(
            if (hasJoinedRoom) RoomConnectionDeadline.Phase.RECOVERING else RoomConnectionDeadline.Phase.JOINING
        )
        _uiState.update {
            it.copy(
                errorMessage = "",
                statusNotice = "Tentando novamente.",
                mode = if (hasJoinedRoom) RoomMode.CONNECTED else RoomMode.CONNECTING
            )
        }
        openRoomSignaling(replaceSocket = true)
    }

    private fun finishRoomConnectionFailure(
        message: String,
        retryAllowed: Boolean = true,
        clearSavedRoom: Boolean = false
    ) {
        clearRoomConnectionDeadline()
        if (callSoundConnectedPlayed) playCue(CallSoundCue.CALL_DISCONNECTED)
        callSoundConnectedPlayed = false
        screenShareStartJob?.cancel()
        screenShareStartJob = null
        screenShareGuard.invalidateSession()
        failOutstandingRoomChatMessages()
        val unconfirmedCreation = !hasJoinedRoom &&
            pendingInviteQueue.activeCreationGeneration() == activeSessionGeneration
        if (clearSavedRoom || unconfirmedCreation) preferences.clearOwnedSession()
        pendingInviteQueue.discardAll()
        markUnconfirmedOutgoingInvitesRetry()
        if (!retryAllowed) pendingSocialInviteJoin = null
        signalingClient.disconnect(1000, "Room connection ended")
        webRtcManager.leaveCallCleanup()
        CallForegroundService.stop(appContext)
        hasJoinedRoom = false
        participantsMap.clear()
        _uiState.update {
            it.copy(
                mode = RoomMode.ERROR,
                session = if (retryAllowed) it.session else null,
                selfId = "",
                leaderId = "",
                participants = emptyList(),
                connectedPeerCount = 0,
                signalingConnected = false,
                sharingScreen = false,
                screenSharePending = false,
                microphoneEnabled = false,
                focusedScreenPeerId = null,
                isFullscreen = false,
                statusNotice = "",
                errorMessage = message,
                savedOwnerSession = preferences.loadOwnedSession()
            )
        }
    }

    fun leaveRoom(closeForEveryone: Boolean = false) {
        clearRoomConnectionDeadline()
        if (callSoundConnectedPlayed) {
            playCue(CallSoundCue.CALL_DISCONNECTED)
        }
        val state = _uiState.value
        val shouldClose = closeForEveryone || (state.isOwner && state.connectedParticipants.size <= 1)
        if (state.signalingConnected) {
            signalingClient.send(
                if (shouldClose) ScreenLinkProtocol.buildCloseGroupRoom()
                else ScreenLinkProtocol.buildLeaveGroupRoom()
            )
        }
        val unconfirmedCreation = !hasJoinedRoom &&
            pendingInviteQueue.activeCreationGeneration() == activeSessionGeneration
        if (shouldClose && (state.signalingConnected || closeForEveryone || unconfirmedCreation)) {
            preferences.clearOwnedSession()
        }
        signalingClient.disconnect(1000, if (shouldClose) "Room closed" else "Participant left")
        pendingInviteQueue.discardAll()
        pendingSocialInviteJoin = null
        updateInviteState {
            it.copy(roomInviteSendStatus = it.roomInviteSendStatus.filterValues { status -> status == RoomInviteSendStatus.RETRY })
        }
        webRtcManager.leaveCallCleanup()
        CallForegroundService.stop(appContext)
        hasJoinedRoom = false
        callSoundConnectedPlayed = false
        screenShareStartJob?.cancel()
        screenShareStartJob = null
        screenShareGuard.invalidateSession()
        participantsMap.clear()
        roomChatTimeoutJobs.values.forEach { it.cancel() }
        roomChatTimeoutJobs.clear()
        roomChatTracker.clear()

        _uiState.update {
            it.copy(
                mode = RoomMode.LANDING,
                session = null,
                selfId = "",
                leaderId = "",
                participants = emptyList(),
                participantVolumes = emptyMap(),
                screenVolumes = emptyMap(),
                signalingConnected = false,
                connectedPeerCount = 0,
                microphoneEnabled = false,
                sharingScreen = false,
                screenSharePending = false,
                chatMessages = emptyList(),
                locallyAuthoredRoomMessageIds = emptySet(),
                unreadMessages = 0,
                focusedScreenPeerId = null,
                isFullscreen = false,
                copiedFeedback = null,
                errorMessage = "",
                statusNotice = "",
                savedOwnerSession = preferences.loadOwnedSession()
            )
        }
    }

    fun toggleMicrophone(hasAudioPermission: Boolean) {
        if (!hasAudioPermission) {
            _uiState.update { it.copy(errorMessage = "Permita o acesso ao microfone para falar na chamada.") }
            return
        }
        val next = !_uiState.value.microphoneEnabled
        val active = webRtcManager.setMicrophoneEnabled(next)
        playCue(if (active) CallSoundCue.MICROPHONE_ENABLED else CallSoundCue.MICROPHONE_MUTED)
        _uiState.update { it.copy(microphoneEnabled = active) }
        if (active && !_uiState.value.sharingScreen && !_uiState.value.screenSharePending &&
            _uiState.value.mode == RoomMode.CONNECTED
        ) {
            CallForegroundService.updateForCallOnly(appContext, _uiState.value.joinCode)
        }
        updateSelfParticipantState(microphoneEnabled = active)
    }

    fun enableMicrophoneAfterPermission() {
        if (_uiState.value.mode == RoomMode.LANDING || _uiState.value.mode == RoomMode.ERROR) return
        val active = webRtcManager.setMicrophoneEnabled(true)
        playCue(CallSoundCue.MICROPHONE_ENABLED)
        _uiState.update { it.copy(microphoneEnabled = active) }
        if (active && !_uiState.value.sharingScreen && !_uiState.value.screenSharePending) {
            CallForegroundService.updateForCallOnly(appContext, _uiState.value.joinCode)
        }
        updateSelfParticipantState(microphoneEnabled = active)
    }

    fun toggleSpeakerphone() {
        val next = !_uiState.value.speakerphoneEnabled
        val label = webRtcManager.setSpeakerphoneEnabled(next)
        _uiState.update { it.copy(speakerphoneEnabled = next, audioRouteLabel = label) }
    }

    fun togglePlaybackMute() {
        val next = !_uiState.value.playbackMuted
        webRtcManager.setPlaybackMuted(next)
        playCue(if (next) CallSoundCue.OUTPUT_MUTED else CallSoundCue.OUTPUT_ENABLED)
        _uiState.update { it.copy(playbackMuted = next) }
    }

    fun updateAudioSettings(
        outputVolume: Int = _uiState.value.audioSettings.outputVolume,
        echoCancellation: Boolean = _uiState.value.audioSettings.echoCancellation,
        noiseSuppression: Boolean = _uiState.value.audioSettings.noiseSuppression,
        autoGainControl: Boolean = _uiState.value.audioSettings.autoGainControl,
        interfaceSoundsEnabled: Boolean = _uiState.value.audioSettings.interfaceSoundsEnabled,
        keepScreenAwake: Boolean = _uiState.value.audioSettings.keepScreenAwake
    ) {
        val prev = _uiState.value.audioSettings
        val updated = AudioSettings(
            outputVolume = outputVolume.coerceIn(0, 150),
            echoCancellation = echoCancellation,
            noiseSuppression = noiseSuppression,
            autoGainControl = autoGainControl,
            interfaceSoundsEnabled = interfaceSoundsEnabled,
            keepScreenAwake = keepScreenAwake
        )
        preferences.saveAudioSettings(updated)
        webRtcManager.setOutputVolume(updated.outputVolume)
        webRtcManager.updateVoiceProcessing(
            echoCancellation = updated.echoCancellation,
            noiseSuppression = updated.noiseSuppression,
            autoGainControl = updated.autoGainControl
        )
        _uiState.update { it.copy(audioSettings = updated) }
        if (!prev.interfaceSoundsEnabled && updated.interfaceSoundsEnabled) {
            playCue(CallSoundCue.CALL_CONNECTED, force = true)
        }
    }

    fun setOutputVolume(percent: Int) {
        updateAudioSettings(outputVolume = percent)
    }

    fun setParticipantVolume(peerId: String, percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        webRtcManager.setParticipantVolume(peerId, clamped)
        _uiState.update { state ->
            state.copy(participantVolumes = state.participantVolumes + (peerId to clamped))
        }
    }

    fun setScreenVolume(peerId: String, percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        webRtcManager.setScreenVolume(peerId, clamped)
        _uiState.update { state ->
            state.copy(screenVolumes = state.screenVolumes + (peerId to clamped))
        }
    }

    fun updateVoiceProcessing(
        echoCancellation: Boolean = _uiState.value.audioSettings.echoCancellation,
        noiseSuppression: Boolean = _uiState.value.audioSettings.noiseSuppression,
        autoGainControl: Boolean = _uiState.value.audioSettings.autoGainControl
    ) {
        updateAudioSettings(
            echoCancellation = echoCancellation,
            noiseSuppression = noiseSuppression,
            autoGainControl = autoGainControl
        )
    }

    fun setInterfaceSoundsEnabled(enabled: Boolean) {
        updateAudioSettings(interfaceSoundsEnabled = enabled)
    }

    fun testInterfaceSound() {
        playCue(CallSoundCue.CALL_CONNECTED, force = true)
    }

    fun setKeepScreenAwake(enabled: Boolean) {
        updateAudioSettings(keepScreenAwake = enabled)
    }

    private fun currentRoomSessionId(): String? =
        _uiState.value.session?.invite?.roomId?.trim()?.takeIf { it.isNotEmpty() }

    private fun isCurrentlyInConnectedRoom(): Boolean =
        _uiState.value.mode == RoomMode.CONNECTED && hasJoinedRoom && currentRoomSessionId() != null

    fun beginScreenSharePreparation(): Long? {
        if (screenShareGuard.isPending() || _uiState.value.sharingScreen) return null
        screenShareStartJob?.cancel()
        screenShareStartJob = null
        val token = screenShareGuard.beginPreparation(
            inRoom = isCurrentlyInConnectedRoom(),
            roomId = currentRoomSessionId()
        )
        _uiState.update {
            it.copy(
                screenSharePending = token != null,
                errorMessage = if (token != null) "" else it.errorMessage
            )
        }
        return token
    }

    fun cancelScreenSharePreparation(token: Long? = null) {
        cancelScreenSharePreparationInternal(token)
    }

    private fun cancelScreenSharePreparationInternal(token: Long? = null) {
        if (screenShareGuard.cancelPreparation(token)) {
            screenShareStartJob?.cancel()
            screenShareStartJob = null
            _uiState.update { it.copy(screenSharePending = false) }
        } else if (token == null && !screenShareGuard.isPending()) {
            _uiState.update { it.copy(screenSharePending = false) }
        }
    }

    fun validateScreenShareConsent(token: Long?): Boolean {
        return screenShareGuard.validateConsent(
            token = token,
            inRoom = isCurrentlyInConnectedRoom(),
            currentRoomId = currentRoomSessionId()
        )
    }

    fun startScreenShareWithProjection(resultData: Intent, effectiveToken: Long) {
        if (!validateScreenShareConsent(effectiveToken)) {
            cancelScreenSharePreparationInternal(effectiveToken)
            return
        }
        _uiState.update { it.copy(screenSharePending = true, errorMessage = "") }

        screenShareStartJob?.cancel()
        screenShareStartJob = viewModelScope.launch {
            val foregroundAttempt = CallForegroundService.startForMediaProjection(appContext, _uiState.value.joinCode)
            var keepProjectionForeground = false
            try {
                val ready = withTimeoutOrNull(4_000L) { foregroundAttempt.ready.await() } == true
                if (!validateScreenShareConsent(effectiveToken) ||
                    !CallForegroundService.isCurrentProjectionAttempt(foregroundAttempt)
                ) {
                    cancelScreenSharePreparationInternal(effectiveToken)
                    return@launch
                }

                if (!ready) {
                    screenShareGuard.cancelPreparation(effectiveToken)
                    _uiState.update {
                        it.copy(
                            screenSharePending = false,
                            errorMessage = "Não foi possível preparar o serviço de captura de tela."
                        )
                    }
                    return@launch
                }

                val result = webRtcManager.startScreenShare(resultData, foregroundAttempt.id)
                if (!validateScreenShareConsent(effectiveToken) ||
                    !CallForegroundService.isCurrentProjectionAttempt(foregroundAttempt)
                ) {
                    cancelScreenSharePreparationInternal(effectiveToken)
                    return@launch
                }

                screenShareGuard.cancelPreparation(effectiveToken)
                if (result is CaptureStartResult.Started) {
                    keepProjectionForeground = true
                    playCue(CallSoundCue.SCREEN_STARTED)
                    _uiState.update { it.copy(sharingScreen = true, screenSharePending = false) }
                    updateSelfParticipantState(sharing = true)
                } else if (result is CaptureStartResult.Failure) {
                    _uiState.update {
                        it.copy(
                            sharingScreen = false,
                            screenSharePending = false,
                            errorMessage = "Não foi possível iniciar a captura de tela neste dispositivo. Código: ${result.diagnosticCode}."
                        )
                    }
                }
            } finally {
                // Cancellation may occur after RTC commits but before Main receives its result.
                if (!keepProjectionForeground) webRtcManager.stopScreenShareIfStartedBy(foregroundAttempt.id)
                if (!keepProjectionForeground && CallForegroundService.isCurrentProjectionAttempt(foregroundAttempt)) {
                    if (isCurrentlyInConnectedRoom()) {
                        CallForegroundService.updateForCallOnly(appContext, _uiState.value.joinCode)
                    } else {
                        CallForegroundService.stop(appContext)
                    }
                }
            }
        }
    }

    fun stopScreenShare() {
        val selfId = _uiState.value.selfId
        val wasSharing = _uiState.value.sharingScreen ||
            (selfId.isNotBlank() && participantsMap[selfId]?.sharing == true)
        screenShareStartJob?.cancel()
        screenShareStartJob = null
        screenShareGuard.invalidateSession()
        webRtcManager.stopScreenShare()
        if (_uiState.value.mode == RoomMode.CONNECTED) {
            CallForegroundService.updateForCallOnly(appContext, _uiState.value.joinCode)
        } else {
            CallForegroundService.stop(appContext)
        }
        _uiState.update { it.copy(sharingScreen = false, screenSharePending = false) }
        if (wasSharing) {
            playCue(CallSoundCue.SCREEN_STOPPED)
            updateSelfParticipantState(sharing = false)
        }
    }

    fun updateScreenSettings(
        automaticQuality: Boolean = _uiState.value.screenSettings.automaticQuality,
        resolution: VideoResolution = _uiState.value.screenSettings.resolution,
        fps: VideoFps = _uiState.value.screenSettings.fps,
        adaptiveBitrate: Boolean = _uiState.value.screenSettings.adaptiveBitrate,
        manualBitrateMbps: Float = _uiState.value.screenSettings.manualBitrateMbps,
        includeSystemAudio: Boolean = _uiState.value.screenSettings.includeSystemAudio
    ) {
        val updated = ScreenShareSettings(
            automaticQuality = automaticQuality,
            resolution = resolution,
            fps = fps,
            adaptiveBitrate = adaptiveBitrate,
            manualBitrateMbps = manualBitrateMbps.coerceIn(0.5f, 20.0f),
            includeSystemAudio = includeSystemAudio
        )
        preferences.saveScreenSettings(updated)
        _uiState.update { it.copy(screenSettings = updated) }
        webRtcManager.updateScreenSettings(updated)
    }

    fun setFocusedScreen(peerId: String?) {
        _uiState.update { it.copy(focusedScreenPeerId = peerId) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _uiState.update { it.copy(isFullscreen = fullscreen) }
    }

    fun setChatSheetOpen(open: Boolean) {
        chatSheetOpen = open
        if (open) {
            _uiState.update { it.copy(unreadMessages = 0) }
        }
    }

    fun sendChatMessage(rawText: String): Boolean {
        val text = ScreenLinkProtocol.normalizeChatText(rawText)
        val state = _uiState.value
        if (text.isBlank() || !hasJoinedRoom || state.selfId.isBlank() || state.mode == RoomMode.ERROR) return false

        val recipients = state.remoteParticipants.map { it.id }
        val message = ChatMessage(
            id = "${state.selfId}-${System.currentTimeMillis()}-${ScreenLinkProtocol.randomBase64Url(4)}",
            senderId = state.selfId,
            senderName = state.profile.name,
            text = text,
            sentAt = System.currentTimeMillis()
        )
        val initialDelivery = roomChatTracker.trackOutgoing(message, recipients.toSet())
        // trackOutgoing registered the ID to reject echoes; append the local bubble exactly once.
        appendAcceptedRoomChatMessage(message.copy(delivery = initialDelivery), authoredLocally = true)

        if (recipients.isNotEmpty()) {
            scheduleRoomChatConfirmationTimeout(message.id)
            sendTrackedRoomChatMessage(message, recipients)
        }
        return true
    }

    fun retryRoomChatMessage(messageId: String): Boolean {
        val state = _uiState.value
        if (messageId.isBlank() || !hasJoinedRoom || state.selfId.isBlank() || state.mode == RoomMode.ERROR) return false
        val recipients = state.remoteParticipants.map { it.id }
        val fallback = state.chatMessages.firstOrNull {
            it.id == messageId && it.senderId == state.selfId && it.delivery == ChatDelivery.FAILED
        } ?: return false
        val retryMessage = roomChatTracker.prepareManualRetry(
            messageId = messageId,
            currentRecipients = recipients.toSet(),
            fallbackMessage = fallback
        ) ?: run {
            if (recipients.isEmpty()) {
                showStatusNotice("Nenhum participante conectado para reenviar.")
            }
            return false
        }
        updateChatDelivery(messageId, ChatDelivery.PENDING)
        scheduleRoomChatConfirmationTimeout(messageId)
        sendTrackedRoomChatMessage(retryMessage, recipients)
        return true
    }

    private fun sendTrackedRoomChatMessage(message: ChatMessage, recipients: List<String>) {
        val accepted = dispatchRoomChatMessage(message, recipients)
        val nextDelivery = roomChatTracker.markSendResult(message.id, accepted) ?: return
        updateChatDelivery(message.id, nextDelivery)
    }

    private fun dispatchRoomChatMessage(message: ChatMessage, recipients: List<String>): Set<String> {
        val wirePayload = ScreenLinkProtocol.buildDataChannelMessage(message)
        val acceptedDirect = recipients.filterTo(mutableSetOf()) { peerId ->
            webRtcManager.sendChatDataChannel(peerId, wirePayload)
        }
        if (acceptedDirect.size < recipients.size &&
            signalingClient.send(ScreenLinkProtocol.buildChatFallback(message))
        ) {
            // Legacy signaling fallback broadcasts within the room; wire ID handles deduplication.
            return recipients.toSet()
        }
        return acceptedDirect
    }

    private fun scheduleRoomChatConfirmationTimeout(messageId: String) {
        val generation = activeSessionGeneration
        val roomId = _uiState.value.session?.invite?.roomId ?: return
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            while (generation == activeSessionGeneration && _uiState.value.session?.invite?.roomId == roomId) {
                val remainingMs = roomChatTracker.remainingConfirmationTimeMs(messageId) ?: break
                if (remainingMs > 0) {
                    delay(remainingMs)
                } else {
                    if (roomChatTracker.expireUnconfirmed(messageId)) {
                        updateChatDelivery(messageId, ChatDelivery.FAILED)
                    }
                    break
                }
            }
        }
        roomChatTimeoutJobs.put(messageId, job)?.cancel()
        job.invokeOnCompletion { roomChatTimeoutJobs.remove(messageId, job) }
        job.start()
    }

    private fun failOutstandingRoomChatMessages() {
        roomChatTimeoutJobs.values.forEach { it.cancel() }
        roomChatTimeoutJobs.clear()
        for (id in roomChatTracker.failAllUnconfirmed()) {
            updateChatDelivery(id, ChatDelivery.FAILED)
        }
    }

    private fun retryRecoveringRoomMessages(connectedPeerIds: Set<String>) {
        if (!hasJoinedRoom) return
        for (retry in roomChatTracker.markTransportRecovered(connectedPeerIds)) {
            sendTrackedRoomChatMessage(retry.message, retry.recipientIds)
        }
    }

    fun currentInviteLink(): String? {
        val invite = _uiState.value.session?.invite ?: return null
        if (invite.token.isBlank()) return null
        return ScreenLinkProtocol.inviteUrl(invite, _uiState.value.serverOrigin)
    }

    private fun handleSignalingConnected() {
        if (failExpiredRoomConnection()) return
        val state = _uiState.value
        val session = state.session ?: return
        val payload = when {
            !session.ownerKey.isNullOrBlank() -> ScreenLinkProtocol.buildCreateGroupRoom(
                invite = session.invite,
                ownerKey = session.ownerKey,
                participantId = session.participantId,
                profile = state.profile,
                maxParticipants = session.maxParticipants
            )
            session.joinByCode && session.joinCode.isNotBlank() -> ScreenLinkProtocol.buildJoinGroupRoomCode(
                code = session.joinCode,
                participantId = session.participantId,
                resumeToken = session.resumeToken,
                profile = state.profile
            )
            else -> ScreenLinkProtocol.buildJoinGroupRoom(
                invite = session.invite,
                participantId = session.participantId,
                resumeToken = session.resumeToken,
                profile = state.profile
            )
        }
        if (!signalingClient.send(payload)) signalingClient.retryRoomHandshake()
    }

    private fun handleServerEvent(event: ServerEvent) {
        if (event != ServerEvent.RoomClosed && failExpiredRoomConnection()) return
        when (event) {
            is ServerEvent.RoomReady -> {
                val currentSession = _uiState.value.session ?: return
                clearRoomConnectionDeadline()
                hasJoinedRoom = true
                val updatedSession = currentSession.copy(
                    invite = event.invite,
                    joinCode = event.joinCode,
                    joinByCode = false,
                    participantId = event.selfId,
                    resumeToken = event.resumeToken ?: currentSession.resumeToken,
                    maxParticipants = event.maxParticipants
                )
                if (!updatedSession.ownerKey.isNullOrBlank()) {
                    preferences.saveOwnedSession(
                        OwnedRoomSession(
                            invite = updatedSession.invite,
                            ownerKey = updatedSession.ownerKey,
                            participantId = event.selfId,
                            maxParticipants = event.maxParticipants
                        )
                    )
                }

                participantsMap.clear()
                for (participant in event.participants) {
                    participantsMap[participant.id] = participant
                }

                val turnAvailable = event.iceServers.any { cfg ->
                    cfg.urls.any { it.startsWith("turn:", true) || it.startsWith("turns:", true) }
                }
                webRtcManager.configureRoom(event.selfId, event.iceServers)
                val routeLabel = webRtcManager.currentAudioRouteLabel(_uiState.value.speakerphoneEnabled)
                if (!callSoundConnectedPlayed) {
                    callSoundConnectedPlayed = true
                    playCue(CallSoundCue.CALL_CONNECTED)
                }

                _uiState.update {
                    it.copy(
                        mode = RoomMode.CONNECTED,
                        session = updatedSession,
                        selfId = event.selfId,
                        leaderId = event.leaderId,
                        signalingConnected = true,
                        turnAvailable = turnAvailable,
                        audioRouteLabel = routeLabel,
                        errorMessage = "",
                        statusNotice = "",
                        savedOwnerSession = preferences.loadOwnedSession()
                    )
                }
                publishParticipants()
                confirmSocialInviteAfterRoomReady(event.invite.roomId)

                val roomId = event.invite.roomId
                if (roomId.isNotBlank()) {
                    val roomOwnerId = currentRoomOwnerScope()
                    val roomConvId = AccountScopePolicy.scopedRoomConversationId(roomOwnerId, roomId)
                    val roomTitle = if (event.joinCode.isNotBlank()) "Sala ${event.joinCode.uppercase()}" else "Sala"
                    val generation = activeSessionGeneration
                    val historyRevision = roomChatHistoryRevision
                    val writesAlreadyAccepted = roomChatWriteJobs.values.toList()
                    fun canRestoreRoomChat() = generation == activeSessionGeneration &&
                        historyRevision == roomChatHistoryRevision && currentRoomOwnerScope() == roomOwnerId &&
                        hasJoinedRoom && _uiState.value.session?.invite?.roomId == roomId
                    viewModelScope.launch {
                        // A quick leave/rejoin can happen while the previous local append
                        // is still in the persistence queue.
                        writesAlreadyAccepted.forEach { it.join() }
                        if (!canRestoreRoomChat()) return@launch
                        val stored = withContext(Dispatchers.IO) {
                            localDb.upsertConversation(
                                ownerAccountId = roomOwnerId,
                                id = roomConvId,
                                kind = "room",
                                peerUserId = null,
                                title = roomTitle,
                                handle = event.joinCode.uppercase(),
                                avatar = "orbit"
                            )
                            localDb.getRoomChatHistory(roomOwnerId, roomId)
                        }
                        if (!canRestoreRoomChat()) return@launch
                        val fresh = stored.messages.filter { roomChatTracker.recordKnownId(it.id) }
                        if (fresh.isNotEmpty()) {
                            _uiState.update { state ->
                                val merged = (state.chatMessages + fresh)
                                    .sortedWith(compareBy<ChatMessage> { it.sentAt }.thenBy { it.id })
                                    .takeLast(ScreenLinkProtocol.CHAT_LIMIT)
                                val restoredAuthors = fresh.filter { it.id in stored.locallyAuthoredIds }.map { it.id }
                                val visibleIds = merged.mapTo(HashSet()) { it.id }
                                state.copy(chatMessages = merged, locallyAuthoredRoomMessageIds =
                                    (state.locallyAuthoredRoomMessageIds + restoredAuthors).intersect(visibleIds))
                            }
                        }
                    }
                }

                val activeRemoteIds = event.participants
                    .filter { it.id != event.selfId && it.connected }
                    .map { it.id }
                    .toSet()
                webRtcManager.onRoomSignalingReady(activeRemoteIds, event.resumed)
                if (event.resumed) {
                    webRtcManager.prunePeers(activeRemoteIds)
                    retryRecoveringRoomMessages(activeRemoteIds)
                }
                for (peerId in activeRemoteIds) {
                    webRtcManager.createPeer(peerId, initiator = true)
                }
                val queuedInvites = pendingInviteQueue.consumeForRoomReady(
                    generation = activeSessionGeneration,
                    roomId = event.invite.roomId,
                    roomToken = event.invite.token
                )
                if (queuedInvites.isNotEmpty()) {
                    val dispatchGeneration = activeSessionGeneration
                    val accountId = currentAccountScope()
                    for (recipientId in queuedInvites) {
                        if (accountId != null && supabaseRepo.isSignedIn) {
                            sendRoomInvite(recipientId, updatedSession, accountId, dispatchGeneration)
                        } else {
                            setRoomInviteSendStatus(recipientId, RoomInviteSendStatus.RETRY)
                        }
                    }
                } else if (event.invite.token.isBlank() &&
                    pendingInviteQueue.activeCreationGeneration() == activeSessionGeneration
                ) {
                    pendingInviteQueue.discardAll()
                    markUnconfirmedOutgoingInvitesRetry()
                    showStatusNotice("Ainda não foi possível enviar o convite: o link desta sala não está disponível.")
                }
                sendSelfMediaState()
            }

            is ServerEvent.ParticipantJoined -> {
                participantsMap[event.participant.id] = event.participant
                webRtcManager.onRoomPeerAvailability(event.participant.id, event.participant.connected)
                publishParticipants()
                playCue(CallSoundCue.PARTICIPANT_JOINED)
                appendSystemMessage("${event.participant.name} entrou na chamada.")
            }

            is ServerEvent.ParticipantLeft -> {
                val removed = participantsMap.remove(event.peerId)
                webRtcManager.onRoomPeerAvailability(event.peerId, connected = false)
                webRtcManager.destroyPeer(event.peerId)
                val disconnectResult = roomChatTracker.onPeerDisconnected(event.peerId)
                for (id in disconnectResult.deliveredIds) {
                    roomChatTimeoutJobs.remove(id)?.cancel()
                    updateChatDelivery(id, ChatDelivery.DELIVERED)
                }
                for (id in disconnectResult.recoveringIds) {
                    updateChatDelivery(id, ChatDelivery.RECOVERING)
                }
                for (id in disconnectResult.failedIds) {
                    roomChatTimeoutJobs.remove(id)?.cancel()
                    updateChatDelivery(id, ChatDelivery.FAILED)
                }
                _uiState.update { state ->
                    state.copy(
                        participantVolumes = state.participantVolumes - event.peerId,
                        screenVolumes = state.screenVolumes - event.peerId
                    )
                }
                publishParticipants()
                if (removed != null) {
                    playCue(CallSoundCue.PARTICIPANT_LEFT)
                    appendSystemMessage("${removed.name} saiu da chamada.")
                }
            }

            is ServerEvent.ParticipantState -> {
                val previous = participantsMap[event.participant.id]
                participantsMap[event.participant.id] = event.participant
                if (event.participant.id != _uiState.value.selfId) {
                    webRtcManager.onRoomPeerAvailability(event.participant.id, event.participant.connected, recoverMissing = true)
                }
                publishParticipants()
                if (event.participant.id != _uiState.value.selfId && previous != null && previous.sharing != event.participant.sharing) {
                    playCue(if (event.participant.sharing) CallSoundCue.SCREEN_STARTED else CallSoundCue.SCREEN_STOPPED)
                }
            }

            is ServerEvent.LeaderChanged -> {
                _uiState.update { it.copy(leaderId = event.leaderId) }
                val name = participantsMap[event.leaderId]?.name ?: "Outro participante"
                appendSystemMessage(
                    if (event.reclaimed) "$name retomou a liderança da sala."
                    else "$name assumiu a liderança da sala."
                )
            }

            is ServerEvent.PeerOffer -> {
                webRtcManager.handleRemoteOffer(event.fromId, event.sdp)
            }

            is ServerEvent.PeerAnswer -> {
                webRtcManager.handleRemoteAnswer(event.fromId, event.sdp)
            }

            is ServerEvent.PeerIceCandidate -> {
                webRtcManager.handleRemoteIceCandidate(event.fromId, event.candidate)
            }

            is ServerEvent.ChatFallback -> {
                appendChatMessage(event.message)
                val ackJson = ScreenLinkProtocol.buildDataChannelAck(event.message.id)
                if (!webRtcManager.sendChatDataChannel(event.message.senderId, ackJson)) {
                    signalingClient.send(ScreenLinkProtocol.buildChatAck(event.message.senderId, event.message.id))
                }
            }

            is ServerEvent.ChatAck -> {
                acknowledgeChat(event.messageId, event.fromId)
            }

            ServerEvent.RoomClosed -> {
                finishRoomConnectionFailure(
                    message = "O criador encerrou a sala.",
                    retryAllowed = false,
                    clearSavedRoom = _uiState.value.isOwner
                )
            }

            is ServerEvent.Pong -> Unit

            is ServerEvent.Error -> {
                val state = _uiState.value
                if (roomConnectionDeadline.shouldWaitForRoom(event.code, hasJoinedRoom, state.isOwner)) {
                    beginRoomConnectionDeadline(RoomConnectionDeadline.Phase.RECOVERING)
                    signalingClient.retryRoomHandshake()
                    return
                }
                val fatal = !hasJoinedRoom ||
                    event.code == "ROOM_NOT_FOUND" ||
                    event.code == "ROOM_FULL" ||
                    event.code == "HOST_OFFLINE"
                if (fatal) {
                    finishRoomConnectionFailure(
                        message = event.message,
                        clearSavedRoom = state.isOwner && event.code == "ROOM_NOT_FOUND"
                    )
                } else {
                    _uiState.update { it.copy(errorMessage = event.message) }
                }
            }
        }
    }

    private fun handleDataChannelPayload(peerId: String, payload: String) {
        val senderName = participantsMap[peerId]?.name ?: "Participante"
        when (val parsed = ScreenLinkProtocol.parseDataChannelPayload(payload, peerId, senderName)) {
            is DataChannelChatEvent.Ack -> acknowledgeChat(parsed.messageId, peerId)
            is DataChannelChatEvent.History -> {
                for (msg in parsed.messages) appendChatMessage(msg)
            }
            is DataChannelChatEvent.Message -> {
                appendChatMessage(parsed.message)
                val ackJson = ScreenLinkProtocol.buildDataChannelAck(parsed.message.id)
                if (!webRtcManager.sendChatDataChannel(peerId, ackJson)) {
                    signalingClient.send(ScreenLinkProtocol.buildChatAck(peerId, parsed.message.id))
                }
            }
            null -> Unit
        }
    }

    private fun sendOwnHistoryToPeer(peerId: String) {
        val selfId = _uiState.value.selfId
        if (selfId.isBlank()) return
        val ownMessages = _uiState.value.chatMessages.filter {
            !it.system &&
                it.senderId == selfId &&
                roomChatTracker.getTrackedState(it.id) == null &&
                it.delivery != ChatDelivery.PENDING &&
                it.delivery != ChatDelivery.RECOVERING &&
                it.delivery != ChatDelivery.FAILED
        }
        if (ownMessages.isEmpty()) return
        val payload = ScreenLinkProtocol.buildDataChannelHistory(ownMessages)
        webRtcManager.sendChatDataChannel(peerId, payload)
    }

    private fun acknowledgeChat(messageId: String, peerId: String) {
        val delivery = roomChatTracker.acknowledge(messageId, peerId) ?: return
        roomChatTimeoutJobs.remove(messageId)?.cancel()
        updateChatDelivery(messageId, delivery)
    }

    private fun updateChatDelivery(messageId: String, delivery: ChatDelivery) {
        _uiState.update { state ->
            state.copy(
                chatMessages = state.chatMessages.map { msg ->
                    if (msg.id == messageId) msg.copy(delivery = delivery) else msg
                }
            )
        }
        if (delivery == ChatDelivery.DELIVERED || delivery == ChatDelivery.FAILED) {
            val roomOwnerId = currentRoomOwnerScope()
            queueRoomChatWrite(messageId) {
                localDb.updateMessageDelivery(roomOwnerId, messageId, delivery)
            }
        }
    }

    private fun queueRoomChatWrite(messageId: String, write: () -> Unit) {
        // An ACK may arrive before the asynchronous insert completes.
        val previous = roomChatWriteJobs[messageId]
        val job = viewModelScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            previous?.join()
            write()
        }
        roomChatWriteJobs[messageId] = job
        job.invokeOnCompletion { roomChatWriteJobs.remove(messageId, job) }
        job.start()
    }

    private fun appendSystemMessage(text: String) {
        appendChatMessage(
            ChatMessage(
                id = "system-${System.currentTimeMillis()}-${ScreenLinkProtocol.randomBase64Url(4)}",
                senderId = "system",
                senderName = "",
                text = text,
                sentAt = System.currentTimeMillis(),
                system = true
            )
        )
    }

    private fun appendChatMessage(message: ChatMessage) {
        if (!roomChatTracker.shouldAcceptIncoming(message.id)) return
        appendAcceptedRoomChatMessage(message)
    }

    private fun appendAcceptedRoomChatMessage(message: ChatMessage, authoredLocally: Boolean = false) {
        val isOwn = authoredLocally
        val activeSession = _uiState.value.session
        _uiState.update { state ->
            val nextMessages = (state.chatMessages + message)
                .sortedWith(compareBy<ChatMessage> { it.sentAt }.thenBy { it.id })
                .takeLast(ScreenLinkProtocol.CHAT_LIMIT)
            val nextUnread = if (!isOwn && !message.system && !chatSheetOpen) {
                (state.unreadMessages + 1).coerceAtMost(99)
            } else {
                state.unreadMessages
            }
            val authoredIds = if (authoredLocally) state.locallyAuthoredRoomMessageIds + message.id
                else state.locallyAuthoredRoomMessageIds
            state.copy(chatMessages = nextMessages, unreadMessages = nextUnread,
                locallyAuthoredRoomMessageIds = authoredIds.intersect(nextMessages.mapTo(HashSet()) { it.id }))
        }
        val roomId = activeSession?.invite?.roomId
        if (!roomId.isNullOrBlank() && !message.system) {
            val roomOwnerId = currentRoomOwnerScope()
            val roomTitle = activeSession.joinCode.uppercase().takeIf { it.isNotBlank() }?.let { "Sala $it" } ?: "Sala"
            // After exit/restart there is no live ACK wait to restore. Persist failure;
            // manual retry still requires the current signaling participant to own the row.
            val persisted = if (isOwn && message.delivery == ChatDelivery.PENDING) {
                message.copy(delivery = ChatDelivery.FAILED)
            } else {
                message
            }
            queueRoomChatWrite(message.id) {
                localDb.saveRoomChatMessage(
                    ownerAccountId = roomOwnerId,
                    roomId = roomId,
                    message = persisted,
                    authoredLocally = authoredLocally,
                    conversationMeta = ConversationMeta(
                        kind = "room",
                        peerUserId = null,
                        title = roomTitle,
                        handle = activeSession.joinCode.uppercase(),
                        avatar = "orbit"
                    )
                )
            }
        }
    }

    private fun updateSelfParticipantState(
        sharing: Boolean = _uiState.value.sharingScreen,
        microphoneEnabled: Boolean = _uiState.value.microphoneEnabled
    ) {
        val selfId = _uiState.value.selfId
        if (selfId.isNotBlank()) {
            participantsMap[selfId]?.let { current ->
                participantsMap[selfId] = current.copy(
                    sharing = sharing,
                    microphoneEnabled = microphoneEnabled
                )
                publishParticipants()
            }
        }
        sendSelfMediaState(sharing, microphoneEnabled)
    }

    private fun sendSelfMediaState(
        sharing: Boolean = _uiState.value.sharingScreen,
        microphoneEnabled: Boolean = _uiState.value.microphoneEnabled
    ) {
        signalingClient.send(
            ScreenLinkProtocol.buildParticipantState(
                profile = _uiState.value.profile,
                sharing = sharing,
                microphoneEnabled = microphoneEnabled
            )
        )
    }

    private fun publishParticipants() {
        val sorted = participantsMap.values.sortedBy { it.joinedAt }
        _uiState.update { state ->
            val activeShares = sorted.filter { it.connected && it.sharing }
            val nextFocused = state.focusedScreenPeerId?.takeIf { id ->
                activeShares.size > 1 && activeShares.any { it.id == id }
            }
            state.copy(participants = sorted, focusedScreenPeerId = nextFocused)
        }
    }

    override fun onCleared() {
        runCatching { defaultNetworkManager?.unregisterNetworkCallback(defaultNetworkCallback) }
        clearRoomConnectionDeadline()
        friendsPollingJob?.cancel()
        screenShareStartJob?.cancel()
        screenShareStartJob = null
        screenShareGuard.invalidateSession()
        roomChatTimeoutJobs.values.forEach { it.cancel() }
        roomChatTimeoutJobs.clear()
        roomChatTracker.clear()
        typingClearJobs.values.forEach { it.cancel() }
        typingClearJobs.clear()
        mediaRequestTimeoutJobs.values.forEach { it.cancel() }
        mediaRequestTimeoutJobs.clear()
        mediaRequestConversationIds.clear()
        incomingMediaBuffers.clear()
        mediaMetaById.clear()
        dmClient.release()
        signalingClient.release()
        webRtcManager.release()
        soundPlayer.release()
        localDb.close()
        CallForegroundService.stop(appContext)
        super.onCleared()
    }

    companion object {
        private const val IMAGE_MAX_DIM = 1600
        private const val IMAGE_JPEG_QUALITY = 82
        private const val THUMB_MAX_DIM = 120
        private const val THUMB_JPEG_QUALITY = 45
        private const val MAX_VIDEO_BYTES = 12 * 1024 * 1024
        private const val MAX_AUDIO_BYTES = 6 * 1024 * 1024
        private const val MAX_AUDIO_DURATION_MS = 300_000L
        private const val PROFILE_PHOTO_DIM = 256
        private const val PROFILE_PHOTO_QUALITY = 80
        private const val PROFILE_PHOTO_FALLBACK_QUALITY = 65
        private const val PROFILE_PHOTO_MAX_BYTES = 80 * 1024
        private const val MEDIA_REQUEST_TIMEOUT_MS = 12_000L
    }
}
