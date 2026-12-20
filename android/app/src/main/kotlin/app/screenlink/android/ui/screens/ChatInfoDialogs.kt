package app.screenlink.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.MediaAttachment
import app.screenlink.android.model.MediaKind
import app.screenlink.android.model.MediaStatus
import app.screenlink.android.model.formatStorageBytes
import app.screenlink.android.ui.components.AvatarBadge
import app.screenlink.android.ui.motion.ChatPanelMotionPolicy
import app.screenlink.android.ui.motion.LocalScreenBackEnabled
import app.screenlink.android.ui.motion.isCoroutineMotionReduced
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import kotlin.math.max

private val CHAT_GALLERY_URL_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

internal data class ConversationLocalStats(
    val messageCount: Int,
    val mediaCount: Int,
    val mediaBytes: Long,
    val hasLocalMedia: Boolean
)

internal suspend fun computeConversationLocalStats(messages: List<ChatMessage>): ConversationLocalStats = withContext(Dispatchers.IO) {
    var msgCount = 0
    var mediaCount = 0
    var mediaBytes = 0L
    val seenPaths = HashSet<String>()
    for (msg in messages) {
        if (msg.system) continue
        msgCount++
        val path = msg.media?.localPath?.takeIf { it.isNotBlank() } ?: continue
        if (!seenPaths.add(path)) continue
        val file = File(path)
        if (file.isFile) {
            mediaCount++
            mediaBytes += file.length().coerceAtLeast(0L)
        }
    }
    ConversationLocalStats(
        messageCount = msgCount,
        mediaCount = mediaCount,
        mediaBytes = mediaBytes,
        hasLocalMedia = mediaCount > 0
    )
}

