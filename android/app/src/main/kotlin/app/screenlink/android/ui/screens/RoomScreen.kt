package app.screenlink.android.ui.screens

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.StopScreenShare
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PeopleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.screenlink.android.ui.components.GlassGlyph
import app.screenlink.android.ui.components.GlassPendingGlyph
import app.screenlink.android.ui.components.glassPress
import app.screenlink.android.ui.components.glassMaterializeIn
import app.screenlink.android.ui.components.GlassSheetHandle
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.RoomMode
import app.screenlink.android.model.RoomParticipant
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.model.VideoFps
import app.screenlink.android.model.VideoResolution
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.ui.components.AnimatedActionPillButton
import app.screenlink.android.ui.components.AnimatedRoomCodePill
import app.screenlink.android.ui.components.AvatarBadge
import app.screenlink.android.ui.components.ScreenLinkSlider
import app.screenlink.android.ui.components.ScreenLinkSwitch
import app.screenlink.android.ui.components.SegmentedOptionRow
import app.screenlink.android.ui.components.WebRtcVideoView
import app.screenlink.android.ui.motion.isCoroutineMotionReduced
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors
import app.screenlink.android.viewmodel.CallDiagnosticAction
import app.screenlink.android.viewmodel.CallDiagnosticSummary
import app.screenlink.android.viewmodel.buildCallDiagnosticSummary
import kotlinx.coroutines.delay
import org.webrtc.EglBase
import org.webrtc.VideoTrack
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
private fun RoomVideoHudButton(
    icon: ImageVector,
    label: String,
    text: String? = null,
    currentMode: String? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val reduced = rememberReducedMotionEnabled()
    val shape = if (text == null) CircleShape else RoundedCornerShape(999.dp)

    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(shape)
            .background(ScreenLinkColors.ControlVideoScrim)
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) ScreenLinkColors.FocusRing else ScreenLinkColors.ControlBorder,
                shape
            )
            .clickable(
                role = Role.Button,
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .semantics {
                contentDescription = label
                if (currentMode != null) stateDescription = currentMode
            }
            .then(if (text != null) Modifier.padding(horizontal = 10.dp) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.glassPress(interaction, reduced),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            GlassGlyph(icon, reduced, Modifier.size(19.dp)) { glyph ->
                Icon(glyph, contentDescription = null, tint = ScreenLinkColors.IconPrimary, modifier = Modifier.size(19.dp))
            }
            if (text != null) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall,
                    color = ScreenLinkColors.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
    }
}

private data class ScreenTileItem(
    val participant: RoomParticipant,
    val videoTrack: VideoTrack,
    val isLocal: Boolean
)

