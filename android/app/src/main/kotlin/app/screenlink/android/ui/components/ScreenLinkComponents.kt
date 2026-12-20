package app.screenlink.android.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.screenlink.android.model.AVATAR_PRESETS
import app.screenlink.android.ui.theme.ScreenLinkColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.util.Base64
import kotlin.math.roundToInt

private val avatarBitmapCache = LruCache<String, ImageBitmap>(64)

private fun decodeAvatarDataUrl(dataUrl: String): ImageBitmap? {
    return runCatching {
        val raw = dataUrl.substringAfter("base64,", "").trim()
        if (raw.isEmpty()) return null
        val bytes = Base64.getDecoder().decode(raw)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

@Composable
fun ScreenLinkBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.27f))
            .background(ScreenLinkColors.SurfaceFloatingHigh),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.72f)) {
            val w = this.size.width
            val h = this.size.height
            val owlBody = Path().apply {
                moveTo(w * 0.18f, h * 0.24f)
                cubicTo(w * 0.30f, h * 0.08f, w * 0.42f, h * 0.10f, w * 0.50f, h * 0.20f)
                cubicTo(w * 0.58f, h * 0.10f, w * 0.70f, h * 0.08f, w * 0.82f, h * 0.24f)
                cubicTo(w * 0.94f, h * 0.40f, w * 0.92f, h * 0.70f, w * 0.80f, h * 0.84f)
                cubicTo(w * 0.70f, h * 0.94f, w * 0.60f, h * 0.96f, w * 0.50f, h * 0.96f)
                cubicTo(w * 0.40f, h * 0.96f, w * 0.30f, h * 0.94f, w * 0.20f, h * 0.84f)
                cubicTo(w * 0.08f, h * 0.70f, w * 0.06f, h * 0.40f, w * 0.18f, h * 0.24f)
                close()
            }
            drawPath(owlBody, color = ScreenLinkColors.PrimarySolid)

            val eyeRadius = w * 0.17f
            val leftEye = Offset(w * 0.36f, h * 0.48f)
            val rightEye = Offset(w * 0.64f, h * 0.48f)
            drawCircle(color = ScreenLinkColors.SurfaceFloatingHigh, radius = eyeRadius, center = leftEye)
            drawCircle(color = ScreenLinkColors.SurfaceFloatingHigh, radius = eyeRadius, center = rightEye)
            drawCircle(color = ScreenLinkColors.PrimarySolid, radius = w * 0.055f, center = leftEye)
            drawCircle(color = ScreenLinkColors.PrimarySolid, radius = w * 0.055f, center = rightEye)

            val beak = Path().apply {
                moveTo(w * 0.43f, h * 0.69f)
                lineTo(w * 0.57f, h * 0.69f)
                lineTo(w * 0.50f, h * 0.80f)
                close()
            }
            drawPath(beak, color = ScreenLinkColors.SurfaceFloatingHigh)
        }
    }
}

@Composable
fun AvatarBadge(
    avatarId: String,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    isLeader: Boolean = false,
    isActive: Boolean = false
) {
    val isDataUrl = remember(avatarId) {
        avatarId.startsWith("data:image/", ignoreCase = true)
    }
    val cachedBitmap = remember(avatarId, isDataUrl) {
        if (isDataUrl) avatarBitmapCache.get(avatarId) else null
    }
    val decodedBitmap by produceState<ImageBitmap?>(initialValue = cachedBitmap, avatarId, isDataUrl) {
        if (!isDataUrl) {
            value = null
            return@produceState
        }
        val hit = avatarBitmapCache.get(avatarId)
        if (hit != null) {
            value = hit
            return@produceState
        }
        val decoded = withContext(Dispatchers.IO) { decodeAvatarDataUrl(avatarId) }
        if (decoded != null) {
            avatarBitmapCache.put(avatarId, decoded)
        }
        value = decoded
    }
    val preset = remember(avatarId, isDataUrl) {
        if (isDataUrl) AVATAR_PRESETS.first()
        else AVATAR_PRESETS.firstOrNull { it.id == avatarId } ?: AVATAR_PRESETS.first()
    }
    val initial = remember(name) {
        name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "S"
    }
    val reduced = rememberReducedMotionEnabled()
    val borderColor by animateColorAsState(
        targetValue = if (isActive) ScreenLinkColors.PrimarySolid else ScreenLinkColors.Border,
        animationSpec = if (reduced) snap() else tween(165, easing = FastOutSlowInEasing),
        label = "avatarBorder"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isActive) 2.dp else 1.dp,
        animationSpec = if (reduced) snap() else tween(165, easing = FastOutSlowInEasing),
        label = "avatarBorderWidth"
    )

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(preset.colorStart), Color(preset.colorEnd))
                    )
                )
                .border(borderWidth, borderColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            val activeBitmap = if (isDataUrl) (decodedBitmap ?: cachedBitmap) else null
            if (activeBitmap != null) {
                Image(
                    bitmap = activeBitmap,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(borderWidth, borderColor, CircleShape)
                )
            } else {
                Text(
                    text = initial,
                    color = Color(0xFF0D0D0D),
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.42f).sp
                )
            }
        }
        if (isLeader) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.38f)
                    .clip(CircleShape)
                    .background(ScreenLinkColors.SurfaceSecondary)
                    .border(1.dp, ScreenLinkColors.BorderStrong, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = "Líder da sala",
                    tint = Color(0xFFF3C86F),
                    modifier = Modifier.size(size * 0.24f)
                )
            }
        }
    }
}