@Composable
internal fun FloatingChatOverflowMenu(
    visible: Boolean,
    isMuted: Boolean,
    hasLocalMedia: Boolean,
    anchorFocusRequester: FocusRequester? = null,
    onDismiss: () -> Unit,
    onViewProfile: () -> Unit,
    onSearch: () -> Unit,
    onOpenGallery: () -> Unit,
    onToggleMute: () -> Unit,
    onClearMedia: () -> Unit,
    onClearConversation: () -> Unit
) {
    BackHandler(enabled = visible && LocalScreenBackEnabled.current, onBack = onDismiss)

    val reducedMotion = rememberReducedMotionEnabled()
    val panelProgress = remember { Animatable(if (visible) 1f else 0f) }
    val firstItemFocusRequester = remember { FocusRequester() }
    var wasVisible by remember { mutableStateOf(false) }
    var restoreAnchorFocus by remember { mutableStateOf(true) }

    fun closeForAction(action: () -> Unit, handoffFocus: Boolean = true) {
        restoreAnchorFocus = !handoffFocus
        onDismiss()
        action()
    }

    LaunchedEffect(visible, reducedMotion) {
        val motionReducedNow = reducedMotion || isCoroutineMotionReduced()
        if (visible) {
            wasVisible = true
            restoreAnchorFocus = true
            // Rows are already mounted; keyboard focus does not wait for the spring.
            runCatching { firstItemFocusRequester.requestFocus() }
            if (motionReducedNow) {
                panelProgress.snapTo(1f)
            } else {
                panelProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.90f, stiffness = 520f)
                )
            }
        } else {
            if (wasVisible) {
                wasVisible = false
                if (restoreAnchorFocus) runCatching { anchorFocusRequester?.requestFocus() }
            }
            if (motionReducedNow) {
                panelProgress.snapTo(0f)
            } else if (panelProgress.value > 0f) {
                panelProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.92f, stiffness = 600f)
                )
            }
        }
    }

    // Composition only observes insertion/removal. Progress is sampled in draw/layer phases.
    val hasExitFrame by remember(panelProgress) { derivedStateOf { panelProgress.value > 0.001f } }
    val visualState by remember(panelProgress, reducedMotion) {
        derivedStateOf {
            ChatPanelMotionPolicy.computeVisualState(panelProgress.value, targetVisible = true, reducedMotion = reducedMotion)
        }
    }

    if (visible || hasExitFrame) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = visualState.scrimAlpha) }
                .clickable(
                    enabled = visible,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 56.dp, end = 12.dp, bottom = 16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .graphicsLayer {
                            alpha = visualState.cardAlpha
                            transformOrigin = TransformOrigin(1f, 0f)
                            scaleX = visualState.scale
                            scaleY = visualState.scale
                            translationY = visualState.translationYDp.dp.toPx()
                        }
                        .widthIn(min = 216.dp, max = 264.dp)
                        .shadow(
                            elevation = 4.dp,
                            shape = RoundedCornerShape(18.dp),
                            ambientColor = Color.Black.copy(alpha = 0.35f),
                            spotColor = Color.Black.copy(alpha = 0.35f)
                        )
                        .clip(RoundedCornerShape(18.dp))
                        .background(ScreenLinkColors.ControlGraphite)
                        .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(18.dp))
                        .then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
                        .clickable(
                            enabled = visible,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                        .verticalScroll(rememberScrollState(), enabled = visible)
                        .padding(vertical = 6.dp)
                ) {
                    OverflowMenuRow(
                        icon = Icons.Rounded.Person,
                        label = "Ver perfil",
                        modifier = Modifier.focusRequester(firstItemFocusRequester),
                        enabled = visible,
                        onClick = { closeForAction(onViewProfile) }
                    )
                    OverflowMenuRow(
                        icon = Icons.Rounded.Search,
                        label = "Buscar na conversa",
                        enabled = visible,
                        onClick = { closeForAction(onSearch) }
                    )
                    OverflowMenuRow(
                        icon = Icons.Rounded.PhotoLibrary,
                        label = "Mídias e links",
                        enabled = visible,
                        onClick = { closeForAction(onOpenGallery) }
                    )
                    OverflowMenuRow(
                        icon = if (isMuted) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                        label = if (isMuted) "Ativar som" else "Silenciar",
                        enabled = visible,
                        onClick = { closeForAction(onToggleMute, handoffFocus = false) }
                    )
                    if (hasLocalMedia) {
                        OverflowMenuRow(
                            icon = Icons.Rounded.CleaningServices,
                            label = "Apagar mídias locais",
                            enabled = visible,
                            onClick = { closeForAction(onClearMedia) }
                        )
                    }
                    HorizontalDivider(
                        color = ScreenLinkColors.HairlineSubtle,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                    OverflowMenuRow(
                        icon = Icons.Rounded.DeleteOutline,
                        label = "Limpar conversa",
                        tint = ScreenLinkColors.AccentRed,
                        enabled = visible,
                        onClick = { closeForAction(onClearConversation) }
                    )
                }
            }
        }
    }
}

