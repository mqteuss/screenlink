package app.screenlink.android.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.widget.MediaController
import android.widget.VideoView
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import app.screenlink.android.ui.motion.LocalScreenBackEnabled
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.EmojiEmotions
import app.screenlink.android.data.STICKER_NAME
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.layout.LayoutCoordinates
import app.screenlink.android.ui.components.GlassGlyph
import app.screenlink.android.ui.components.GlassPendingGlyph
import app.screenlink.android.ui.components.glassPress
import app.screenlink.android.ui.components.glassPanelArrival
import app.screenlink.android.ui.components.MediaMotionBounds
import app.screenlink.android.ui.components.glassScreenBounds
import app.screenlink.android.ui.components.mediaMotionPose
import app.screenlink.android.ui.components.glassMaterializeIn
import app.screenlink.android.ui.components.glassMaterializeOut
import app.screenlink.android.ui.motion.isCoroutineMotionReduced
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.MediaAttachment
import app.screenlink.android.model.MediaKind
import app.screenlink.android.model.MediaStatus
import app.screenlink.android.model.PeerActivity
import app.screenlink.android.model.ReplyPreview
import app.screenlink.android.ui.components.AvatarBadge
import app.screenlink.android.ui.motion.VoiceWaveformBuffer
import app.screenlink.android.ui.motion.VoiceWaveformPolicy
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors
import app.screenlink.android.viewmodel.DirectComposerDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val DM_URL_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "🔥")
private const val WAVEFORM_BAR_COUNT = 20
private const val LOAD_OLDER_HEADER_KEY = "__load_older_header__"
private val PLAYBACK_SPEEDS = floatArrayOf(1f, 1.5f, 2f)

private class AudioPlaybackState {
    var activeMessageId by mutableStateOf<String?>(null)
    var isPlaying by mutableStateOf(false)
    var isPrepared by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var speedIndex by mutableStateOf(0)

    val speed: Float get() = PLAYBACK_SPEEDS[speedIndex]
    val speedLabel: String
        get() = when (speedIndex) {
            1 -> "1.5x"
            2 -> "2x"
            else -> "1x"
        }

    private var player: MediaPlayer? = null

    fun currentPositionSafe(): Long {
        val mp = player ?: return positionMs
        if (!isPrepared) return positionMs
        return runCatching { mp.currentPosition.toLong().coerceAtLeast(0L) }.getOrDefault(positionMs)
    }

    fun togglePlay(messageId: String, file: File, fallbackDurationMs: Long) {
        if (activeMessageId == messageId && player != null && isPrepared) {
            val mp = player ?: return
            if (isPlaying) {
                runCatching { mp.pause() }
                isPlaying = false
                positionMs = currentPositionSafe()
            } else {
                applySpeed(mp)
                runCatching { mp.start() }
                isPlaying = true
            }
            return
        }

        stop()
        activeMessageId = messageId
        durationMs = fallbackDurationMs.coerceAtLeast(0L)
        positionMs = 0L
        isPrepared = false
        isPlaying = false

        val mp = MediaPlayer()
        player = mp
        val started = runCatching {
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { preparedPlayer ->
                if (player !== preparedPlayer) return@setOnPreparedListener
                isPrepared = true
                val actualDur = runCatching { preparedPlayer.duration.toLong() }.getOrDefault(0L)
                if (actualDur > 0L) durationMs = actualDur
                applySpeed(preparedPlayer)
                runCatching { preparedPlayer.start() }
                isPlaying = true
            }
            mp.setOnCompletionListener { completedPlayer ->
                if (player !== completedPlayer) return@setOnCompletionListener
                isPlaying = false
                positionMs = 0L
                runCatching { completedPlayer.seekTo(0) }
            }
            mp.setOnErrorListener { erroredPlayer, _, _ ->
                if (player === erroredPlayer) stop()
                true
            }
            mp.prepareAsync()
            true
        }.getOrDefault(false)
        if (!started) {
            stop()
        }
    }

    fun pauseIfPlaying() {
        val mp = player ?: return
        if (isPrepared && isPlaying) {
            runCatching { mp.pause() }
            isPlaying = false
            positionMs = currentPositionSafe()
        }
    }

    fun seekTo(messageId: String, fraction: Float) {
        val mp = player ?: return
        if (activeMessageId != messageId || !isPrepared || durationMs <= 0L) return
        val clamped = fraction.coerceIn(0f, 1f)
        val targetMs = (durationMs * clamped).toLong()
        runCatching { mp.seekTo(targetMs.toInt()) }
        positionMs = targetMs
    }

    fun cycleSpeed() {
        speedIndex = (speedIndex + 1) % PLAYBACK_SPEEDS.size
        val mp = player ?: return
        if (isPrepared && isPlaying) {
            applySpeed(mp)
        }
    }

    fun stopIfActive(messageId: String) {
        if (activeMessageId == messageId) stop()
    }

    fun stop() {
        val old = player
        player = null
        activeMessageId = null
        isPlaying = false
        isPrepared = false
        positionMs = 0L
        durationMs = 0L
        if (old != null) {
            runCatching {
                old.setOnPreparedListener(null)
                old.setOnCompletionListener(null)
                old.setOnErrorListener(null)
                old.reset()
            }
            runCatching { old.release() }
        }
    }

    private fun applySpeed(mp: MediaPlayer) {
        runCatching {
            val params = mp.playbackParams
            params.speed = speed
            mp.playbackParams = params
        }
    }
}

internal sealed interface ChatListItem {
    val key: String
    data class DateHeader(val label: String, override val key: String) : ChatListItem
    data class MessageRow(
        val message: ChatMessage,
        val isFirstInGroup: Boolean,
        val isLastInGroup: Boolean,
        override val key: String
    ) : ChatListItem
}

private enum class ComposerActionGlyph { Mic, Send, Queued }

private data class LightboxMedia(
    val media: MediaAttachment,
    val localFile: File,
    val source: MediaMotionBounds?
)

