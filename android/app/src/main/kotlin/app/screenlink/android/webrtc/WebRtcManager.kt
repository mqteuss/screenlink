package app.screenlink.android.webrtc

import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.projection.MediaProjection
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import app.screenlink.android.model.IceCandidateData
import app.screenlink.android.model.IceServerConfig
import app.screenlink.android.model.NetworkTelemetry
import app.screenlink.android.model.ScreenShareSettings
import app.screenlink.android.model.SessionDescriptionData
import app.screenlink.android.protocol.ScreenLinkProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.CandidatePairChangeEvent
import org.webrtc.Codec2HardwareVideoEncoderFactory
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.IceCandidateErrorEvent
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpParameters
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.RtpTransceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.VideoCapturer
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class WebRtcManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onLocalOffer: (peerId: String, sdp: SessionDescriptionData) -> Boolean,
    private val onLocalAnswer: (peerId: String, sdp: SessionDescriptionData) -> Unit,
    private val onLocalIceCandidate: (peerId: String, candidate: IceCandidateData) -> Unit,
    private val onDataChannelOpen: (peerId: String) -> Unit,
    private val onDataChannelMessage: (peerId: String, payload: String) -> Unit,
    private val onPeerConnectionCountChanged: (connectedCount: Int) -> Unit,
    private val onScreenShareStoppedExternally: () -> Unit,
    private val onTelemetryUpdated: (NetworkTelemetry) -> Unit
) {
    private data class PeerSession(
        val peerId: String,
        val pc: PeerConnection,
        val polite: Boolean,
        var callAudioSender: RtpSender? = null,
        var screenVideoSender: RtpSender? = null,
        var screenAudioSender: RtpSender? = null,
        var remoteCallAudioTrack: AudioTrack? = null,
        var remoteScreenAudioTrack: AudioTrack? = null,
        var remoteScreenVideoTrack: VideoTrack? = null,
        var chatChannel: DataChannel? = null,
        val queuedCandidates: MutableList<IceCandidate> = mutableListOf(),
        @Volatile var makingOffer: Boolean = false,
        @Volatile var ignoreOffer: Boolean = false,
        var networkLevel: Int = 0,
        var poorSamples: Int = 0,
        var healthySamples: Int = 0,
        var prevBytesSent: Long? = null,
        var prevFramesEncoded: Long? = null,
        var prevTimestampUs: Double? = null,
        var prevPacketsSent: Long? = null,
        var prevPacketsLost: Long? = null,
        val recovery: PeerRecoveryWindow = PeerRecoveryWindow(),
        var recoveryJob: Job? = null,
        var offerDeadlineJob: Job? = null,
        var rollbackInProgress: Boolean = false,
        var rollbackRevision: Long = 0L,
        var rollbackDeadlineJob: Job? = null,
        var deferredRemoteOffer: SessionDescriptionData? = null
    )

    private data class PeerStatsSnapshot(
        val rttMs: Int? = null,
        val loss: Double? = null,
        val codec: String? = null,
        val fps: Int? = null,
        val resolution: String? = null,
        val networkLevel: Int = 0
    )

    val eglBase: EglBase = EglBase.create()

    private val rtcExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ScreenLinkRtcThread").apply { isDaemon = true }
    }

    private val captureDispatcher = rtcExecutor.asCoroutineDispatcher()
    @Volatile private var activeScreenCaptureRequestId: Long? = null

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private var displayListener: DisplayManager.DisplayListener? = null
    private var lastCaptureDims: Pair<Int, Int>? = null
    private var capturedContentDims: Pair<Int, Int>? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var audioSessionConfigured = false

    private val audioDeviceModule: JavaAudioDeviceModule
    private val peerConnectionFactory: PeerConnectionFactory
    private val peers = ConcurrentHashMap<String, PeerSession>()
    private val peerCallbacks = CurrentPeerCallbacks<PeerSession>(::runRtc) { peers[it.peerId] }
    private val peerStatsSnapshots = ConcurrentHashMap<String, PeerStatsSnapshot>()
    // Owned by the same executor as the peers; socket OPEN is not a room admission.
    private var roomSignalingReady = false
    private val signalablePeers = mutableSetOf<String>()

    @Volatile
    private var selfId: String = ""
    @Volatile
    private var iceServers: List<PeerConnection.IceServer> = defaultIceServers()
    @Volatile
    private var screenSettings: ScreenShareSettings = ScreenShareSettings()
    @Volatile
    private var playbackMuted: Boolean = false
    @Volatile
    private var outputVolumePercent: Int = 100
    @Volatile
    private var echoCancellationEnabled: Boolean = true
    @Volatile
    private var noiseSuppressionEnabled: Boolean = true
    @Volatile
    private var autoGainControlEnabled: Boolean = true
    private val participantVolumes = ConcurrentHashMap<String, Int>()
    private val screenVolumes = ConcurrentHashMap<String, Int>()

    private var localAudioSource: AudioSource? = null
    private var localMicTrack: AudioTrack? = null
    private var screenCapturer: VideoCapturer? = null
    private var screenSurfaceHelper: SurfaceTextureHelper? = null
    private var screenVideoSource: VideoSource? = null
    private var localScreenVideoTrack: VideoTrack? = null
    private var statsJob: Job? = null

    private val _localScreenTrack = MutableStateFlow<VideoTrack?>(null)
    val localScreenTrack: StateFlow<VideoTrack?> = _localScreenTrack.asStateFlow()

    private val _remoteScreenTracks = MutableStateFlow<Map<String, VideoTrack>>(emptyMap())
    val remoteScreenTracks: StateFlow<Map<String, VideoTrack>> = _remoteScreenTracks.asStateFlow()

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        audioDeviceModule = JavaAudioDeviceModule.builder(context.applicationContext)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .createAudioDeviceModule()
        audioDeviceModule.setMicrophoneMute(true)

        val encoderFactory = Codec2HardwareVideoEncoderFactory(eglBase.eglBaseContext, enableH264HighProfile = true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        peerConnectionFactory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDeviceModule)
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
        Log.i(TAG, "PeerConnectionFactory initialized with Codec2HardwareVideoEncoderFactory")
    }

    private fun runRtc(block: () -> Unit) {
        try {
            rtcExecutor.execute {
                runCatching(block).onFailure { err ->
                    Log.e(TAG, "RTC task failed: ${err.message}", err)
                }
            }
        } catch (err: java.util.concurrent.RejectedExecutionException) {
            // release() may shut down the executor while a final native callback arrives.
            if (!rtcExecutor.isShutdown) throw err
        }
    }

    private fun runRtcBlocking(timeoutMs: Long = 2_000L, block: () -> Unit) {
        if (rtcExecutor.isShutdown) return
        val latch = CountDownLatch(1)
        rtcExecutor.execute {
            try {
                runCatching(block).onFailure { err ->
                    Log.e(TAG, "RTC blocking task failed: ${err.message}", err)
                }
            } finally {
                latch.countDown()
            }
        }
        runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }
    }

    fun configureRoom(selfId: String, serverConfigs: List<IceServerConfig>) {
        this.selfId = selfId
        val mapped = serverConfigs.flatMap { cfg ->
            if (cfg.urls.isEmpty()) emptyList()
            else {
                val builder = PeerConnection.IceServer.builder(cfg.urls)
                if (!cfg.username.isNullOrBlank()) builder.setUsername(cfg.username)
                if (!cfg.credential.isNullOrBlank()) builder.setPassword(cfg.credential)
                listOf(builder.createIceServer())
            }
        }.toMutableList()
        if (mapped.none { it.urls.any { u -> u.contains("stun.l.google.com") } }) {
            mapped.add(
                PeerConnection.IceServer.builder(
                    listOf("stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302")
                ).createIceServer()
            )
        }
        iceServers = if (mapped.isNotEmpty()) mapped else defaultIceServers()
        Log.i(TAG, "configureRoom selfId=$selfId iceServers=${iceServers.size}")
        configureAudioForCall(speakerphone = true)
        startStatsPolling()
    }

    fun updateScreenSettings(settings: ScreenShareSettings) {
        screenSettings = settings
        runRtc {
            resizeScreenCapture(settings)
            if (!settings.adaptiveBitrate) {
                peers.values.forEach {
                    it.networkLevel = 0
                    it.poorSamples = 0
                    it.healthySamples = 0
                }
            }
            reconfigureAllScreenSenders()
        }
    }

    fun setMicrophoneEnabled(enabled: Boolean): Boolean {
        if (enabled) {
            @Suppress("DEPRECATION")
            val currentSpeaker = audioManager?.isSpeakerphoneOn ?: true
            configureAudioForCall(speakerphone = currentSpeaker)
            audioDeviceModule.setMicrophoneMute(false)
            runRtc {
                if (localMicTrack == null) {
                    val (source, track) = createMicSourceAndTrack()
                    localAudioSource = source
                    localMicTrack = track
                    peers.values.forEach { session ->
                        runCatching { session.callAudioSender?.setTrack(track, false) }
                    }
                } else {
                    localMicTrack?.setEnabled(true)
                }
            }
            return true
        } else {
            audioDeviceModule.setMicrophoneMute(true)
            runRtc { localMicTrack?.setEnabled(false) }
            return false
        }
    }

    fun updateVoiceProcessing(
        echoCancellation: Boolean,
        noiseSuppression: Boolean,
        autoGainControl: Boolean
    ) {
        echoCancellationEnabled = echoCancellation
        noiseSuppressionEnabled = noiseSuppression
        autoGainControlEnabled = autoGainControl
        runRtc {
            val currentTrack = localMicTrack ?: return@runRtc
            val wasEnabled = currentTrack.enabled()
            val oldSource = localAudioSource
            val (newSource, newTrack) = createMicSourceAndTrack()
            newTrack.setEnabled(wasEnabled)
            localAudioSource = newSource
            localMicTrack = newTrack
            peers.values.forEach { session ->
                runCatching { session.callAudioSender?.setTrack(newTrack, false) }
            }
            runCatching { currentTrack.setEnabled(false) }
            runCatching { currentTrack.dispose() }
            runCatching { oldSource?.dispose() }
        }
    }

    private fun createMicSourceAndTrack(): Pair<AudioSource, AudioTrack> {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", echoCancellationEnabled.toString()))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", autoGainControlEnabled.toString()))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", noiseSuppressionEnabled.toString()))
            mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", noiseSuppressionEnabled.toString()))
        }
        val source = peerConnectionFactory.createAudioSource(constraints)
        val track = peerConnectionFactory.createAudioTrack("screenlink-mic", source)
        track.setEnabled(true)
        return source to track
    }

    fun setSpeakerphoneEnabled(enabled: Boolean): String {
        val am = audioManager ?: return if (enabled) "Alto-falante" else "Auricular"
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = am.availableCommunicationDevices
                val target = if (enabled) {
                    devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                } else {
                    devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                            it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                    } ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                }
                if (target != null) {
                    am.setCommunicationDevice(target)
                } else {
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = enabled
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = enabled
            }
        }
        return currentAudioRouteLabel(enabled)
    }

    fun currentAudioRouteLabel(speakerphoneFallback: Boolean = true): String {
        val am = audioManager ?: return if (speakerphoneFallback) "Alto-falante" else "Auricular"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val active = runCatching { am.communicationDevice }.getOrNull()
            if (active != null) {
                return when (active.type) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Alto-falante"
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth"
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET -> "Fone de ouvido"
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Auricular"
                    else -> if (speakerphoneFallback) "Alto-falante" else "Auricular"
                }
            }
        }
        return if (speakerphoneFallback) "Alto-falante" else "Auricular"
    }

    fun setPlaybackMuted(muted: Boolean) {
        playbackMuted = muted
        audioDeviceModule.setSpeakerMute(muted)
        runRtc {
            peers.values.forEach { session ->
                runCatching { session.remoteCallAudioTrack?.setEnabled(!muted) }
                runCatching { session.remoteScreenAudioTrack?.setEnabled(!muted) }
                applySessionVolumes(session)
            }
        }
    }

    fun setOutputVolume(percent: Int) {
        outputVolumePercent = percent.coerceIn(0, 150)
        runRtc {
            peers.values.forEach { applySessionVolumes(it) }
        }
    }

    fun setParticipantVolume(peerId: String, percent: Int) {
        participantVolumes[peerId] = percent.coerceIn(0, 100)
        runRtc {
            peers[peerId]?.let { applySessionVolumes(it) }
        }
    }

    fun setScreenVolume(peerId: String, percent: Int) {
        screenVolumes[peerId] = percent.coerceIn(0, 100)
        runRtc {
            peers[peerId]?.let { applySessionVolumes(it) }
        }
    }

    private fun applySessionVolumes(session: PeerSession) {
        val master = outputVolumePercent.coerceIn(0, 150) / 100.0
        val voice = (participantVolumes[session.peerId] ?: 100).coerceIn(0, 100) / 100.0
        val screen = (screenVolumes[session.peerId] ?: 100).coerceIn(0, 100) / 100.0
        runCatching { session.remoteCallAudioTrack?.setVolume(if (playbackMuted) 0.0 else master * voice) }
        runCatching { session.remoteScreenAudioTrack?.setVolume(if (playbackMuted) 0.0 else master * screen) }
    }

    internal suspend fun startScreenShare(mediaProjectionResultData: Intent, requestId: Long): CaptureStartResult =
        withContext(captureDispatcher) {
            ensureActive()
            stopScreenShareSync()
            val acquisition = ScreenCaptureAcquisitionScope<VideoCapturer, SurfaceTextureHelper, VideoSource, VideoTrack>()
            val projectionStopped = AtomicBoolean(false)
            var committed = false
            val stage = AtomicReference(CaptureStartupStage.TEXTURE)
            try {
                val callback = object : MediaProjection.Callback() {
                    override fun onCapturedContentResize(width: Int, height: Int) {
                        if (width <= 0 || height <= 0) return
                        runRtc {
                            if (activeScreenCaptureRequestId != requestId) return@runRtc
                            val observed = width to height
                            if (capturedContentDims == observed) return@runRtc
                            capturedContentDims = observed
                            resizeScreenCapture(screenSettings)
                        }
                    }

                    override fun onStop() {
                        projectionStopped.set(true)
                        scope.launch(Dispatchers.Main) {
                            if (activeScreenCaptureRequestId == requestId) {
                                Log.i(TAG, "Active MediaProjection stopped by OS")
                                onScreenShareStoppedExternally()
                            }
                        }
                    }
                }
                val capturer = acquisition.trackCapturer(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        ProjectionScreenCapturer(mediaProjectionResultData, callback, stage::set)
                    } else {
                        ScreenCapturerAndroid(mediaProjectionResultData, callback)
                    }
                )
                val surfaceHelper = acquisition.trackSurfaceHelper(
                    SurfaceTextureHelper.create("ScreenLinkCaptureThread", eglBase.eglBaseContext)
                )
                // Keep existing non-screencast cadence instead of slideshow-like throttling.
                stage.set(CaptureStartupStage.SOURCE)
                val videoSource = acquisition.trackVideoSource(peerConnectionFactory.createVideoSource(false))
                stage.set(CaptureStartupStage.BRIDGE)
                capturer.initialize(surfaceHelper, context.applicationContext, videoSource.capturerObserver)

                val res = screenSettings.effectiveResolution
                val fps = screenSettings.effectiveFps
                val (captureWidth, captureHeight) = computeScreenDimensions(res.width, res.height)
                videoSource.adaptOutputFormat(captureWidth, captureHeight, fps.value)
                // startCapture may throw after partial acquisition; still attempt stop on rollback.
                acquisition.markCaptureStarted()
                stage.set(CaptureStartupStage.PROJECTION)
                capturer.startCapture(captureWidth, captureHeight, fps.value)

                ensureActive()
                if (projectionStopped.get()) {
                    stage.set(CaptureStartupStage.ENDED)
                    error("Projection ended during startup.")
                }
                stage.set(CaptureStartupStage.TRACK)
                val videoTrack = acquisition.trackVideoTrack(
                    peerConnectionFactory.createVideoTrack("screenlink-screen-video", videoSource)
                )
                check(ensureScreenTrackEnabled(videoTrack::enabled) { videoTrack.setEnabled(true) }) {
                    "Capture video track is disabled."
                }

                stage.set(CaptureStartupStage.SENDERS)
                // This self-contained transaction runs on the same executor as stop/release.
                // Never return success merely because an executor accepted the task.
                val bundle = acquisition.transferOwnership()
                screenCapturer = bundle.capturer
                screenSurfaceHelper = bundle.surfaceHelper
                screenVideoSource = bundle.videoSource
                localScreenVideoTrack = bundle.videoTrack
                lastCaptureDims = captureWidth to captureHeight
                activeScreenCaptureRequestId = requestId
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    registerDisplayRotationListener()
                }
                peers.values.forEach { session ->
                    runCatching { session.screenVideoSender?.setTrack(bundle.videoTrack, false) }
                }
                reconfigureAllScreenSenders()
                ensureActive()
                if (projectionStopped.get()) {
                    stage.set(CaptureStartupStage.ENDED)
                    error("Projection ended before capture committed.")
                }
                _localScreenTrack.value = bundle.videoTrack
                committed = true
                Log.i(TAG, "Screen capture active ${captureWidth}x${captureHeight}@${fps.value}")
                CaptureStartResult.Started
            } catch (err: CancellationException) {
                throw err
            } catch (err: RuntimeException) {
                val failure = CaptureStartResult.Failure.from(stage.get(), err)
                Log.w(TAG, "Screen capture startup failed: ${failure.diagnosticCode}")
                failure
            } finally {
                if (!committed) {
                    if (acquisition.isOwnershipTransferred()) {
                        stopScreenShareSync()
                    } else {
                        acquisition.rollbackIfNotTransferred(
                            stopCapture = { it.stopCapture() },
                            disposeCapturer = { it.dispose() },
                            disableTrack = { it.setEnabled(false) },
                            disposeTrack = { it.dispose() },
                            disposeVideoSource = { it.dispose() },
                            disposeSurfaceHelper = { it.dispose() }
                        )
                    }
                }
            }
        }

    fun stopScreenShareIfStartedBy(requestId: Long) {
        runRtc {
            if (activeScreenCaptureRequestId == requestId) stopScreenShareSync()
        }
    }

    fun stopScreenShare() {
        runRtc { stopScreenShareSync() }
    }

    private fun stopScreenShareSync() {
        activeScreenCaptureRequestId = null
        runCatching { unregisterDisplayRotationListener() }.onFailure { Log.w(TAG, "Display listener removal failed", it) }
        lastCaptureDims = null
        capturedContentDims = null

        val track = localScreenVideoTrack
        localScreenVideoTrack = null
        _localScreenTrack.value = null

        val capturer = screenCapturer
        screenCapturer = null

        val videoSource = screenVideoSource
        screenVideoSource = null

        val surfaceHelper = screenSurfaceHelper
        screenSurfaceHelper = null

        peers.values.forEach { session ->
            session.networkLevel = 0
            session.poorSamples = 0
            session.healthySamples = 0
            runCatching { session.screenVideoSender?.setTrack(null, false) }
        }

        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }

        runCatching { track?.setEnabled(false) }
        runCatching { track?.dispose() }

        runCatching { videoSource?.dispose() }
        runCatching { surfaceHelper?.dispose() }
    }

    fun createPeer(peerId: String, initiator: Boolean) {
        runRtc { createPeerInternal(peerId, initiator) }
    }

    fun prunePeers(activePeerIds: Set<String>) {
        runRtc {
            for (peerId in peers.keys.toList()) {
                if (peerId !in activePeerIds) {
                    destroyPeerInternal(peerId)
                }
            }
        }
    }

    fun onRoomSignalingUnavailable() {
        runRtc { roomSignalingReady = false }
    }

    fun onRoomSignalingReady(remoteIds: Set<String>, resumed: Boolean) {
        runRtc {
            roomSignalingReady = true
            signalablePeers.clear()
            signalablePeers.addAll(remoteIds)
            if (resumed) {
                for (session in peers.values) {
                    if (session.peerId !in remoteIds || !needsRecovery(session)) continue
                    session.recovery.renewBudget()
                    schedulePeerRecovery(session, preferredRecoveryDelay(session, failed = false))
                }
            }
        }
    }

    fun onRoomPeerAvailability(peerId: String, connected: Boolean, recoverMissing: Boolean = false) {
        runRtc {
            val changed = if (connected) signalablePeers.add(peerId) else signalablePeers.remove(peerId)
            val session = peers[peerId]
            if (session == null) {
                if (connected && roomSignalingReady && recoverMissing) createPeerInternal(peerId, initiator = true)
                return@runRtc
            }
            if (changed && connected) session.recovery.renewBudget()
            if (connected && needsRecovery(session)) {
                schedulePeerRecovery(session, preferredRecoveryDelay(session, failed = false))
            }
        }
    }

    private fun canSignal(session: PeerSession): Boolean =
        roomSignalingReady && session.peerId in signalablePeers && peers[session.peerId] === session

    private fun needsRecovery(session: PeerSession): Boolean =
        when (session.pc.connectionState()) {
            PeerConnection.PeerConnectionState.CONNECTED, PeerConnection.PeerConnectionState.CLOSED -> false
            else -> true
        }

    private fun preferredRecoveryDelay(session: PeerSession, failed: Boolean): Long {
        val localFirst = selfId < session.peerId
        return if (failed) if (localFirst) 150L else 1_400L else if (localFirst) 900L else 2_200L
    }

    private fun schedulePeerRecovery(session: PeerSession, waitMs: Long) {
        if (!canSignal(session) || !session.recovery.hasRetries() || session.recoveryJob != null) return
        session.recoveryJob = scope.launch {
            delay(waitMs)
            peerCallbacks.post(session) {
                session.recoveryJob = null
                restartPeerIce(session)
            }
        }
    }

    private fun createPeerInternal(
        peerId: String, initiator: Boolean, inheritedRecovery: PeerRecoveryWindow? = null
    ): PeerSession? {
        val existing = peers[peerId]
        if (existing != null) {
            val state = existing.pc.connectionState()
            if (state != PeerConnection.PeerConnectionState.CLOSED && state != PeerConnection.PeerConnectionState.FAILED) {
                return existing
            }
            destroyPeerInternal(peerId)
        }

        Log.i(TAG, "createPeerInternal peerId=$peerId initiator=$initiator iceServers=${iceServers.size}")
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            iceCandidatePoolSize = 2
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val sessionRef = AtomicReference<PeerSession?>(null)
        fun forThisPeer(action: (PeerSession) -> Unit) = peerCallbacks.postFromObserver(sessionRef::get, action)
        val observer = object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) {
                Log.d(TAG, "[$peerId] signalingState=$state")
            }

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                Log.i(TAG, "[$peerId] iceConnectionState=$state")
                runRtc { notifyConnectedCount() }
            }

            override fun onStandardizedIceConnectionChange(newState: PeerConnection.IceConnectionState) {
                Log.i(TAG, "[$peerId] standardizedIceState=$newState")
                runRtc { notifyConnectedCount() }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
                Log.d(TAG, "[$peerId] iceGatheringState=$state")
            }

            override fun onAddStream(stream: MediaStream) = Unit
            override fun onRemoveStream(stream: MediaStream) = Unit
            override fun onRenegotiationNeeded() = Unit

            override fun onIceCandidate(candidate: IceCandidate) {
                Log.d(TAG, "[$peerId] local ICE mid=${candidate.sdpMid} idx=${candidate.sdpMLineIndex} ${candidate.sdp.take(72)}")
                forThisPeer {
                    onLocalIceCandidate(
                        peerId,
                        IceCandidateData(
                            candidate = candidate.sdp,
                            sdpMid = candidate.sdpMid,
                            sdpMLineIndex = candidate.sdpMLineIndex
                        )
                    )
                }
            }

            override fun onIceCandidateError(event: IceCandidateErrorEvent) {
                Log.w(TAG, "[$peerId] ICE error code=${event.errorCode} url=${event.url} text=${event.errorText}")
            }

            override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent) {
                Log.i(TAG, "[$peerId] selectedPair local=${event.local.sdp.take(48)} remote=${event.remote.sdp.take(48)}")
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit

            override fun onTrack(transceiver: RtpTransceiver) {
                forThisPeer { syncPeerMedia(it, updateDirection = false, configureSenders = false) }
            }

            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
                forThisPeer { syncPeerMedia(it, updateDirection = false, configureSenders = false) }
            }

            override fun onDataChannel(channel: DataChannel) {
                forThisPeer { session ->
                    if (channel.label() == "room-chat") attachChatChannel(session, channel)
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                Log.i(TAG, "[$peerId] connectionState=$newState")
                forThisPeer { session ->
                    when (newState) {
                        PeerConnection.PeerConnectionState.CONNECTED -> {
                            session.recoveryJob?.cancel()
                            session.recoveryJob = null
                            session.recovery.renewBudget()
                            syncPeerMedia(session, updateDirection = false, configureSenders = true)
                        }
                        PeerConnection.PeerConnectionState.DISCONNECTED,
                        PeerConnection.PeerConnectionState.FAILED -> {
                            session.recoveryJob?.cancel()
                            session.recoveryJob = null
                            schedulePeerRecovery(session, preferredRecoveryDelay(session,
                                failed = newState == PeerConnection.PeerConnectionState.FAILED))
                        }
                        PeerConnection.PeerConnectionState.CLOSED -> {
                            destroyPeerInternal(peerId)
                        }
                        else -> Unit
                    }
                    notifyConnectedCount()
                }
            }
        }

        val pc = peerConnectionFactory.createPeerConnection(rtcConfig, observer)
        if (pc == null) {
            Log.e(TAG, "createPeerConnection returned null for $peerId")
            return null
        }
        val session = PeerSession(
            peerId = peerId,
            pc = pc,
            polite = selfId > peerId,
            recovery = inheritedRecovery ?: PeerRecoveryWindow()
        )
        sessionRef.set(session)
        peers[peerId] = session

        if (initiator) {
            val initSendRecv = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
            val callTransceiver = if (localMicTrack != null) {
                pc.addTransceiver(localMicTrack, initSendRecv)
            } else {
                pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, initSendRecv)
            }
            val videoTransceiver = if (localScreenVideoTrack != null) {
                pc.addTransceiver(localScreenVideoTrack, initSendRecv)
            } else {
                pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, initSendRecv)
            }
            preferH264OnTransceiver(videoTransceiver)
            val screenAudioTransceiver = pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, initSendRecv)

            session.callAudioSender = callTransceiver.sender
            session.screenVideoSender = videoTransceiver.sender
            session.screenAudioSender = screenAudioTransceiver.sender

            val dcInit = DataChannel.Init().apply { ordered = true }
            pc.createDataChannel("room-chat", dcInit)?.let { attachChatChannel(session, it) }

            createAndSendOffer(session, iceRestart = false)
        }
        return session
    }

    fun handleRemoteOffer(fromId: String, sdp: SessionDescriptionData) {
        runRtc {
            var session = peers[fromId]
            if (session == null ||
                session.pc.connectionState() == PeerConnection.PeerConnectionState.CLOSED ||
                session.pc.connectionState() == PeerConnection.PeerConnectionState.FAILED
            ) {
                session = createPeerInternal(fromId, initiator = false) ?: return@runRtc
            }

            if (session.rollbackInProgress) {
                session.deferredRemoteOffer = sdp
                return@runRtc
            }
            val currentSignaling = session.pc.signalingState()
            val collision = session.makingOffer || currentSignaling != PeerConnection.SignalingState.STABLE
            session.ignoreOffer = !session.polite && collision
            Log.i(TAG, "[$fromId] handleRemoteOffer collision=$collision polite=${session.polite} ignore=${session.ignoreOffer} state=$currentSignaling")
            if (session.ignoreOffer) return@runRtc
            finishLocalOffer(session)

            val applyOffer = {
                val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, sdp.sdp)
                session.pc.setRemoteDescription(simpleSdpObserver(
                    tag = "[$fromId] setRemoteOffer",
                    onSuccess = {
                        peerCallbacks.post(session) {
                            session.ignoreOffer = false
                            syncPeerMedia(session, updateDirection = true, configureSenders = false)
                            flushQueuedCandidates(session)
                            val constraints = MediaConstraints()
                            session.pc.createAnswer(simpleSdpObserver(
                                tag = "[$fromId] createAnswer",
                                onCreateSuccess = { rawAnswer ->
                                    peerCallbacks.post(session) {
                                        session.pc.setLocalDescription(simpleSdpObserver(
                                            tag = "[$fromId] setLocalAnswer",
                                            onSuccess = {
                                                peerCallbacks.post(session) {
                                                    Log.i(TAG, "[$fromId] sending local answer (${rawAnswer.description.length} chars)")
                                                    if (canSignal(session)) {
                                                        onLocalAnswer(fromId, SessionDescriptionData("answer", rawAnswer.description))
                                                    }
                                                    reconfigureSender(session)
                                                    if (needsRecovery(session)) {
                                                        schedulePeerRecovery(session, PeerRecoveryWindow.MEDIA_DEADLINE_MS)
                                                    }
                                                }
                                            }
                                        ), rawAnswer)
                                    }
                                }
                            ), constraints)
                        }
                    }
                ), remoteDesc)
            }

            if (collision && currentSignaling != PeerConnection.SignalingState.STABLE) {
                val rollback = SessionDescription(SessionDescription.Type.ROLLBACK, "")
                session.pc.setLocalDescription(simpleSdpObserver(
                    tag = "[$fromId] rollback",
                    onSuccess = { peerCallbacks.post(session) { applyOffer() } }
                ), rollback)
            } else {
                applyOffer()
            }
        }
    }

    fun handleRemoteAnswer(fromId: String, sdp: SessionDescriptionData) {
        runRtc {
            val session = peers[fromId] ?: return@runRtc
            val revision = session.recovery.pendingOffer() ?: return@runRtc
            val state = session.pc.signalingState()
            Log.i(TAG, "[$fromId] handleRemoteAnswer signalingState=$state")
            if (state != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) return@runRtc
            session.ignoreOffer = false
            val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, sdp.sdp)
            session.pc.setRemoteDescription(simpleSdpObserver(
                tag = "[$fromId] setRemoteAnswer",
                onSuccess = {
                    peerCallbacks.post(session) {
                        if (!session.recovery.owns(revision)) return@post
                        finishLocalOffer(session)
                        syncPeerMedia(session, updateDirection = false, configureSenders = true)
                        flushQueuedCandidates(session)
                        if (needsRecovery(session)) schedulePeerRecovery(session, PeerRecoveryWindow.MEDIA_DEADLINE_MS)
                    }
                }
            ), remoteDesc)
        }
    }

    fun handleRemoteIceCandidate(fromId: String, candidate: IceCandidateData) {
        runRtc {
            var session = peers[fromId]
            if (session == null) {
                session = createPeerInternal(fromId, initiator = false) ?: return@runRtc
            }
            if (session.ignoreOffer) return@runRtc
            val ice = IceCandidate(candidate.sdpMid ?: "0", candidate.sdpMLineIndex ?: 0, candidate.candidate)
            if (session.pc.remoteDescription != null) {
                val added = session.pc.addIceCandidate(ice)
                Log.d(TAG, "[$fromId] addIceCandidate ok=$added mid=${ice.sdpMid} idx=${ice.sdpMLineIndex}")
            } else if (session.queuedCandidates.size < 128) {
                session.queuedCandidates.add(ice)
                Log.d(TAG, "[$fromId] queued ICE candidate (${session.queuedCandidates.size})")
            }
        }
    }

    fun sendChatDataChannel(peerId: String, payload: String): Boolean {
        val channel = peers[peerId]?.chatChannel ?: return false
        if (channel.state() != DataChannel.State.OPEN) return false
        if (channel.bufferedAmount() > 512_000L) return false
        val bytes = payload.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > 64_000) return false
        return runCatching {
            channel.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
        }.getOrDefault(false)
    }

    fun destroyPeer(peerId: String) {
        runRtc { destroyPeerInternal(peerId) }
    }

    private fun destroyPeerInternal(peerId: String, preserveVolumePreferences: Boolean = false) {
        val session = peers.remove(peerId) ?: return
        peerStatsSnapshots.remove(peerId)
        if (!preserveVolumePreferences) {
            participantVolumes.remove(peerId)
            screenVolumes.remove(peerId)
        }
        Log.i(TAG, "destroyPeer $peerId")
        session.recoveryJob?.cancel()
        session.rollbackDeadlineJob?.cancel()
        finishLocalOffer(session)
        runCatching { session.chatChannel?.unregisterObserver() }
        runCatching { session.chatChannel?.close() }
        runCatching { session.pc.close() }
        runCatching { session.pc.dispose() }
        updateRemoteVideoMap()
        notifyConnectedCount()
    }

    fun leaveCallCleanup() {
        statsJob?.cancel()
        statsJob = null
        runRtc {
            roomSignalingReady = false
            signalablePeers.clear()
            stopScreenShareSync()
            for (peerId in peers.keys.toList()) {
                destroyPeerInternal(peerId)
            }
            runCatching { localMicTrack?.setEnabled(false) }
            runCatching { localMicTrack?.dispose() }
            localMicTrack = null
            runCatching { localAudioSource?.dispose() }
            localAudioSource = null
            restoreAudioAfterCall()
        }
    }

    fun release() {
        statsJob?.cancel()
        statsJob = null
        runRtc {
            stopScreenShareSync()
            for (peerId in peers.keys.toList()) {
                destroyPeerInternal(peerId)
            }
            runCatching { localMicTrack?.dispose() }
            localMicTrack = null
            runCatching { localAudioSource?.dispose() }
            localAudioSource = null
            restoreAudioAfterCall()
            runCatching { peerConnectionFactory.dispose() }
            runCatching { audioDeviceModule.release() }
            runCatching { eglBase.release() }
        }
        rtcExecutor.shutdown()
    }

    private fun preferH264OnTransceiver(transceiver: RtpTransceiver?) {
        if (transceiver == null) return
        runCatching {
            val senderCodecs = peerConnectionFactory.getRtpSenderCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO)?.codecs
                ?: return
            val receiverCodecs = peerConnectionFactory.getRtpReceiverCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO)?.codecs
            val receiverKeys = receiverCodecs?.map { "${it.mimeType.lowercase()}|${it.clockRate}|${it.parameters}" }?.toSet()
            val compatible = if (receiverKeys != null) {
                senderCodecs.filter { "${it.mimeType.lowercase()}|${it.clockRate}|${it.parameters}" in receiverKeys }
            } else {
                senderCodecs
            }
            val pool = if (compatible.isNotEmpty()) compatible else senderCodecs
            val h264 = pool.filter { it.mimeType.equals("video/H264", ignoreCase = true) }
                .sortedBy { if (it.parameters["packetization-mode"] == "1") 0 else 1 }
            if (h264.isEmpty()) return
            val rtx = pool.filter { it.mimeType.equals("video/rtx", ignoreCase = true) }
            val other = pool.filter {
                !it.mimeType.equals("video/H264", ignoreCase = true) &&
                    !it.mimeType.equals("video/rtx", ignoreCase = true)
            }
            transceiver.setCodecPreferences(h264 + rtx + other)
            Log.d(TAG, "Preferred H264 codec order applied (${h264.size} H264 profiles)")
        }.onFailure { err ->
            Log.w(TAG, "setCodecPreferences skipped: ${err.message}")
        }
    }

    private fun finishLocalOffer(session: PeerSession) {
        session.offerDeadlineJob?.cancel()
        session.offerDeadlineJob = null
        session.recovery.finishOffer()
        session.makingOffer = false
    }

    private fun awaitOfferProgress(session: PeerSession, revision: Long, timeoutMs: Long) {
        session.offerDeadlineJob?.cancel()
        session.offerDeadlineJob = scope.launch {
            delay(timeoutMs)
            peerCallbacks.post(session) {
                if (!session.recovery.owns(revision)) return@post
                finishLocalOffer(session)
                if (session.pc.signalingState() != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) {
                    schedulePeerRecovery(session, preferredRecoveryDelay(session, failed = false))
                    return@post
                }
                // Socket enqueue is not peer receipt. A dropped offer must not pin HAVE_LOCAL_OFFER.
                session.rollbackInProgress = true
                val rollbackRevision = ++session.rollbackRevision
                Log.d(TAG, "RTC unanswered offer; recovery attempts=" + session.recovery.attempts)
                session.rollbackDeadlineJob = scope.launch {
                    delay(PeerRecoveryWindow.ROLLBACK_DEADLINE_MS)
                    peerCallbacks.post(session) { completeRollback(session, rollbackRevision, success = false) }
                }
                session.pc.setLocalDescription(simpleSdpObserver(
                    tag = "recoverLocalOffer",
                    onSuccess = {
                        peerCallbacks.post(session) { completeRollback(session, rollbackRevision, success = true) }
                    },
                    onFailure = {
                        peerCallbacks.post(session) { completeRollback(session, rollbackRevision, success = false) }
                    }
                ), SessionDescription(SessionDescription.Type.ROLLBACK, ""))
            }
        }
    }

    private fun completeRollback(session: PeerSession, revision: Long, success: Boolean) {
        if (!session.rollbackInProgress || session.rollbackRevision != revision) return
        session.rollbackInProgress = false
        session.rollbackDeadlineJob?.cancel()
        session.rollbackDeadlineJob = null
        val deferred = session.deferredRemoteOffer
        session.deferredRemoteOffer = null
        if (success) {
            session.ignoreOffer = false
            if (deferred != null) handleRemoteOffer(session.peerId, deferred)
            else schedulePeerRecovery(session, preferredRecoveryDelay(session, failed = false))
        } else if (session.recovery.claimReplacement(canSignal(session), needsRecovery(session))) {
            // At most one replacement per recovery cycle. Local mic and capture tracks are retained.
            destroyPeerInternal(session.peerId, preserveVolumePreferences = true)
            createPeerInternal(session.peerId, initiator = deferred == null, inheritedRecovery = session.recovery)
            if (deferred != null) handleRemoteOffer(session.peerId, deferred)
        }
    }

    private fun createAndSendOffer(session: PeerSession, iceRestart: Boolean) {
        if (!canSignal(session) || session.makingOffer || session.rollbackInProgress) return
        val revision = session.recovery.beginOffer()
        session.makingOffer = true
        // Also cover a renderer callback that never arrives.
        awaitOfferProgress(session, revision, PeerRecoveryWindow.ANSWER_DEADLINE_MS)
        val failOffer: (String) -> Unit = {
            peerCallbacks.post(session) {
                if (session.recovery.owns(revision)) awaitOfferProgress(session, revision, 0L)
            }
        }
        val constraints = MediaConstraints().apply {
            if (iceRestart) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
        }
        session.pc.createOffer(simpleSdpObserver(
            tag = "[${session.peerId}] createOffer",
            onCreateSuccess = { rawOffer ->
                peerCallbacks.post(session) inner@{
                    if (!session.recovery.owns(revision)) return@inner
                    session.pc.setLocalDescription(simpleSdpObserver(
                        tag = "[${session.peerId}] setLocalOffer",
                        onSuccess = {
                            peerCallbacks.post(session) send@{
                                if (!session.recovery.owns(revision)) return@send
                                session.makingOffer = false
                                val queued = canSignal(session) &&
                                    onLocalOffer(session.peerId, SessionDescriptionData("offer", rawOffer.description))
                                awaitOfferProgress(session, revision,
                                    if (queued) PeerRecoveryWindow.ANSWER_DEADLINE_MS else 0L)
                            }
                        },
                        onFailure = failOffer
                    ), rawOffer)
                }
            },
            onFailure = failOffer
        ), constraints)
    }

    private fun restartPeerIce(session: PeerSession) {
        if (session.makingOffer || session.rollbackInProgress) return
        if (!canSignal(session) || !needsRecovery(session)) return
        val signalingState = session.pc.signalingState()
        if (signalingState == PeerConnection.SignalingState.HAVE_LOCAL_OFFER && session.recovery.pendingOffer() == null) {
            // An orphaned native callback may outlive its prior deadline; explicitly retire it.
            awaitOfferProgress(session, session.recovery.beginOffer(), 0L)
            return
        }
        if (!session.recovery.claimRetry(true, signalingState == PeerConnection.SignalingState.STABLE, true)) return
        Log.d(TAG, "RTC restarting ICE; recovery attempt=" + session.recovery.attempts)
        createAndSendOffer(session, iceRestart = true)
    }

    private fun syncPeerMedia(
        session: PeerSession,
        updateDirection: Boolean,
        configureSenders: Boolean
    ) {
        val transceivers = runCatching { session.pc.transceivers }.getOrNull() ?: return
        val audioTransceivers = transceivers.filter { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO }
        val videoTransceivers = transceivers.filter { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }

        val callAudio = audioTransceivers.getOrNull(0)
        val screenAudio = audioTransceivers.getOrNull(1)
        val screenVideo = videoTransceivers.getOrNull(0)

        callAudio?.let {
            if (updateDirection) runCatching { it.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV) }
            session.callAudioSender = it.sender
            localMicTrack?.let { mic -> runCatching { it.sender.setTrack(mic, false) } }
            val remoteTrack = it.receiver.track() as? AudioTrack
            session.remoteCallAudioTrack = remoteTrack
            remoteTrack?.setEnabled(!playbackMuted)
        }

        screenAudio?.let {
            if (updateDirection) runCatching { it.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV) }
            session.screenAudioSender = it.sender
            val remoteTrack = it.receiver.track() as? AudioTrack
            session.remoteScreenAudioTrack = remoteTrack
            remoteTrack?.setEnabled(!playbackMuted)
        }
        applySessionVolumes(session)

        screenVideo?.let {
            if (updateDirection) {
                runCatching { it.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV) }
                preferH264OnTransceiver(it)
            }
            session.screenVideoSender = it.sender
            localScreenVideoTrack?.let { screen -> runCatching { it.sender.setTrack(screen, false) } }
            val remoteTrack = it.receiver.track() as? VideoTrack
            session.remoteScreenVideoTrack = remoteTrack
            remoteTrack?.setEnabled(true)
        }

        if (configureSenders) {
            reconfigureSender(session)
        }
        updateRemoteVideoMap()
    }

    private fun attachChatChannel(session: PeerSession, channel: DataChannel) {
        session.chatChannel = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit

            override fun onStateChange() {
                Log.i(TAG, "[${session.peerId}] chatChannel state=${channel.state()}")
                if (channel.state() == DataChannel.State.OPEN) {
                    onDataChannelOpen(session.peerId)
                } else if (channel.state() == DataChannel.State.CLOSED && session.chatChannel === channel) {
                    session.chatChannel = null
                }
            }

            override fun onMessage(buffer: DataChannel.Buffer) {
                if (buffer.binary) return
                val data = buffer.data
                val bytes = ByteArray(data.remaining())
                data.get(bytes)
                val payload = String(bytes, StandardCharsets.UTF_8)
                onDataChannelMessage(session.peerId, payload)
            }
        })
        if (channel.state() == DataChannel.State.OPEN) {
            onDataChannelOpen(session.peerId)
        }
    }

    private fun flushQueuedCandidates(session: PeerSession) {
        if (session.queuedCandidates.isEmpty()) return
        val pending = session.queuedCandidates.toList()
        session.queuedCandidates.clear()
        Log.d(TAG, "[${session.peerId}] flushing ${pending.size} queued ICE candidates")
        for (candidate in pending) {
            session.pc.addIceCandidate(candidate)
        }
    }

    private fun reconfigureAllScreenSenders() {
        peers.values.forEach(::reconfigureSender)
    }

    private fun reconfigureSender(session: PeerSession) {
        val sender = session.screenVideoSender ?: return
        if (sender.track() == null) return
        val activePeers = max(1, peers.values.count {
            val st = it.pc.connectionState()
            st != PeerConnection.PeerConnectionState.CLOSED && st != PeerConnection.PeerConnectionState.FAILED
        })
        val settings = screenSettings
        val resolution = settings.effectiveResolution
        val fps = settings.effectiveFps
        val level = if (settings.adaptiveBitrate) session.networkLevel else 0
        val profile = ScreenLinkProtocol.ADAPTIVE_PROFILES[level.coerceIn(0, ScreenLinkProtocol.ADAPTIVE_PROFILES.lastIndex)]
        val targetMbps = if (settings.adaptiveBitrate) {
            ScreenLinkProtocol.adaptiveTargetBitrateMbps(resolution, fps, activePeers, level)
        } else {
            settings.manualBitrateMbps.toDouble()
        }

        runCatching {
            val params = sender.parameters
            val encoding = params.encodings.firstOrNull() ?: return
            val maxBps = (targetMbps * 1_000_000.0).roundToInt()
            encoding.active = true
            encoding.maxBitrateBps = maxBps
            encoding.minBitrateBps = min(maxBps, 350_000)
            encoding.maxFramerate = if (settings.adaptiveBitrate) {
                max(15, (fps.value * profile.frameRateFactor).roundToInt())
            } else {
                fps.value
            }
            encoding.scaleResolutionDownBy = if (settings.adaptiveBitrate) profile.scaleResolutionDownBy else 1.0
            // Prioritize fluid framerate on 1-to-1 mobile screen sharing; balanced for multi-peer
            params.degradationPreference = if (activePeers == 1) {
                RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE
            } else {
                RtpParameters.DegradationPreference.BALANCED
            }
            sender.parameters = params
        }
    }

    private fun startStatsPolling() {
        statsJob?.cancel()
        statsJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(2_000L)
                runRtc { pollNetworkStats() }
            }
        }
    }

    private fun pollNetworkStats() {
        val connectedSessions = peers.values.filter { isSessionConnected(it) }
        if (connectedSessions.isEmpty()) {
            peerStatsSnapshots.clear()
            onTelemetryUpdated(NetworkTelemetry())
            return
        }

        val connectedIds = connectedSessions.map { it.peerId }.toSet()
        peerStatsSnapshots.keys.retainAll(connectedIds)
        val peerCount = connectedSessions.size

        for (session in connectedSessions) {
            session.pc.getStats { report ->
                var rttMs: Int? = null
                var availMbps: Double? = null
                var outboundBytes: Long? = null
                var outboundFrames: Long? = null
                var outboundPackets: Long? = null
                var remoteLost: Long? = null
                var outboundTsUs: Double? = null
                var bandwidthLimited = false
                var limitationReason: String? = null
                var encoderImpl: String? = null
                var codecId: String? = null
                var frameW: Int? = null
                var frameH: Int? = null
                var inboundCodecId: String? = null
                var inboundW: Int? = null
                var inboundH: Int? = null
                val codecs = mutableMapOf<String, String>()

                for (stat in report.statsMap.values) {
                    when (stat.type) {
                        "codec" -> {
                            val mime = stat.members["mimeType"]?.toString()
                            if (mime != null) codecs[stat.id] = mime.removePrefix("video/").removePrefix("audio/")
                        }
                        "candidate-pair" -> {
                            val state = stat.members["state"]?.toString()
                            val nominated = stat.members["nominated"] as? Boolean == true
                            if (state == "succeeded" && nominated) {
                                (stat.members["currentRoundTripTime"] as? Number)?.toDouble()?.let {
                                    rttMs = (it * 1_000.0).roundToInt()
                                }
                                (stat.members["availableOutgoingBitrate"] as? Number)?.toDouble()?.let {
                                    availMbps = it / 1_000_000.0
                                }
                            }
                        }
                        "outbound-rtp" -> {
                            val kind = stat.members["kind"]?.toString() ?: stat.members["mediaType"]?.toString()
                            if (kind == "video") {
                                outboundBytes = (stat.members["bytesSent"] as? Number)?.toLong()
                                outboundFrames = (stat.members["framesEncoded"] as? Number)?.toLong()
                                outboundPackets = (stat.members["packetsSent"] as? Number)?.toLong()
                                outboundTsUs = stat.timestampUs
                                limitationReason = stat.members["qualityLimitationReason"]?.toString()
                                bandwidthLimited = limitationReason == "bandwidth"
                                encoderImpl = stat.members["encoderImplementation"]?.toString()
                                codecId = stat.members["codecId"]?.toString()
                                frameW = (stat.members["frameWidth"] as? Number)?.toInt()
                                frameH = (stat.members["frameHeight"] as? Number)?.toInt()
                            }
                        }
                        "inbound-rtp" -> {
                            val kind = stat.members["kind"]?.toString() ?: stat.members["mediaType"]?.toString()
                            if (kind == "video") {
                                val w = (stat.members["frameWidth"] as? Number)?.toInt()
                                val h = (stat.members["frameHeight"] as? Number)?.toInt()
                                if (w != null && h != null && w > 0 && h > 0) {
                                    inboundW = w
                                    inboundH = h
                                    inboundCodecId = stat.members["codecId"]?.toString()
                                }
                            }
                        }
                        "remote-inbound-rtp" -> {
                            val kind = stat.members["kind"]?.toString() ?: stat.members["mediaType"]?.toString()
                            if (kind == "video") {
                                remoteLost = (stat.members["packetsLost"] as? Number)?.toLong()
                            }
                        }
                    }
                }

                var outboundMbps: Double? = null
                var encFps: Int? = null
                val prevTs = session.prevTimestampUs
                if (prevTs != null && outboundTsUs != null && outboundTsUs > prevTs) {
                    val dtSec = (outboundTsUs - prevTs) / 1_000_000.0
                    if (dtSec > 0.2) {
                        val prevBytes = session.prevBytesSent
                        if (prevBytes != null && outboundBytes != null && outboundBytes >= prevBytes) {
                            outboundMbps = ((outboundBytes - prevBytes) * 8.0) / dtSec / 1_000_000.0
                        }
                        val prevFrames = session.prevFramesEncoded
                        if (prevFrames != null && outboundFrames != null && outboundFrames >= prevFrames) {
                            encFps = ((outboundFrames - prevFrames) / dtSec).roundToInt()
                        }
                    }
                }

                var loss: Double? = null
                val prevSent = session.prevPacketsSent
                val prevLost = session.prevPacketsLost
                if (prevSent != null && prevLost != null && outboundPackets != null && remoteLost != null) {
                    val dSent = outboundPackets - prevSent
                    val dLost = remoteLost - prevLost
                    if (dSent > 0 && dLost >= 0) {
                        loss = min(1.0, dLost.toDouble() / dSent.toDouble())
                    }
                }

                session.prevTimestampUs = outboundTsUs
                session.prevBytesSent = outboundBytes
                session.prevFramesEncoded = outboundFrames
                session.prevPacketsSent = outboundPackets
                session.prevPacketsLost = remoteLost

                if (screenSettings.adaptiveBitrate && localScreenVideoTrack != null) {
                    val res = screenSettings.effectiveResolution
                    val fps = screenSettings.effectiveFps
                    val targetMbps = ScreenLinkProtocol.adaptiveTargetBitrateMbps(res, fps, peerCount, session.networkLevel)
                    val recoveryTargetMbps = ScreenLinkProtocol.adaptiveTargetBitrateMbps(res, fps, peerCount, max(0, session.networkLevel - 1))
                    val recoveryTarget = max(targetMbps * 1.35, recoveryTargetMbps)
                    val currentRtt = rttMs
                    val currentAvail = availMbps
                    val currentOut = outboundMbps
                    val lowLoss = loss == null || loss <= 0.015
                    val lowRtt = currentRtt == null || currentRtt <= 160
                    val headroomCoversTarget = currentAvail != null && currentAvail >= targetMbps && lowLoss && lowRtt
                    val headroomForRecovery = currentAvail != null && currentAvail >= recoveryTarget && lowLoss && lowRtt
                    val effectiveBwLimited = bandwidthLimited && !headroomCoversTarget
                    val alrHeadroom = !bandwidthLimited && lowLoss && lowRtt && currentAvail != null && currentOut != null &&
                        currentAvail >= max(currentOut * 1.25, 0.5)
                    val alrRecovery = alrHeadroom && currentOut < targetMbps * 0.75 &&
                        currentAvail >= max(currentOut * 1.5, 0.75)

                    val poor = effectiveBwLimited ||
                        (loss != null && loss >= 0.06) ||
                        (currentRtt != null && currentRtt >= 450) ||
                        (currentAvail != null && currentAvail < targetMbps * 0.85 && !alrHeadroom)

                    val healthy = lowLoss && lowRtt && (
                        if (bandwidthLimited) headroomForRecovery
                        else (currentAvail == null || currentAvail >= recoveryTarget || alrRecovery)
                    )

                    var changed = false
                    if (poor) {
                        session.poorSamples += 1
                        session.healthySamples = 0
                        if (session.poorSamples >= 2 && session.networkLevel < ScreenLinkProtocol.ADAPTIVE_PROFILES.lastIndex) {
                            session.networkLevel += 1
                            session.poorSamples = 0
                            changed = true
                        }
                    } else if (healthy) {
                        session.healthySamples += 1
                        session.poorSamples = 0
                        if (session.healthySamples >= 5 && session.networkLevel > 0) {
                            session.networkLevel -= 1
                            session.healthySamples = 0
                            changed = true
                        }
                    } else {
                        session.poorSamples = 0
                        session.healthySamples = 0
                    }

                    if (changed) peerCallbacks.post(session) { reconfigureSender(session) }
                }

                val activeCodec = (codecId?.let { codecs[it] }) ?: (inboundCodecId?.let { codecs[it] })
                if (localScreenVideoTrack != null && encFps != null) {
                    Log.i(
                        TAG,
                        "[${session.peerId}] SHARE TX codec=$activeCodec impl=$encoderImpl ${frameW}x${frameH}@${encFps}fps " +
                            "out=${String.format(Locale.US, "%.2f", outboundMbps ?: 0.0)}Mbps " +
                            "avail=${String.format(Locale.US, "%.2f", availMbps ?: 0.0)}Mbps " +
                            "limit=$limitationReason lvl=${session.networkLevel} rtt=${rttMs}ms"
                    )
                }
                val activeRes = when {
                    frameW != null && frameH != null && frameW > 0 && frameH > 0 -> "${frameW}×${frameH}"
                    inboundW != null && inboundH != null -> "${inboundW}×${inboundH}"
                    else -> null
                }

                peerStatsSnapshots[session.peerId] = PeerStatsSnapshot(
                    rttMs = rttMs,
                    loss = loss,
                    codec = activeCodec,
                    fps = encFps,
                    resolution = activeRes,
                    networkLevel = session.networkLevel
                )
                publishAggregatedTelemetry()
            }
        }
    }

    private fun publishAggregatedTelemetry() {
        val snapshots = peerStatsSnapshots.values.toList()
        if (snapshots.isEmpty()) {
            onTelemetryUpdated(NetworkTelemetry())
            return
        }
        onTelemetryUpdated(
            NetworkTelemetry(
                rttMs = snapshots.mapNotNull { it.rttMs }.maxOrNull(),
                packetLoss = snapshots.mapNotNull { it.loss }.maxOrNull(),
                codec = snapshots.firstNotNullOfOrNull { it.codec },
                outboundFps = snapshots.mapNotNull { it.fps }.maxOrNull(),
                outboundResolution = snapshots.firstNotNullOfOrNull { it.resolution },
                networkLevel = snapshots.maxOfOrNull { it.networkLevel } ?: 0
            )
        )
    }

    private fun registerDisplayRotationListener() {
        unregisterDisplayRotationListener()
        val dm = displayManager ?: return
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                runRtc {
                    if (screenCapturer == null) return@runRtc
                    resizeScreenCapture(screenSettings)
                }
            }
        }
        displayListener = listener
        runCatching { dm.registerDisplayListener(listener, null) }
    }

    private fun unregisterDisplayRotationListener() {
        val listener = displayListener ?: return
        displayListener = null
        runCatching { displayManager?.unregisterDisplayListener(listener) }
    }

    private fun resizeScreenCapture(settings: ScreenShareSettings) {
        val capturer = screenCapturer ?: return
        val res = settings.effectiveResolution
        val fps = settings.effectiveFps.value
        val (width, height) = computeScreenDimensions(res.width, res.height)
        runCatching {
            val dimensions = width to height
            if (dimensions != lastCaptureDims) {
                capturer.changeCaptureFormat(width, height, fps)
                lastCaptureDims = dimensions
            }
            screenVideoSource?.adaptOutputFormat(width, height, fps)
        }.onFailure { Log.w(TAG, "Screen capture format change failed", it) }
    }

    private fun computeScreenDimensions(targetMaxLong: Int, targetMaxShort: Int): Pair<Int, Int> {
        val wm = context.getSystemService(WindowManager::class.java)
        val (screenW, screenH) = capturedContentDims ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val bounds = wm.maximumWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.getRealMetrics(dm)
            (if (dm.widthPixels > 0) dm.widthPixels else 1080) to (if (dm.heightPixels > 0) dm.heightPixels else 1920)
        }
        val isLandscape = screenW >= screenH
        val maxW = if (isLandscape) targetMaxLong else targetMaxShort
        val maxH = if (isLandscape) targetMaxShort else targetMaxLong
        val scale = min(1.0, min(maxW.toDouble() / screenW.toDouble(), maxH.toDouble() / screenH.toDouble()))
        // Align to 16px macroblocks for optimal Qualcomm/MediaTek hardware H.264 encoding
        val outW = ((screenW * scale).roundToInt() / 16) * 16
        val outH = ((screenH * scale).roundToInt() / 16) * 16
        return max(320, outW) to max(320, outH)
    }

    private fun configureAudioForCall(speakerphone: Boolean) {
        val am = audioManager ?: return
        if (!audioSessionConfigured) {
            previousAudioMode = am.mode
            audioSessionConfigured = true
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .build()
            audioFocusRequest = req
            runCatching { am.requestAudioFocus(req) }
        }
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = speakerphone
        }
    }

    private fun restoreAudioAfterCall() {
        if (!audioSessionConfigured) return
        val am = audioManager ?: return
        audioFocusRequest?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        audioFocusRequest = null
        runCatching {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
            am.mode = previousAudioMode
        }
        audioSessionConfigured = false
    }

    private fun updateRemoteVideoMap() {
        val map = linkedMapOf<String, VideoTrack>()
        for ((peerId, session) in peers) {
            val track = session.remoteScreenVideoTrack
            if (track != null && track.state() == MediaStreamTrack.State.LIVE) {
                map[peerId] = track
            }
        }
        _remoteScreenTracks.value = map
    }

    private fun isSessionConnected(session: PeerSession): Boolean {
        val conn = session.pc.connectionState()
        val ice = session.pc.iceConnectionState()
        return conn == PeerConnection.PeerConnectionState.CONNECTED ||
            ice == PeerConnection.IceConnectionState.CONNECTED ||
            ice == PeerConnection.IceConnectionState.COMPLETED
    }

    private fun notifyConnectedCount() {
        val count = peers.values.count { isSessionConnected(it) }
        onPeerConnectionCountChanged(count)
    }

    private fun simpleSdpObserver(
        tag: String,
        onCreateSuccess: (SessionDescription) -> Unit = {},
        onSuccess: () -> Unit = {},
        onFailure: (String) -> Unit = {}
    ): SdpObserver = object : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) = onCreateSuccess(desc)
        override fun onSetSuccess() = onSuccess()
        override fun onCreateFailure(error: String?) {
            Log.e(TAG, "$tag createFailure: $error")
            onFailure(error ?: "SDP create failed")
        }
        override fun onSetFailure(error: String?) {
            Log.e(TAG, "$tag setFailure: $error")
            onFailure(error ?: "SDP set failed")
        }
    }

    private fun defaultIceServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
    )

    private companion object {
        const val TAG = "ScreenLinkRTC"
    }
}