@Composable
fun ScreenLinkSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
    rowInteraction: MutableInteractionSource? = null
) {
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics {
            this.contentDescription = contentDescription
        }
    } else {
        Modifier
    }

    val reduced = rememberReducedMotionEnabled()
    val interactions = rowInteraction ?: remember { MutableInteractionSource() }
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier.then(semanticsModifier).glassPress(interactions, reduced),
        interactionSource = if (rowInteraction == null) interactions else null,
        colors = SwitchDefaults.colors(
            checkedThumbColor = ScreenLinkColors.PrimarySolidText,
            checkedTrackColor = ScreenLinkColors.PrimarySolid,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = ScreenLinkColors.TextSecondary,
            uncheckedTrackColor = ScreenLinkColors.SurfaceElevatedSecondary,
            uncheckedBorderColor = Color.Transparent,
            disabledCheckedThumbColor = ScreenLinkColors.PrimarySolidText.copy(alpha = 0.6f),
            disabledCheckedTrackColor = ScreenLinkColors.PrimarySolid.copy(alpha = 0.38f),
            disabledCheckedBorderColor = Color.Transparent,
            disabledUncheckedThumbColor = ScreenLinkColors.TextSecondary.copy(alpha = 0.45f),
            disabledUncheckedTrackColor = ScreenLinkColors.SurfaceElevatedSecondary.copy(alpha = 0.38f),
            disabledUncheckedBorderColor = Color.Transparent
        )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenLinkSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    step: Float = 0f,
    enabled: Boolean = true,
    contentDescription: String? = null,
    stateDescriptionText: String? = null
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val computedSteps = if (step > 0f) {
        ((span / step).roundToInt() - 1).coerceAtLeast(0)
    } else {
        0
    }
    val semanticsModifier = if (contentDescription != null || stateDescriptionText != null) {
        Modifier.semantics {
            if (contentDescription != null) {
                this.contentDescription = contentDescription
            }
            if (stateDescriptionText != null) {
                this.stateDescription = stateDescriptionText
            }
        }
    } else {
        Modifier
    }

    // The shell keeps the native range, keyboard, TalkBack and drag behavior.
    // A constant-size thumb avoids moving the ends of the track on hover or press.
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val dragged by interactions.collectIsDraggedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val reduced = rememberReducedMotionEnabled()
    val emphasis = animateFloatAsState(
        if (enabled && (dragged || pressed || hovered || focused)) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(120), label = "rangeEmphasis"
    )
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = { raw ->
            val next = if (step > 0f) {
                (valueRange.start + ((raw - valueRange.start) / step).roundToInt() * step)
                    .coerceIn(valueRange.start, valueRange.endInclusive)
            } else {
                raw.coerceIn(valueRange.start, valueRange.endInclusive)
            }
            onValueChange(next)
        },
        valueRange = valueRange,
        steps = computedSteps,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .hoverable(interactions, enabled)
            .then(semanticsModifier),
        interactionSource = interactions,
        thumb = {
            Canvas(Modifier.size(26.dp)) {
                val emphasisFraction = emphasis.value
                val radius = (7.5.dp.toPx() + 1.5.dp.toPx() * emphasisFraction)
                if (focused && enabled) {
                    drawCircle(ScreenLinkColors.FocusRing, radius = 12.dp.toPx(), style = Stroke(1.dp.toPx()))
                }
                drawCircle(
                    color = if (enabled) ScreenLinkColors.PrimarySolid else ScreenLinkColors.TextDisabled,
                    radius = radius
                )
            }
        },
        track = { state ->
            val fraction = ((state.value - valueRange.start) / span).coerceIn(0f, 1f)
            Box(
                Modifier.fillMaxWidth().height(4.dp)
                    .clip(CircleShape).background(ScreenLinkColors.ControlBorder)
            ) {
                Box(
                    Modifier.align(Alignment.CenterStart)
                        .fillMaxWidth(fraction).height(4.dp)
                        .background(if (enabled) ScreenLinkColors.TextSecondary else ScreenLinkColors.TextDisabled)
                )
            }
        }
    )
}