private val URL_REGEX = Regex("https?://[^\\s<>\"']+", RegexOption.IGNORE_CASE)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RoomScreen(
    state: RoomUiState,
    localScreenTrack: VideoTrack?,
    remoteScreenTracks: Map<String, VideoTrack>,
    eglBaseContext: EglBase.Context,
    onToggleMicrophone: () -> Unit,
    onToggleScreenShare: () -> Unit,
    onToggleSpeakerphone: () -> Unit,
    onTogglePlaybackMute: () -> Unit,
    onSetOutputVolume: (Int) -> Unit,
    onSetParticipantVolume: (peerId: String, percent: Int) -> Unit,
    onSetScreenVolume: (peerId: String, percent: Int) -> Unit,
    onUpdateVoiceProcessing: (echoCancellation: Boolean, noiseSuppression: Boolean, autoGainControl: Boolean) -> Unit,
    onSetInterfaceSounds: (Boolean) -> Unit,
    onTestInterfaceSound: () -> Unit,
    onSetKeepScreenAwake: (Boolean) -> Unit,
    onUpdateProfile: (name: String, avatar: String, status: String) -> Unit,
    onSignIn: (email: String, password: String) -> Unit,
    onSignUp: (email: String, password: String, username: String) -> Unit,
    onSignOut: () -> Unit,
    onClearAuthMessages: () -> Unit,
    onCopyUsername: (String) -> Unit,
    onSendFriendRequest: (String) -> Unit,
    onAcceptFriendRequest: (String) -> Unit,
    onRemoveFriendship: (String) -> Unit,
    onInviteFriend: (String) -> Unit,
    onCopyCode: (String) -> Unit,
    onCopyLink: () -> Unit,
    onShareInvite: () -> Unit,
    onFocusScreen: (String?) -> Unit,
    onToggleFullscreen: () -> Unit,
    onSendChat: (String) -> Boolean,
    onRetryChat: (String) -> Unit = {},
    onChatSheetVisibilityChanged: (Boolean) -> Unit,
    onUpdateQuality: (
        automaticQuality: Boolean,
        resolution: VideoResolution,
        fps: VideoFps,
        adaptiveBitrate: Boolean,
        manualBitrateMbps: Float
    ) -> Unit,
    onLeaveRoom: (closeForEveryone: Boolean) -> Unit,
    onRetry: () -> Unit,
    onClearError: () -> Unit
) {
    var chatOpen by rememberSaveable { mutableStateOf(false) }
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    var audioOpen by rememberSaveable { mutableStateOf(false) }
    var controlsOpen by rememberSaveable { mutableStateOf(false) }
    var diagnosticOpen by rememberSaveable { mutableStateOf(false) }
    var profileOpen by rememberSaveable { mutableStateOf(false) }
    var authOpen by rememberSaveable { mutableStateOf(false) }
    var leaveDialogOpen by rememberSaveable { mutableStateOf(false) }

    if (authOpen && state.friendsState.signedIn) {
        authOpen = false
    }
    val reduceMotion = rememberReducedMotionEnabled()
    var fullscreenHudVisible by remember { mutableStateOf(true) }
    var topHudHasFocus by remember { mutableStateOf(false) }
    var dockHudHasFocus by remember { mutableStateOf(false) }
    var hudInteractionTick by remember { mutableIntStateOf(0) }
    var videoFillMode by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    var assistiveNavigationActive by remember { mutableStateOf(false) }
    var recommendedHudTimeoutMs by remember { mutableStateOf(FullscreenHudPolicy.DEFAULT_HUD_TIMEOUT_MS) }

    DisposableEffect(context) {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        fun refreshAccessibilityState() {
            if (am == null) {
                assistiveNavigationActive = false
                recommendedHudTimeoutMs = FullscreenHudPolicy.DEFAULT_HUD_TIMEOUT_MS
                return
            }
            val spokenServices = runCatching {
                am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).isNotEmpty()
            }.getOrDefault(false)
            assistiveNavigationActive = am.isTouchExplorationEnabled || spokenServices
            recommendedHudTimeoutMs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    am.getRecommendedTimeoutMillis(
                        FullscreenHudPolicy.DEFAULT_HUD_TIMEOUT_MS.toInt(),
                        AccessibilityManager.FLAG_CONTENT_CONTROLS or
                            AccessibilityManager.FLAG_CONTENT_TEXT or
                            AccessibilityManager.FLAG_CONTENT_ICONS
                    ).toLong()
                }.getOrDefault(FullscreenHudPolicy.DEFAULT_HUD_TIMEOUT_MS)
            } else {
                FullscreenHudPolicy.DEFAULT_HUD_TIMEOUT_MS
            }
        }
        refreshAccessibilityState()
        val stateListener = AccessibilityManager.AccessibilityStateChangeListener { refreshAccessibilityState() }
        val touchListener = AccessibilityManager.TouchExplorationStateChangeListener { refreshAccessibilityState() }
        am?.addAccessibilityStateChangeListener(stateListener)
        am?.addTouchExplorationStateChangeListener(touchListener)
        onDispose {
            am?.removeAccessibilityStateChangeListener(stateListener)
            am?.removeTouchExplorationStateChangeListener(touchListener)
        }
    }

    val anyModalOpen = chatOpen || moreOpen || audioOpen || controlsOpen || diagnosticOpen || profileOpen || authOpen || leaveDialogOpen
    val hudHasFocus = topHudHasFocus || dockHudHasFocus

    LaunchedEffect(
        state.isFullscreen,
        fullscreenHudVisible,
        assistiveNavigationActive,
        hudHasFocus,
        anyModalOpen,
        recommendedHudTimeoutMs,
        hudInteractionTick
    ) {
        val autoHideMs = FullscreenHudPolicy.autoHideDelayMs(
            isFullscreen = state.isFullscreen,
            hudVisible = fullscreenHudVisible,
            assistiveNavigationActive = assistiveNavigationActive,
            hudHasFocus = hudHasFocus,
            modalOpen = anyModalOpen,
            recommendedTimeoutMs = recommendedHudTimeoutMs
        )
        if (autoHideMs != null) {
            delay(autoHideMs)
            fullscreenHudVisible = false
        }
    }

    LaunchedEffect(chatOpen) {
        onChatSheetVisibilityChanged(chatOpen)
    }

    val screenTiles = remember(state.sharingParticipants, state.selfId, localScreenTrack, remoteScreenTracks) {
        state.sharingParticipants.mapNotNull { participant ->
            val isLocal = participant.id == state.selfId
            val track = if (isLocal) localScreenTrack else remoteScreenTracks[participant.id]
            track?.let { ScreenTileItem(participant, it, isLocal) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (state.isFullscreen) Color.Black else ScreenLinkColors.SurfaceTertiary)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (state.isFullscreen) Modifier
                    else Modifier
                        .statusBarsPadding()
                        .navigationBarsPadding()
                )
        ) {
            if (!state.isFullscreen) {
                RoomTopBar(
                    state = state,
                    onCopyCode = onCopyCode,
                    onShareInvite = onShareInvite,
                    onOpenDiagnostic = { diagnosticOpen = true }
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable(
                        enabled = state.isFullscreen,
                        onClickLabel = FullscreenHudPolicy.stageToggleActionLabel(fullscreenHudVisible)
                    ) {
                        fullscreenHudVisible = !fullscreenHudVisible
                        hudInteractionTick += 1
                    }
                    .semantics {
                        if (state.isFullscreen) {
                            contentDescription = FullscreenHudPolicy.stageContentDescription(fullscreenHudVisible)
                            stateDescription = FullscreenHudPolicy.stageStateDescription(fullscreenHudVisible)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                when (state.mode) {
                    RoomMode.CONNECTING -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            GlassPendingGlyph(ScreenLinkColors.PrimarySolid, reduceMotion, Modifier.size(32.dp))
                            Text(
                                text = "Entrando na chamada…",
                                style = MaterialTheme.typography.titleMedium,
                                color = ScreenLinkColors.TextPrimary
                            )
                            if (state.statusNotice.isNotBlank()) {
                                Text(
                                    text = state.statusNotice,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ScreenLinkColors.TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                            OutlinedButton(
                                onClick = { onLeaveRoom(false) },
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text("Cancelar entrada")
                            }
                        }
                    }

                    RoomMode.ERROR -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text(
                                text = "Sala indisponível",
                                style = MaterialTheme.typography.titleLarge,
                                color = ScreenLinkColors.TextPrimary
                            )
                            Text(
                                text = state.errorMessage.ifBlank { "A conexão com a sala foi encerrada." },
                                style = MaterialTheme.typography.bodyMedium,
                                color = ScreenLinkColors.TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (state.session != null) {
                                    Button(
                                        onClick = onRetry,
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = ScreenLinkColors.PrimarySolid,
                                            contentColor = ScreenLinkColors.PrimarySolidText
                                        )
                                    ) {
                                        Text("Tentar novamente", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                OutlinedButton(
                                    onClick = { onLeaveRoom(false) },
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, ScreenLinkColors.Border)
                                ) {
                                    Text("Voltar", color = ScreenLinkColors.TextPrimary)
                                }
                            }
                        }
                    }

                    RoomMode.CONNECTED, RoomMode.LANDING -> {
                        if (screenTiles.isNotEmpty()) {
                            val focused = state.focusedScreenPeerId?.let { id ->
                                screenTiles.firstOrNull { it.participant.id == id }
                            } ?: if (screenTiles.size == 1) screenTiles.first() else null

                            if (focused != null) {
                                if (focused.isLocal) {
                                    // Avoid recursive hall-of-mirrors GPU feedback loop when sharing own phone screen
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 24.dp, vertical = 20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(64.dp)
                                                .clip(CircleShape)
                                                .background(ScreenLinkColors.SurfaceElevated)
                                                .border(1.dp, ScreenLinkColors.BorderStrong, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.ScreenShare,
                                                contentDescription = null,
                                                tint = ScreenLinkColors.PrimarySolid,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                        Spacer(Modifier.height(16.dp))
                                        val hasConnectedPeers = state.connectedPeerCount > 0
                                        Text(
                                            text = "Captura de tela ativa",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = ScreenLinkColors.TextPrimary,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = when {
                                                hasConnectedPeers -> "Há participantes conectados. Confirme com eles se conseguem ver sua tela."
                                                state.remoteParticipants.isNotEmpty() -> "Sua tela está sendo capturada neste aparelho. Aguardando conexão com os participantes."
                                                else -> "Sua tela está sendo capturada neste aparelho. Ainda não há outros participantes conectados."
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = ScreenLinkColors.TextSecondary,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(Modifier.height(20.dp))
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            if (screenTiles.size > 1) {
                                                OutlinedButton(
                                                    onClick = { onFocusScreen(null) },
                                                    modifier = Modifier.heightIn(min = 46.dp),
                                                    shape = RoundedCornerShape(999.dp),
                                                    border = BorderStroke(1.dp, ScreenLinkColors.Border),
                                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                                                ) {
                                                    Icon(Icons.Rounded.GridView, null, tint = ScreenLinkColors.TextPrimary, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        text = "Ver outras telas",
                                                        color = ScreenLinkColors.TextPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Button(
                                                onClick = onToggleScreenShare,
                                                modifier = Modifier.heightIn(min = 46.dp),
                                                shape = RoundedCornerShape(999.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = ScreenLinkColors.SurfaceElevated,
                                                    contentColor = ScreenLinkColors.TextPrimary
                                                ),
                                                border = BorderStroke(1.dp, ScreenLinkColors.BorderStrong),
                                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                                            ) {
                                                Icon(Icons.AutoMirrored.Rounded.StopScreenShare, null, modifier = Modifier.size(17.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = "Parar compartilhamento",
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                } else {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    WebRtcVideoView(
                                        videoTrack = focused.videoTrack,
                                        eglBaseContext = eglBaseContext,
                                        scaleFill = videoFillMode,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    // Unified top HUD row so left title pill and right controls never overlap
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = !state.isFullscreen || fullscreenHudVisible,
                                        enter = glassMaterializeIn(reduceMotion),
                                        exit = ExitTransition.None,
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .fillMaxWidth()
                                            .then(if (state.isFullscreen) Modifier.statusBarsPadding() else Modifier)
                                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                    ) {
                                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                                            val compact = maxWidth < (330f * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .onFocusChanged { topHudHasFocus = it.hasFocus },
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier.weight(1f),
                                                    contentAlignment = Alignment.CenterStart
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .heightIn(min = 36.dp)
                                                            .clip(RoundedCornerShape(999.dp))
                                                            .background(ScreenLinkColors.ControlVideoScrim)
                                                            .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(999.dp))
                                                            .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 6.dp),
                                                        contentAlignment = Alignment.CenterStart
                                                    ) {
                                                        Text(
                                                            text = "Tela de ${focused.participant.name}",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = ScreenLinkColors.TextPrimary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }

                                                if (screenTiles.size > 1) {
                                                    RoomVideoHudButton(
                                                        icon = Icons.Rounded.GridView,
                                                        label = "Mostrar todas as telas",
                                                        text = if (compact) null else "Todas"
                                                    ) {
                                                        hudInteractionTick += 1
                                                        onFocusScreen(null)
                                                    }
                                                }
                                                RoomVideoHudButton(
                                                    icon = if (videoFillMode) Icons.Rounded.FitScreen else Icons.Rounded.CropFree,
                                                    label = if (videoFillMode) "Ajustar vídeo" else "Preencher tela com o vídeo",
                                                    text = if (compact) null else if (videoFillMode) "Ajustar" else "Preencher",
                                                    currentMode = if (videoFillMode) "Preenchendo a tela" else "Ajustado à tela"
                                                ) {
                                                    videoFillMode = !videoFillMode
                                                    hudInteractionTick += 1
                                                }
                                                RoomVideoHudButton(
                                                    icon = if (state.isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                                    label = if (state.isFullscreen) "Sair da tela cheia" else "Tela cheia"
                                                ) {
                                                    fullscreenHudVisible = true
                                                    hudInteractionTick += 1
                                                    onToggleFullscreen()
                                                }
                                            }
                                        }
                                    }
                                }
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(1),
                                    contentPadding = PaddingValues(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(screenTiles, key = { it.participant.id }) { tile ->
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(16f / 9f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(Color.Black)
                                                .border(1.dp, ScreenLinkColors.Border, RoundedCornerShape(14.dp))
                                                .clickable { onFocusScreen(tile.participant.id) }
                                        ) {
                                            if (tile.isLocal) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(ScreenLinkColors.SurfaceSecondary),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Rounded.ScreenShare,
                                                        contentDescription = null,
                                                        tint = ScreenLinkColors.PrimarySolid,
                                                        modifier = Modifier.size(28.dp)
                                                    )
                                                    Spacer(Modifier.height(8.dp))
                                                    Text(
                                                        text = "Compartilhando sua tela",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = ScreenLinkColors.TextPrimary
                                                    )
                                                }
                                            } else {
                                                WebRtcVideoView(
                                                    videoTrack = tile.videoTrack,
                                                    eglBaseContext = eglBaseContext,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .padding(10.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(ScreenLinkColors.ControlVideoScrim)
                                                    .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(999.dp))
                                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Text(
                                                    text = if (tile.isLocal) "Sua tela" else "Tela de ${tile.participant.name}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            EmptyStageContent(
                                state = state,
                                onToggleScreenShare = onToggleScreenShare,
                                onCopyCode = onCopyCode,
                                onOpenControls = { controlsOpen = true }
                            )
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = state.errorMessage.isNotBlank() && state.mode != RoomMode.ERROR,
                    enter = glassMaterializeIn(reduceMotion),
                    // Don't keep a clickable but empty notice during its exit.
                    exit = ExitTransition.None,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(ScreenLinkColors.SurfaceElevated)
                            .border(1.dp, ScreenLinkColors.AccentRed.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .clickable { onClearError() }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScreenLinkColors.TextPrimary,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }

            if (!state.isFullscreen && state.mode == RoomMode.CONNECTED) {
                CallDock(
                    state = state,
                    moreOpen = moreOpen || audioOpen || controlsOpen,
                    chatOpen = chatOpen,
                    onToggleMicrophone = onToggleMicrophone,
                    onToggleScreenShare = onToggleScreenShare,
                    onOpenChat = { chatOpen = true },
                    onOpenMore = { moreOpen = true },
                    onHangupClick = { leaveDialogOpen = true }
                )
            }
        }

        if (state.isFullscreen) {
            if (!fullscreenHudVisible) {
                val revealInteraction = remember { MutableInteractionSource() }
                val revealFocused by revealInteraction.collectIsFocusedAsState()
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .padding(bottom = 12.dp)
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(ScreenLinkColors.ControlVideoScrim)
                        .border(
                            if (revealFocused) 2.dp else 1.dp,
                            if (revealFocused) ScreenLinkColors.FocusRing else ScreenLinkColors.ControlBorder,
                            RoundedCornerShape(999.dp)
                        )
                        .clickable(
                            role = Role.Button,
                            onClickLabel = FullscreenHudPolicy.revealControlsLabel(),
                            interactionSource = revealInteraction,
                            indication = LocalIndication.current
                        ) {
                            fullscreenHudVisible = true
                            hudInteractionTick += 1
                        }
                        .semantics {
                            contentDescription = FullscreenHudPolicy.revealControlsLabel()
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Mostrar controles",
                        style = MaterialTheme.typography.labelLarge,
                        color = ScreenLinkColors.TextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            AnimatedVisibility(
                visible = fullscreenHudVisible,
                enter = glassMaterializeIn(reduceMotion),
                // The replacement "Mostrar controles" target cannot compete with an outgoing dock.
                exit = ExitTransition.None,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(bottom = 12.dp)
                    .onFocusChanged { dockHudHasFocus = it.hasFocus }
            ) {
                CallDock(
                    state = state,
                    moreOpen = moreOpen || audioOpen || controlsOpen,
                    chatOpen = chatOpen,
                    onToggleMicrophone = {
                        hudInteractionTick += 1
                        onToggleMicrophone()
                    },
                    onToggleScreenShare = {
                        hudInteractionTick += 1
                        onToggleScreenShare()
                    },
                    onOpenChat = {
                        hudInteractionTick += 1
                        onToggleFullscreen()
                        chatOpen = true
                    },
                    onOpenMore = {
                        hudInteractionTick += 1
                        onToggleFullscreen()
                        moreOpen = true
                    },
                    onHangupClick = {
                        hudInteractionTick += 1
                        leaveDialogOpen = true
                    }
                )
            }
        }
    }

    if (diagnosticOpen) {
        val diagnosticSummary = remember(
            state.signalingConnected,
            state.mode,
            state.remoteParticipants.size,
            state.connectedPeerCount,
            state.telemetry,
            state.turnAvailable,
            state.sharingScreen,
            state.screenSharePending,
            state.microphoneEnabled,
            state.playbackMuted
        ) {
            buildCallDiagnosticSummary(state)
        }
        CallDiagnosticSheet(
            summary = diagnosticSummary,
            isDisconnected = state.mode == RoomMode.ERROR || state.mode == RoomMode.CONNECTING || !state.signalingConnected,
            isUnstable = diagnosticSummary.headline == "Conexão instável",
            onAction = { action ->
                diagnosticOpen = false
                when (action) {
                    CallDiagnosticAction.UNMUTE_PLAYBACK -> onTogglePlaybackMute()
                    CallDiagnosticAction.RETRY_RECONNECT -> onRetry()
                }
            },
            onDismiss = { diagnosticOpen = false }
        )
    }

    if (moreOpen) {
        RoomMoreSheet(
            state = state,
            onTogglePlaybackMute = {
                onTogglePlaybackMute()
                moreOpen = false
            },
            onOpenAudio = {
                moreOpen = false
                audioOpen = true
            },
            onOpenControls = {
                moreOpen = false
                controlsOpen = true
            },
            onDismiss = { moreOpen = false }
        )
    }

    if (chatOpen) {
        ChatBottomSheet(
            messages = state.chatMessages,
            selfId = state.selfId,
            locallyAuthoredMessageIds = state.locallyAuthoredRoomMessageIds,
            roomCode = state.joinCode,
            canSend = state.selfId.isNotBlank() && state.mode != RoomMode.ERROR,
            onSend = onSendChat,
            onRetry = onRetryChat,
            onDismiss = { chatOpen = false }
        )
    }

    if (audioOpen) {
        AudioBottomSheet(
            state = state,
            onToggleSpeakerphone = onToggleSpeakerphone,
            onSetOutputVolume = onSetOutputVolume,
            onSetParticipantVolume = onSetParticipantVolume,
            onSetScreenVolume = onSetScreenVolume,
            onUpdateVoiceProcessing = onUpdateVoiceProcessing,
            onSetInterfaceSounds = onSetInterfaceSounds,
            onTestInterfaceSound = onTestInterfaceSound,
            onDismiss = { audioOpen = false }
        )
    }

    if (controlsOpen) {
        ControlsBottomSheet(
            state = state,
            onCopyCode = onCopyCode,
            onCopyLink = onCopyLink,
            onShareInvite = onShareInvite,
            onUpdateQuality = onUpdateQuality,
            onSetKeepScreenAwake = onSetKeepScreenAwake,
            onOpenAuth = {
                controlsOpen = false
                onClearAuthMessages()
                authOpen = true
            },
            onSignOut = onSignOut,
            onCopyUsername = onCopyUsername,
            onSendFriendRequest = onSendFriendRequest,
            onAcceptFriendRequest = onAcceptFriendRequest,
            onRemoveFriendship = onRemoveFriendship,
            onInviteFriend = onInviteFriend,
            onEditProfile = {
                controlsOpen = false
                profileOpen = true
            },
            onDismiss = { controlsOpen = false }
        )
    }

    if (authOpen) {
        AuthBottomSheet(
            friendsState = state.friendsState,
            onSignIn = onSignIn,
            onSignUp = onSignUp,
            onClearMessages = onClearAuthMessages,
            onDismiss = { authOpen = false }
        )
    }

    if (profileOpen) {
        ProfileSheet(
            profile = state.profile,
            showAdvancedServer = false,
            onDismiss = { profileOpen = false },
            onSave = { name, avatar, status, _ ->
                onUpdateProfile(name, avatar, status)
                profileOpen = false
            }
        )
    }

    if (leaveDialogOpen) {
        LeaveRoomSheet(
            isOwner = state.isOwner,
            onLeave = {
                leaveDialogOpen = false
                onLeaveRoom(false)
            },
            onCloseForAll = {
                leaveDialogOpen = false
                onLeaveRoom(true)
            },
            onDismiss = { leaveDialogOpen = false }
        )
    }
}

@Composable
private fun RoomTopBar(
    state: RoomUiState,
    onCopyCode: (String) -> Unit,
    onShareInvite: () -> Unit,
    onOpenDiagnostic: () -> Unit
) {
    val reduceMotion = rememberReducedMotionEnabled()
    val statusDotColor = animateColorAsState(
        targetValue = when {
            state.mode != RoomMode.CONNECTED || !state.signalingConnected -> ScreenLinkColors.AccentOrange
            state.connectedPeerCount == 0 && state.remoteParticipants.isNotEmpty() -> ScreenLinkColors.TextSecondary
            (state.telemetry.rttMs ?: 0) > 220 || (state.telemetry.packetLoss ?: 0.0) >= 0.05 -> ScreenLinkColors.AccentOrange
            else -> ScreenLinkColors.PrimarySolid
        },
        animationSpec = if (reduceMotion) snap() else tween(160),
        label = "statusDot"
    )
    val statusLabel = when {
        state.mode == RoomMode.ERROR -> "Desconectado"
        state.mode != RoomMode.CONNECTED -> "Conectando"
        !state.signalingConnected -> "Reconectando"
        state.telemetry.rttMs != null -> "${state.telemetry.rttMs} ms"
        state.connectedPeerCount > 0 -> "${state.connectedParticipants.size} na sala"
        state.remoteParticipants.isNotEmpty() -> "Conectando…"
        else -> "Ao vivo"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ScreenLinkColors.SurfaceBar)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                AnimatedRoomCodePill(
                    joinCode = state.joinCode,
                    copied = state.copiedFeedback == "code",
                    onClick = { if (state.joinCode.isNotBlank()) onCopyCode(state.joinCode) }
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(
                            role = Role.Button,
                            onClick = onOpenDiagnostic
                        )
                        .semantics {
                            contentDescription = "Diagnóstico da chamada, $statusLabel"
                            stateDescription = statusLabel
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(ScreenLinkColors.ControlGraphite)
                            .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(999.dp))
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .drawBehind { drawCircle(statusDotColor.value) }
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = ScreenLinkColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false
                        )
                    }
                }

                IconButton(
                    onClick = onShareInvite,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(ScreenLinkColors.ControlGraphite)
                        .border(1.dp, ScreenLinkColors.ControlBorder, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Compartilhar convite",
                        tint = ScreenLinkColors.IconPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        HorizontalDivider(color = ScreenLinkColors.HairlineSubtle)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CallDiagnosticSheet(
    summary: CallDiagnosticSummary,
    isDisconnected: Boolean,
    isUnstable: Boolean,
    onAction: (CallDiagnosticAction) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dotColor = when {
        isDisconnected -> ScreenLinkColors.AccentOrange
        isUnstable -> ScreenLinkColors.AccentOrange
        summary.headline == "Conectado" -> ScreenLinkColors.AccentGreen
        else -> ScreenLinkColors.PrimarySolid
    }

    ModalBottomSheet(
        dragHandle = { GlassSheetHandle() },
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ScreenLinkColors.SurfaceTertiary,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summary.headline,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ScreenLinkColors.TextPrimary
                    )
                    Text(
                        text = "Diagnóstico da chamada",
                        style = MaterialTheme.typography.labelSmall,
                        color = ScreenLinkColors.TextTertiary
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ScreenLinkColors.SurfaceSecondary)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                summary.rows.forEachIndexed { idx, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = row.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = ScreenLinkColors.TextSecondary
                        )
                        Text(
                            text = row.value,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = ScreenLinkColors.TextPrimary,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    }
                    if (idx < summary.rows.lastIndex) {
                        HorizontalDivider(color = ScreenLinkColors.BorderSubtle)
                    }
                }
            }

            summary.nextAction?.let { action ->
                Button(
                    onClick = { onAction(action) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ScreenLinkColors.PrimarySolid,
                        contentColor = ScreenLinkColors.PrimarySolidText
                    )
                ) {
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyStageContent(
    state: RoomUiState,
    onToggleScreenShare: () -> Unit,
    onCopyCode: (String) -> Unit,
    onOpenControls: () -> Unit
) {
    val count = state.connectedParticipants.size
    val shareInteraction = remember { MutableInteractionSource() }
    val reduceMotion = rememberReducedMotionEnabled()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (state.connectedParticipants.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                for (participant in state.connectedParticipants.take(6)) {
                    Column(
                        modifier = Modifier.widthIn(min = 64.dp, max = 88.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AvatarBadge(
                            avatarId = participant.avatar,
                            name = participant.name,
                            size = 58.dp,
                            isLeader = participant.id == state.leaderId,
                            isActive = participant.microphoneEnabled || participant.sharing
                        )
                        Text(
                            text = participant.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = ScreenLinkColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Chamada em andamento",
                style = MaterialTheme.typography.titleLarge,
                color = ScreenLinkColors.TextPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (count == 1) "Só você na sala" else "$count pessoas na chamada",
                style = MaterialTheme.typography.bodyMedium,
                color = ScreenLinkColors.TextSecondary,
                textAlign = TextAlign.Center
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onToggleScreenShare,
                enabled = !state.screenSharePending,
                interactionSource = shareInteraction,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.PrimarySolid,
                    contentColor = ScreenLinkColors.PrimarySolidText
                ),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)
            ) {
                GlassGlyph(state.screenSharePending, reduceMotion, Modifier.size(18.dp)
                    .glassPress(shareInteraction, reduceMotion)) { pending ->
                    if (pending) GlassPendingGlyph(ScreenLinkColors.TextSecondary, reduceMotion, Modifier.size(18.dp))
                    else Icon(Icons.AutoMirrored.Rounded.ScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (state.screenSharePending) "Preparando…" else "Compartilhar tela",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (state.remoteParticipants.isEmpty()) {
                OutlinedButton(
                    onClick = onOpenControls,
                    modifier = Modifier.heightIn(min = 46.dp),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, ScreenLinkColors.Border),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = "Convidar amigos",
                        style = MaterialTheme.typography.labelLarge,
                        color = ScreenLinkColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (state.joinCode.isNotBlank() && state.remoteParticipants.isEmpty()) {
            Text(
                text = "Toque no código ${state.joinCode} acima para convidar alguém",
                style = MaterialTheme.typography.bodyMedium,
                color = ScreenLinkColors.TextTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.clickable { onCopyCode(state.joinCode) }
            )
        }
    }
}

@Composable
internal fun CallDock(
    state: RoomUiState,
    moreOpen: Boolean,
    chatOpen: Boolean,
    onToggleMicrophone: () -> Unit,
    onToggleScreenShare: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenMore: () -> Unit,
    onHangupClick: () -> Unit
) {
    val reduceMotion = rememberReducedMotionEnabled()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        val spacing = if (maxWidth < 330.dp) 4.dp else 6.dp
        val innerHorizontalPadding = if (maxWidth < 330.dp) 6.dp else 8.dp
        val buttonSize = 48.dp
        val chatLabel = when {
            state.unreadMessages == 1 -> "Chat, 1 mensagem não lida"
            state.unreadMessages > 1 -> "Chat, ${state.unreadMessages} mensagens não lidas"
            else -> "Chat"
        }

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(ScreenLinkColors.ControlVideoScrim)
                .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(999.dp))
                .padding(horizontal = innerHorizontalPadding, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DockIconButton(
                icon = if (state.microphoneEnabled) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                label = if (state.microphoneEnabled) "Silenciar microfone" else "Ativar microfone",
                stateDescriptionText = if (state.microphoneEnabled) "Microfone ativado" else "Microfone desligado",
                active = state.microphoneEnabled,
                muted = !state.microphoneEnabled,
                buttonSize = buttonSize,
                onClick = onToggleMicrophone
            )
            DockIconButton(
                icon = if (state.sharingScreen) Icons.AutoMirrored.Rounded.StopScreenShare else Icons.AutoMirrored.Rounded.ScreenShare,
                label = when {
                    state.screenSharePending -> "Preparando compartilhamento de tela"
                    state.sharingScreen -> "Parar compartilhamento"
                    else -> "Compartilhar tela"
                },
                stateDescriptionText = when {
                    state.screenSharePending -> "Preparando"
                    state.sharingScreen -> "Ativo"
                    else -> "Desativado"
                },
                active = state.sharingScreen,
                pending = state.screenSharePending,
                enabled = !state.screenSharePending,
                buttonSize = buttonSize,
                onClick = onToggleScreenShare
            )
            Box {
                DockIconButton(
                    icon = Icons.Rounded.ChatBubbleOutline,
                    label = chatLabel,
                    stateDescriptionText = if (chatOpen) "Aberto" else "Fechado",
                    active = chatOpen,
                    buttonSize = buttonSize,
                    onClick = onOpenChat
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.unreadMessages > 0,
                    enter = glassMaterializeIn(reduceMotion),
                    exit = ExitTransition.None,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clearAndSetSemantics {}
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(ScreenLinkColors.PrimarySolid)
                            .border(1.5.dp, ScreenLinkColors.ControlDockSurface, RoundedCornerShape(999.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (state.unreadMessages >= 99) "99+" else state.unreadMessages.toString(),
                            color = ScreenLinkColors.PrimarySolidText,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            Box {
                DockIconButton(
                    icon = Icons.Rounded.MoreHoriz,
                    label = if (state.playbackMuted) "Mais opções, áudio da chamada silenciado" else "Mais opções",
                    stateDescriptionText = when {
                        moreOpen -> "Aberto"
                        state.playbackMuted -> "Áudio da chamada silenciado"
                        else -> "Fechado"
                    },
                    active = moreOpen,
                    buttonSize = buttonSize,
                    onClick = onOpenMore
                )
                if (state.playbackMuted && !moreOpen) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 6.dp)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(ScreenLinkColors.AccentOrange)
                            .border(1.5.dp, ScreenLinkColors.ControlDockSurface, CircleShape)
                            .clearAndSetSemantics {}
                    )
                }
            }
            DockIconButton(
                icon = Icons.Rounded.CallEnd,
                label = "Sair da chamada",
                active = false,
                danger = true,
                buttonSize = buttonSize,
                onClick = onHangupClick
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoomMoreSheet(
    state: RoomUiState,
    onTogglePlaybackMute: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenControls: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val participantCount = state.connectedParticipants.size.coerceAtLeast(1)

    ModalBottomSheet(
        dragHandle = { GlassSheetHandle() },
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ScreenLinkColors.SurfaceElevated,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Mais opções",
                style = MaterialTheme.typography.titleLarge,
                color = ScreenLinkColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )
            RoomMoreActionRow(
                icon = if (state.playbackMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                title = if (state.playbackMuted) "Ouvir chamada" else "Silenciar chamada",
                subtitle = if (state.playbackMuted) "Áudio recebido está silenciado" else "Silenciar todo áudio recebido",
                onClick = onTogglePlaybackMute
            )
            RoomMoreActionRow(
                icon = Icons.Rounded.GraphicEq,
                title = "Ajustes de áudio",
                subtitle = "${state.audioRouteLabel} · volumes e tratamento de voz",
                onClick = onOpenAudio
            )
            RoomMoreActionRow(
                icon = Icons.Rounded.PeopleOutline,
                title = "Participantes e configurações",
                subtitle = "$participantCount na sala · convidar, qualidade e perfil",
                onClick = onOpenControls
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun RoomMoreActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val reduced = rememberReducedMotionEnabled()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ScreenLinkColors.SurfaceSecondary)
            .clickable(interactionSource = source, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
            .glassPress(source, reduced)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ScreenLinkColors.TextPrimary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = ScreenLinkColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = ScreenLinkColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = ScreenLinkColors.TextTertiary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun DockIconButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    muted: Boolean = false,
    pending: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    stateDescriptionText: String? = null,
    buttonSize: Dp = 48.dp,
    onClick: () -> Unit
) {
    val reduceMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val fill = animateColorAsState(
        targetValue = when {
            danger -> ScreenLinkColors.AccentRed
            active -> ScreenLinkColors.PrimarySolid
            muted -> ScreenLinkColors.DangerSurface
            pending -> ScreenLinkColors.SoftSurface
            pressed -> ScreenLinkColors.ControlGraphiteActive
            else -> ScreenLinkColors.ControlGraphite
        },
        animationSpec = if (reduceMotion) snap() else tween(130, easing = FastOutSlowInEasing),
        label = "dockFill"
    )
    val glyphTint = when {
        pending || !enabled -> ScreenLinkColors.IconSecondary
        danger -> Color.White
        active -> ScreenLinkColors.PrimarySolidText
        muted -> ScreenLinkColors.AccentRed
        else -> ScreenLinkColors.IconPrimary
    }
    val rim = when {
        danger || active -> Modifier
        muted -> Modifier.border(1.25.dp, ScreenLinkColors.AccentRed.copy(alpha = 0.72f), CircleShape)
        else -> Modifier.border(1.dp, ScreenLinkColors.ControlBorder, CircleShape)
    }

    // Animate only the paint: the hit box, focus ring, and semantics stay at 48 dp.
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .size(buttonSize)
            .clip(CircleShape)
            .then(
                if (focused) {
                    val focusColor = if (active) ScreenLinkColors.AccentBlue else ScreenLinkColors.FocusRing
                    Modifier.border(2.dp, focusColor, CircleShape)
                } else Modifier
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .semantics {
                contentDescription = label
                if (stateDescriptionText != null) stateDescription = stateDescriptionText
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .glassPress(interactionSource, reduceMotion)
                .drawBehind { drawCircle(fill.value) }
                .then(rim),
            contentAlignment = Alignment.Center
        ) {
            GlassGlyph(icon.takeUnless { pending }, reduceMotion, Modifier.size(20.dp).clearAndSetSemantics {}) { glyph ->
                if (glyph == null) GlassPendingGlyph(glyphTint, reduceMotion, Modifier.size(20.dp))
                else Icon(glyph, contentDescription = null, tint = glyphTint, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioBottomSheet(
    state: RoomUiState,
    onToggleSpeakerphone: () -> Unit,
    onSetOutputVolume: (Int) -> Unit,
    onSetParticipantVolume: (peerId: String, percent: Int) -> Unit,
    onSetScreenVolume: (peerId: String, percent: Int) -> Unit,
    onUpdateVoiceProcessing: (echoCancellation: Boolean, noiseSuppression: Boolean, autoGainControl: Boolean) -> Unit,
    onSetInterfaceSounds: (Boolean) -> Unit,
    onTestInterfaceSound: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val audio = state.audioSettings

    ModalBottomSheet(
        dragHandle = { GlassSheetHandle() },
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ScreenLinkColors.SurfaceElevated,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Áudio", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = state.audioRouteLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = ScreenLinkColors.TextSecondary
                )
            }

            // Output route toggle
            SettingsSwitchCard(
                title = "Viva-voz",
                subtitle = if (state.speakerphoneEnabled) "Saída pelo alto-falante" else "Saída por ${state.audioRouteLabel.lowercase()}",
                leadingIcon = if (state.speakerphoneEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.PhoneInTalk,
                checked = state.speakerphoneEnabled,
                onCheckedChange = { onToggleSpeakerphone() }
            )

            // Master Output Volume + Interface Sounds
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ScreenLinkColors.SurfaceSecondary)
                    .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Volumes", style = MaterialTheme.typography.titleMedium)

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Volume da chamada", style = MaterialTheme.typography.labelLarge)
                            Text("Áudio geral recebido", style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextTertiary)
                        }
                        Text(
                            text = "${audio.outputVolume}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ScreenLinkColors.TextPrimary
                        )
                    }
                    ScreenLinkSlider(
                        value = audio.outputVolume.toFloat(),
                        onValueChange = { onSetOutputVolume(it.roundToInt()) },
                        valueRange = 0f..100f,
                        step = 1f,
                        contentDescription = "Volume da chamada",
                        stateDescriptionText = "${audio.outputVolume}%"
                    )
                }

                HorizontalDivider(color = ScreenLinkColors.BorderSubtle)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sons da interface", style = MaterialTheme.typography.labelLarge)
                        Text("Avisos sonoros da chamada", style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextTertiary)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(ScreenLinkColors.SoftSurface)
                                .border(1.dp, ScreenLinkColors.Border, RoundedCornerShape(8.dp))
                                .clickable { onTestInterfaceSound() }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "Testar",
                                style = MaterialTheme.typography.labelSmall,
                                color = ScreenLinkColors.TextPrimary
                            )
                        }
                        ScreenLinkSwitch(
                            checked = audio.interfaceSoundsEnabled,
                            onCheckedChange = onSetInterfaceSounds,
                            contentDescription = "Sons da interface"
                        )
                    }
                }
            }

            // Per-participant Voice Volumes
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ScreenLinkColors.SurfaceSecondary)
                    .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Voz dos participantes", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (state.remoteParticipants.isEmpty()) "Só você"
                        else "${state.remoteParticipants.size} pessoa${if (state.remoteParticipants.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ScreenLinkColors.TextTertiary
                    )
                }

                if (state.remoteParticipants.isEmpty()) {
                    Text(
                        text = "Os controles de volume aparecem quando outra pessoa entrar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScreenLinkColors.TextTertiary
                    )
                } else {
                    for (participant in state.remoteParticipants) {
                        val vol = state.participantVolumes[participant.id] ?: 100
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AvatarBadge(
                                    avatarId = participant.avatar,
                                    name = participant.name,
                                    size = 30.dp,
                                    isActive = participant.microphoneEnabled
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = participant.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (participant.microphoneEnabled) "Microfone ativo" else "Microfone silenciado",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ScreenLinkColors.TextTertiary
                                    )
                                }
                                Text(
                                    text = "$vol%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ScreenLinkColors.TextPrimary
                                )
                            }
                            ScreenLinkSlider(
                                value = vol.toFloat(),
                                onValueChange = { onSetParticipantVolume(participant.id, it.roundToInt()) },
                                valueRange = 0f..100f,
                                step = 1f,
                                contentDescription = "Volume de ${participant.name}",
                                stateDescriptionText = "$vol%"
                            )
                        }
                    }
                }
            }

            // Per-screen Audio Volumes
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ScreenLinkColors.SurfaceSecondary)
                    .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Áudio das telas", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (state.remoteSharingParticipants.isEmpty()) "Sem telas"
                        else "${state.remoteSharingParticipants.size} tela${if (state.remoteSharingParticipants.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ScreenLinkColors.TextTertiary
                    )
                }

                if (state.remoteSharingParticipants.isEmpty()) {
                    Text(
                        text = "Os controles aparecem quando alguém compartilhar uma tela.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScreenLinkColors.TextTertiary
                    )
                } else {
                    for (participant in state.remoteSharingParticipants) {
                        val vol = state.screenVolumes[participant.id] ?: 100
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AvatarBadge(
                                    avatarId = participant.avatar,
                                    name = participant.name,
                                    size = 30.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = participant.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Som do compartilhamento",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ScreenLinkColors.TextTertiary
                                    )
                                }
                                Text(
                                    text = "$vol%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ScreenLinkColors.TextPrimary
                                )
                            }
                            ScreenLinkSlider(
                                value = vol.toFloat(),
                                onValueChange = { onSetScreenVolume(participant.id, it.roundToInt()) },
                                valueRange = 0f..100f,
                                step = 1f,
                                contentDescription = "Áudio da tela de ${participant.name}",
                                stateDescriptionText = "$vol%"
                            )
                        }
                    }
                }
            }

            // Voice Processing (exact parity with PC)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ScreenLinkColors.SurfaceSecondary)
                    .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tratamento de voz", style = MaterialTheme.typography.titleMedium)
                    Text("Microfone", style = MaterialTheme.typography.labelSmall, color = ScreenLinkColors.TextTertiary)
                }

                SettingsSwitchRow(
                    title = "Isolamento de voz",
                    subtitle = "Reduz ruídos ao redor",
                    checked = audio.noiseSuppression,
                    onCheckedChange = { enabled ->
                        onUpdateVoiceProcessing(audio.echoCancellation, enabled, audio.autoGainControl)
                    }
                )
                HorizontalDivider(color = ScreenLinkColors.BorderSubtle)
                SettingsSwitchRow(
                    title = "Controle de eco",
                    subtitle = "Evita retorno nos alto-falantes",
                    checked = audio.echoCancellation,
                    onCheckedChange = { enabled ->
                        onUpdateVoiceProcessing(enabled, audio.noiseSuppression, audio.autoGainControl)
                    }
                )
                HorizontalDivider(color = ScreenLinkColors.BorderSubtle)
                SettingsSwitchRow(
                    title = "Ganho automático",
                    subtitle = "Equilibra o volume da sua voz",
                    checked = audio.autoGainControl,
                    onCheckedChange = { enabled ->
                        onUpdateVoiceProcessing(audio.echoCancellation, audio.noiseSuppression, enabled)
                    }
                )
            }

            Spacer(Modifier.height(14.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatBottomSheet(
    messages: List<ChatMessage>,
    selfId: String,
    locallyAuthoredMessageIds: Set<String>,
    roomCode: String,
    canSend: Boolean,
    onSend: (String) -> Boolean,
    onRetry: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by rememberSaveable { mutableStateOf("") }
    var pickerOpen by remember(roomCode) { mutableStateOf(false) }
    val chatKeyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    androidx.activity.compose.BackHandler(pickerOpen) { pickerOpen = false }
    val compactHeight = LocalConfiguration.current.screenHeightDp in 1..420
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = messages.lastIndex.coerceAtLeast(0))
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val reduceMotion = rememberReducedMotionEnabled()
    var previouslyObservedTail by rememberSaveable(roomCode) { mutableStateOf<String?>(null) }
    val tailId = messages.lastOrNull()?.id

    LaunchedEffect(roomCode, tailId) {
        val previousTail = previouslyObservedTail
        previouslyObservedTail = tailId
        if (tailId != null) {
            val visibleTail = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val previousTailIndex = messages.indexOfLast { it.id == previousTail }
            // Never drag someone browsing older messages back to the bottom.
            if (previousTail == null ||
                (!listState.isScrollInProgress && previousTailIndex >= 0 && visibleTail >= previousTailIndex)
            ) {
                if (previousTail == null || reduceMotion || isCoroutineMotionReduced() ||
                    messages.lastIndex - visibleTail > 2
                ) {
                    listState.scrollToItem(messages.lastIndex)
                } else {
                    listState.animateScrollToItem(messages.lastIndex)
                }
            }
        }
    }

    ModalBottomSheet(
        dragHandle = { GlassSheetHandle() },
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ScreenLinkColors.SurfaceSecondary,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .fillMaxHeight(if (compactHeight) 1f else 0.78f)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (compactHeight) 4.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Chat", style = MaterialTheme.typography.titleLarge)
                if (roomCode.isNotBlank()) {
                    Text(
                        text = "Sala $roomCode",
                        style = MaterialTheme.typography.labelMedium,
                        color = ScreenLinkColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            HorizontalDivider(color = ScreenLinkColors.BorderSubtle)

            if (messages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Nenhuma mensagem ainda.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScreenLinkColors.TextTertiary
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(messages, key = { it.id }, contentType = { it.system }) { msg ->
                        if (msg.system) {
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.labelSmall,
                                color = ScreenLinkColors.TextTertiary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            )
                        } else {
                            // Snapshot supplied by the local RoomViewModel / scoped SQLite history.
                            val own = msg.id in locallyAuthoredMessageIds
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (own) Arrangement.End else Arrangement.Start
                            ) {
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (own) ScreenLinkColors.SurfaceElevated else ScreenLinkColors.Surface)
                                        .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(14.dp))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    if (!own) {
                                        Text(
                                            text = msg.senderName,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = ScreenLinkColors.TextPrimary
                                        )
                                    }
                                    ChatLinkedText(text = msg.text)
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.align(Alignment.End)
                                    ) {
                                        Text(
                                            text = remember(msg.sentAt) { timeFormatter.format(Date(msg.sentAt)) },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ScreenLinkColors.TextTertiary
                                        )
                                        if (own && msg.delivery != null) {
                                            when (msg.delivery) {
                                                ChatDelivery.PENDING -> {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Schedule,
                                                        contentDescription = "Enviando",
                                                        tint = ScreenLinkColors.TextTertiary,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                }
                                                ChatDelivery.RECOVERING -> {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Sync,
                                                        contentDescription = "Reconectando",
                                                        tint = ScreenLinkColors.TextTertiary,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    Text(
                                                        text = "Reconectando…",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = ScreenLinkColors.TextTertiary
                                                    )
                                                }
                                                ChatDelivery.FAILED -> if (msg.senderId != selfId) {
                                                    Icon(Icons.Rounded.ErrorOutline, contentDescription = "Falhou",
                                                        tint = ScreenLinkColors.AccentRed, modifier = Modifier.size(13.dp))
                                                } else {
                                                    Row(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(999.dp))
                                                            .clickable { onRetry(msg.id) }
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.ErrorOutline,
                                                            contentDescription = "Falhou",
                                                            tint = ScreenLinkColors.AccentRed,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                        Text(
                                                            text = "Tentar novamente",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = ScreenLinkColors.AccentRed
                                                        )
                                                        Icon(
                                                            imageVector = Icons.Rounded.Refresh,
                                                            contentDescription = "Reenviar mensagem",
                                                            tint = ScreenLinkColors.AccentRed,
                                                            modifier = Modifier.size(12.dp)
                                                        )
                                                    }
                                                }
                                                ChatDelivery.DELIVERED, ChatDelivery.READ -> {
                                                    Icon(
                                                        imageVector = Icons.Rounded.DoneAll,
                                                        contentDescription = "Entregue",
                                                        tint = ScreenLinkColors.PrimarySolid,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                }
                                                ChatDelivery.SENT -> {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = "Enviada",
                                                        tint = ScreenLinkColors.TextTertiary,
                                                        modifier = Modifier.size(13.dp)
                                                    )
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = if (compactHeight) 4.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val sendEnabled = canSend && draft.isNotBlank()
                OutlinedTextField(
                    value = draft,
                    onValueChange = { pickerOpen = false; draft = it.take(1_000) },
                    leadingIcon = {
                        IconButton(onClick = { pickerOpen = !pickerOpen; if (pickerOpen) chatKeyboard?.hide() else chatKeyboard?.show() }, enabled = canSend) {
                            Icon(Icons.Rounded.EmojiEmotions, "Emojis e figurinhas")
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = canSend,
                    placeholder = {
                        Text(
                            "Escrever mensagem…",
                            color = ScreenLinkColors.TextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(999.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (sendEnabled && onSend(draft)) draft = ""
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ScreenLinkColors.BorderStrong,
                        unfocusedBorderColor = ScreenLinkColors.Border,
                        focusedContainerColor = ScreenLinkColors.SurfaceTertiary,
                        unfocusedContainerColor = ScreenLinkColors.SurfaceTertiary,
                        focusedTextColor = ScreenLinkColors.TextPrimary,
                        unfocusedTextColor = ScreenLinkColors.TextPrimary,
                        cursorColor = ScreenLinkColors.PrimarySolid
                    )
                )
                val sendBg = animateColorAsState(
                    targetValue = if (sendEnabled) ScreenLinkColors.PrimarySolid else ScreenLinkColors.SoftSurface,
                    animationSpec = if (reduceMotion) snap() else tween(130),
                    label = "sendBg"
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .drawBehind { drawCircle(sendBg.value) }
                        .clickable(enabled = sendEnabled, role = Role.Button) {
                            if (onSend(draft)) draft = ""
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Enviar",
                        tint = if (sendEnabled) ScreenLinkColors.PrimarySolidText else ScreenLinkColors.TextDisabled,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            if (pickerOpen) ChatPicker(
                embedded = true,
                onDismiss = { pickerOpen = false },
                onEmoji = { if (draft.length + it.length <= 1_000) draft += it },
                onRoomSticker = onSend
            )
        }
    }
}

@Composable
private fun ChatLinkedText(text: String) {
    val sticker = remember(text) {
        if (text.startsWith("🐾 [Gato ") && text.endsWith("]"))
            text.removePrefix("🐾 [Gato ").substringBefore(" · ").toIntOrNull() else null
    }
    if (sticker != null && sticker in 1..12) {
        StickerArt("cat-${sticker - 1}.webp", text, Modifier.size(150.dp))
        return
    }
    val annotated = remember(text) {
        buildAnnotatedString {
            append(text)
            for (match in URL_REGEX.findAll(text)) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ControlsBottomSheet(
    state: RoomUiState,
    onCopyCode: (String) -> Unit,
    onCopyLink: () -> Unit,
    onShareInvite: () -> Unit,
    onUpdateQuality: (
        automaticQuality: Boolean,
        resolution: VideoResolution,
        fps: VideoFps,
        adaptiveBitrate: Boolean,
        manualBitrateMbps: Float
    ) -> Unit,
    onSetKeepScreenAwake: (Boolean) -> Unit,
    onOpenAuth: () -> Unit,
    onSignOut: () -> Unit,
    onCopyUsername: (String) -> Unit,
    onSendFriendRequest: (String) -> Unit,
    onAcceptFriendRequest: (String) -> Unit,
    onRemoveFriendship: (String) -> Unit,
    onInviteFriend: (String) -> Unit,
    onEditProfile: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val settings = state.screenSettings
    val activeRes = settings.effectiveResolution
    val activeFps = settings.effectiveFps
    val effectiveBitrate = if (settings.adaptiveBitrate) {
        ScreenLinkProtocol.adaptiveTargetBitrateMbps(
            activeRes,
            activeFps,
            max(1, state.connectedPeerCount),
            state.telemetry.networkLevel
        )
    } else {
        settings.manualBitrateMbps.toDouble()
    }

    ModalBottomSheet(
        dragHandle = { GlassSheetHandle() },
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ScreenLinkColors.SurfaceElevated,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Controles da sala", style = MaterialTheme.typography.titleLarge)

            // Invite section with fluid animated copy feedback
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedActionPillButton(
                        icon = Icons.Rounded.ContentCopy,
                        label = state.joinCode.ifBlank { "Código" },
                        activeLabel = "Copiado",
                        active = state.copiedFeedback == "code",
                        onClick = { if (state.joinCode.isNotBlank()) onCopyCode(state.joinCode) },
                        modifier = Modifier.weight(1f)
                    )
                    AnimatedActionPillButton(
                        icon = Icons.Rounded.Link,
                        label = "Copiar link",
                        activeLabel = "Link copiado",
                        active = state.copiedFeedback == "link",
                        onClick = onCopyLink,
                        modifier = Modifier.weight(1f)
                    )
                }
                AnimatedActionPillButton(
                    icon = Icons.Rounded.Share,
                    activeIcon = Icons.Rounded.Share,
                    label = "Enviar convite",
                    activeLabel = "Enviar convite",
                    active = false,
                    filled = true,
                    onClick = onShareInvite,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Friends quick invite inside active call
            FriendsSectionCard(
                friendsState = state.friendsState,
                inRoom = true,
                copiedUsername = state.copiedFeedback == "username",
                onOpenAuth = onOpenAuth,
                onSignOut = onSignOut,
                onCopyUsername = onCopyUsername,
                onSendFriendRequest = onSendFriendRequest,
                onAcceptRequest = onAcceptFriendRequest,
                onRemoveFriendship = onRemoveFriendship,
                onInviteFriend = onInviteFriend
            )

            // Video quality section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Qualidade do vídeo",
                        style = MaterialTheme.typography.titleMedium,
                        color = ScreenLinkColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${activeRes.label} · ${activeFps.value} FPS",
                        style = MaterialTheme.typography.labelMedium,
                        color = ScreenLinkColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                SettingsSwitchCard(
                    title = "Resolução e fluidez automáticas",
                    subtitle = "720p · até 30 FPS",
                    checked = settings.automaticQuality,
                    onCheckedChange = { enabled ->
                        onUpdateQuality(
                            enabled,
                            settings.resolution,
                            settings.fps,
                            settings.adaptiveBitrate,
                            settings.manualBitrateMbps
                        )
                    }
                )

                SegmentedOptionRow(
                    options = VideoResolution.entries.map { it to it.label },
                    selected = settings.resolution,
                    enabled = !settings.automaticQuality,
                    onSelect = { res ->
                        onUpdateQuality(false, res, settings.fps, settings.adaptiveBitrate, settings.manualBitrateMbps)
                    }
                )

                SegmentedOptionRow(
                    options = VideoFps.entries.map { it to "${it.value} FPS" },
                    selected = settings.fps,
                    enabled = !settings.automaticQuality,
                    onSelect = { fps ->
                        onUpdateQuality(false, settings.resolution, fps, settings.adaptiveBitrate, settings.manualBitrateMbps)
                    }
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ScreenLinkColors.SurfaceSecondary)
                        .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SettingsSwitchRow(
                        title = "Bitrate adaptativo",
                        subtitle = "Até ${String.format(Locale.forLanguageTag("pt-BR"), "%.1f", effectiveBitrate)} Mb/s",
                        checked = settings.adaptiveBitrate,
                        onCheckedChange = { adaptive ->
                            onUpdateQuality(settings.automaticQuality, settings.resolution, settings.fps, adaptive, settings.manualBitrateMbps)
                        }
                    )

                    val reduceMotion = rememberReducedMotionEnabled()
                    AnimatedVisibility(
                        visible = !settings.adaptiveBitrate,
                        enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(155)),
                        // Hide input immediately when switching back to adaptive mode.
                        exit = ExitTransition.None
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            HorizontalDivider(color = ScreenLinkColors.BorderSubtle, modifier = Modifier.padding(bottom = 6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Limite manual", style = MaterialTheme.typography.labelLarge)
                                    Text("0,5 a 20 Mb/s", style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextTertiary)
                                }
                                Text(
                                    text = "${String.format(Locale.forLanguageTag("pt-BR"), "%.1f", settings.manualBitrateMbps)} Mb/s",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ScreenLinkColors.TextPrimary
                                )
                            }
                            val manualBitrateText = "${String.format(Locale.forLanguageTag("pt-BR"), "%.1f", settings.manualBitrateMbps)} Mb/s"
                            ScreenLinkSlider(
                                value = settings.manualBitrateMbps,
                                onValueChange = { value ->
                                    onUpdateQuality(settings.automaticQuality, settings.resolution, settings.fps, false, value)
                                },
                                valueRange = 0.5f..20f,
                                step = 0.5f,
                                contentDescription = "Limite manual de bitrate",
                                stateDescriptionText = manualBitrateText
                            )
                        }
                    }
                }
            }

            // Device & Profile section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Este dispositivo", style = MaterialTheme.typography.titleMedium)

                SettingsSwitchCard(
                    title = "Manter tela ativa",
                    subtitle = "Evita que o celular bloqueie durante a chamada",
                    checked = state.audioSettings.keepScreenAwake,
                    onCheckedChange = onSetKeepScreenAwake
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ScreenLinkColors.SurfaceSecondary)
                        .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(14.dp))
                        .clickable { onEditProfile() }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AvatarBadge(
                        avatarId = state.profile.avatar,
                        name = state.profile.name,
                        size = 32.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(state.profile.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Editar nome, avatar e status", style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextTertiary)
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = ScreenLinkColors.TextTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Participants roster
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Na chamada (${state.connectedParticipants.size})",
                    style = MaterialTheme.typography.titleMedium
                )
                for (participant in state.connectedParticipants) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ScreenLinkColors.SurfaceSecondary)
                            .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AvatarBadge(
                            avatarId = participant.avatar,
                            name = participant.name,
                            size = 34.dp,
                            isLeader = participant.id == state.leaderId,
                            isActive = participant.sharing
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = participant.name + if (participant.id == state.selfId) " · você" else "",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    participant.sharing -> "Compartilhando tela"
                                    participant.microphoneEnabled -> "Microfone ativo"
                                    else -> participant.status
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (participant.sharing) ScreenLinkColors.TextPrimary else ScreenLinkColors.TextSecondary
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun SettingsSwitchCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    leadingIcon: ImageVector? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ScreenLinkColors.SurfaceSecondary)
            .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(14.dp))
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = ScreenLinkColors.TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextTertiary)
        }
        ScreenLinkSwitch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextTertiary)
        }
        ScreenLinkSwitch(checked = checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LeaveRoomSheet(
    isOwner: Boolean,
    onLeave: () -> Unit,
    onCloseForAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        dragHandle = { GlassSheetHandle() },
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ScreenLinkColors.SurfaceElevated,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Sair da chamada", style = MaterialTheme.typography.titleLarge, color = ScreenLinkColors.TextPrimary)
            Button(
                onClick = onLeave,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.SoftSurface,
                    contentColor = ScreenLinkColors.TextPrimary
                )
            ) {
                Text("Sair da chamada", fontWeight = FontWeight.Medium)
            }
            if (isOwner) {
                Button(
                    onClick = onCloseForAll,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ScreenLinkColors.AccentRed,
                        contentColor = Color.White
                    )
                ) {
                    Text("Encerrar sala para todos", fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