private data class MessageOverlayTarget(
    val message: ChatMessage,
    val own: Boolean,
    val anchorBoundsInRoot: Rect
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DirectChatScreen(
    peerName: String,
    peerHandle: String,
    peerAvatar: String,
    peerOnline: Boolean,
    peerActivity: PeerActivity? = null,
    isMuted: Boolean = false,
    selfUserId: String,
    messages: List<ChatMessage>,
    hasOlderMessages: Boolean = false,
    loadingOlderMessages: Boolean = false,
    hasNewerMessages: Boolean = false,
    searchResults: List<ChatMessage> = emptyList(),
    searchTotalMatches: Int = 0,
    searchHasMore: Boolean = false,
    searchLoading: Boolean = false,
    mediaTransferProgress: Map<String, Float> = emptyMap(),
    errorMessage: String = "",
    statusNotice: String = "",
    onDismissError: () -> Unit = {},
    onBack: () -> Unit,
    onCallPeer: () -> Unit,
    onSendMessage: suspend (String, ReplyPreview?) -> Boolean,
    onSendMedia: suspend (Uri, String, ReplyPreview?) -> Boolean = { _, _, _ -> true },
    onSendMediaBatch: (suspend (List<Uri>, String, ReplyPreview?, (Int) -> Unit) -> Int)? = null,
    onSendAudio: suspend (File, Long, ReplyPreview?) -> Boolean = { _, _, _ -> false },
    onRetryFailedMessage: (messageId: String) -> Unit = {},
    onRequestMissingMedia: (messageId: String, mediaId: String) -> Unit = { _, _ -> },
    onToggleReaction: (messageId: String, emoji: String) -> Unit = { _, _ -> },
    onDeleteMessage: (messageId: String) -> Unit = {},
    onLoadOlderMessages: () -> Unit = {},
    onJumpToLatestMessages: () -> Unit = {},
    onSearchMessages: (String) -> Unit = {},
    onLoadMoreSearchResults: () -> Unit = {},
    onJumpToMessage: (String) -> Unit = {},
    onActivityChanged: (PeerActivity?) -> Unit = {},
    onToggleMute: () -> Unit = {},
    onClearMedia: () -> Unit = {},
    onClearConversation: () -> Unit,
    initialReplyPreview: ReplyPreview? = null,
    initialDraft: DirectComposerDraft? = null,
    draftUpdates: StateFlow<DirectComposerDraft>? = null,
    onDraftChanged: ((DirectComposerDraft) -> Unit)? = null,
    onLatestVisibleMessageChanged: (String?) -> Unit = {},
    onMessagesRead: suspend (List<String>) -> Boolean = { false }
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val reducedChatMotion = rememberReducedMotionEnabled()
    val inlineEnter = remember(reducedChatMotion) {
        // The Column changes height once; this opacity transition never interpolates list height.
        glassMaterializeIn(reducedChatMotion)
    }
    val draftState = if (initialDraft != null) remember { mutableStateOf(initialDraft.text) }
        else rememberSaveable { mutableStateOf("") }
    var draft by draftState
    var draftEditedInThisVisit by remember { mutableStateOf(false) }
    var sendingDraft by remember { mutableStateOf(false) }
    val mediaDraftState = if (draftUpdates != null) remember(selfUserId, draftUpdates) {
        mutableStateOf(sanitizeDirectMediaUris(draftUpdates.value.mediaUris))
    } else rememberSaveable(selfUserId, stateSaver = directMediaUrisSaver) {
        mutableStateOf(sanitizeDirectMediaUris(initialDraft?.mediaUris.orEmpty()))
    }
    var pendingMediaUris by mediaDraftState
    var awaitingMediaPicker by rememberSaveable(selfUserId) { mutableStateOf(false) }
    var inFlightMediaUris by remember { mutableStateOf<List<String>?>(null) }
    var acceptedMediaCount by remember { mutableIntStateOf(0) }
    var mediaNotice by rememberSaveable(selfUserId) { mutableStateOf<String?>(null) }
    var replyTarget by remember { mutableStateOf(initialDraft?.reply ?: initialReplyPreview) }
    val reportDraft by rememberUpdatedState(onDraftChanged)
    fun publishComposerDraft(textEdited: Boolean = false, replyEdited: Boolean = false, mediaEdited: Boolean = false) {
        val canonical = draftUpdates?.value
        reportDraft?.invoke(
            DirectComposerDraft(
                text = if (textEdited || canonical == null) draft else canonical.text,
                reply = if (replyEdited || canonical == null) replyTarget else canonical.reply,
                mediaUris = if (mediaEdited || canonical == null) pendingMediaUris else canonical.mediaUris
            )
        )
    }
    LaunchedEffect(draftUpdates) {
        draftUpdates?.collect { canonical ->
            draft = canonical.text
            replyTarget = canonical.reply
            pendingMediaUris = sanitizeDirectMediaUris(canonical.mediaUris)
        }
    }
    var overlayTarget by remember { mutableStateOf<MessageOverlayTarget?>(null) }
    var rootOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var lightboxItem by remember { mutableStateOf<LightboxMedia?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    val moreMenuFocusRequester = remember { FocusRequester() }
    var profileDialogOpen by remember { mutableStateOf(false) }
    var galleryOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeMatchIndex by remember { mutableIntStateOf(0) }
    var highlightedMessageId by remember { mutableStateOf<String?>(null) }
    var confirmClearMediaOpen by remember { mutableStateOf(false) }
    var confirmClearOpen by remember { mutableStateOf(false) }

    val handlesScreenBack = LocalScreenBackEnabled.current
    val needsLocalStats = handlesScreenBack && (menuExpanded || profileDialogOpen)
    val localStats by produceState<ConversationLocalStats?>(null, needsLocalStats, messages) {
        value = if (needsLocalStats) computeConversationLocalStats(messages) else null
    }

    // Shared inline audio player (only one voice note plays at a time)
    var voiceNotice by remember { mutableStateOf<String?>(null) }
    val audioPlayer = remember { AudioPlaybackState() }

    LaunchedEffect(voiceNotice) {
        if (voiceNotice != null) {
            delay(3_600L)
            voiceNotice = null
        }
    }

    LaunchedEffect(audioPlayer.activeMessageId, audioPlayer.isPlaying) {
        while (isActive && audioPlayer.isPlaying && audioPlayer.activeMessageId != null) {
            audioPlayer.positionMs = audioPlayer.currentPositionSafe()
            delay(80L)
        }
    }

    // Voice recording state
    var isRecording by remember { mutableStateOf(false) }
    var recordingStartElapsedMs by remember { mutableLongStateOf(0L) }
    var recordingElapsedMs by remember { mutableLongStateOf(0L) }
    val waveformBuffer = remember { VoiceWaveformBuffer() }
    var activeRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var activeRecordingFile by remember { mutableStateOf<File?>(null) }
    var pendingVoice by rememberSaveable(selfUserId, peerHandle, stateSaver = PendingDirectVoice.saver) {
        mutableStateOf<PendingDirectVoice?>(null)
    }
    var sendingVoice by remember { mutableStateOf(false) }

    fun submitPendingVoice() {
        val voice = pendingVoice ?: return
        if (sendingVoice || sendingDraft || awaitingMediaPicker) return
        sendingVoice = true
        scope.launch {
            try {
                if (onSendAudio(File(voice.path), voice.durationMs, voice.reply)) {
                    if (pendingVoice == voice) pendingVoice = null
                    if (replyTarget == voice.reply) {
                        replyTarget = null
                        publishComposerDraft(replyEdited = true)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                voiceNotice = "Não foi possível salvar o áudio."
            } finally {
                sendingVoice = false
            }
        }
    }

    fun releaseRecorderAndClear(deleteFile: Boolean): ReleasedVoiceRecording {
        val recorder = activeRecorder
        val file = activeRecordingFile
        val elapsed = if (recordingStartElapsedMs > 0L) {
            (SystemClock.elapsedRealtime() - recordingStartElapsedMs).coerceAtLeast(0L)
        } else {
            recordingElapsedMs
        }
        activeRecorder = null
        activeRecordingFile = null
        isRecording = false
        recordingStartElapsedMs = 0L
        recordingElapsedMs = 0L
        waveformBuffer.reset()
        var stopSucceeded = false
        if (recorder != null) {
            stopSucceeded = runCatching {
                recorder.stop()
                true
            }.getOrDefault(false)
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
        }
        if (deleteFile && file != null) {
            runCatching { file.delete() }
            return ReleasedVoiceRecording(file = null, elapsedMs = elapsed, stopSucceeded = stopSucceeded)
        }
        return ReleasedVoiceRecording(file = file, elapsedMs = elapsed, stopSucceeded = stopSucceeded)
    }

    fun cancelVoiceRecording() {
        releaseRecorderAndClear(deleteFile = true)
        onActivityChanged(null)
    }

    fun finishAndSendVoiceRecording() {
        if (!isRecording && activeRecorder == null && activeRecordingFile == null) {
            return
        }
        val currentReply = replyTarget
        val released = releaseRecorderAndClear(deleteFile = false)
        onActivityChanged(null)
        val outcome = evaluateVoiceRecordingFinalize(
            file = released.file,
            fileExists = released.file?.isFile == true,
            fileSizeBytes = released.file?.length() ?: 0L,
            elapsedMs = released.elapsedMs,
            minDurationMs = MIN_VOICE_RECORDING_MS,
            maxDurationMs = MAX_VOICE_RECORDING_MS,
            stopSucceeded = released.stopSucceeded,
            cancelled = false
        )
        when (outcome) {
            is VoiceFinalizeOutcome.ReadyToSend -> {
                voiceNotice = null
                pendingVoice = PendingDirectVoice(outcome.file.absolutePath, outcome.durationMs, currentReply)
                submitPendingVoice()
            }
            is VoiceFinalizeOutcome.Discarded -> {
                released.file?.let { runCatching { it.delete() } }
                if (outcome.userMessage.isNotBlank()) {
                    voiceNotice = outcome.userMessage
                }
            }
        }
    }

    fun beginVoiceRecording() {
        if (isRecording || pendingVoice != null || sendingVoice || sendingDraft ||
            awaitingMediaPicker || pendingMediaUris.isNotEmpty()
        ) return
        voiceNotice = null
        audioPlayer.pauseIfPlaying()
        val outFile = runCatching {
            val folder = File(context.filesDir, "voice-drafts")
            check(folder.isDirectory || folder.mkdirs())
            File.createTempFile("voice-", ".m4a", folder)
        }.getOrElse {
            voiceNotice = "Não foi possível iniciar a gravação neste aparelho."
            return
        }
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        val started = runCatching {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioSamplingRate(44_100)
            recorder.setAudioEncodingBitRate(48_000)
            recorder.setAudioChannels(1)
            recorder.setMaxDuration(MAX_VOICE_RECORDING_MS.toInt())
            recorder.setOutputFile(outFile.absolutePath)
            recorder.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    finishAndSendVoiceRecording()
                }
            }
            recorder.prepare()
            recorder.start()
            true
        }.getOrDefault(false)
        if (started) {
            activeRecorder = recorder
            activeRecordingFile = outFile
            recordingStartElapsedMs = SystemClock.elapsedRealtime()
            recordingElapsedMs = 0L
            waveformBuffer.reset()
            isRecording = true
            onActivityChanged(PeerActivity.RECORDING)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        } else {
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
            runCatching { outFile.delete() }
            activeRecorder = null
            activeRecordingFile = null
            isRecording = false
            recordingStartElapsedMs = 0L
            recordingElapsedMs = 0L
            onActivityChanged(null)
            voiceNotice = MSG_MIC_UNAVAILABLE
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            beginVoiceRecording()
        } else {
            voiceNotice = MSG_MIC_PERMISSION_DENIED
        }
    }

    LaunchedEffect(isRecording) {
        var lastPingAt = SystemClock.elapsedRealtime()
        if (isRecording) {
            onActivityChanged(PeerActivity.RECORDING)
        }
        while (isActive && isRecording) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val elapsed = (nowElapsed - recordingStartElapsedMs).coerceAtLeast(0L)
            recordingElapsedMs = elapsed
            if (nowElapsed - lastPingAt >= 2_000L) {
                lastPingAt = nowElapsed
                onActivityChanged(PeerActivity.RECORDING)
            }
            val rawAmp = runCatching { activeRecorder?.maxAmplitude ?: 0 }.getOrDefault(0)
            waveformBuffer.pushRawAmplitude(rawAmp)
            if (elapsed >= MAX_VOICE_RECORDING_MS) {
                finishAndSendVoiceRecording()
                break
            }
            delay(100L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onActivityChanged(null)
            releaseRecorderAndClear(deleteFile = true)
            audioPlayer.stop()
        }
    }

    BackHandler(enabled = handlesScreenBack && overlayTarget != null) {
        overlayTarget = null
    }
    BackHandler(enabled = handlesScreenBack && overlayTarget == null && searchOpen && !menuExpanded) {
        searchOpen = false
        searchQuery = ""
        highlightedMessageId = null
        onSearchMessages("")
    }

    val listItems = remember(messages) { buildChatListItems(messages) }
    val headerOffset = if (hasOlderMessages) 1 else 0
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (listItems.lastIndex + headerOffset).coerceAtLeast(0)
    )
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    fun addPickedMedia(uris: List<Uri>) {
        awaitingMediaPicker = false
        if (uris.isEmpty()) return
        val current = draftUpdates?.value?.mediaUris ?: pendingMediaUris
        val seen = current.toHashSet()
        val available = (MAX_DIRECT_MEDIA_ITEMS - current.size).coerceAtLeast(0)
        val accepted = ArrayList<String>(available)
        var overLimit = false
        var recognizedItem = false
        for (uri in uris) {
            val candidate = normalizeDirectMediaUri(uri) ?: continue
            recognizedItem = true
            if (!seen.add(candidate)) continue
            if (accepted.size >= available) {
                overLimit = true
                break
            }
            accepted.add(candidate)
        }
        mediaNotice = when {
            overLimit -> "Até 8 anexos por envio. Os demais não foram incluídos."
            !recognizedItem -> "Não foi possível adicionar os arquivos selecionados."
            accepted.isEmpty() -> "Esses arquivos já estão selecionados."
            else -> null
        }
        if (accepted.isNotEmpty()) {
            pendingMediaUris = current + accepted
            publishComposerDraft(mediaEdited = true)
            scope.launch(Dispatchers.IO) {
                // The picker grants only the selected URIs. Some providers offer temporary access only.
                for (uri in accepted) {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                }
            }
        }
    }
    val multipleMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(MAX_DIRECT_MEDIA_ITEMS),
        onResult = ::addPickedMedia
    )
    val singleMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> addPickedMedia(listOfNotNull(uri)) }

    fun openMediaPicker() {
        if (!handlesScreenBack || sendingDraft || sendingVoice || isRecording || awaitingMediaPicker) return
        val remaining = MAX_DIRECT_MEDIA_ITEMS - pendingMediaUris.size
        if (remaining <= 0) return
        awaitingMediaPicker = true
        try {
            if (remaining == 1) {
                singleMediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            } else {
                multipleMediaPicker.launch(
                    PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        .setMaxItems(remaining)
                        .setOrderedSelection(true)
                        .build()
                )
            }
        } catch (_: ActivityNotFoundException) {
            awaitingMediaPicker = false
            mediaNotice = "Não foi possível abrir o seletor de fotos e vídeos."
        } catch (_: IllegalArgumentException) {
            awaitingMediaPicker = false
            mediaNotice = "O seletor não aceitou esta quantidade de arquivos."
        }
    }

    var emojiOpen by remember { mutableStateOf(false) }
    if (emojiOpen) ChatPicker(
        owner = selfUserId,
        onDismiss = { emojiOpen = false },
        onEmoji = {
            if (draft.length + it.length <= 1_000) {
                draftEditedInThisVisit = true
                draft += it
                publishComposerDraft(textEdited = true)
            }
        },
        onSticker = { uri ->
            val batch = onSendMediaBatch
            if (batch != null) batch(listOf(uri), "", null) {} == 1
            else onSendMedia(uri, "", null)
        }
    )
    val latestRow = listItems.lastOrNull { it is ChatListItem.MessageRow && !it.message.system } as? ChatListItem.MessageRow
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val readViewportUncovered = windowFocused && !emojiOpen && handlesScreenBack && !hasNewerMessages && !searchOpen &&
        !menuExpanded && overlayTarget == null && lightboxItem == null && !profileDialogOpen &&
        !galleryOpen && !confirmClearMediaOpen && !confirmClearOpen
    val reportLatestVisible by rememberUpdatedState(onLatestVisibleMessageChanged)
    val reportRead by rememberUpdatedState(onMessagesRead)
    val reported = remember(selfUserId, peerOnline) { mutableSetOf<String>() }
    LaunchedEffect(listState, readViewportUncovered, listItems, reported, peerOnline) {
        if (!readViewportUncovered) return@LaunchedEffect
        snapshotFlow {
            val layout = listState.layoutInfo
            layout.visibleItemsInfo.mapNotNull { item ->
                val row = listItems.getOrNull(item.index - headerOffset) as? ChatListItem.MessageRow
                    ?: return@mapNotNull null
                val visible = minOf(item.offset + item.size, layout.viewportEndOffset) - maxOf(item.offset, layout.viewportStartOffset)
                row.message.id.takeIf {
                    item.key == row.key && !row.message.system && row.message.senderId != selfUserId &&
                        visible > 0 && visible >= minOf(item.size, layout.viewportEndOffset - layout.viewportStartOffset) * .6f
                }
            }
        }.collectLatest { visible ->
            val ids = visible.filterNot(reported::contains)
            if (ids.isEmpty()) return@collectLatest
            delay(280)
            if (reportRead(ids)) reported.addAll(ids)
        }
    }
    LaunchedEffect(listState, latestRow?.key, readViewportUncovered) {
        snapshotFlow {
            val row = latestRow ?: return@snapshotFlow null
            val viewport = listState.layoutInfo
            row.message.id.takeIf {
                readViewportUncovered && viewport.visibleItemsInfo.any { item ->
                    val visible = minOf(item.offset + item.size, viewport.viewportEndOffset) -
                        maxOf(item.offset, viewport.viewportStartOffset)
                    item.key == row.key && visible > 0 &&
                        visible >= minOf(item.size, viewport.viewportEndOffset - viewport.viewportStartOffset) * .6f
                }
            }
        }.collectLatest {
            if (it != null) delay(280)
            reportLatestVisible(it)
        }
    }
    DisposableEffect(Unit) {
        onDispose { reportLatestVisible(null) }
    }

    var pendingJumpMessageId by remember { mutableStateOf<String?>(null) }
    var pendingJumpToMatchIndex by remember { mutableIntStateOf(-1) }
    var pendingScrollToBottom by remember { mutableStateOf(false) }
    var lastCompletedSearchQuery by remember { mutableStateOf("") }
    var savedAnchorKey by remember { mutableStateOf<Any?>(null) }
    var savedAnchorOffset by remember { mutableIntStateOf(0) }
    var hasInitiallyScrolled by remember { mutableStateOf(false) }
    var prevMessages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }

    fun captureScrollAnchor() {
        val firstVisible = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            item.key != LOAD_OLDER_HEADER_KEY
        } ?: return
        savedAnchorKey = firstVisible.key
        savedAnchorOffset = if (firstVisible.offset < 0) -firstVisible.offset else 0
    }

    LaunchedEffect(listState, loadingOlderMessages) {
        if (loadingOlderMessages) return@LaunchedEffect
        snapshotFlow {
            val firstVisible = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                item.key != LOAD_OLDER_HEADER_KEY
            }
            if (firstVisible != null) {
                firstVisible.key to (if (firstVisible.offset < 0) -firstVisible.offset else 0)
            } else {
                null
            }
        }.collect { anchor ->
            if (anchor != null) {
                savedAnchorKey = anchor.first
                savedAnchorOffset = anchor.second
            }
        }
    }

    // Debounced full-history SQLite search (180ms)
    LaunchedEffect(searchOpen, searchQuery) {
        val q = if (searchOpen) searchQuery.trim() else ""
        if (q.isEmpty()) {
            lastCompletedSearchQuery = ""
            activeMatchIndex = 0
            pendingJumpMessageId = null
            pendingJumpToMatchIndex = -1
            highlightedMessageId = null
            onSearchMessages("")
            return@LaunchedEffect
        }
        delay(180L)
        onSearchMessages(q)
    }

    fun navigateToSearchMatch(match: ChatMessage) {
        val inLoadedIdx = listItems.indexOfFirst { it is ChatListItem.MessageRow && it.message.id == match.id }
        if (inLoadedIdx >= 0) {
            pendingJumpMessageId = null
            highlightedMessageId = match.id
            scope.launch {
                if (reducedChatMotion || isCoroutineMotionReduced()) listState.scrollToItem(inLoadedIdx + headerOffset)
                else listState.animateScrollToItem(inLoadedIdx + headerOffset)
            }
        } else {
            pendingJumpMessageId = match.id
            onJumpToMessage(match.id)
        }
    }

    LaunchedEffect(searchResults, searchLoading, searchQuery, searchOpen) {
        val q = searchQuery.trim()
        if (!searchOpen || q.isEmpty() || searchLoading) return@LaunchedEffect
        if (pendingJumpToMatchIndex >= 0 && pendingJumpToMatchIndex < searchResults.size) {
            val targetIdx = pendingJumpToMatchIndex
            pendingJumpToMatchIndex = -1
            activeMatchIndex = targetIdx
            navigateToSearchMatch(searchResults[targetIdx])
            return@LaunchedEffect
        }
        if (lastCompletedSearchQuery != q) {
            lastCompletedSearchQuery = q
            activeMatchIndex = 0
            val firstMatch = searchResults.firstOrNull()
            if (firstMatch != null) {
                navigateToSearchMatch(firstMatch)
            } else {
                pendingJumpMessageId = null
                highlightedMessageId = null
            }
        }
    }

    LaunchedEffect(highlightedMessageId) {
        if (highlightedMessageId != null) {
            delay(1_800L)
            highlightedMessageId = null
        }
    }

    fun jumpToMatch(nextIndex: Int) {
        if (searchResults.isEmpty()) return
        if (nextIndex >= searchResults.size && searchHasMore && searchTotalMatches > searchResults.size) {
            pendingJumpToMatchIndex = searchResults.size
            onLoadMoreSearchResults()
            return
        }
        val wrapped = ((nextIndex % searchResults.size) + searchResults.size) % searchResults.size
        activeMatchIndex = wrapped
        navigateToSearchMatch(searchResults[wrapped])
    }

    val showScrollToBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible < total - 2
        }
    }

    LaunchedEffect(messages, hasOlderMessages, hasNewerMessages) {
        val currentHeaderOffset = if (hasOlderMessages) 1 else 0
        if (listItems.isEmpty()) {
            prevMessages = messages
            return@LaunchedEffect
        }

        val previous = prevMessages
        val prevFirstId = previous.firstOrNull()?.id
        val prevLastId = previous.lastOrNull()?.id
        val newFirstId = messages.firstOrNull()?.id
        val newLastId = messages.lastOrNull()?.id

        // 1) Target jumped via full-history search is now loaded in listItems
        val jumpTarget = pendingJumpMessageId
        if (jumpTarget != null) {
            val idx = listItems.indexOfFirst { it is ChatListItem.MessageRow && it.message.id == jumpTarget }
            if (idx >= 0) {
                pendingJumpMessageId = null
                hasInitiallyScrolled = true
                highlightedMessageId = jumpTarget
                listState.scrollToItem(idx + currentHeaderOffset)
                prevMessages = messages
                return@LaunchedEffect
            }
        }

        // 2) Returning from older window to latest messages
        if (pendingScrollToBottom && !hasNewerMessages) {
            pendingScrollToBottom = false
            hasInitiallyScrolled = true
            listState.scrollToItem(listItems.lastIndex + currentHeaderOffset)
            prevMessages = messages
            return@LaunchedEffect
        }

        // 3) Initial open scroll to newest message
        if (!hasInitiallyScrolled) {
            hasInitiallyScrolled = true
            listState.scrollToItem(listItems.lastIndex + currentHeaderOffset)
            prevMessages = messages
            return@LaunchedEffect
        }

        // 4) Older page prepended at head: restore exact visible anchor & pixel offset
        val prevFirstNowAtIndex = if (prevFirstId != null) {
            messages.indexOfFirst { it.id == prevFirstId }
        } else {
            -1
        }
        val prependedAtHead = previous.isNotEmpty() &&
            newFirstId != prevFirstId &&
            prevFirstNowAtIndex > 0

        if (prependedAtHead) {
            val anchorKey = savedAnchorKey
            val anchorIdx = if (anchorKey != null) {
                listItems.indexOfFirst { it.key == anchorKey }
            } else {
                -1
            }
            val fallbackIdx = if (anchorIdx >= 0) {
                anchorIdx
            } else {
                listItems.indexOfFirst { it is ChatListItem.MessageRow && it.message.id == prevFirstId }
            }
            if (fallbackIdx >= 0) {
                listState.scrollToItem(fallbackIdx + currentHeaderOffset, savedAnchorOffset.coerceAtLeast(0))
            }
            prevMessages = messages
            return@LaunchedEffect
        }

        // 5) New message appended at tail while viewing the latest window
        val appendedAtTail = pendingJumpMessageId == null &&
            !hasNewerMessages &&
            newLastId != null &&
            newLastId != prevLastId &&
            messages.size >= previous.size
        if (appendedAtTail) {
            val sentBySelf = selfUserId.isNotBlank() && messages.lastOrNull()?.senderId == selfUserId
            val nearBottom = run {
                val total = listState.layoutInfo.totalItemsCount
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                total <= 1 || lastVisible >= total - 3
            }
            if (sentBySelf || nearBottom) {
                if (reducedChatMotion || isCoroutineMotionReduced()) listState.scrollToItem(listItems.lastIndex + currentHeaderOffset)
                else listState.animateScrollToItem(listItems.lastIndex + currentHeaderOffset)
            }
        }

        prevMessages = messages
    }

    LaunchedEffect(draft, isRecording, draftEditedInThisVisit) {
        if (draftEditedInThisVisit && !isRecording) {
            onActivityChanged(if (draft.isNotBlank()) PeerActivity.TYPING else null)
        }
    }

    val displayedMediaUris = inFlightMediaUris ?: pendingMediaUris
    val hasSendContent = draft.isNotBlank() || displayedMediaUris.isNotEmpty()
    val canSend = hasSendContent && !sendingDraft && !sendingVoice && !awaitingMediaPicker

    fun triggerSend() {
        if (!hasSendContent || !handlesScreenBack || sendingDraft || sendingVoice || awaitingMediaPicker || isRecording) return
        val submittedDraft = draftUpdates?.value ?: DirectComposerDraft(draft, replyTarget, pendingMediaUris)
        val batch = submittedDraft.mediaUris
        val currentDraft = submittedDraft.text
        val currentReply = submittedDraft.reply
        if (batch.isEmpty() && currentDraft.isBlank()) return
        sendingDraft = true
        inFlightMediaUris = batch.takeIf { it.isNotEmpty() }
        acceptedMediaCount = 0
        mediaNotice = null
        scope.launch {
            fun clearConsumedCaption() {
                if (draft == currentDraft) {
                    draft = ""
                    onActivityChanged(null)
                }
                if (replyTarget == currentReply) replyTarget = null
            }
            fun confirmPrefix(count: Int) {
                val accepted = count.coerceIn(0, batch.size)
                if (accepted <= acceptedMediaCount) return
                if (acceptedMediaCount == 0) clearConsumedCaption()
                acceptedMediaCount = accepted
                pendingMediaUris = pendingMediaUris.filterNot { it in batch.take(accepted) }
                // Production commits this prefix in the canonical ViewModel store, even on route exit.
                if (draftUpdates == null) publishComposerDraft(textEdited = true, replyEdited = true, mediaEdited = true)
            }
            try {
                if (batch.isNotEmpty()) {
                    val batchSender = onSendMediaBatch
                    if (batchSender != null) {
                        confirmPrefix(batchSender(batch.map(Uri::parse), currentDraft, currentReply, ::confirmPrefix))
                    } else {
                        for ((index, uri) in batch.withIndex()) {
                            if (!onSendMedia(
                                    Uri.parse(uri),
                                    if (index == 0) currentDraft else "",
                                    if (index == 0) currentReply else null
                                )
                            ) break
                            confirmPrefix(index + 1)
                        }
                    }
                    if (acceptedMediaCount < batch.size) mediaNotice = batchRetryNotice(acceptedMediaCount, batch.size)
                } else if (onSendMessage(currentDraft, currentReply)) {
                    val consumeText = draft == currentDraft
                    val consumeReply = replyTarget == currentReply
                    clearConsumedCaption()
                    publishComposerDraft(textEdited = consumeText, replyEdited = consumeReply)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mediaNotice = if (batch.isNotEmpty()) batchRetryNotice(acceptedMediaCount, batch.size)
                else "Não foi possível salvar a mensagem. Tente de novo."
            } finally {
                inFlightMediaUris = null
                sendingDraft = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootOriginInRoot = coords.boundsInRoot().topLeft
            }
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenLinkColors.SurfaceTertiary)
            .imePadding()
    ) {
        // Minimal Neutral Top Bar (zero wireframe divider)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ScreenLinkColors.SurfaceBar)
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Voltar",
                        tint = ScreenLinkColors.TextPrimary
                    )
                }

                // Tappable Friend Avatar + Name -> opens FriendProfileDialog
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { profileDialogOpen = true }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.padding(end = 10.dp)) {
                        AvatarBadge(
                            avatarId = peerAvatar,
                            name = peerName,
                            size = 38.dp
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(
                                    if (peerOnline) ScreenLinkColors.AccentGreen
                                    else ScreenLinkColors.TextDisabled
                                )
                                .border(2.dp, ScreenLinkColors.SurfaceBar, CircleShape)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = peerName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = ScreenLinkColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isMuted) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsOff,
                                    contentDescription = "Silenciada",
                                    tint = ScreenLinkColors.TextTertiary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                        AnimatedContent(
                            targetState = peerActivity,
                            transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                            label = "chatHeaderStatus"
                        ) { activity ->
                            Text(
                                text = when {
                                    activity == PeerActivity.RECORDING -> "gravando áudio..."
                                    activity == PeerActivity.TYPING -> "digitando..."
                                    peerOnline -> "Online"
                                    peerHandle.isNotBlank() -> "@$peerHandle"
                                    else -> "Offline"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    activity != null -> ScreenLinkColors.AccentGreen
                                    peerOnline -> ScreenLinkColors.AccentGreen
                                    else -> ScreenLinkColors.TextTertiary
                                },
                                fontWeight = if (activity != null) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onCallPeer,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = "Ligar",
                        tint = ScreenLinkColors.IconPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                }

                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .size(48.dp)
                        .focusRequester(moreMenuFocusRequester)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Mais opções",
                        tint = ScreenLinkColors.IconSecondary,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            HorizontalDivider(color = ScreenLinkColors.HairlineSubtle)
        }

        // Animated Borderless Floating In-Chat Search Pill
        AnimatedVisibility(
            visible = searchOpen,
            enter = inlineEnter,
            exit = ExitTransition.None
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ScreenLinkColors.SurfaceTertiary)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .shadow(
                        elevation = 2.dp,
                        shape = RoundedCornerShape(999.dp),
                        ambientColor = Color.Black.copy(alpha = 0.30f),
                        spotColor = Color.Black.copy(alpha = 0.30f)
                    )
                    .clip(RoundedCornerShape(999.dp))
                    .background(ScreenLinkColors.ControlGraphite)
                    .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(999.dp))
                    .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = ScreenLinkColors.IconSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 36.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Buscar na conversa",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScreenLinkColors.TextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it.take(120) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = ScreenLinkColors.TextPrimary
                        ),
                        cursorBrush = SolidColor(ScreenLinkColors.PrimarySolid),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            if (searchResults.isNotEmpty()) jumpToMatch(activeMatchIndex + 1)
                        }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotBlank()) {
                    val counter = when {
                        searchLoading && searchTotalMatches == 0 -> "..."
                        searchTotalMatches == 0 -> "0/0"
                        else -> "${(activeMatchIndex + 1).coerceIn(1, searchTotalMatches)}/$searchTotalMatches"
                    }
                    Text(
                        text = counter,
                        style = MaterialTheme.typography.labelSmall,
                        color = ScreenLinkColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                    IconButton(
                        onClick = { jumpToMatch(activeMatchIndex + 1) },
                        enabled = searchResults.isNotEmpty() && !searchLoading,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowUp,
                            contentDescription = "Anterior",
                            tint = if (searchResults.isNotEmpty() && !searchLoading) ScreenLinkColors.TextPrimary else ScreenLinkColors.TextDisabled,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = { jumpToMatch(activeMatchIndex - 1) },
                        enabled = searchResults.isNotEmpty() && !searchLoading,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Próximo",
                            tint = if (searchResults.isNotEmpty() && !searchLoading) ScreenLinkColors.TextPrimary else ScreenLinkColors.TextDisabled,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                IconButton(
                    onClick = {
                        searchOpen = false
                        searchQuery = ""
                        highlightedMessageId = null
                        onSearchMessages("")
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Fechar busca",
                        tint = ScreenLinkColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Inline Error Banner (e.g. >12 MB video)
        AnimatedVisibility(
            visible = errorMessage.isNotBlank(),
            enter = inlineEnter,
            exit = ExitTransition.None
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ScreenLinkColors.AccentRed.copy(alpha = 0.16f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = ScreenLinkColors.AccentRed,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = ScreenLinkColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismissError, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Fechar aviso",
                        tint = ScreenLinkColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Messages Area (clean Column layout: composer NEVER occludes the last message)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (listItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Nenhuma mensagem ainda",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScreenLinkColors.TextTertiary,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val maxBubbleWidth = (maxWidth * 0.80f).coerceAtLeast(200.dp)
                    val messageFadeHeight = (maxHeight * 0.22f).coerceAtMost(32.dp)
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = 12.dp,
                            // At the scroll end, keep the last bubble above the fade.
                            bottom = maxOf(12.dp, messageFadeHeight + 6.dp)
                        ),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (hasOlderMessages) {
                            item(key = LOAD_OLDER_HEADER_KEY) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 2.dp, bottom = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(ScreenLinkColors.SurfaceFloating)
                                            .clickable(
                                                enabled = !loadingOlderMessages,
                                                role = Role.Button,
                                                onClick = {
                                                    captureScrollAnchor()
                                                    onLoadOlderMessages()
                                                }
                                            )
                                            .padding(horizontal = 18.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (loadingOlderMessages) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = ScreenLinkColors.TextSecondary
                                            )
                                            Text(
                                                text = "Carregando...",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = ScreenLinkColors.TextSecondary
                                            )
                                        } else {
                                            Text(
                                                text = "Carregar mensagens anteriores",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = ScreenLinkColors.TextPrimary
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        items(
                            listItems,
                            key = { it.key },
                            contentType = { item ->
                                when (item) {
                                    is ChatListItem.DateHeader -> "date"
                                    is ChatListItem.MessageRow -> if (item.message.system) "system" else "bubble"
                                }
                            }
                        ) { item ->
                            when (item) {
                                is ChatListItem.DateHeader -> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 10.dp, bottom = 6.dp)
                                            .animateItem(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = item.label,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = ScreenLinkColors.TextSecondary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(ScreenLinkColors.SurfaceBar)
                                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                is ChatListItem.MessageRow -> {
                                    val msg = item.message
                                    if (msg.system) {
                                        Text(
                                            text = msg.text,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ScreenLinkColors.TextTertiary,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 6.dp)
                                                .animateItem()
                                        )
                                    } else {
                                        val own = selfUserId.isNotBlank() && msg.senderId == selfUserId
                                        val progress = mediaTransferProgress[msg.id]
                                        MessageBubbleRow(
                                            message = msg,
                                            own = own,
                                            isFirstInGroup = item.isFirstInGroup,
                                            isLastInGroup = item.isLastInGroup,
                                            highlighted = highlightedMessageId == msg.id,
                                            selfUserId = selfUserId,
                                            maxBubbleWidth = maxBubbleWidth,
                                            timeText = remember(msg.sentAt) { timeFormatter.format(Date(msg.sentAt)) },
                                            transferProgress = progress,
                                            audioPlayer = audioPlayer,
                                            onLongClick = { bounds ->
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                overlayTarget = MessageOverlayTarget(
                                                    message = msg,
                                                    own = own,
                                                    anchorBoundsInRoot = bounds
                                                )
                                            },
                                            onOpenMedia = { file, bounds ->
                                                msg.media?.let { media ->
                                                    lightboxItem = LightboxMedia(media = media, localFile = file, source = bounds)
                                                }
                                            },
                                            onRequestMissingMedia = { media ->
                                                onRequestMissingMedia(msg.id, media.id)
                                            },
                                            onToggleReaction = { emoji ->
                                                onToggleReaction(msg.id, emoji)
                                            },
                                            onRetry = { onRetryFailedMessage(msg.id) },
                                            modifier = Modifier
                                                .padding(top = if (item.isFirstInGroup) 6.dp else 0.dp)
                                                .animateItem()
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Paint over scrolling bubbles, not the composer or floating action buttons.
                    if (messageFadeHeight > 0.dp) {
                        Spacer(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(messageFadeHeight)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.62f to ScreenLinkColors.SurfaceAmoled.copy(alpha = 0.48f),
                                        1f to ScreenLinkColors.SurfaceAmoled
                                    )
                                )
                        )
                    }
                }
            }

            val showReturn = hasNewerMessages || showScrollToBottom
            androidx.compose.animation.AnimatedVisibility(
                visible = showReturn,
                enter = glassMaterializeIn(reducedChatMotion), exit = glassMaterializeOut(reducedChatMotion),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 12.dp)
            ) {
                // A single action changes geometry, never two competing hit/focus targets.
                Row(modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
                    .clip(CircleShape).background(ScreenLinkColors.ControlGraphite)
                    .border(1.dp, ScreenLinkColors.ControlBorder, CircleShape)
                    .clickable(enabled = showReturn, role = Role.Button) {
                        if (hasNewerMessages) {
                            pendingJumpMessageId = null
                            pendingScrollToBottom = true
                            onJumpToLatestMessages()
                        } else if (listItems.isNotEmpty()) scope.launch {
                            val end = listItems.lastIndex + headerOffset
                            if (reducedChatMotion || isCoroutineMotionReduced()) listState.scrollToItem(end)
                            else listState.animateScrollToItem(end)
                        }
                    }.padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (hasNewerMessages) null else "Ir para o final",
                        tint = ScreenLinkColors.IconPrimary, modifier = Modifier.size(22.dp))
                    if (hasNewerMessages) Text("Voltar às mais recentes", Modifier.padding(start = 6.dp),
                        style = MaterialTheme.typography.labelMedium, color = ScreenLinkColors.TextPrimary)
                }
            }
        }

        // The composer stays opaque; the transition belongs to the scrolling viewport.
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ScreenLinkColors.SurfaceAmoled)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, top = 6.dp, end = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Honest inline voice recording notice above composer
                AnimatedVisibility(
                    visible = !voiceNotice.isNullOrBlank(),
                    enter = inlineEnter,
                    exit = ExitTransition.None
                ) {
                    voiceNotice?.let { notice ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ScreenLinkColors.ControlGraphite)
                                .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(14.dp))
                                .semantics { liveRegion = LiveRegionMode.Polite }
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = ScreenLinkColors.AccentOrange,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = notice,
                                style = MaterialTheme.typography.bodySmall,
                                color = ScreenLinkColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { voiceNotice = null },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Fechar aviso de áudio",
                                    tint = ScreenLinkColors.IconSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                pendingVoice?.let { voice ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ScreenLinkColors.ControlGraphite)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (sendingVoice) "Salvando áudio…" else "O áudio ainda não foi enviado.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScreenLinkColors.TextPrimary,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                enabled = !sendingVoice,
                                onClick = {
                                    if (pendingVoice == voice) {
                                        pendingVoice = null
                                        runCatching { File(voice.path).delete() }
                                    }
                                }
                            ) { Text("Descartar áudio") }
                            TextButton(enabled = !sendingVoice, onClick = { submitPendingVoice() }) {
                                Text("Tentar de novo")
                            }
                        }
                    }
                }

                // Floating Reply Card stacked above capsule
                AnimatedVisibility(
                    visible = replyTarget != null,
                    enter = inlineEnter,
                    exit = ExitTransition.None
                ) {
                    replyTarget?.let { reply ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(
                                    elevation = 2.dp,
                                    shape = RoundedCornerShape(18.dp),
                                    ambientColor = Color.Black.copy(alpha = 0.30f),
                                    spotColor = Color.Black.copy(alpha = 0.30f)
                                )
                                .clip(RoundedCornerShape(18.dp))
                                .background(ScreenLinkColors.ControlGraphite)
                                .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(18.dp))
                                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(ScreenLinkColors.PrimarySolid)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = reply.senderName.ifBlank { "Mensagem" },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ScreenLinkColors.PrimarySolid,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = reply.text.ifBlank { "Mídia" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ScreenLinkColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                        onClick = {
                            replyTarget = null
                            publishComposerDraft(replyEdited = true)
                        },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancelar resposta",
                                    tint = ScreenLinkColors.IconSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // The strip is horizontal and bounded; it never adds a row per attachment.
                AnimatedVisibility(
                    visible = displayedMediaUris.isNotEmpty() || mediaNotice != null,
                    enter = inlineEnter,
                    exit = ExitTransition.None
                ) {
                    DirectChatMediaComposer(
                        mediaUris = displayedMediaUris,
                        processing = inFlightMediaUris != null,
                        acceptedCount = acceptedMediaCount,
                        notice = mediaNotice,
                        onRemove = { uri ->
                            if (!sendingDraft && !awaitingMediaPicker) {
                                pendingMediaUris = (draftUpdates?.value?.mediaUris ?: pendingMediaUris) - uri
                                mediaNotice = null
                                publishComposerDraft(mediaEdited = true)
                            }
                        },
                        canRemove = !sendingDraft && !awaitingMediaPicker
                    )
                }

                AnimatedContent(
                    targetState = isRecording,
                    transitionSpec = {
                        ContentTransform(
                            targetContentEnter = inlineEnter,
                            // A departing editor/recorder must not be tappable under its replacement.
                            initialContentExit = ExitTransition.None,
                            sizeTransform = null
                        )
                    },
                    label = "composerRecordingSwap"
                ) { recording ->
                    if (recording) {
                        VoiceRecordingBar(
                            elapsedMs = recordingElapsedMs,
                            waveformBuffer = waveformBuffer,
                            onCancel = { cancelVoiceRecording() },
                            onSend = { finishAndSendVoiceRecording() }
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(
                                    elevation = 2.dp,
                                    shape = RoundedCornerShape(28.dp),
                                    ambientColor = Color.Black.copy(alpha = 0.30f),
                                    spotColor = Color.Black.copy(alpha = 0.30f)
                                )
                                .clip(RoundedCornerShape(28.dp))
                                .background(ScreenLinkColors.ControlGraphite)
                                .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(28.dp))
                                .padding(start = 4.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val canAddMedia = !sendingDraft && !sendingVoice && !awaitingMediaPicker &&
                                pendingMediaUris.size < MAX_DIRECT_MEDIA_ITEMS
                            IconButton(
                                onClick = ::openMediaPicker,
                                enabled = canAddMedia,
                                modifier = Modifier.width(40.dp).height(48.dp).testTag("dm-media-add")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = if (displayedMediaUris.isEmpty()) "Adicionar fotos ou vídeos"
                                    else "Adicionar mais fotos ou vídeos",
                                    tint = if (canAddMedia) ScreenLinkColors.IconSecondary else ScreenLinkColors.TextTertiary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            IconButton(
                                onClick = { emojiOpen = true },
                                enabled = !sendingDraft && !sendingVoice,
                                modifier = Modifier.width(40.dp).height(48.dp).testTag("dm-emoji")
                            ) {
                                Icon(Icons.Rounded.EmojiEmotions, "Emojis e figurinhas",
                                    tint = ScreenLinkColors.IconSecondary, modifier = Modifier.size(22.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp, max = 124.dp)
                                    .padding(horizontal = 4.dp, vertical = 12.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (draft.isEmpty()) {
                                    Text(
                                        text = if (displayedMediaUris.isNotEmpty()) "Legenda (opcional)" else "Mensagem",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = ScreenLinkColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = draft,
                                    onValueChange = {
                                        draftEditedInThisVisit = true
                                        draft = it.take(1_000)
                                        publishComposerDraft(textEdited = true)
                                    },
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        color = ScreenLinkColors.TextPrimary
                                    ),
                                    cursorBrush = SolidColor(ScreenLinkColors.PrimarySolid),
                                    maxLines = 4,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(onSend = {
                                        if (canSend) triggerSend()
                                    }),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            val showSend = hasSendContent || sendingDraft
                            val sendEnabled = if (showSend) canSend else
                                pendingVoice == null && !sendingVoice && !sendingDraft && !awaitingMediaPicker
                            val sendInteraction = remember { MutableInteractionSource() }
                            val sendFocused by sendInteraction.collectIsFocusedAsState()
                            val showPending = showSend && sendingDraft
                            val sendColor by animateColorAsState(
                                targetValue = when {
                                    showSend && canSend -> ScreenLinkColors.PrimarySolid
                                    showSend -> ScreenLinkColors.Surface
                                    else -> ScreenLinkColors.ControlGraphiteActive
                                },
                                animationSpec = if (reducedChatMotion) androidx.compose.animation.core.snap() else tween(140),
                                label = "composerActionMaterial"
                            )
                            Box(
                                modifier = Modifier.size(48.dp).clip(CircleShape)
                                    .clickable(
                                        role = Role.Button, enabled = sendEnabled, interactionSource = sendInteraction,
                                        indication = LocalIndication.current,
                                        onClick = {
                                            if (showSend) triggerSend()
                                            else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                                                == PackageManager.PERMISSION_GRANTED) beginVoiceRecording()
                                            else recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    )
                                    .then(if (showSend && displayedMediaUris.isNotEmpty()) Modifier.testTag("dm-media-send") else Modifier)
                                    .semantics {
                                        contentDescription = if (showSend) when (displayedMediaUris.size) {
                                            0 -> "Enviar mensagem"
                                            1 -> "Enviar 1 anexo"
                                            else -> "Enviar ${displayedMediaUris.size} anexos"
                                        } else "Gravar mensagem de voz"
                                        if (showPending) stateDescription = "Preparando envio"
                                        else if (!showSend) stateDescription = "Pronto para gravar"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    Modifier.matchParentSize().glassPress(sendInteraction, reducedChatMotion)
                                        .background(sendColor, CircleShape)
                                        .then(if (sendFocused) Modifier.border(2.dp,
                                            if (showSend && canSend) ScreenLinkColors.AccentBlue else ScreenLinkColors.FocusRing,
                                            CircleShape) else if (!showSend) Modifier.border(1.dp, ScreenLinkColors.ControlBorder, CircleShape)
                                        else Modifier),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val glyph = if (showPending) ComposerActionGlyph.Queued else if (showSend)
                                        ComposerActionGlyph.Send else ComposerActionGlyph.Mic
                                    GlassGlyph(glyph, reducedChatMotion, Modifier.size(22.dp)) { state ->
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            when (state) {
                                                ComposerActionGlyph.Queued -> GlassPendingGlyph(
                                                    ScreenLinkColors.TextSecondary, reducedChatMotion, Modifier.size(19.dp))
                                                ComposerActionGlyph.Send -> Icon(
                                                    Icons.AutoMirrored.Rounded.Send, contentDescription = null,
                                                    tint = if (canSend) ScreenLinkColors.PrimarySolidText else ScreenLinkColors.TextSecondary,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                                ComposerActionGlyph.Mic -> Icon(Icons.Rounded.Mic, contentDescription = null,
                                                    tint = ScreenLinkColors.IconPrimary, modifier = Modifier.size(21.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Transient status notice pill (flat matte graphite)
    AnimatedVisibility(
        visible = statusNotice.isNotBlank() && overlayTarget == null && !menuExpanded,
        enter = glassMaterializeIn(reducedChatMotion),
        exit = glassMaterializeOut(reducedChatMotion),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 84.dp)
    ) {
        Box(
            modifier = Modifier
                .shadow(
                    elevation = 3.dp,
                    shape = RoundedCornerShape(999.dp),
                    ambientColor = Color.Black.copy(alpha = 0.35f),
                    spotColor = Color.Black.copy(alpha = 0.35f)
                )
                .clip(RoundedCornerShape(999.dp))
                .background(ScreenLinkColors.ControlGraphite)
                .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(999.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                text = statusNotice,
                style = MaterialTheme.typography.labelMedium,
                color = ScreenLinkColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    // Interruptible single-state Floating Overflow Menu with focus return
    FloatingChatOverflowMenu(
        visible = menuExpanded,
        isMuted = isMuted,
        hasLocalMedia = localStats?.hasLocalMedia == true,
        anchorFocusRequester = moreMenuFocusRequester,
        onDismiss = { menuExpanded = false },
        onViewProfile = { profileDialogOpen = true },
        onSearch = { searchOpen = true },
        onOpenGallery = { galleryOpen = true },
        onToggleMute = onToggleMute,
        onClearMedia = { confirmClearMediaOpen = true },
        onClearConversation = { confirmClearOpen = true }
    )

    // Mount the anchored overlay once and remove its hit targets as soon as it closes.
    AnimatedVisibility(
        visible = overlayTarget != null,
        enter = inlineEnter,
        exit = ExitTransition.None,
        modifier = Modifier.fillMaxSize()
    ) {
        val target = overlayTarget
        if (target != null) {
            FloatingMessageOverlay(
                target = target,
                rootOriginInRoot = rootOriginInRoot,
                selfUserId = selfUserId,
                onDismiss = { overlayTarget = null },
                onReact = { emoji ->
                    overlayTarget = null
                    onToggleReaction(target.message.id, emoji)
                },
                onReply = {
                    overlayTarget = null
                    val previewText = target.message.text.ifBlank {
                        when (target.message.media?.kind) {
                            MediaKind.VIDEO -> "🎬 Vídeo"
                            MediaKind.AUDIO -> "🎤 Áudio"
                            MediaKind.IMAGE -> if (target.message.media?.name == STICKER_NAME) "Figurinha" else "📷 Foto"
                            null -> ""
                        }
                    }
                    replyTarget = ReplyPreview(
                        id = target.message.id,
                        senderName = if (target.message.senderId == selfUserId) {
                            "Você"
                        } else {
                            target.message.senderName.ifBlank { peerName }
                        },
                        text = previewText
                    )
                    publishComposerDraft(replyEdited = true)
                },
                onCopy = {
                    overlayTarget = null
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Mensagem", target.message.text))
                },
                onDelete = {
                    overlayTarget = null
                    audioPlayer.stopIfActive(target.message.id)
                    onDeleteMessage(target.message.id)
                }
            )
        }
    }
    }

    // Platform dialogs have their own window: never mount them on the inactive back layer.
    if (handlesScreenBack && profileDialogOpen) {
        FriendProfileDialog(
            peerName = peerName,
            peerHandle = peerHandle,
            peerAvatar = peerAvatar,
            peerOnline = peerOnline,
            isMuted = isMuted,
            stats = localStats,
            onCall = onCallPeer,
            onOpenGallery = { galleryOpen = true },
            onToggleMute = onToggleMute,
            onClearMedia = { confirmClearMediaOpen = true },
            onDismiss = { profileDialogOpen = false }
        )
    }

    // Shared Media, Audio & Links Gallery
    if (handlesScreenBack && galleryOpen) {
        SharedMediaGalleryDialog(
            peerName = peerName,
            selfUserId = selfUserId,
            messages = messages,
            mediaTransferProgress = mediaTransferProgress,
            activeAudioMessageId = audioPlayer.activeMessageId,
            isAudioPlaying = audioPlayer.isPlaying,
            onToggleAudioPlay = { msgId, file, durationMs ->
                audioPlayer.togglePlay(msgId, file, durationMs)
            },
            onOpenMedia = { media, file, bounds ->
                lightboxItem = LightboxMedia(media = media, localFile = file, source = bounds)
            },
            onRequestMissingMedia = onRequestMissingMedia,
            onDismiss = { galleryOpen = false }
        )
    }

    // Fullscreen Borderless Lightbox (Photo Zoom / Video Playback)
    lightboxItem?.takeIf { handlesScreenBack }?.let { item ->
        MediaLightboxDialog(
            item = item,
            onDismiss = { lightboxItem = null }
        )
    }

    if (handlesScreenBack && confirmClearMediaOpen) {
        AlertDialog(
            modifier = Modifier.glassPanelArrival(reducedChatMotion),
            onDismissRequest = { confirmClearMediaOpen = false },
            containerColor = ScreenLinkColors.SurfaceElevated,
            titleContentColor = ScreenLinkColors.TextPrimary,
            textContentColor = ScreenLinkColors.TextSecondary,
            title = { Text("Apagar mídias locais?") },
            text = { Text("Remove fotos, vídeos e áudios salvos neste aparelho. As mensagens de texto serão mantidas.") },
            dismissButton = {
                TextButton(onClick = { confirmClearMediaOpen = false }) {
                    Text("Cancelar", color = ScreenLinkColors.TextSecondary)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearMediaOpen = false
                        audioPlayer.stop()
                        onClearMedia()
                    }
                ) {
                    Text("Apagar", color = ScreenLinkColors.AccentRed, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (handlesScreenBack && confirmClearOpen) {
        AlertDialog(
            modifier = Modifier.glassPanelArrival(reducedChatMotion),
            onDismissRequest = { confirmClearOpen = false },
            containerColor = ScreenLinkColors.SurfaceElevated,
            titleContentColor = ScreenLinkColors.TextPrimary,
            textContentColor = ScreenLinkColors.TextSecondary,
            title = { Text("Limpar conversa?") },
            text = { Text("As mensagens e mídias salvas neste dispositivo serão apagadas.") },
            dismissButton = {
                TextButton(onClick = { confirmClearOpen = false }) {
                    Text("Cancelar", color = ScreenLinkColors.TextSecondary)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearOpen = false
                        onClearConversation()
                    }
                ) {
                    Text("Limpar", color = ScreenLinkColors.AccentRed, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun MessageBubbleRow(
    message: ChatMessage,
    own: Boolean,
    isFirstInGroup: Boolean,
    isLastInGroup: Boolean,
    highlighted: Boolean,
    selfUserId: String,
    maxBubbleWidth: androidx.compose.ui.unit.Dp,
    timeText: String,
    transferProgress: Float?,
    audioPlayer: AudioPlaybackState,
    onLongClick: (Rect) -> Unit,
    onOpenMedia: (File, MediaMotionBounds?) -> Unit,
    onRequestMissingMedia: (MediaAttachment) -> Unit,
    onToggleReaction: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Resolve the current bounds only when the menu opens, even after a scroll.
    val bubble = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val openMenu: () -> Unit = {
        val coordinates = bubble[0]
        if (coordinates != null && coordinates.isAttached) onLongClick(coordinates.boundsInRoot())
    }
    val media = message.media
    val hasText = message.text.isNotBlank()
    val hasReply = message.replyTo != null
    val isAudio = media?.kind == MediaKind.AUDIO
    val isPureVisualMedia = media != null && !isAudio && !hasText && !hasReply
    val bubbleShape = when {
        isPureVisualMedia -> RoundedCornerShape(18.dp)
        own -> RoundedCornerShape(
            topStart = 18.dp,
            bottomStart = 18.dp,
            topEnd = if (isFirstInGroup) 18.dp else 6.dp,
            bottomEnd = if (isLastInGroup) 5.dp else 6.dp
        )
        else -> RoundedCornerShape(
            topEnd = 18.dp,
            bottomEnd = 18.dp,
            topStart = if (isFirstInGroup) 18.dp else 6.dp,
            bottomStart = if (isLastInGroup) 5.dp else 6.dp
        )
    }
    val bubbleBg by animateColorAsState(
        targetValue = when {
            highlighted -> Color(0xFF4F4F4F)
            own -> ScreenLinkColors.BubbleOutgoing
            else -> ScreenLinkColors.BubbleIncoming
        },
        animationSpec = tween(260),
        label = "bubbleHighlightBg"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = if (own) Alignment.End else Alignment.Start
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = maxBubbleWidth)
                .onPlaced { bubble[0] = it }
                .then(if (isPureVisualMedia && media?.name == STICKER_NAME) Modifier else Modifier.clip(bubbleShape))
                .then(
                    if (isPureVisualMedia) {
                        Modifier
                    } else {
                        Modifier.background(bubbleBg)
                    }
                )
                .combinedClickable(
                    onClick = {},
                    onLongClick = openMenu
                )
        ) {
            if (isPureVisualMedia) {
                // Pure Borderless Photo/Video Bubble (edge-to-edge, zero frame/padding)
                Box {
                    BorderlessMediaContent(
                        media = checkNotNull(media),
                        transferProgress = transferProgress,
                        maxWidth = maxBubbleWidth,
                        onOpen = onOpenMedia,
                        onRequestMissing = { onRequestMissingMedia(media) },
                        onLongClick = openMenu
                    )
                    // Floating translucent dark timestamp + delivery pill
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.Black.copy(alpha = 0.56f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = timeText,
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (own && message.delivery != null) {
                            DeliveryTickIcon(delivery = message.delivery, overMedia = true)
                        }
                    }
                }
            } else if (isAudio && !hasText && !hasReply) {
                // Compact Voice Note Bubble
                Column(
                    modifier = Modifier
                        .widthIn(min = 220.dp, max = 280.dp)
                        .padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AudioMessageContent(
                        messageId = message.id,
                        media = checkNotNull(media),
                        transferProgress = transferProgress,
                        audioPlayer = audioPlayer,
                        onRequestMissing = { onRequestMissingMedia(media) },
                        onLongClick = openMenu
                    )
                    Row(
                        modifier = Modifier.align(Alignment.End),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = timeText,
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            color = ScreenLinkColors.TextTertiary,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (own && message.delivery != null) {
                            DeliveryTickIcon(delivery = message.delivery, overMedia = false)
                        }
                    }
                }
            } else {
                // Media+Caption or Text/Reply Bubble
                Column(modifier = Modifier.widthIn(max = maxBubbleWidth)) {
                    if (media != null && !isAudio && !hasReply) {
                        // Edge-to-edge media at top of bubble with zero side/top padding
                        BorderlessMediaContent(
                            media = media,
                            transferProgress = transferProgress,
                            maxWidth = maxBubbleWidth,
                            onOpen = onOpenMedia,
                            onRequestMissing = { onRequestMissingMedia(media) },
                            onLongClick = openMenu
                        )
                    }

                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        message.replyTo?.let { reply ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x14FFFFFF))
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.5.dp)
                                        .height(26.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(ScreenLinkColors.PrimarySolid.copy(alpha = 0.85f))
                                )
                                Column {
                                    Text(
                                        text = reply.senderName.ifBlank { "Mensagem" },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ScreenLinkColors.PrimarySolid,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = reply.text.ifBlank { "Mídia" },
                                        fontSize = 12.sp,
                                        color = ScreenLinkColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (media != null && isAudio) {
                            AudioMessageContent(
                                messageId = message.id,
                                media = media,
                                transferProgress = transferProgress,
                                audioPlayer = audioPlayer,
                                onRequestMissing = { onRequestMissingMedia(media) },
                                onLongClick = openMenu
                            )
                        } else if (media != null && hasReply) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                            ) {
                                BorderlessMediaContent(
                                    media = media,
                                    transferProgress = transferProgress,
                                    maxWidth = maxBubbleWidth - 24.dp,
                                    onOpen = onOpenMedia,
                                    onRequestMissing = { onRequestMissingMedia(media) },
                                    onLongClick = openMenu
                                )
                            }
                        }

                        if (hasText) {
                            DmLinkedText(text = message.text)
                        }

                        Row(
                            modifier = Modifier.align(Alignment.End),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = timeText,
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                color = ScreenLinkColors.TextTertiary,
                                maxLines = 1,
                                softWrap = false
                            )
                            if (own && message.delivery != null) {
                                DeliveryTickIcon(delivery = message.delivery, overMedia = false)
                            }
                        }
                    }
                }
            }
        }

        if (own && message.delivery == ChatDelivery.FAILED) {
            TextButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Reenviar mensagem", color = ScreenLinkColors.AccentRed) }
        }

        // Reaction Pills below bubble
        if (message.reactions.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.padding(top = 3.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for ((emoji, users) in message.reactions) {
                    if (users.isEmpty()) continue
                    val mine = selfUserId.isNotBlank() && users.contains(selfUserId)
                    val pillScale by animateFloatAsState(
                        targetValue = if (mine) 1.03f else 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "reactionPillScale"
                    )
                    Row(
                        modifier = Modifier
                            .graphicsLayer {
                                scaleX = pillScale
                                scaleY = pillScale
                            }
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (mine) ScreenLinkColors.BubbleOutgoing
                                else ScreenLinkColors.SurfaceSecondary
                            )
                            .clickable { onToggleReaction(emoji) }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(text = emoji, fontSize = 13.sp)
                        if (users.size > 1) {
                            Text(
                                text = users.size.toString(),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ScreenLinkColors.TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceRecordingBar(
    elapsedMs: Long,
    waveformBuffer: VoiceWaveformBuffer,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val dotAlpha = if (reducedMotion) {
        1f
    } else {
        val pulseTransition = rememberInfiniteTransition(label = "recPulse")
        val animated by pulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "recDotAlpha"
        )
        VoiceWaveformPolicy.resolveIndicatorDotAlpha(animated, reducedMotion = false)
    }
    val timerLabel = formatRecordingTimer(elapsedMs)
    val barColor = ScreenLinkColors.AccentRed.copy(alpha = 0.85f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 2.dp,
                shape = RoundedCornerShape(28.dp),
                ambientColor = Color.Black.copy(alpha = 0.30f),
                spotColor = Color.Black.copy(alpha = 0.30f)
            )
            .clip(RoundedCornerShape(28.dp))
            .background(ScreenLinkColors.ControlGraphite)
            .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(28.dp))
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(ScreenLinkColors.AccentRed.copy(alpha = 0.16f))
                .clickable(role = Role.Button, onClick = onCancel)
                .semantics {
                    contentDescription = "Cancelar gravação"
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = ScreenLinkColors.AccentRed,
                modifier = Modifier.size(21.dp)
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .semantics(mergeDescendants = true) {
                    contentDescription = "Gravando áudio"
                    stateDescription = "Duração $timerLabel"
                }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .graphicsLayer { alpha = dotAlpha }
                    .clip(CircleShape)
                    .background(ScreenLinkColors.AccentRed)
            )
            Text(
                text = timerLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = ScreenLinkColors.TextPrimary,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = "Gravando áudio",
                style = MaterialTheme.typography.labelSmall,
                color = ScreenLinkColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            // Fixed-size draw-phase waveform Canvas: reads waveformBuffer.revision only during draw
            // so audio samples never trigger layout passes or chat list recompositions.
            Canvas(
                modifier = Modifier
                    .width(68.dp)
                    .height(22.dp)
            ) {
                @Suppress("UNUSED_VARIABLE")
                val tick = waveformBuffer.revision
                val levels = waveformBuffer.copyResolvedLevels(reducedMotion = reducedMotion)
                val barCount = levels.size.coerceAtLeast(1)
                val barWidthPx = 3.dp.toPx()
                val totalBarsWidth = barWidthPx * barCount
                val gapPx = if (barCount > 1) {
                    ((size.width - totalBarsWidth) / (barCount - 1)).coerceAtLeast(1.5.dp.toPx())
                } else {
                    0f
                }
                val radiusPx = barWidthPx / 2f
                val minBarHeightPx = 5.dp.toPx()
                val maxBarHeightPx = size.height
                for (index in 0 until barCount) {
                    val h = (minBarHeightPx + levels[index] * (maxBarHeightPx - minBarHeightPx))
                        .coerceIn(minBarHeightPx, maxBarHeightPx)
                    val x = index * (barWidthPx + gapPx)
                    val y = (size.height - h) / 2f
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, y),
                        size = Size(barWidthPx, h),
                        cornerRadius = CornerRadius(radiusPx, radiusPx)
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(ScreenLinkColors.PrimarySolid)
                .clickable(role = Role.Button, onClick = onSend)
                .semantics {
                    contentDescription = "Enviar áudio"
                    stateDescription = timerLabel
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.ArrowUpward,
                contentDescription = null,
                tint = ScreenLinkColors.PrimarySolidText,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AudioMessageContent(
    messageId: String,
    media: MediaAttachment,
    transferProgress: Float?,
    audioPlayer: AudioPlaybackState,
    onRequestMissing: () -> Unit,
    onLongClick: () -> Unit
) {
    val localFile = remember(media.localPath) {
        media.localPath?.let { File(it) }?.takeIf { it.isFile }
    }
    val waveform = remember(messageId) { generateWaveformBars(messageId, WAVEFORM_BAR_COUNT) }
    val isTransferring = media.status == MediaStatus.TRANSFERRING || (transferProgress != null && transferProgress < 1f)
    val isMissing = media.status == MediaStatus.MISSING || (localFile == null && !isTransferring)
    val isActive = audioPlayer.activeMessageId == messageId
    val isPlayingHere = isActive && audioPlayer.isPlaying
    val effectiveTotalMs = if (isActive && audioPlayer.durationMs > 0L) audioPlayer.durationMs else media.durationMs
    val playedFraction = if (isActive && effectiveTotalMs > 0L) {
        (audioPlayer.positionMs.toFloat() / effectiveTotalMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(min = 200.dp, max = 260.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when {
            isTransferring -> {
                val p = (transferProgress ?: 0f).coerceIn(0f, 1f)
                val pct = (p * 100f).roundToInt().coerceIn(0, 100)
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (p > 0.02f) {
                        CircularProgressIndicator(
                            progress = { p },
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.22f),
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(34.dp)
                        )
                    } else {
                        CircularProgressIndicator(
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.22f),
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Text(
                        text = "$pct%",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            isMissing -> {
                val missingState = if (media.durationMs > 0L) formatDurationMs(media.durationMs) else "Indisponível localmente"
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .combinedClickable(
                            role = Role.Button,
                            onClick = onRequestMissing,
                            onLongClick = onLongClick
                        )
                        .semantics {
                            contentDescription = "Baixar áudio"
                            stateDescription = missingState
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            else -> {
                val playStateDesc = when {
                    isPlayingHere && effectiveTotalMs > 0L ->
                        "Reproduzindo, ${formatDurationMs(audioPlayer.positionMs)} de ${formatDurationMs(effectiveTotalMs)}"
                    isPlayingHere -> "Reproduzindo"
                    effectiveTotalMs > 0L -> "Duração ${formatDurationMs(effectiveTotalMs)}"
                    else -> "Pronto para reproduzir"
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(ScreenLinkColors.PrimarySolid)
                        .combinedClickable(
                            role = Role.Button,
                            onClick = {
                                if (localFile != null) {
                                    audioPlayer.togglePlay(messageId, localFile, media.durationMs)
                                }
                            },
                            onLongClick = onLongClick
                        )
                        .semantics {
                            contentDescription = if (isPlayingHere) "Pausar áudio" else "Reproduzir áudio"
                            stateDescription = playStateDesc
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlayingHere) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = ScreenLinkColors.PrimarySolidText,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .then(
                        if (!isMissing && !isTransferring && localFile != null) {
                            Modifier.pointerInput(messageId, effectiveTotalMs) {
                                detectTapGestures(
                                    onTap = { offset ->
                                        val frac = (offset.x / max(1f, size.width.toFloat())).coerceIn(0f, 1f)
                                        if (!isActive) {
                                            audioPlayer.togglePlay(messageId, localFile, media.durationMs)
                                        }
                                        audioPlayer.seekTo(messageId, frac)
                                    },
                                    onLongPress = { onLongClick() }
                                )
                            }
                        } else {
                            Modifier.combinedClickable(
                                onClick = { if (isMissing) onRequestMissing() },
                                onLongClick = onLongClick
                            )
                        }
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                waveform.forEachIndexed { idx, amp ->
                    val barFrac = (idx + 0.5f) / waveform.size.toFloat()
                    val lit = !isMissing && !isTransferring && barFrac <= playedFraction
                    val barColor = when {
                        isMissing || isTransferring -> Color.White.copy(alpha = 0.24f)
                        lit -> Color.White
                        else -> Color.White.copy(alpha = 0.32f)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height((5f + amp * 19f).dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(barColor)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val subtitle = when {
                    isTransferring -> "Baixando..."
                    isMissing -> buildString {
                        append("Áudio")
                        if (media.durationMs > 0L) {
                            append(" · ")
                            append(formatDurationMs(media.durationMs))
                        }
                        if (media.size > 0L) {
                            append(" · ")
                            append(formatMediaSizePtBr(media.size))
                        }
                    }
                    isActive && (audioPlayer.positionMs > 0L || isPlayingHere) ->
                        "${formatDurationMs(audioPlayer.positionMs)} / ${formatDurationMs(effectiveTotalMs)}"
                    effectiveTotalMs > 0L -> formatDurationMs(effectiveTotalMs)
                    else -> "Áudio"
                }
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = ScreenLinkColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                if (!isMissing && !isTransferring) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable(role = Role.Button) { audioPlayer.cycleSpeed() }
                            .semantics {
                                contentDescription = "Velocidade de reprodução"
                                stateDescription = audioPlayer.speedLabel
                            }
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = audioPlayer.speedLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ScreenLinkColors.TextPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BorderlessMediaContent(
    media: MediaAttachment,
    transferProgress: Float?,
    maxWidth: androidx.compose.ui.unit.Dp,
    onOpen: (File, MediaMotionBounds?) -> Unit,
    onRequestMissing: () -> Unit,
    onLongClick: () -> Unit
) {
    val tile = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val ratio = remember(media.width, media.height) {
        if (media.width > 0 && media.height > 0) {
            (media.width.toFloat() / media.height.toFloat()).coerceIn(0.68f, 1.78f)
        } else {
            4f / 3f
        }
    }

    val localFile = remember(media.localPath) {
        media.localPath?.let { File(it) }?.takeIf { it.isFile }
    }

    val bitmap by produceState<ImageBitmap?>(initialValue = null, localFile?.absolutePath, media.thumbBase64, media.kind) {
        value = withContext(Dispatchers.IO) {
            if (media.kind == MediaKind.IMAGE && localFile != null) {
                decodeSampledImage(localFile, 1280)
            } else if (!media.thumbBase64.isNullOrBlank()) {
                decodeDataUrlBitmap(media.thumbBase64)
            } else if (media.kind == MediaKind.VIDEO && localFile != null) {
                extractVideoFrame(localFile)
            } else {
                null
            }
        }
    }

    val isTransferring = media.status == MediaStatus.TRANSFERRING || (transferProgress != null && transferProgress < 1f)
    val isMissing = media.status == MediaStatus.MISSING || (localFile == null && !isTransferring)

    Box(
        modifier = Modifier
            .then(if (media.name == STICKER_NAME) Modifier.width(minOf(164.dp, maxWidth)).padding(bottom = 24.dp)
                else Modifier.widthIn(min = 180.dp, max = maxWidth))
            .fillMaxWidth()
            .aspectRatio(ratio)
            .onGloballyPositioned { tile[0] = it }
            .background(if (media.name == STICKER_NAME) Color.Transparent else ScreenLinkColors.SurfaceSecondary)
            .combinedClickable(
                onClick = {
                    if (localFile != null && !isMissing) {
                        onOpen(localFile, tile[0]?.glassScreenBounds())
                    } else if (!isTransferring) {
                        onRequestMissing()
                    }
                },
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        bitmap?.let { img ->
            val blurModifier = if ((isMissing || isTransferring) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(10.dp)
            } else {
                Modifier
            }
            Image(
                bitmap = img,
                contentDescription = when {
                    media.name == STICKER_NAME -> "Figurinha"
                    media.kind == MediaKind.VIDEO -> "Vídeo"
                    else -> "Foto"
                },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurModifier)
            )
        }

        if (media.kind == MediaKind.VIDEO && media.durationMs > 0L) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = formatDurationMs(media.durationMs),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        when {
            isTransferring -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.44f)),
                    contentAlignment = Alignment.Center
                ) {
                    val p = (transferProgress ?: 0f).coerceIn(0f, 1f)
                    val pct = (p * 100f).roundToInt().coerceIn(0, 100)
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.66f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (p > 0.02f) {
                            CircularProgressIndicator(
                                progress = { p },
                                color = Color.White,
                                trackColor = Color.White.copy(alpha = 0.24f),
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = "$pct%",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        } else {
                            CircularProgressIndicator(
                                color = Color.White,
                                trackColor = Color.White.copy(alpha = 0.22f),
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = "0%",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            isMissing -> {
                val downloadLabel = remember(media.size) {
                    if (media.size > 0L) "Baixar · ${formatMediaSizePtBr(media.size)}" else "Baixar"
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.46f)),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.Black.copy(alpha = 0.68f))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Baixar mídia",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = downloadLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            media.kind == MediaKind.VIDEO -> {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Reproduzir vídeo",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeliveryTickIcon(delivery: ChatDelivery, overMedia: Boolean) {
    val (icon, tint) = when (delivery) {
        ChatDelivery.PENDING,
        ChatDelivery.RECOVERING -> Icons.Rounded.Schedule to if (overMedia) Color.White.copy(alpha = 0.85f) else ScreenLinkColors.TextTertiary
        ChatDelivery.SENT -> Icons.Rounded.Check to if (overMedia) Color.White.copy(alpha = 0.9f) else ScreenLinkColors.TextTertiary
        ChatDelivery.DELIVERED -> Icons.Rounded.DoneAll to if (overMedia) Color.White else ScreenLinkColors.TextTertiary
        ChatDelivery.READ -> Icons.Rounded.DoneAll to Color(0xFF62D5FF)
        ChatDelivery.FAILED -> Icons.Rounded.ErrorOutline to ScreenLinkColors.AccentRed
    }
    Icon(
        imageVector = icon,
        contentDescription = when (delivery) {
            ChatDelivery.READ -> "Lida"
            ChatDelivery.DELIVERED -> "Entregue"
            else -> null
        },
        tint = tint,
        modifier = Modifier.size(13.dp)
    )
}

private data class PendingDirectVoice(
    val path: String,
    val durationMs: Long,
    val reply: ReplyPreview?
) {
    companion object {
        val saver = listSaver<PendingDirectVoice?, String>(
            save = { voice ->
                if (voice == null) emptyList() else listOf(
                    voice.path,
                    voice.durationMs.toString(),
                    voice.reply?.id.orEmpty(),
                    voice.reply?.senderName.orEmpty(),
                    voice.reply?.text.orEmpty()
                )
            },
            restore = { values ->
                if (values.size != 5) null else PendingDirectVoice(
                    path = values[0],
                    durationMs = values[1].toLongOrNull() ?: 0L,
                    reply = values[2].takeIf { it.isNotBlank() }
                        ?.let { ReplyPreview(it, values[3], values[4]) }
                )
            }
        )
    }
}

private const val MAX_DIRECT_MEDIA_ITEMS = 8
private const val DIRECT_THUMBNAIL_PX = 144
private val directMediaThumbnailDispatcher = Dispatchers.IO.limitedParallelism(2)
private val directMediaUrisSaver = listSaver<List<String>, String>(
    save = { values: List<String> -> sanitizeDirectMediaUris(values) },
    restore = { values: List<String> -> sanitizeDirectMediaUris(values) }
)

private fun normalizeDirectMediaUri(uri: Uri): String? =
    uri.normalizeScheme().takeIf { it.scheme == "content" && !it.authority.isNullOrBlank() }?.toString()

private fun sanitizeDirectMediaUris(values: List<String>): List<String> = values.asSequence()
    .mapNotNull { normalizeDirectMediaUri(Uri.parse(it)) }
    .distinct()
    .take(MAX_DIRECT_MEDIA_ITEMS)
    .toList()

private fun batchRetryNotice(accepted: Int, total: Int): String =
    if (accepted == 0) "Nenhum anexo entrou na fila. Tente de novo."
    else "$accepted de $total na fila. Os demais ficaram para tentar de novo."

@Composable
private fun DirectChatMediaComposer(
    mediaUris: List<String>,
    processing: Boolean,
    acceptedCount: Int,
    notice: String?,
    onRemove: (String) -> Unit,
    canRemove: Boolean
) {
    val reduced = rememberReducedMotionEnabled()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ScreenLinkColors.SurfaceFloating)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (mediaUris.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${mediaUris.size} de $MAX_DIRECT_MEDIA_ITEMS anexos",
                    style = MaterialTheme.typography.labelMedium,
                    color = ScreenLinkColors.TextSecondary,
                    modifier = Modifier.widthIn(max = 86.dp).testTag("dm-media-count")
                )
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(mediaUris, key = { _, uri -> uri }) { index, uri ->
                        DirectMediaThumbnail(
                            uri = Uri.parse(uri),
                            index = index,
                            canRemove = canRemove,
                            onRemove = { onRemove(uri) },
                            modifier = if (reduced) Modifier else Modifier.animateItem()
                        )
                    }
                }
            }
        }
        val status = if (processing) "$acceptedCount de ${mediaUris.size} na fila de envio" else notice
        androidx.compose.animation.AnimatedVisibility(visible = !status.isNullOrBlank(),
            enter = glassMaterializeIn(reduced), exit = ExitTransition.None) {
            Text(
                text = status.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = ScreenLinkColors.TextSecondary,
                modifier = Modifier
                    .testTag("dm-media-status")
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
}

private data class DirectMediaPreview(val bitmap: ImageBitmap?, val isVideo: Boolean)

@Composable
private fun DirectMediaThumbnail(uri: Uri, index: Int, canRemove: Boolean, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val reduced = rememberReducedMotionEnabled()
    val removeInteraction = remember { MutableInteractionSource() }
    val preview by produceState<DirectMediaPreview?>(null, uri) {
        value = withContext(directMediaThumbnailDispatcher) {
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            val isVideo = mime?.startsWith("video/", ignoreCase = true) == true
            val systemThumbnail = if (Build.VERSION.SDK_INT >= 29) {
                runCatching {
                    context.contentResolver.loadThumbnail(uri, android.util.Size(DIRECT_THUMBNAIL_PX, DIRECT_THUMBNAIL_PX), null)
                }.getOrNull()
            } else null
            val bitmap = systemThumbnail ?: runCatching {
                when {
                    isVideo && Build.VERSION.SDK_INT >= 27 -> {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, uri)
                            retriever.getScaledFrameAtTime(
                                0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, DIRECT_THUMBNAIL_PX, DIRECT_THUMBNAIL_PX
                            )
                        } finally {
                            runCatching { retriever.release() }
                        }
                    }
                    isVideo -> null // No full-resolution video frame decode on API 26.
                    else -> {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                        var sample = 1
                        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > DIRECT_THUMBNAIL_PX * 2) sample *= 2
                        context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                        }
                    }
                }
            }.getOrNull()
            DirectMediaPreview(bitmap?.asImageBitmap(), isVideo)
        }
    }
    Box(
        modifier = modifier
            .size(width = 62.dp, height = 54.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ScreenLinkColors.SurfaceTertiary),
        contentAlignment = Alignment.BottomStart
    ) {
        val bitmap = preview?.bitmap
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                Icons.Rounded.AddPhotoAlternate,
                contentDescription = null,
                tint = ScreenLinkColors.IconSecondary,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).size(16.dp)
            )
        }
        if (preview?.isVideo == true) {
            Icon(
                Icons.Rounded.Videocam,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.padding(3.dp).size(20.dp).background(Color.Black.copy(alpha = 0.7f), CircleShape).padding(3.dp)
            )
        }
        IconButton(
            onClick = onRemove,
            enabled = canRemove,
            interactionSource = removeInteraction,
            modifier = Modifier.align(Alignment.TopEnd).size(48.dp).testTag("dm-media-remove-$index")
        ) {
            Box(
                modifier = Modifier.size(24.dp).glassPress(removeInteraction, reduced)
                    .background(Color.Black.copy(alpha = 0.78f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Remover anexo ${index + 1}",
                    tint = if (canRemove) Color.White else ScreenLinkColors.IconSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun FloatingMessageOverlay(
    target: MessageOverlayTarget,
    rootOriginInRoot: Offset,
    selfUserId: String,
    onDismiss: () -> Unit,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    val density = LocalDensity.current
    val statusTopPx = with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().roundToPx() }
    val navBottomPx = with(density) { WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().roundToPx() }
    val imeBottomPx = with(density) { WindowInsets.ime.asPaddingValues().calculateBottomPadding().roundToPx() }
    val safeMarginPx = with(density) { 12.dp.roundToPx() }
    val gapPx = with(density) { 8.dp.roundToPx() }
    val anchor = remember(target.anchorBoundsInRoot, rootOriginInRoot) {
        target.anchorBoundsInRoot.translate(-rootOriginInRoot.x, -rootOriginInRoot.y)
    }

    val reducedMotion = rememberReducedMotionEnabled()
    var cardVisible by remember(target.message.id) { mutableStateOf(reducedMotion) }
    LaunchedEffect(target.message.id, reducedMotion) { cardVisible = true }
    val cardScale by animateFloatAsState(
        targetValue = if (cardVisible || reducedMotion) 1f else 0.96f,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.92f, stiffness = 590f),
        label = "messageOverlayCardScale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        val minY = statusTopPx + safeMarginPx
        val bottomInset = max(navBottomPx, imeBottomPx) + safeMarginPx

        Column(
            modifier = Modifier
                .layout { measurable, constraints ->
                    val maxUsableW = (constraints.maxWidth - safeMarginPx * 2).coerceAtLeast(1)
                    val maxUsableH = (constraints.maxHeight - minY - bottomInset).coerceAtLeast(1)
                    val placeable = measurable.measure(
                        constraints.copy(
                            minWidth = 0,
                            minHeight = 0,
                            maxWidth = maxUsableW,
                            maxHeight = maxUsableH
                        )
                    )
                    val minX = safeMarginPx
                    val maxX = (constraints.maxWidth - safeMarginPx - placeable.width).coerceAtLeast(minX)
                    val desiredX = if (target.own) {
                        anchor.right.roundToInt() - placeable.width
                    } else {
                        anchor.left.roundToInt()
                    }
                    val clampedX = desiredX.coerceIn(minX, maxX)

                    val maxY = (constraints.maxHeight - bottomInset - placeable.height).coerceAtLeast(minY)
                    val hasAnchor = anchor.width > 0f && anchor.height > 0f
                    val desiredY = if (!hasAnchor) {
                        (constraints.maxHeight - placeable.height) / 2
                    } else {
                        val openAbove = (anchor.bottom + gapPx + placeable.height > constraints.maxHeight - bottomInset) &&
                            (anchor.top - gapPx - placeable.height >= minY)
                        if (openAbove) {
                            anchor.top.roundToInt() - gapPx - placeable.height
                        } else {
                            val nearMid = anchor.top.roundToInt() - gapPx
                            if (nearMid + placeable.height <= maxY) nearMid else maxY
                        }
                    }
                    val clampedY = desiredY.coerceIn(minY, maxY)

                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.placeRelative(clampedX, clampedY)
                    }
                },
            horizontalAlignment = if (target.own) Alignment.End else Alignment.Start
        ) {
            Box(
                modifier = Modifier.graphicsLayer {
                    transformOrigin = TransformOrigin(if (target.own) 1f else 0f, 0.5f)
                    scaleX = cardScale
                    scaleY = cardScale
                }
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    horizontalAlignment = if (target.own) Alignment.End else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 1. Floating Reaction Pill (borderless obsidian with soft shadow)
                    Row(
                        modifier = Modifier
                            .shadow(
                                elevation = 16.dp,
                                shape = RoundedCornerShape(999.dp),
                                ambientColor = Color.Black.copy(alpha = 0.65f),
                                spotColor = Color.Black.copy(alpha = 0.65f)
                            )
                            .clip(RoundedCornerShape(999.dp))
                            .background(ScreenLinkColors.SurfaceFloatingHigh)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (emoji in QUICK_REACTIONS) {
                            val active = selfUserId.isNotBlank() &&
                                (target.message.reactions[emoji]?.contains(selfUserId) == true)
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (active) Color.White.copy(alpha = 0.16f) else Color.Transparent
                                    )
                                    .clickable { onReact(emoji) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = emoji, fontSize = 21.sp)
                            }
                        }
                    }

                    // 2. Compact Floating Action Card (borderless obsidian with soft shadow)
                    Column(
                        modifier = Modifier
                            .widthIn(min = 192.dp, max = 216.dp)
                            .shadow(
                                elevation = 18.dp,
                                shape = RoundedCornerShape(18.dp),
                                ambientColor = Color.Black.copy(alpha = 0.7f),
                                spotColor = Color.Black.copy(alpha = 0.7f)
                            )
                            .clip(RoundedCornerShape(18.dp))
                            .background(ScreenLinkColors.SurfaceFloating)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                            .padding(vertical = 5.dp)
                    ) {
                        FloatingActionRow(
                            icon = Icons.AutoMirrored.Rounded.Reply,
                            label = "Responder",
                            color = ScreenLinkColors.TextPrimary,
                            onClick = onReply
                        )
                        if (target.message.text.isNotBlank()) {
                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.06f),
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            FloatingActionRow(
                                icon = Icons.Rounded.ContentCopy,
                                label = "Copiar",
                                color = ScreenLinkColors.TextPrimary,
                                onClick = onCopy
                            )
                        }
                        HorizontalDivider(
                            color = Color.White.copy(alpha = 0.06f),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                        FloatingActionRow(
                            icon = Icons.Rounded.DeleteOutline,
                            label = "Apagar",
                            color = ScreenLinkColors.AccentRed,
                            onClick = onDelete
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingActionRow(
    icon: ImageVector,
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MediaLightboxDialog(
    item: LightboxMedia,
    onDismiss: () -> Unit
) {
    val reduced = rememberReducedMotionEnabled()
    val isPhoto = item.media.kind != MediaKind.VIDEO
    var closing by remember(item) { mutableStateOf(false) }
    var target by remember(item) { mutableStateOf<MediaMotionBounds?>(null) }
    val fullBitmap by produceState<ImageBitmap?>(null, item.localFile.absolutePath, isPhoto) {
        if (isPhoto) value = withContext(Dispatchers.IO) { decodeSampledImage(item.localFile, 2048) }
    }
    val opening = remember(item) { Animatable(if (reduced || !isPhoto || item.source == null) 1f else 0f) }
    val finish by rememberUpdatedState(onDismiss)
    LaunchedEffect(closing, target, fullBitmap, reduced) {
        if (closing) {
            if (!reduced && isPhoto && target != null && fullBitmap != null && item.source != null)
                opening.animateTo(0f, tween(140, easing = FastOutSlowInEasing))
            finish()
        } else if (reduced || !isPhoto || item.source == null) opening.snapTo(1f)
        else if (target != null && fullBitmap != null) opening.animateTo(1f, tween(230, easing = FastOutSlowInEasing))
    }
    Dialog(
        onDismissRequest = { closing = true },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onGloballyPositioned { target = it.glassScreenBounds() }
        ) {
            Box(Modifier.fillMaxSize()) {
                if (item.media.kind == MediaKind.VIDEO) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    val controller = MediaController(ctx)
                                    controller.setAnchorView(this)
                                    setMediaController(controller)
                                    setVideoPath(item.localFile.absolutePath)
                                    setOnPreparedListener { mp ->
                                        mp.isLooping = false
                                        start()
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    val zoomScope = rememberCoroutineScope()
                    var zoomJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                    var scale by remember { mutableFloatStateOf(1f) }
                    var offset by remember { mutableStateOf(Offset.Zero) }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(reduced) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        zoomJob?.cancel()
                                        val dest = if (scale > 1.2f) 1f else 2.5f
                                        val startOffset = offset
                                        if (reduced) {
                                            scale = dest
                                            if (dest == 1f) offset = Offset.Zero
                                        } else zoomJob = zoomScope.launch {
                                            val from = scale
                                            Animatable(0f).animateTo(1f, tween(185, easing = FastOutSlowInEasing)) {
                                                scale = from + (dest - from) * value
                                                if (dest == 1f) offset = startOffset * (1f - value)
                                            }
                                        }
                                    }
                                )
                            }
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    zoomJob?.cancel()
                                    zoomJob = null
                                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                    scale = nextScale
                                    offset = if (nextScale > 1.01f) offset + pan else Offset.Zero
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        fullBitmap?.let { img ->
                            val fitted = remember(img, target) {
                                app.screenlink.android.ui.components.fittedMediaBounds(target, img.width, img.height)
                            }
                            Image(
                                bitmap = img,
                                contentDescription = "Foto em tela cheia",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val p = if (reduced) 1f else opening.value
                                        val pose = mediaMotionPose(item.source, fitted, p)
                                        val zoom = 1f + (scale - 1f) * p
                                        scaleX = zoom * pose.scale
                                        scaleY = zoom * pose.scale
                                        translationX = pose.dx + offset.x * p
                                        translationY = pose.dy + offset.y * p
                                    }
                            )
                        } ?: GlassPendingGlyph(Color.White, reduced, Modifier.size(24.dp))
                    }
                }
            }

            IconButton(
                onClick = { closing = true },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f))
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Fechar",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun DmLinkedText(text: String) {
    val annotated = remember(text) {
        buildAnnotatedString {
            append(text)
            for (match in DM_URL_REGEX.findAll(text)) {
                addLink(
                    LinkAnnotation.Url(
                        url = match.value,
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = Color(0xFF7DC4FF),
                                textDecoration = TextDecoration.Underline
                            )
                        )
                    ),
                    start = match.range.first,
                    end = match.range.last + 1
                )
            }
        }
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyLarge,
        color = ScreenLinkColors.TextPrimary
    )
}

internal fun buildChatListItems(messages: List<ChatMessage>): List<ChatListItem> {
    if (messages.isEmpty()) return emptyList()
    val result = ArrayList<ChatListItem>(messages.size + 4)
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    // Use local midnights instead of assuming each day lasts exactly 24 hours.
    var startOfDay = Instant.EPOCH
    var nextDay = Instant.EPOCH
    var sent = Instant.ofEpochMilli(messages.first().sentAt)
    var samePrev = false
    for (i in messages.indices) {
        val msg = messages[i]
        if (sent < startOfDay || sent >= nextDay) {
            val day = sent.atZone(zone).toLocalDate()
            startOfDay = day.atStartOfDay(zone).toInstant()
            nextDay = day.plusDays(1).atStartOfDay(zone).toInstant()
            val label = when (day) {
                today -> "Hoje"
                today.minusDays(1) -> "Ontem"
                else -> day.format(chatDayFormatter).replace(".", "")
            }
            result.add(ChatListItem.DateHeader(label = label, key = "hdr-$day"))
        }
        val next = messages.getOrNull(i + 1)
        val nextSent = next?.let { Instant.ofEpochMilli(it.sentAt) }
        val sameNext = next != null && !msg.system && !next.system &&
            nextSent != null && nextSent >= startOfDay && nextSent < nextDay && next.senderId == msg.senderId
        result.add(
            ChatListItem.MessageRow(
                message = msg,
                isFirstInGroup = !samePrev,
                isLastInGroup = !sameNext,
                key = msg.id
            )
        )
        samePrev = sameNext
        sent = nextSent ?: break
    }
    return result
}

private val chatDayFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("pt-BR"))

private fun formatDurationMs(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "$min:${sec.toString().padStart(2, '0')}"
}

private fun formatRecordingTimer(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSec / 60L
    val seconds = totalSec % 60L
    return "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
}

private fun generateWaveformBars(seedText: String, count: Int): List<Float> {
    var state = seedText.hashCode().toLong() and 0xFFFFFFFFL
    if (state == 0L) state = 0x5EED1234L
    return List(count) { idx ->
        state = (state * 1664525L + 1013904223L) and 0xFFFFFFFFL
        val r = ((state ushr 16) and 0xFFFFL).toFloat() / 65535f
        val envelope = 1f - abs((idx.toFloat() / max(1, count - 1).toFloat()) - 0.5f) * 0.7f
        min(1f, (0.20f + r * 0.80f) * envelope).coerceIn(0.18f, 1f)
    }
}

private fun formatMediaSizePtBr(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val ptBr = Locale.forLanguageTag("pt-BR")
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> {
            val kb = safe / 1024.0
            if (kb >= 100.0) "${kb.roundToInt()} KB" else String.format(ptBr, "%.1f KB", kb)
        }
        else -> {
            val mb = safe / (1024.0 * 1024.0)
            if (mb >= 100.0) "${mb.roundToInt()} MB" else String.format(ptBr, "%.1f MB", mb)
        }
    }
}

private fun decodeSampledImage(file: File, maxDim: Int): ImageBitmap? {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
    }.getOrNull()
}

private fun decodeDataUrlBitmap(dataUrl: String): ImageBitmap? {
    return runCatching {
        val raw = dataUrl.substringAfter("base64,", dataUrl).replace("\\s+".toRegex(), "")
        val bytes = Base64.getDecoder().decode(raw)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

private fun extractVideoFrame(file: File): ImageBitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        runCatching {
            retriever.setDataSource(file.absolutePath)
            retriever.getFrameAtTime(0L)?.asImageBitmap()
        }.getOrNull()
    } finally {
        runCatching { retriever.release() }
    }
}