@Composable
fun AnimatedRoomCodePill(
    joinCode: String,
    copied: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val reduced = rememberReducedMotionEnabled()
    val bgColor by animateColorAsState(
        targetValue = when {
            copied || pressed -> ScreenLinkColors.ControlGraphiteActive
            else -> ScreenLinkColors.ControlGraphite
        },
        animationSpec = if (reduced) snap() else tween(180, easing = FastOutSlowInEasing),
        label = "codePillBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            focused -> ScreenLinkColors.FocusRing
            copied -> ScreenLinkColors.ControlBorderStrong
            else -> ScreenLinkColors.ControlBorder
        },
        animationSpec = if (reduced) snap() else tween(180, easing = FastOutSlowInEasing),
        label = "codePillBorder"
    )
    val borderWidth by animateDpAsState(
        targetValue = when {
            focused -> 2.dp
            copied -> 1.5.dp
            else -> 1.dp
        },
        animationSpec = if (reduced) snap() else tween(160, easing = FastOutSlowInEasing),
        label = "codePillBorderWidth"
    )
    val pillStateDescription = when {
        joinCode.isBlank() -> "Código indisponível"
        copied -> "Código copiado"
        else -> "Código $joinCode"
    }

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(
                enabled = joinCode.isNotBlank(),
                role = Role.Button,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {
                contentDescription = if (copied) "Código da sala copiado" else "Copiar código da sala"
                stateDescription = pillStateDescription
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier.glassPress(interactionSource, reduced)
                .heightIn(min = 38.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(bgColor)
                .border(borderWidth, borderColor, RoundedCornerShape(999.dp))
                .padding(horizontal = 13.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            AnimatedContent(
                targetState = copied,
                transitionSpec = {
                    if (reduced) EnterTransition.None togetherWith ExitTransition.None else
                    (fadeIn(tween(160)) + scaleIn(tween(180, easing = FastOutSlowInEasing), initialScale = 0.72f)) togetherWith
                        (fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.72f))
                },
                label = "copyIconSwap"
            ) { isCopied ->
                Icon(
                    imageVector = if (isCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    tint = if (isCopied) ScreenLinkColors.IconPrimary else ScreenLinkColors.IconSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }

            AnimatedContent(
                targetState = copied,
                transitionSpec = {
                    if (reduced) EnterTransition.None togetherWith ExitTransition.None else
                    (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                        slideInVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 }) togetherWith
                        (fadeOut(tween(140)) +
                            slideOutVertically(tween(140)) { -it / 2 })
                },
                label = "copyTextSwap"
            ) { isCopied ->
                if (isCopied) {
                    Text(
                        text = "Copiado",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ScreenLinkColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Sala",
                            style = MaterialTheme.typography.labelSmall,
                            color = ScreenLinkColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = joinCode.ifBlank { "••••••" },
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = ScreenLinkColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AnimatedActionPillButton(
    icon: ImageVector,
    activeIcon: ImageVector = Icons.Rounded.Check,
    label: String,
    activeLabel: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val reduced = rememberReducedMotionEnabled()
    val bgColor by animateColorAsState(
        targetValue = when {
            filled -> ScreenLinkColors.PrimarySolid
            active || pressed -> ScreenLinkColors.ControlGraphiteActive
            else -> ScreenLinkColors.ControlGraphite
        },
        animationSpec = if (reduced) snap() else tween(180, easing = FastOutSlowInEasing),
        label = "actionBtnBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            focused && filled -> ScreenLinkColors.AccentBlue
            focused -> ScreenLinkColors.FocusRing
            filled -> Color.Transparent
            active -> ScreenLinkColors.ControlBorderStrong
            else -> ScreenLinkColors.ControlBorder
        },
        animationSpec = if (reduced) snap() else tween(160, easing = FastOutSlowInEasing),
        label = "actionBtnBorder"
    )
    val borderWidth by animateDpAsState(
        targetValue = when {
            focused -> 2.dp
            filled -> 0.dp
            active -> 1.5.dp
            else -> 1.dp
        },
        animationSpec = if (reduced) snap() else tween(160, easing = FastOutSlowInEasing),
        label = "actionBtnBorderWidth"
    )
    val fgColor = if (filled) ScreenLinkColors.PrimarySolidText else ScreenLinkColors.IconPrimary

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .glassPress(interactionSource, reduced)
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .then(
                if (borderWidth > 0.dp) {
                    Modifier.border(borderWidth, borderColor, RoundedCornerShape(999.dp))
                } else {
                    Modifier
                }
            )
            .semantics(mergeDescendants = true) {
                if (active) {
                    stateDescription = activeLabel
                }
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        AnimatedContent(
            targetState = active,
            transitionSpec = {
                    if (reduced) EnterTransition.None togetherWith ExitTransition.None else
                (fadeIn(tween(150)) + scaleIn(tween(160), initialScale = 0.75f)) togetherWith
                    (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.75f))
            },
            label = "actionIconSwap"
        ) { isActive ->
            Icon(
                imageVector = if (isActive) activeIcon else icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(17.dp)
            )
        }
        Box(modifier = Modifier.width(6.dp))
        AnimatedContent(
            targetState = active,
            transitionSpec = {
                    if (reduced) EnterTransition.None togetherWith ExitTransition.None else
                (fadeIn(tween(160)) + slideInVertically(tween(160)) { it / 2 }) togetherWith
                    (fadeOut(tween(120)) + slideOutVertically(tween(120)) { -it / 2 })
            },
            label = "actionLabelSwap"
        ) { isActive ->
            Text(
                text = if (isActive) activeLabel else label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun WebRtcVideoView(
    videoTrack: VideoTrack,
    eglBaseContext: EglBase.Context,
    modifier: Modifier = Modifier,
    scaleFill: Boolean = false
) {
    val context = LocalContext.current
    val renderer = remember(context) {
        SurfaceViewRenderer(context).apply {
            init(eglBaseContext, null)
            setEnableHardwareScaler(true)
            setMirror(false)
            setScalingType(
                if (scaleFill) RendererCommon.ScalingType.SCALE_ASPECT_FILL
                else RendererCommon.ScalingType.SCALE_ASPECT_FIT
            )
        }
    }

    DisposableEffect(renderer, videoTrack) {
        runCatching { videoTrack.addSink(renderer) }
        onDispose {
            runCatching { videoTrack.removeSink(renderer) }
            runCatching { renderer.clearImage() }
        }
    }

    DisposableEffect(renderer) {
        onDispose {
            runCatching { renderer.release() }
        }
    }

    AndroidView(
        factory = { renderer },
        update = { view ->
            view.setScalingType(
                if (scaleFill) RendererCommon.ScalingType.SCALE_ASPECT_FILL
                else RendererCommon.ScalingType.SCALE_ASPECT_FIT
            )
        },
        modifier = modifier
    )
}

@Composable
fun <T> SegmentedOptionRow(
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    itemRole: Role = Role.RadioButton
) {
    val reduced = rememberReducedMotionEnabled()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(14.dp))
            .background(ScreenLinkColors.SurfaceAmoled)
            .border(1.dp, ScreenLinkColors.HairlineSubtle, RoundedCornerShape(14.dp))
            .padding(3.dp)
            .glassSelection(options.indexOfFirst { it.first == selected }, options.size, reduced),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for ((value, label) in options) {
            val isSelected = value == selected
            val interactionSource = remember(value) { MutableInteractionSource() }
            val focused by interactionSource.collectIsFocusedAsState()
            val textColor by animateColorAsState(
                targetValue = when {
                    !enabled -> ScreenLinkColors.TextDisabled
                    isSelected -> ScreenLinkColors.TextPrimary
                    else -> ScreenLinkColors.TextSecondary
                },
                animationSpec = if (reduced) snap() else tween(160, easing = FastOutSlowInEasing),
                label = "segText"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .selectable(
                        selected = isSelected,
                        enabled = enabled,
                        role = itemRole,
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        onClick = { onSelect(value) }
                    )
                    .then(if (focused) Modifier.border(2.dp, ScreenLinkColors.FocusRing, RoundedCornerShape(11.dp)) else Modifier)
                    .glassPress(interactionSource, reduced)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
