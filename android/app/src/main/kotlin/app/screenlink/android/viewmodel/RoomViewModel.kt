package app.screenlink.android.viewmodel

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.screenlink.android.audio.CallSoundCue
import app.screenlink.android.audio.CallSoundPlayer
import app.screenlink.android.data.ProfilePreferences
import app.screenlink.android.data.SupabaseRepository
import app.screenlink.android.model.ActiveSession
import app.screenlink.android.model.AudioSettings
import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.FriendsUiState
import app.screenlink.android.model.IncomingRoomInvite
import app.screenlink.android.model.OwnedRoomSession
import app.screenlink.android.model.RoomEntry
import app.screenlink.android.model.RoomMode
import app.screenlink.android.model.RoomParticipant
import app.screenlink.android.model.RoomProfile
import app.screenlink.android.model.ScreenShareSettings
import app.screenlink.android.model.VideoFps
import app.screenlink.android.model.VideoResolution
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.protocol.DataChannelChatEvent
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.protocol.ServerEvent
import app.screenlink.android.service.CallForegroundService
import app.screenlink.android.webrtc.SignalingClient
import app.screenlink.android.webrtc.WebRtcManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.EglBase
import org.webrtc.VideoTrack
import java.util.concurrent.ConcurrentHashMap

class RoomViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val preferences = ProfilePreferences(appContext)
    private val supabaseRepo = SupabaseRepository(appContext)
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
            friendsState = FriendsUiState(signedIn = supabaseRepo.isSignedIn)
        )
    )
    val uiState: StateFlow<RoomUiState> = _uiState.asStateFlow()

    private val participantsMap = LinkedHashMap<String, RoomParticipant>()
    private val seenChatIds = LinkedHashSet<String>()
    private val pendingChatAcks = ConcurrentHashMap<String, MutableSet<String>>()
    private val seenIncomingInviteIds = LinkedHashSet<String>()
    private val pendingFriendInviteIds = LinkedHashSet<String>()
    private var copyFeedbackJob: Job? = null
    private var friendsPollingJob: Job? = null
    @Volatile
    private var chatSheetOpen = false
    @Volatile
    private var hasJoinedRoom = false
    @Volatile
    private var callSoundConnectedPlayed = false

    private val signalingClient = SignalingClient(
        scope = viewModelScope,
        onConnected = ::handleSignalingConnected,
        onEvent = { event -> viewModelScope.launch(Dispatchers.Main) { handleServerEvent(event) } },
        onDisconnected = { code, _ ->
            viewModelScope.launch(Dispatchers.Main) {
                if (code != 1000 && _uiState.value.session != null) {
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
        if (supabaseRepo.isSignedIn) {
            bootstrapSignedInSocial()
        }
    }

    private fun bootstrapSignedInSocial() {
        viewModelScope.launch {
            val local = _uiState.value.profile
            val cloud = supabaseRepo.ensureOwnProfile(
                displayName = local.name,
                avatar = local.avatar,
                statusText = local.status
            )
            if (cloud != null) {
                val synced = RoomProfile(
                    name = ScreenLinkProtocol.normalizeName(cloud.displayName),
                    avatar = ScreenLinkProtocol.normalizeAvatar(cloud.avatar),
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
                if (tick % 11 == 0) {
                    supabaseRepo.touchHeartbeat()
                }
                refreshFriendsNow()
            }
        }
    }

    private suspend fun refreshFriendsNow() {
        val snap = supabaseRepo.fetchFriendsSnapshot() ?: return
        for (inv in snap.incomingInvites) {
            if (seenIncomingInviteIds.add(inv.id)) {
                playCue(CallSoundCue.PARTICIPANT_JOINED)
            }
        }
        _uiState.update { state ->
            state.copy(
                friendsState = state.friendsState.copy(
                    signedIn = supabaseRepo.isSignedIn,
                    friends = snap.friends,
                    incomingRequests = snap.incomingRequests,
                    outgoingRequests = snap.outgoingRequests,
                    incomingInvites = snap.incomingInvites
                )
            )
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
        seenIncomingInviteIds.clear()
        pendingFriendInviteIds.clear()
        viewModelScope.launch {
            supabaseRepo.signOut()
            _uiState.update { it.copy(friendsState = FriendsUiState(signedIn = false)) }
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
        participantsMap.clear()
        seenChatIds.clear()
        pendingChatAcks.clear()
        webRtcManager.leaveCallCleanup()

        _uiState.update {
            it.copy(
                mode = RoomMode.CONNECTING,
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
        participantsMap.clear()
        seenChatIds.clear()
        pendingChatAcks.clear()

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

    fun setOutputVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        val updated = _uiState.value.audioSettings.copy(outputVolume = clamped)
        preferences.saveAudioSettings(updated)
        webRtcManager.setOutputVolume(clamped)
        _uiState.update { it.copy(audioSettings = updated) }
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
        val updated = _uiState.value.audioSettings.copy(
            echoCancellation = echoCancellation,
            noiseSuppression = noiseSuppression,
            autoGainControl = autoGainControl
        )
        preferences.saveAudioSettings(updated)
        webRtcManager.updateVoiceProcessing(echoCancellation, noiseSuppression, autoGainControl)
        _uiState.update { it.copy(audioSettings = updated) }
    }

    fun setInterfaceSoundsEnabled(enabled: Boolean) {
        val updated = _uiState.value.audioSettings.copy(interfaceSoundsEnabled = enabled)
        preferences.saveAudioSettings(updated)
        _uiState.update { it.copy(audioSettings = updated) }
        if (enabled) playCue(CallSoundCue.CALL_CONNECTED, force = true)
    }

    fun testInterfaceSound() {
        playCue(CallSoundCue.CALL_CONNECTED, force = true)
    }

    fun setKeepScreenAwake(enabled: Boolean) {
        val updated = _uiState.value.audioSettings.copy(keepScreenAwake = enabled)
        preferences.saveAudioSettings(updated)
        _uiState.update { it.copy(audioSettings = updated) }
    }

    fun markScreenSharePending(pending: Boolean) {
        _uiState.update { it.copy(screenSharePending = pending) }
    }

    fun startScreenShareWithProjection(resultData: Intent) {
        if (_uiState.value.mode != RoomMode.CONNECTED) {
            _uiState.update { it.copy(screenSharePending = false) }
            return
        }
        _uiState.update { it.copy(screenSharePending = true, errorMessage = "") }

        viewModelScope.launch {
            CallForegroundService.startForMediaProjection(appContext, _uiState.value.joinCode)
            val ready = withTimeoutOrNull(4_000L) {
                CallForegroundService.mediaProjectionReady.first { it }
            } ?: false

            if (!ready) {
                CallForegroundService.updateForCallOnly(appContext, _uiState.value.joinCode)
                _uiState.update {
                    it.copy(
                        screenSharePending = false,
                        errorMessage = "Não foi possível preparar o serviço de captura de tela."
                    )
                }
                return@launch
            }

            val started = webRtcManager.startScreenShare(resultData)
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
        val wasSharing = _uiState.value.sharingScreen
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
        appendChatMessage(message)

        if (recipients.isNotEmpty()) {
            pendingChatAcks[message.id] = recipients.toMutableSet()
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
            if (sentAny) {
                updateChatDelivery(message.id, ChatDelivery.SENT)
            }
        }
        return true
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

                if (event.resumed) {
                    val activeRemoteIds = event.participants
                        .filter { it.id != event.selfId && it.connected }
                        .map { it.id }
                        .toSet()
                    webRtcManager.prunePeers(activeRemoteIds)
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
                if (_uiState.value.isOwner) preferences.clearOwnedSession()
                webRtcManager.leaveCallCleanup()
                CallForegroundService.stop(appContext)
                hasJoinedRoom = false
                _uiState.update {
                    it.copy(
                        mode = RoomMode.ERROR,
                        signalingConnected = false,
                        sharingScreen = false,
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
            !it.system && it.senderId == selfId && it.delivery != ChatDelivery.PENDING && it.delivery != ChatDelivery.FAILED
        }
        if (ownMessages.isEmpty()) return
        val payload = ScreenLinkProtocol.buildDataChannelHistory(ownMessages)
        webRtcManager.sendChatDataChannel(peerId, payload)
    }

    private fun acknowledgeChat(messageId: String, peerId: String) {
        val awaiting = pendingChatAcks[messageId] ?: return
        awaiting.remove(peerId)
        if (awaiting.isEmpty()) {
            pendingChatAcks.remove(messageId)
            updateChatDelivery(messageId, ChatDelivery.DELIVERED)
        }
    }

    private fun updateChatDelivery(messageId: String, delivery: ChatDelivery) {
        _uiState.update { state ->
            state.copy(
                chatMessages = state.chatMessages.map { msg ->
                    if (msg.id == messageId) msg.copy(delivery = delivery) else msg
                }
            )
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
        if (!seenChatIds.add(message.id)) return
        val isOwn = message.senderId == _uiState.value.selfId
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
        signalingClient.release()
        webRtcManager.release()
        soundPlayer.release()
        CallForegroundService.stop(appContext)
        super.onCleared()
    }
}