@Composable
private fun OverflowMenuRow(
    icon: ImageVector,
    label: String,
    tint: Color = ScreenLinkColors.TextPrimary,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FriendProfileDialog(
    peerName: String,
    peerHandle: String,
    peerAvatar: String,
    peerOnline: Boolean,
    isMuted: Boolean,
    stats: ConversationLocalStats?,
    onCall: () -> Unit,
    onOpenGallery: () -> Unit,
    onToggleMute: () -> Unit,
    onClearMedia: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var copiedHandle by remember { mutableStateOf(false) }

    LaunchedEffect(copiedHandle) {
        if (copiedHandle) {
            delay(1_600L)
            copiedHandle = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .shadow(
                        elevation = 22.dp,
                        shape = RoundedCornerShape(24.dp),
                        ambientColor = Color.Black.copy(alpha = 0.7f),
                        spotColor = Color.Black.copy(alpha = 0.7f)
                    )
                    .clip(RoundedCornerShape(24.dp))
                    .background(ScreenLinkColors.SurfaceFloating)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(ScreenLinkColors.SurfaceFloatingHigh)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Fechar",
                            tint = ScreenLinkColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                AvatarBadge(
                    avatarId = peerAvatar,
                    name = peerName,
                    size = 72.dp
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = peerName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = ScreenLinkColors.TextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (peerHandle.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(ScreenLinkColors.SurfaceFloatingHigh)
                                .clickable {
                                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("Usuário", "@$peerHandle"))
                                    copiedHandle = true
                                }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (copiedHandle) "Copiado" else "@$peerHandle",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = if (copiedHandle) FontFamily.Default else FontFamily.Monospace,
                                color = ScreenLinkColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = if (copiedHandle) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "Copiar @usuario",
                                tint = ScreenLinkColors.TextTertiary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (peerOnline) ScreenLinkColors.AccentGreen.copy(alpha = 0.14f)
                                else ScreenLinkColors.Surface
                            )
                            .padding(horizontal = 11.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (peerOnline) ScreenLinkColors.AccentGreen
                                    else ScreenLinkColors.TextDisabled
                                )
                        )
                        Text(
                            text = if (peerOnline) "Online" else "Offline",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (peerOnline) ScreenLinkColors.AccentGreen else ScreenLinkColors.TextTertiary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Local storage summary chip
                val storageSummary = stats?.let { local ->
                    val mediaNoun = if (local.mediaCount == 1) "1 mídia" else "${local.mediaCount} mídias"
                    "${local.messageCount} msgs · $mediaNoun · ${formatStorageBytes(local.mediaBytes)}"
                } ?: "Carregando uso local…"
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ScreenLinkColors.SurfaceSecondary)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = storageSummary,
                        style = MaterialTheme.typography.labelMedium,
                        color = ScreenLinkColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Borderless tonal action pills
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ProfileActionPill(
                        icon = Icons.Rounded.Call,
                        label = "Ligar",
                        primary = true,
                        onClick = {
                            onDismiss()
                            onCall()
                        }
                    )
                    ProfileActionPill(
                        icon = Icons.Rounded.PhotoLibrary,
                        label = "Mídias e links",
                        onClick = {
                            onDismiss()
                            onOpenGallery()
                        }
                    )
                    ProfileActionPill(
                        icon = if (isMuted) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                        label = if (isMuted) "Ativar som" else "Silenciar",
                        onClick = onToggleMute
                    )
                    if (stats?.hasLocalMedia == true) {
                        ProfileActionPill(
                            icon = Icons.Rounded.CleaningServices,
                            label = "Apagar mídias locais",
                            danger = true,
                            onClick = {
                                onDismiss()
                                onClearMedia()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileActionPill(
    icon: ImageVector,
    label: String,
    primary: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        primary -> ScreenLinkColors.PrimarySolid
        danger -> ScreenLinkColors.DangerContainer
        else -> ScreenLinkColors.SurfaceFloatingHigh
    }
    val fg = when {
        primary -> ScreenLinkColors.PrimarySolidText
        danger -> ScreenLinkColors.AccentRed
        else -> ScreenLinkColors.TextPrimary
    }
    Row(
        modifier = Modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(17.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private enum class GalleryTab(val label: String) {
    MEDIA("Mídia"),
    AUDIO("Áudios"),
    LINKS("Links")
}

private data class GalleryLinkItem(
    val key: String,
    val url: String,
    val host: String,
    val senderLabel: String,
    val sentAt: Long
)

@Composable
internal fun SharedMediaGalleryDialog(
    peerName: String,
    selfUserId: String,
    messages: List<ChatMessage>,
    mediaTransferProgress: Map<String, Float>,
    activeAudioMessageId: String?,
    isAudioPlaying: Boolean,
    onToggleAudioPlay: (messageId: String, file: File, durationMs: Long) -> Unit,
    onOpenMedia: (media: MediaAttachment, file: File) -> Unit,
    onRequestMissingMedia: (messageId: String, mediaId: String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(GalleryTab.MEDIA) }
    val dateFmt = remember { SimpleDateFormat("d MMM · HH:mm", Locale.forLanguageTag("pt-BR")) }

    val visualItems = remember(messages) {
        messages
            .filter { !it.system && (it.media?.kind == MediaKind.IMAGE || it.media?.kind == MediaKind.VIDEO) }
            .asReversed()
    }
    val audioItems = remember(messages) {
        messages
            .filter { !it.system && it.media?.kind == MediaKind.AUDIO }
            .asReversed()
    }
    val linkItems = remember(messages, selfUserId, peerName) {
        val out = ArrayList<GalleryLinkItem>()
        for (msg in messages.asReversed()) {
            if (msg.system || msg.text.isBlank()) continue
            val senderLabel = if (selfUserId.isNotBlank() && msg.senderId == selfUserId) {
                "Você"
            } else {
                msg.senderName.ifBlank { peerName }
            }
            CHAT_GALLERY_URL_REGEX.findAll(msg.text).forEachIndexed { idx, match ->
                val rawUrl = match.value.trimEnd('.', ',', ';', ')', ']')
                val host = runCatching {
                    URI(rawUrl).host?.removePrefix("www.").orEmpty()
                }.getOrDefault("").ifBlank { rawUrl.take(36) }
                out.add(
                    GalleryLinkItem(
                        key = "${msg.id}-$idx",
                        url = rawUrl,
                        host = host,
                        senderLabel = senderLabel,
                        sentAt = msg.sentAt
                    )
                )
            }
        }
        out
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ScreenLinkColors.SurfaceTertiary)
                .navigationBarsPadding()
        ) {
            // Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ScreenLinkColors.SurfaceBar)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Voltar",
                            tint = ScreenLinkColors.TextPrimary
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Mídias e links",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ScreenLinkColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = peerName,
                            style = MaterialTheme.typography.labelSmall,
                            color = ScreenLinkColors.TextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // 3 borderless pill tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(ScreenLinkColors.SurfaceTertiary)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (tab in GalleryTab.entries) {
                        val active = tab == selectedTab
                        val bg by animateColorAsState(
                            targetValue = if (active) ScreenLinkColors.BubbleOutgoing else Color.Transparent,
                            animationSpec = tween(160, easing = FastOutSlowInEasing),
                            label = "galleryTabBg"
                        )
                        val fg by animateColorAsState(
                            targetValue = if (active) ScreenLinkColors.TextPrimary else ScreenLinkColors.TextSecondary,
                            animationSpec = tween(160, easing = FastOutSlowInEasing),
                            label = "galleryTabFg"
                        )
                        val count = when (tab) {
                            GalleryTab.MEDIA -> visualItems.size
                            GalleryTab.AUDIO -> audioItems.size
                            GalleryTab.LINKS -> linkItems.size
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(bg)
                                .clickable { selectedTab = tab }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (count > 0) "${tab.label} ($count)" else tab.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Tab body
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(110)) },
                label = "galleryTabContent",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { tab ->
                when (tab) {
                    GalleryTab.MEDIA -> {
                        if (visualItems.isEmpty()) {
                            GalleryEmptyState(
                                icon = Icons.Rounded.PhotoLibrary,
                                message = "Nenhuma foto ou vídeo nesta conversa"
                            )
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                items(visualItems, key = { it.id }) { msg ->
                                    val media = msg.media ?: return@items
                                    GalleryMediaTile(
                                        media = media,
                                        transferProgress = mediaTransferProgress[msg.id],
                                        onOpen = { file -> onOpenMedia(media, file) },
                                        onRequestMissing = { onRequestMissingMedia(msg.id, media.id) }
                                    )
                                }
                            }
                        }
                    }

                    GalleryTab.AUDIO -> {
                        if (audioItems.isEmpty()) {
                            GalleryEmptyState(
                                icon = Icons.Rounded.GraphicEq,
                                message = "Nenhum áudio nesta conversa"
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(audioItems, key = { it.id }) { msg ->
                                    val media = msg.media ?: return@items
                                    val senderLabel = if (selfUserId.isNotBlank() && msg.senderId == selfUserId) {
                                        "Você"
                                    } else {
                                        msg.senderName.ifBlank { peerName }
                                    }
                                    GalleryAudioRow(
                                        messageId = msg.id,
                                        media = media,
                                        senderLabel = senderLabel,
                                        dateLabel = dateFmt.format(Date(msg.sentAt)).replace(".", ""),
                                        transferProgress = mediaTransferProgress[msg.id],
                                        isPlaying = activeAudioMessageId == msg.id && isAudioPlaying,
                                        onTogglePlay = { file -> onToggleAudioPlay(msg.id, file, media.durationMs) },
                                        onRequestMissing = { onRequestMissingMedia(msg.id, media.id) }
                                    )
                                }
                            }
                        }
                    }

                    GalleryTab.LINKS -> {
                        if (linkItems.isEmpty()) {
                            GalleryEmptyState(
                                icon = Icons.Rounded.Link,
                                message = "Nenhum link compartilhado ainda"
                            )
                        } else {
                            val uriHandler = LocalUriHandler.current
                            val context = LocalContext.current
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(linkItems, key = { it.key }) { item ->
                                    GalleryLinkRow(
                                        item = item,
                                        dateLabel = dateFmt.format(Date(item.sentAt)).replace(".", ""),
                                        onOpen = {
                                            runCatching { uriHandler.openUri(item.url) }
                                        },
                                        onCopy = {
                                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                                            clipboard?.setPrimaryClip(ClipData.newPlainText("Link", item.url))
                                        }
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

@Composable
private fun GalleryEmptyState(
    icon: ImageVector,
    message: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(ScreenLinkColors.SurfaceSecondary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = ScreenLinkColors.TextTertiary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = ScreenLinkColors.TextTertiary,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun GalleryMediaTile(
    media: MediaAttachment,
    transferProgress: Float?,
    onOpen: (File) -> Unit,
    onRequestMissing: () -> Unit
) {
    val localFile = remember(media.localPath) {
        media.localPath?.let { File(it) }?.takeIf { it.isFile }
    }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, localFile?.absolutePath, media.thumbBase64, media.kind) {
        value = withContext(Dispatchers.IO) {
            if (media.kind == MediaKind.IMAGE && localFile != null) {
                decodeGallerySampledImage(localFile, 480)
            } else if (!media.thumbBase64.isNullOrBlank()) {
                decodeGalleryDataUrl(media.thumbBase64)
            } else if (media.kind == MediaKind.VIDEO && localFile != null) {
                extractGalleryVideoFrame(localFile)
            } else {
                null
            }
        }
    }
    val isTransferring = media.status == MediaStatus.TRANSFERRING || (transferProgress != null && transferProgress < 1f)
    val isMissing = media.status == MediaStatus.MISSING || (localFile == null && !isTransferring)

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .background(ScreenLinkColors.SurfaceSecondary)
            .clickable {
                if (localFile != null && !isMissing) {
                    onOpen(localFile)
                } else if (!isTransferring) {
                    onRequestMissing()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        bitmap?.let { img ->
            val blurMod = if ((isMissing || isTransferring) && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                Modifier.blur(8.dp)
            } else {
                Modifier
            }
            Image(
                bitmap = img,
                contentDescription = if (media.kind == MediaKind.VIDEO) "Vídeo" else "Foto",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurMod)
            )
        }

        if (isTransferring) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                val p = (transferProgress ?: 0f).coerceIn(0f, 1f)
                if (p > 0.02f) {
                    CircularProgressIndicator(
                        progress = { p },
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.24f),
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(30.dp)
                    )
                } else {
                    CircularProgressIndicator(
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.24f),
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        } else if (isMissing) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.46f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.62f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Baixar mídia",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        } else if (media.kind == MediaKind.VIDEO) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Vídeo",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (media.durationMs > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = formatGalleryDuration(media.durationMs),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun GalleryAudioRow(
    messageId: String,
    media: MediaAttachment,
    senderLabel: String,
    dateLabel: String,
    transferProgress: Float?,
    isPlaying: Boolean,
    onTogglePlay: (File) -> Unit,
    onRequestMissing: () -> Unit
) {
    val localFile = remember(messageId, media.localPath) {
        media.localPath?.let { File(it) }?.takeIf { it.isFile }
    }
    val isTransferring = media.status == MediaStatus.TRANSFERRING || (transferProgress != null && transferProgress < 1f)
    val isMissing = media.status == MediaStatus.MISSING || (localFile == null && !isTransferring)

    val rowActionLabel = when {
        isTransferring -> "Baixando áudio"
        isMissing -> "Baixar áudio"
        isPlaying -> "Pausar áudio"
        else -> "Reproduzir áudio"
    }
    val rowDurationState = if (media.durationMs > 0L) formatGalleryDuration(media.durationMs) else ""

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ScreenLinkColors.SurfaceSecondary)
            .clickable(
                enabled = !isTransferring,
                role = Role.Button
            ) {
                if (localFile != null && !isMissing) {
                    onTogglePlay(localFile)
                } else if (!isTransferring) {
                    onRequestMissing()
                }
            }
            .semantics {
                contentDescription = "$rowActionLabel de $senderLabel"
                if (rowDurationState.isNotBlank()) stateDescription = rowDurationState
            }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(
                    if (isMissing || isTransferring) ScreenLinkColors.SurfaceFloatingHigh
                    else ScreenLinkColors.PrimarySolid
                ),
            contentAlignment = Alignment.Center
        ) {
            when {
                isTransferring -> {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp)
                    )
                }
                isMissing -> {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Baixar áudio",
                        tint = ScreenLinkColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                else -> {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                        tint = ScreenLinkColors.PrimarySolidText,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = senderLabel,
                style = MaterialTheme.typography.labelLarge,
                color = ScreenLinkColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildString {
                if (media.durationMs > 0L) {
                    append(formatGalleryDuration(media.durationMs))
                    append(" · ")
                }
                append(dateLabel)
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = ScreenLinkColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (media.size > 0L) {
            Text(
                text = formatStorageBytes(media.size),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = ScreenLinkColors.TextTertiary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun GalleryLinkRow(
    item: GalleryLinkItem,
    dateLabel: String,
    onOpen: () -> Unit,
    onCopy: () -> Unit
) {
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400L)
            copied = false
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ScreenLinkColors.SurfaceSecondary)
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ScreenLinkColors.SurfaceFloatingHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                tint = Color(0xFF7DC4FF),
                modifier = Modifier.size(18.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.host,
                style = MaterialTheme.typography.labelLarge,
                color = ScreenLinkColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.url,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF7DC4FF),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${item.senderLabel} · $dateLabel",
                style = MaterialTheme.typography.labelSmall,
                color = ScreenLinkColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = {
                onCopy()
                copied = true
            },
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                contentDescription = "Copiar link",
                tint = if (copied) ScreenLinkColors.AccentGreen else ScreenLinkColors.TextSecondary,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

private fun formatGalleryDuration(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "$min:${sec.toString().padStart(2, '0')}"
}

private fun decodeGallerySampledImage(file: File, maxDim: Int): ImageBitmap? {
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

private fun decodeGalleryDataUrl(dataUrl: String): ImageBitmap? {
    return runCatching {
        val raw = dataUrl.substringAfter("base64,", dataUrl).replace("\\s+".toRegex(), "")
        val bytes = Base64.getDecoder().decode(raw)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

private fun extractGalleryVideoFrame(file: File): ImageBitmap? {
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
