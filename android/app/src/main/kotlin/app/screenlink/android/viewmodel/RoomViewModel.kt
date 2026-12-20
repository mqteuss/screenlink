package app.screenlink.android.viewmodel

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.screenlink.android.BuildConfig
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
import app.screenlink.android.webrtc.WebRtcManager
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
    private val soundPlayer = CallSoundPlayer()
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
    private val roomChatTimeoutJobs = ConcurrentHashMap<String, Job>()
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
    private val pendingFriendInviteIds = LinkedHashSet<String>()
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
        onConnected = ::handleSignalingConnected,
        onEvent = { event -> viewModelScope.launch(Dispatchers.Main) { handleServerEvent(event) } },
        onDisconnected = { code, _ ->
            viewModelScope.launch(Dispatchers.Main) {
                if (code != 1000 && _uiState.value.session != null) {
                    val recoveringIds = roomChatTracker.onSignalingDisconnected()
                    for (msgId in recoveringIds) {
                        updateChatDelivery(msgId, ChatDelivery.RECOVERING)
                        scheduleRoomChatRecoveryTimeout(msgId)
                    }
                    if (!hasJoinedRoom) {
                        cancelScreenSharePreparationInternal()
                    }
                    _uiState.update {
                        it.copy(
                            signalingConnected = false,
                            mode = if (hasJoinedRoom && it.mode == RoomMode.CONNECTED) RoomMode.CONNECTED else RoomMode.CONNECTING
                        )
                    }
                }
            }
        },
        onError = { message ->
            viewModelScope.launch(Dispatchers.Main) {
                if (!hasJoinedRoom && _uiState.value.session != null) {
                    _uiState.update { it.copy(statusNotice = "Servidor demorando para responder… ($message)") }
                }
            }
        }
    )

    private val webRtcManager = WebRtcManager(
        context = appContext,
        scope = viewModelScope,
        onLocalOffer = { peerId, sdp ->
            signalingClient.send(ScreenLinkProtocol.buildPeerSdpSignal(peerId, "offer", sdp))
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

    init {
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
        typingClearJobs.values.forEach { it.cancel() }
        typingClearJobs.clear()
        mediaRequestTimeoutJobs.values.forEach { it.cancel() }
        mediaRequestTimeoutJobs.clear()
        mediaRequestConversationIds.clear()
        incomingMediaBuffers.clear()
        mediaMetaById.clear()
        seenIncomingInviteIds.clear()
        pendingFriendInviteIds.clear()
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
        if (_uiState.value.appUpdateState.checking || _uiState.value.appUpdateState.downloading) return
        _uiState.update { state ->
            state.copy(
                appUpdateState = state.appUpdateState.copy(
                    checking = true,
                    statusMessage = if (manual) "Verificando atualizações…" else state.appUpdateState.statusMessage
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
                        val isSameVersion = current.available?.version == found.version
                        val nextDownloadedPath = if (isSameVersion) current.downloadedFilePath else null
                        state.copy(
                            appUpdateState = current.copy(
                                checking = false,
                                available = found,
                                downloadedFilePath = nextDownloadedPath,
                                dismissed = if (manual) false else (isSameVersion && current.dismissed),
                                updateCheckError = null,
                                updateOfferUnverified = false,
                                statusMessage = "Nova versão v${found.version} disponível"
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
                                statusMessage = if (manual) "Você já está na versão mais recente" else ""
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
                                statusMessage = when {
                                    preserveOffer && manual ->
                                        "Não foi possível verificar agora. Oferta anterior mantida sem nova confirmação."
                                    preserveOffer -> current.statusMessage
                                    manual -> result.reason
                                    else -> ""
                                }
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
                                statusMessage = when {
                                    preserveOffer && manual ->
                                        "Não foi possível confirmar a nova publicação. Oferta anterior mantida sem nova confirmação."
                                    preserveOffer -> current.statusMessage
                                    manual -> result.reason
                                    else -> ""
                                }
                            )
                        )
                    }
                }
            }
        }
    }

    fun downloadAndInstallUpdate(context: Context) {
        val currentUpdate = _uiState.value.appUpdateState
        if (currentUpdate.downloading) return
        val appCtx = context.applicationContext
        val existingPath = currentUpdate.downloadedFilePath
        if (!existingPath.isNullOrBlank()) {
            val existingFile = File(existingPath)
            if (existingFile.isFile && existingFile.length() > 0L) {
                handleUpdateInstallResult(appUpdateManager.launchInstaller(appCtx, existingFile))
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
        viewModelScope.launch {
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
            UpdateInstallResult.VERSION_NOT_NEWER ->
                "O pacote baixado não é mais novo que a versão instalada."
            UpdateInstallResult.INVALID_APK ->
                "O arquivo de atualização é inválido ou está corrompido."
            UpdateInstallResult.FAILED -> "Não foi possível abrir o instalador."
        }
        val shouldClearDownloaded = result == UpdateInstallResult.INCOMPATIBLE_PACKAGE ||
            result == UpdateInstallResult.VERSION_NOT_NEWER ||
            result == UpdateInstallResult.INVALID_APK
        _uiState.update { state ->
            state.copy(
                appUpdateState = state.appUpdateState.copy(
                    downloadedFilePath = if (shouldClearDownloaded) null else state.appUpdateState.downloadedFilePath,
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
                directSearchLoading = false,
                conversations = state.conversations.map { conv ->
                    if (conv.id == convId) conv.copy(unreadCount = 0) else conv
                }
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
                localDb.markConversationRead(ownerId, convId)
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

    fun sendDirectMessage(rawText: String, replyTo: ReplyPreview? = null): Boolean {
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

        notifyDirectTyping(false)

        val message = ChatMessage(
            id = messageId,
            senderId = selfId,
            senderName = senderName,
            text = text,
            sentAt = now,
            delivery = ChatDelivery.SENT,
            replyTo = replyTo
        )
        val meta = ConversationMeta(
            kind = "dm",
            peerUserId = peerUserId,
            title = friendProfile?.displayName ?: conv?.title ?: "Amigo",
            handle = friendProfile?.username ?: conv?.handle.orEmpty(),
            avatar = friendProfile?.avatar ?: conv?.avatar ?: "orbit"
        )

        // Optimistic local-first update (if viewing an older historical window, keep it clean until DB reload snaps to latest)
        val wasViewingOlderWindow = state.directHasNewerMessages
        _uiState.update { current ->
            if (current.activeDmConversationId == convId && !wasViewingOlderWindow) {
                current.copy(
                    activeDmMessages = MessageHistoryPaginator.mergeLiveMessage(
                        current = current.activeDmMessages,
                        incoming = message,
                        viewingOlderWindow = current.directHasNewerMessages
                    )
                )
            } else {
                current
            }
        }

        viewModelScope.launch {
            val (latestPage, savedConvs) = withContext(Dispatchers.IO) {
                localDb.saveMessage(
                    ownerAccountId = selfId,
                    conversationId = convId,
                    message = message,
                    incrementUnread = false,
                    conversationMeta = meta
                )
                val reloadedPage = if (wasViewingOlderWindow) {
                    localDb.getMessagesPage(selfId, convId, limit = MessageHistoryPaginator.DEFAULT_PAGE_SIZE)
                } else {
                    null
                }
                reloadedPage to localDb.listConversations(selfId)
            }
            if (currentAccountScope() != selfId) return@launch
            if (latestPage != null && _uiState.value.activeDmConversationId == convId) {
                activeDirectOlderCursor = latestPage.nextCursor
            }
            _uiState.update { current ->
                if (current.activeDmConversationId == convId) {
                    if (latestPage != null) {
                        current.copy(
                            activeDmMessages = latestPage.messages,
                            directHasOlderMessages = latestPage.hasMore,
                            directLoadingOlderMessages = false,
                            directHasNewerMessages = false,
                            conversations = savedConvs
                        )
                    } else {
                        current.copy(
                            activeDmMessages = MessageHistoryPaginator.mergeLiveMessage(
                                current = current.activeDmMessages,
                                incoming = message,
                                viewingOlderWindow = current.directHasNewerMessages
                            ),
                            conversations = savedConvs
                        )
                    }
                } else {
                    current.copy(conversations = savedConvs)
                }
            }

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
            val deliveredLive = liveDeferred.await()
            val queuedE2ee = queueDeferred.await()
            if (!deliveredLive && !queuedE2ee) {
                withContext(Dispatchers.IO) {
                    localDb.updateMessageDelivery(selfId, messageId, ChatDelivery.FAILED)
                }
                if (currentAccountScope() != selfId) return@launch
                _uiState.update { current ->
                    if (current.activeDmConversationId == convId) {
                        current.copy(
                            activeDmMessages = current.activeDmMessages.map { msg ->
                                if (msg.id == messageId) msg.copy(delivery = ChatDelivery.FAILED) else msg
                            }
                        )
                    } else {
                        current
                    }
                }
            }
        }
        return true
    }

    fun sendDirectMedia(uri: Uri, caption: String = "", replyTo: ReplyPreview? = null) {
        val state = _uiState.value
        val convId = state.activeDmConversationId ?: return
        val selfId = currentAccountScope() ?: return
        val conv = state.conversations.firstOrNull { it.id == convId }
        val peerUserId = conv?.peerUserId ?: AccountScopePolicy.extractPeerUserIdFromConversationId(convId) ?: return
        val friendProfile = state.friendsState.friends.firstOrNull { it.profile.id == peerUserId }?.profile
        val ownCloud = state.friendsState.ownProfile
        val senderName = ownCloud?.displayName?.ifBlank { state.profile.name } ?: state.profile.name
        val senderHandle = ownCloud?.username.orEmpty()
        val senderAvatar = if (state.profile.avatar.startsWith("data:image/", ignoreCase = true)) {
            "orbit"
        } else {
            ownCloud?.avatar?.ifBlank { state.profile.avatar } ?: state.profile.avatar
        }
        val normalizedCaption = ScreenLinkProtocol.normalizeChatText(caption)

        notifyDirectTyping(false)

        viewModelScope.launch {
            val preparedResult = withContext(Dispatchers.IO) {
                prepareMediaFromUri(uri)
            }
            val prepared = preparedResult.getOrElse { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Não foi possível preparar a mídia.")
                }
                return@launch
            }

            val now = System.currentTimeMillis()
            val messageId = "$selfId-$now-${ScreenLinkProtocol.randomBase64Url(4)}"
            val mediaId = "m-$now-${ScreenLinkProtocol.randomBase64Url(6)}"
            val totalChunks = max(1, (prepared.bytes.size + RealtimeDmClient.MEDIA_CHUNK_BYTES - 1) / RealtimeDmClient.MEDIA_CHUNK_BYTES)

            val savedFile = withContext(Dispatchers.IO) {
                localDb.saveMediaBytes(mediaId, prepared.bytes, prepared.mime)
            }

            val attachment = MediaAttachment(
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
                totalChunks = totalChunks
            )
            val message = ChatMessage(
                id = messageId,
                senderId = selfId,
                senderName = senderName,
                text = normalizedCaption,
                sentAt = now,
                delivery = ChatDelivery.PENDING,
                media = attachment,
                replyTo = replyTo
            )
            val meta = ConversationMeta(
                kind = "dm",
                peerUserId = peerUserId,
                title = friendProfile?.displayName ?: conv?.title ?: "Amigo",
                handle = friendProfile?.username ?: conv?.handle.orEmpty(),
                avatar = friendProfile?.avatar ?: conv?.avatar ?: "orbit"
            )

            val wasViewingOlderWindow = _uiState.value.activeDmConversationId == convId && _uiState.value.directHasNewerMessages
            val (latestPage, savedConvs) = withContext(Dispatchers.IO) {
                localDb.saveMessage(
                    ownerAccountId = selfId,
                    conversationId = convId,
                    message = message,
                    incrementUnread = false,
                    conversationMeta = meta
                )
                val reloaded = if (wasViewingOlderWindow) {
                    localDb.getMessagesPage(selfId, convId, limit = MessageHistoryPaginator.DEFAULT_PAGE_SIZE)
                } else {
                    null
                }
                reloaded to localDb.listConversations(selfId)
            }
            if (currentAccountScope() != selfId) return@launch
            if (latestPage != null && _uiState.value.activeDmConversationId == convId) {
                activeDirectOlderCursor = latestPage.nextCursor
            }
            _uiState.update { current ->
                if (current.activeDmConversationId == convId) {
                    if (latestPage != null) {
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
                } else {
                    current.copy(conversations = savedConvs)
                }
            }

            val relayResult = withContext(Dispatchers.IO) {
                runCatching {
                    val enc = E2eeCrypto.encryptMediaBytes(mediaId, prepared.bytes)
                    val path = supabaseRepo.uploadEncryptedMediaRelay(peerUserId, mediaId, enc.encryptedBytes)
                    if (path != null) Triple(path, enc.relayKeyB64, enc.relayIvB64) else null
                }.getOrNull()
            }

            val outgoingDm = IncomingDirectMessage(
                id = messageId,
                senderId = selfId,
                senderName = senderName,
                senderHandle = senderHandle,
                senderAvatar = senderAvatar,
                recipientId = peerUserId,
                text = normalizedCaption,
                sentAt = now,
                replyTo = replyTo?.let { DirectReplyPayload(it.id, it.senderName, it.text) },
                media = DirectMediaMetadata(
                    id = mediaId,
                    kind = when (prepared.kind) {
                        MediaKind.VIDEO -> "video"
                        MediaKind.AUDIO -> "audio"
                        MediaKind.IMAGE -> "image"
                    },
                    mime = prepared.mime,
                    name = prepared.name,
                    size = prepared.bytes.size.toLong(),
                    width = prepared.width,
                    height = prepared.height,
                    durationMs = prepared.durationMs,
                    totalChunks = totalChunks,
                    thumbBase64 = prepared.thumbBase64,
                    relayPath = relayResult?.first,
                    relayKeyB64 = relayResult?.second,
                    relayIvB64 = relayResult?.third
                )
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
            val headerOk = liveDeferred.await()
            val queuedE2ee = queueDeferred.await()
            // On-demand download: do NOT auto-stream chunks; wait for recipient's dm-media-req.
            markMessageDeliveryAndClearProgress(
                convId = convId,
                messageId = messageId,
                delivery = if (headerOk || queuedE2ee) ChatDelivery.SENT else ChatDelivery.FAILED
            )
        }
    }

    fun sendDirectAudio(file: File, durationMs: Long, replyTo: ReplyPreview? = null) {
        val state = _uiState.value
        val convId = state.activeDmConversationId ?: run {
            runCatching { file.delete() }
            return
        }
        val selfId = currentAccountScope() ?: run {
            runCatching { file.delete() }
            return
        }
        val conv = state.conversations.firstOrNull { it.id == convId }
        val peerUserId = conv?.peerUserId ?: AccountScopePolicy.extractPeerUserIdFromConversationId(convId) ?: run {
            runCatching { file.delete() }
            return
        }
        if (!file.isFile) {
            _uiState.update { it.copy(errorMessage = "Não foi possível ler o áudio gravado.") }
            return
        }
        val fileLen = file.length()
        if (fileLen <= 0L) {
            runCatching { file.delete() }
            _uiState.update { it.copy(errorMessage = "Áudio vazio — tente gravar novamente.") }
            return
        }
        if (fileLen > MAX_AUDIO_BYTES) {
            runCatching { file.delete() }
            showStatusNotice("Áudio muito grande (máx. 6 MB).")
            return
        }

        val friendProfile = state.friendsState.friends.firstOrNull { it.profile.id == peerUserId }?.profile
        val ownCloud = state.friendsState.ownProfile
        val senderName = ownCloud?.displayName?.ifBlank { state.profile.name } ?: state.profile.name
        val senderHandle = ownCloud?.username.orEmpty()
        val senderAvatar = if (state.profile.avatar.startsWith("data:image/", ignoreCase = true)) {
            "orbit"
        } else {
            ownCloud?.avatar?.ifBlank { state.profile.avatar } ?: state.profile.avatar
        }

        notifyDirectTyping(false)

        viewModelScope.launch {
            val savedResult = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = file.readBytes()
                    if (bytes.isEmpty() || bytes.size > MAX_AUDIO_BYTES) {
                        error("Tamanho de áudio inválido.")
                    }
                    val now = System.currentTimeMillis()
                    val messageId = "$selfId-$now-${ScreenLinkProtocol.randomBase64Url(4)}"
                    val mediaId = "a-$now-${ScreenLinkProtocol.randomBase64Url(6)}"
                    val savedFile = localDb.saveMediaBytes(mediaId, bytes, "audio/mp4")
                    Triple(messageId, mediaId, Triple(now, savedFile, bytes))
                }.also {
                    runCatching { file.delete() }
                }
            }
            val (messageId, mediaId, audioMeta) = savedResult.getOrElse { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Não foi possível salvar o áudio.")
                }
                return@launch
            }
            val (now, savedFile, audioBytes) = audioMeta
            val byteCount = audioBytes.size
            val safeDurationMs = durationMs.coerceIn(0L, MAX_AUDIO_DURATION_MS)
            val totalChunks = max(1, (byteCount + RealtimeDmClient.MEDIA_CHUNK_BYTES - 1) / RealtimeDmClient.MEDIA_CHUNK_BYTES)

            val attachment = MediaAttachment(
                id = mediaId,
                kind = MediaKind.AUDIO,
                mime = "audio/mp4",
                localPath = savedFile.absolutePath,
                name = "audio.m4a",
                size = byteCount.toLong(),
                width = 0,
                height = 0,
                durationMs = safeDurationMs,
                thumbBase64 = null,
                status = MediaStatus.READY,
                totalChunks = totalChunks
            )
            val message = ChatMessage(
                id = messageId,
                senderId = selfId,
                senderName = senderName,
                text = "",
                sentAt = now,
                delivery = ChatDelivery.PENDING,
                media = attachment,
                replyTo = replyTo
            )
            val meta = ConversationMeta(
                kind = "dm",
                peerUserId = peerUserId,
                title = friendProfile?.displayName ?: conv?.title ?: "Amigo",
                handle = friendProfile?.username ?: conv?.handle.orEmpty(),
                avatar = friendProfile?.avatar ?: conv?.avatar ?: "orbit"
            )

            val wasViewingOlderWindow = _uiState.value.activeDmConversationId == convId && _uiState.value.directHasNewerMessages
            val (latestPage, savedConvs) = withContext(Dispatchers.IO) {
                localDb.saveMessage(
                    ownerAccountId = selfId,
                    conversationId = convId,
                    message = message,
                    incrementUnread = false,
                    conversationMeta = meta
                )
                val reloaded = if (wasViewingOlderWindow) {
                    localDb.getMessagesPage(selfId, convId, limit = MessageHistoryPaginator.DEFAULT_PAGE_SIZE)
                } else {
                    null
                }
                reloaded to localDb.listConversations(selfId)
            }
            if (currentAccountScope() != selfId) return@launch
            if (latestPage != null && _uiState.value.activeDmConversationId == convId) {
                activeDirectOlderCursor = latestPage.nextCursor
            }
            _uiState.update { current ->
                if (current.activeDmConversationId == convId) {
                    if (latestPage != null) {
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
                } else {
                    current.copy(conversations = savedConvs)
                }
            }

            val relayResult = withContext(Dispatchers.IO) {
                runCatching {
                    val enc = E2eeCrypto.encryptMediaBytes(mediaId, audioBytes)
                    val path = supabaseRepo.uploadEncryptedMediaRelay(peerUserId, mediaId, enc.encryptedBytes)
                    if (path != null) Triple(path, enc.relayKeyB64, enc.relayIvB64) else null
                }.getOrNull()
            }

            val outgoingDm = IncomingDirectMessage(
                id = messageId,
                senderId = selfId,
                senderName = senderName,
                senderHandle = senderHandle,
                senderAvatar = senderAvatar,
                recipientId = peerUserId,
                text = "",
                sentAt = now,
                replyTo = replyTo?.let { DirectReplyPayload(it.id, it.senderName, it.text) },
                media = DirectMediaMetadata(
                    id = mediaId,
                    kind = "audio",
                    mime = "audio/mp4",
                    name = "audio.m4a",
                    size = byteCount.toLong(),
                    width = 0,
                    height = 0,
                    durationMs = safeDurationMs,
                    totalChunks = totalChunks,
                    thumbBase64 = null,
                    relayPath = relayResult?.first,
                    relayKeyB64 = relayResult?.second,
                    relayIvB64 = relayResult?.third
                )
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
            val headerOk = liveDeferred.await()
            val queuedE2ee = queueDeferred.await()
            // On-demand download: do NOT auto-stream chunks; wait for recipient's dm-media-req.
            markMessageDeliveryAndClearProgress(
                convId = convId,
                messageId = messageId,
                delivery = if (headerOk || queuedE2ee) ChatDelivery.SENT else ChatDelivery.FAILED
            )
        }
    }

    private suspend fun markMessageDeliveryAndClearProgress(
        convId: String,
        messageId: String,
        delivery: ChatDelivery
    ) {
        val ownerId = currentAccountScope() ?: return
        withContext(Dispatchers.IO) {
            localDb.updateMessageDelivery(ownerId, messageId, delivery)
        }
        if (currentAccountScope() != ownerId) return
        _uiState.update { current ->
            current.copy(
                mediaTransferProgress = current.mediaTransferProgress - messageId,
                activeDmMessages = if (current.activeDmConversationId == convId) {
                    current.activeDmMessages.map { msg ->
                        if (msg.id == messageId) msg.copy(delivery = delivery) else msg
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
        if (dm.senderId.isBlank() || dm.senderId == selfId) return
        val normalizedText = ScreenLinkProtocol.normalizeChatText(dm.text)
        val dmMedia = dm.media
        if (normalizedText.isBlank() && dmMedia == null) return

        val convId = AccountScopePolicy.scopedConversationId(selfId, dm.senderId)
        val isOpen = _uiState.value.activeDmConversationId == convId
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

        val (inserted, convs) = withContext(Dispatchers.IO) {
            val wasInserted = localDb.saveMessage(
                ownerAccountId = selfId,
                conversationId = convId,
                message = message,
                incrementUnread = !isOpen,
                conversationMeta = meta
            )
            if (isOpen) {
                localDb.markConversationRead(selfId, convId)
            }
            wasInserted to localDb.listConversations(selfId)
        }
        if (currentAccountScope() != selfId) return
        withContext(Dispatchers.Main) {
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
            if (inserted && convId !in _uiState.value.mutedConversationIds) {
                playCue(CallSoundCue.PARTICIPANT_JOINED)
            }
        }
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

    private fun prepareMediaFromUri(uri: Uri): Result<PreparedMedia> = runCatching {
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
            val outWidth = scaled.width
            val outHeight = scaled.height

            val jpegStream = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, IMAGE_JPEG_QUALITY, jpegStream)
            val jpegBytes = jpegStream.toByteArray()

            val thumb = scaleDownBitmap(scaled, THUMB_MAX_DIM)
            val thumbDataUrl = encodeBitmapThumbDataUrl(thumb)

            if (thumb !== scaled) thumb.recycle()
            if (scaled !== rotated) scaled.recycle()
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()

            PreparedMedia(
                kind = MediaKind.IMAGE,
                mime = "image/jpeg",
                name = displayName.ifBlank { "foto.jpg" }.substringBeforeLast('.') + ".jpg",
                bytes = jpegBytes,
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
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                localDb.updateMessageDelivery(ownerId, ack.messageId, ChatDelivery.DELIVERED)
            }
            if (currentAccountScope() != ownerId) return@launch
            _uiState.update { state ->
                if (state.activeDmMessages.any { it.id == ack.messageId }) {
                    state.copy(
                        activeDmMessages = state.activeDmMessages.map { msg ->
                            if (msg.id == ack.messageId) msg.copy(delivery = ChatDelivery.DELIVERED) else msg
                        }
                    )
                } else {
                    state
                }
            }
        }
    }

    fun toggleMuteConversation(conversationId: String) {
        if (conversationId.isBlank()) return
        val current = _uiState.value.mutedConversationIds
        val nowMuted = conversationId !in current
        val updated = if (nowMuted) current + conversationId else current - conversationId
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
        viewModelScope.launch {
            incomingMediaBuffers.clear()
            mediaMetaById.clear()
            mediaRequestTimeoutJobs.values.forEach { it.cancel() }
            mediaRequestTimeoutJobs.clear()
            mediaRequestConversationIds.clear()
            roomChatTimeoutJobs.values.forEach { it.cancel() }
            roomChatTimeoutJobs.clear()
            roomChatTracker.clear()
            val (convs, stats) = withContext(Dispatchers.IO) {
                localDb.clearAllLocalData(ownerId)
                localDb.listConversations(ownerId) to localDb.getStorageStats(ownerId)
            }
            if (currentAccountScope() != ownerId) return@launch
            resetDirectHistoryState()
            _uiState.update { state ->
                state.copy(
                    conversations = convs,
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
        val (exported, skipped, total) = withContext(Dispatchers.IO) {
            val files = localDb.listLocalMediaFiles(ownerId)
            if (files.isEmpty()) return@withContext Triple(0, 0, 0)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return@withContext Triple(0, 0, -1)
            }

            val resolver = appContext.contentResolver
            var exportedCount = 0
            var skippedCount = 0

            for ((file, mime, displayName) in files) {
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
                    skippedCount += 1
                    continue
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val insertedUri = runCatching { resolver.insert(collection, values) }.getOrNull()
                if (insertedUri != null) {
                    val copied = runCatching {
                        resolver.openOutputStream(insertedUri)?.use { output ->
                            file.inputStream().use { input -> input.copyTo(output) }
                        } ?: error("OutputStream unavailable")
                        val finalize = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                        resolver.update(insertedUri, finalize, null, null)
                        true
                    }.getOrDefault(false)

                    if (copied) {
                        exportedCount += 1
                    } else {
                        runCatching { resolver.delete(insertedUri, null, null) }
                    }
                }
            }
            Triple(exportedCount, skippedCount, files.size)
        }

        val notice = when {
            total == -1 -> "Exportação automática requer Android 10 ou superior."
            total == 0 -> "Nenhuma mídia local para salvar na galeria."
            exported > 0 -> {
                val noun = if (exported == 1) "arquivo salvo" else "arquivos salvos"
                "$exported $noun em Pictures/Movies/Music › ScreenLink"
            }
            skipped > 0 -> "Todas as mídias já estão salvas na galeria."
            else -> "Não foi possível salvar as mídias na galeria."
        }
        showStatusNotice(notice)
        return exported
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    fun onAppForeground() {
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
        payload: JsonObject
    ): Boolean {
        val selfId = supabaseRepo.currentUserId ?: return false
        if (recipientId.isBlank() || messageId.isBlank()) return false
        val devices = supabaseRepo.fetchRecipientE2eeDevices(recipientId)
        if (devices.isEmpty()) return false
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
        if (rows.isEmpty()) return false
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
        val snap = supabaseRepo.fetchFriendsSnapshot() ?: return
        if (currentAccountScope() != ownerId) return
        for (inv in snap.incomingInvites) {
            if (seenIncomingInviteIds.add(inv.id)) {
                playCue(CallSoundCue.PARTICIPANT_JOINED)
            }
        }
        val syncedConversations = withContext(Dispatchers.IO) {
            for (friend in snap.friends) {
                localDb.upsertConversation(
                    ownerAccountId = ownerId,
                    id = AccountScopePolicy.scopedConversationId(ownerId, friend.profile.id),
                    kind = "dm",
                    peerUserId = friend.profile.id,
                    title = friend.profile.displayName,
                    handle = friend.profile.username,
                    avatar = friend.profile.avatar
                )
            }
            localDb.listConversations(ownerId)
        }
        if (currentAccountScope() != ownerId) return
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
                    incomingInvites = snap.incomingInvites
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
        if (!supabaseRepo.isSignedIn) return
        _uiState.update { state ->
            state.copy(
                friendsState = state.friendsState.copy(
                    invitedFriendIds = state.friendsState.invitedFriendIds + friendId
                )
            )
        }
        viewModelScope.launch {
            delay(3_500L)
            _uiState.update { state ->
                state.copy(
                    friendsState = state.friendsState.copy(
                        invitedFriendIds = state.friendsState.invitedFriendIds - friendId
                    )
                )
            }
        }

        val current = _uiState.value
        val activeSession = current.session
        if (current.mode == RoomMode.CONNECTED && activeSession != null && activeSession.invite.token.isNotBlank()) {
            viewModelScope.launch {
                supabaseRepo.sendDirectRoomInvite(
                    recipientId = friendId,
                    roomId = activeSession.invite.roomId,
                    roomToken = activeSession.invite.token,
                    joinCode = activeSession.joinCode
                )
            }
        } else {
            pendingFriendInviteIds.add(friendId)
            createRoom()
        }
    }

    fun acceptIncomingInvite(invite: IncomingRoomInvite) {
        _uiState.update { state ->
            state.copy(
                friendsState = state.friendsState.copy(
                    incomingInvites = state.friendsState.incomingInvites.filterNot { it.id == invite.id }
                )
            )
        }
        viewModelScope.launch {
            supabaseRepo.respondToRoomInvite(invite.id, "accepted")
        }
        joinWithInvite(app.screenlink.android.model.RoomInvite(invite.roomId, invite.roomToken))
    }

    fun declineIncomingInvite(invite: IncomingRoomInvite) {
        _uiState.update { state ->
            state.copy(
                friendsState = state.friendsState.copy(
                    incomingInvites = state.friendsState.incomingInvites.filterNot { it.id == invite.id }
                )
            )
        }
        viewModelScope.launch {
            supabaseRepo.respondToRoomInvite(invite.id, "declined")
        }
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

    fun createRoom(maxParticipants: Int = 8) {
        val invite = ScreenLinkProtocol.createPrivateInvite()
        val ownerKey = ScreenLinkProtocol.createOwnerKey()
        val owned = OwnedRoomSession(
            invite = invite,
            ownerKey = ownerKey,
            maxParticipants = maxParticipants.coerceIn(2, 8)
        )
        preferences.saveOwnedSession(owned)
        startSession(
            ActiveSession(
                invite = invite,
                ownerKey = ownerKey,
                maxParticipants = owned.maxParticipants
            )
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
            _uiState.update { it.copy(errorMessage = "Cole um código (ex.: ABC123) ou link de sala válido.") }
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

    private fun startSession(session: ActiveSession) {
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
                unreadMessages = 0,
                focusedScreenPeerId = null,
                isFullscreen = false,
                microphoneEnabled = false,
                sharingScreen = false,
                screenSharePending = false,
                copiedFeedback = null,
                errorMessage = "",
                statusNotice = "",
                savedOwnerSession = preferences.loadOwnedSession()
            )
        }
        signalingClient.connect(_uiState.value.serverOrigin)
    }

    fun retryConnection() {
        if (_uiState.value.session == null) return
        _uiState.update { it.copy(errorMessage = "", mode = RoomMode.CONNECTING) }
        signalingClient.reconnectNow()
    }

    fun leaveRoom(closeForEveryone: Boolean = false) {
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
        if (shouldClose) {
            preferences.clearOwnedSession()
        }
        signalingClient.disconnect(1000, if (shouldClose) "Room closed" else "Participant left")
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
        if (active && !_uiState.value.sharingScreen && _uiState.value.mode == RoomMode.CONNECTED) {
            CallForegroundService.updateForCallOnly(appContext, _uiState.value.joinCode)
        }
        updateSelfParticipantState(microphoneEnabled = active)
    }

    fun enableMicrophoneAfterPermission() {
        if (_uiState.value.mode == RoomMode.LANDING || _uiState.value.mode == RoomMode.ERROR) return
        val active = webRtcManager.setMicrophoneEnabled(true)
        playCue(CallSoundCue.MICROPHONE_ENABLED)
        _uiState.update { it.copy(microphoneEnabled = active) }
        if (active && !_uiState.value.sharingScreen) {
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

    fun markScreenSharePending(pending: Boolean) {
        if (pending) {
            beginScreenSharePreparation()
        } else {
            cancelScreenSharePreparation()
        }
    }

    fun startScreenShareWithProjection(resultData: Intent, token: Long? = null) {
        val effectiveToken = if (token != null) {
            if (!validateScreenShareConsent(token)) {
                cancelScreenSharePreparationInternal(token)
                return
            }
            token
        } else {
            beginScreenSharePreparation() ?: return
        }
        _uiState.update { it.copy(screenSharePending = true, errorMessage = "") }

        screenShareStartJob?.cancel()
        screenShareStartJob = viewModelScope.launch {
            CallForegroundService.startForMediaProjection(appContext, _uiState.value.joinCode)
            val ready = withTimeoutOrNull(4_000L) {
                CallForegroundService.mediaProjectionReady.first { it }
            } ?: false

            if (!validateScreenShareConsent(effectiveToken)) {
                if (isCurrentlyInConnectedRoom()) {
                    CallForegroundService.updateForCallOnly(appContext, _uiState.value.joinCode)
                } else {
                    CallForegroundService.stop(appContext)
                }
                cancelScreenSharePreparationInternal(effectiveToken)
                return@launch
            }

            if (!ready) {
                CallForegroundService.updateForCallOnly(appContext, _uiState.value.joinCode)
                screenShareGuard.cancelPreparation(effectiveToken)
                _uiState.update {
                    it.copy(
                        screenSharePending = false,
                        errorMessage = "Não foi possível preparar o serviço de captura de tela."
                    )
                }
                return@launch
            }

            val started = webRtcManager.startScreenShare(resultData)
            if (!validateScreenShareConsent(effectiveToken)) {
                if (started) {
                    webRtcManager.stopScreenShare()
                }
                if (isCurrentlyInConnectedRoom()) {
                    CallForegroundService.updateForCallOnly(appContext, _uiState.value.joinCode)
                } else {
                    CallForegroundService.stop(appContext)
                }
                cancelScreenSharePreparationInternal(effectiveToken)
                return@launch
            }

            screenShareGuard.cancelPreparation(effectiveToken)
            if (started) {
                playCue(CallSoundCue.SCREEN_STARTED)
                _uiState.update { it.copy(sharingScreen = true, screenSharePending = false) }
                updateSelfParticipantState(sharing = true)
            } else {
                CallForegroundService.updateForCallOnly(appContext, _uiState.value.joinCode)
                _uiState.update {
                    it.copy(
                        sharingScreen = false,
                        screenSharePending = false,
                        errorMessage = "Não foi possível iniciar a captura de tela neste dispositivo."
                    )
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
        if (text.isBlank() || state.selfId.isBlank() || state.mode == RoomMode.ERROR) return false

        val recipients = state.remoteParticipants.map { it.id }
        val message = ChatMessage(
            id = "${state.selfId}-${System.currentTimeMillis()}-${ScreenLinkProtocol.randomBase64Url(4)}",
            senderId = state.selfId,
            senderName = state.profile.name,
            text = text,
            sentAt = System.currentTimeMillis(),
            delivery = if (recipients.isEmpty()) ChatDelivery.SENT else ChatDelivery.PENDING
        )
        val initialDelivery = roomChatTracker.trackOutgoing(message, recipients.toSet())
        appendChatMessage(message.copy(delivery = initialDelivery))

        if (recipients.isNotEmpty()) {
            val sentAny = dispatchRoomChatMessage(message, recipients)
            val nextDelivery = roomChatTracker.markSendResult(message.id, sentAny)
            if (nextDelivery != null) {
                updateChatDelivery(message.id, nextDelivery)
                if (nextDelivery == ChatDelivery.RECOVERING) {
                    scheduleRoomChatRecoveryTimeout(message.id)
                }
            }
        }
        return true
    }

    fun retryRoomChatMessage(messageId: String): Boolean {
        val state = _uiState.value
        if (messageId.isBlank() || state.selfId.isBlank() || state.mode == RoomMode.ERROR) return false
        val recipients = state.remoteParticipants.map { it.id }
        val fallback = state.chatMessages.firstOrNull {
            it.id == messageId && it.senderId == state.selfId && it.delivery == ChatDelivery.FAILED
        }
        val retryMessage = roomChatTracker.prepareManualRetry(
            messageId = messageId,
            currentRecipients = recipients.toSet(),
            fallbackMessage = fallback
        ) ?: run {
            if (fallback != null && recipients.isEmpty()) {
                showStatusNotice("Nenhum participante conectado para reenviar.")
            }
            return false
        }
        updateChatDelivery(messageId, ChatDelivery.PENDING)
        val sentAny = dispatchRoomChatMessage(retryMessage, recipients)
        val nextDelivery = roomChatTracker.markSendResult(messageId, sentAny)
        if (nextDelivery != null) {
            updateChatDelivery(messageId, nextDelivery)
            if (nextDelivery == ChatDelivery.RECOVERING) {
                scheduleRoomChatRecoveryTimeout(messageId)
            } else {
                roomChatTimeoutJobs.remove(messageId)?.cancel()
            }
        }
        return true
    }

    private fun dispatchRoomChatMessage(message: ChatMessage, recipients: List<String>): Boolean {
        val wirePayload = ScreenLinkProtocol.buildDataChannelMessage(message)
        var sentAny = false
        var missingDirect = false
        for (peerId in recipients) {
            if (webRtcManager.sendChatDataChannel(peerId, wirePayload)) {
                sentAny = true
            } else {
                missingDirect = true
            }
        }
        if (missingDirect) {
            val fallbackSent = signalingClient.send(ScreenLinkProtocol.buildChatFallback(message))
            sentAny = sentAny || fallbackSent
        }
        return sentAny
    }

    private fun scheduleRoomChatRecoveryTimeout(messageId: String) {
        roomChatTimeoutJobs.remove(messageId)?.cancel()
        roomChatTimeoutJobs[messageId] = viewModelScope.launch {
            delay(RoomChatDeliveryTracker.DEFAULT_RECOVERY_TIMEOUT_MS)
            val expiredIds = roomChatTracker.checkTimeouts()
            for (expiredId in expiredIds) {
                roomChatTimeoutJobs.remove(expiredId)
                updateChatDelivery(expiredId, ChatDelivery.FAILED)
            }
        }
    }

    private fun retryRecoveringRoomMessages(connectedPeerIds: Set<String>) {
        if (connectedPeerIds.isEmpty()) return
        val toRetry = roomChatTracker.markTransportRecovered(connectedPeerIds)
        for (msg in toRetry) {
            val sentAny = dispatchRoomChatMessage(msg, connectedPeerIds.toList())
            val next = roomChatTracker.markSendResult(msg.id, sentAny)
            if (next != null) {
                updateChatDelivery(msg.id, next)
                if (next == ChatDelivery.RECOVERING) {
                    scheduleRoomChatRecoveryTimeout(msg.id)
                } else {
                    roomChatTimeoutJobs.remove(msg.id)?.cancel()
                }
            }
        }
    }

    fun currentInviteLink(): String? {
        val invite = _uiState.value.session?.invite ?: return null
        if (invite.token.isBlank()) return null
        return ScreenLinkProtocol.inviteUrl(invite, _uiState.value.serverOrigin)
    }

    private fun handleSignalingConnected() {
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
        signalingClient.send(payload)
    }

    private fun handleServerEvent(event: ServerEvent) {
        when (event) {
            is ServerEvent.RoomReady -> {
                hasJoinedRoom = true
                val currentSession = _uiState.value.session ?: return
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

                val roomId = event.invite.roomId
                if (roomId.isNotBlank()) {
                    val roomOwnerId = currentRoomOwnerScope()
                    val roomConvId = AccountScopePolicy.scopedRoomConversationId(roomOwnerId, roomId)
                    val roomTitle = if (event.joinCode.isNotBlank()) "Sala ${event.joinCode.uppercase()}" else "Sala"
                    viewModelScope.launch {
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
                            localDb.getMessages(roomOwnerId, roomConvId)
                        }
                        if (stored.isNotEmpty() && _uiState.value.session?.invite?.roomId == roomId) {
                            val fresh = stored.filter { roomChatTracker.recordKnownId(it.id) }
                            if (fresh.isNotEmpty()) {
                                _uiState.update { state ->
                                    val merged = (state.chatMessages + fresh)
                                        .sortedWith(compareBy<ChatMessage> { it.sentAt }.thenBy { it.id })
                                        .takeLast(ScreenLinkProtocol.CHAT_LIMIT)
                                    state.copy(chatMessages = merged)
                                }
                            }
                        }
                    }
                }

                if (event.resumed) {
                    val activeRemoteIds = event.participants
                        .filter { it.id != event.selfId && it.connected }
                        .map { it.id }
                        .toSet()
                    webRtcManager.prunePeers(activeRemoteIds)
                    retryRecoveringRoomMessages(activeRemoteIds)
                }

                for (participant in event.participants) {
                    if (participant.id != event.selfId && participant.connected) {
                        webRtcManager.createPeer(participant.id, initiator = true)
                    }
                }
                if (event.resumed) {
                    webRtcManager.restartDisconnectedPeers()
                }
                if (pendingFriendInviteIds.isNotEmpty() && supabaseRepo.isSignedIn && event.invite.token.isNotBlank()) {
                    val queued = pendingFriendInviteIds.toList()
                    pendingFriendInviteIds.clear()
                    viewModelScope.launch {
                        for (recipientId in queued) {
                            supabaseRepo.sendDirectRoomInvite(
                                recipientId = recipientId,
                                roomId = event.invite.roomId,
                                roomToken = event.invite.token,
                                joinCode = event.joinCode
                            )
                        }
                    }
                }
                sendSelfMediaState()
            }

            is ServerEvent.ParticipantJoined -> {
                participantsMap[event.participant.id] = event.participant
                publishParticipants()
                playCue(CallSoundCue.PARTICIPANT_JOINED)
                appendSystemMessage("${event.participant.name} entrou na chamada.")
            }

            is ServerEvent.ParticipantLeft -> {
                val removed = participantsMap.remove(event.peerId)
                webRtcManager.destroyPeer(event.peerId)
                val disconnectResult = roomChatTracker.onPeerDisconnected(event.peerId)
                for (id in disconnectResult.deliveredIds) {
                    roomChatTimeoutJobs.remove(id)?.cancel()
                    updateChatDelivery(id, ChatDelivery.DELIVERED)
                }
                for (id in disconnectResult.recoveringIds) {
                    updateChatDelivery(id, ChatDelivery.RECOVERING)
                    scheduleRoomChatRecoveryTimeout(id)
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
                if (callSoundConnectedPlayed) playCue(CallSoundCue.CALL_DISCONNECTED)
                callSoundConnectedPlayed = false
                screenShareStartJob?.cancel()
                screenShareStartJob = null
                screenShareGuard.invalidateSession()
                roomChatTimeoutJobs.values.forEach { it.cancel() }
                roomChatTimeoutJobs.clear()
                if (_uiState.value.isOwner) preferences.clearOwnedSession()
                webRtcManager.leaveCallCleanup()
                CallForegroundService.stop(appContext)
                hasJoinedRoom = false
                _uiState.update {
                    it.copy(
                        mode = RoomMode.ERROR,
                        signalingConnected = false,
                        sharingScreen = false,
                        screenSharePending = false,
                        microphoneEnabled = false,
                        errorMessage = "O criador encerrou a sala.",
                        savedOwnerSession = preferences.loadOwnedSession()
                    )
                }
            }

            is ServerEvent.Pong -> Unit

            is ServerEvent.Error -> {
                val fatal = _uiState.value.selfId.isBlank() ||
                    event.code == "ROOM_NOT_FOUND" ||
                    event.code == "ROOM_FULL" ||
                    event.code == "HOST_OFFLINE"
                if (fatal) {
                    screenShareStartJob?.cancel()
                    screenShareStartJob = null
                    screenShareGuard.invalidateSession()
                    roomChatTimeoutJobs.values.forEach { it.cancel() }
                    roomChatTimeoutJobs.clear()
                    if (_uiState.value.isOwner && event.code == "ROOM_NOT_FOUND") {
                        preferences.clearOwnedSession()
                    }
                    webRtcManager.leaveCallCleanup()
                    CallForegroundService.stop(appContext)
                    hasJoinedRoom = false
                }
                _uiState.update {
                    it.copy(
                        mode = if (fatal) RoomMode.ERROR else it.mode,
                        signalingConnected = if (fatal) false else it.signalingConnected,
                        screenSharePending = if (fatal) false else it.screenSharePending,
                        errorMessage = event.message,
                        savedOwnerSession = preferences.loadOwnedSession()
                    )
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
        if (delivery != ChatDelivery.PENDING && delivery != ChatDelivery.RECOVERING) {
            val roomOwnerId = currentRoomOwnerScope()
            viewModelScope.launch(Dispatchers.IO) {
                localDb.updateMessageDelivery(roomOwnerId, messageId, delivery)
            }
        }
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
        val isOwn = message.senderId == _uiState.value.selfId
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
            state.copy(chatMessages = nextMessages, unreadMessages = nextUnread)
        }
        val roomId = activeSession?.invite?.roomId
        if (!roomId.isNullOrBlank() && !message.system) {
            val roomOwnerId = currentRoomOwnerScope()
            val roomConvId = AccountScopePolicy.scopedRoomConversationId(roomOwnerId, roomId)
            val roomTitle = activeSession.joinCode.uppercase().takeIf { it.isNotBlank() }?.let { "Sala $it" } ?: "Sala"
            viewModelScope.launch(Dispatchers.IO) {
                localDb.saveMessage(
                    ownerAccountId = roomOwnerId,
                    conversationId = roomConvId,
                    message = message,
                    incrementUnread = false,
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
