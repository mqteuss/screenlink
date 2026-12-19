package app.screenlink.android.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
    val borderColor by animateColorAsState(
        targetValue = if (isActive) ScreenLinkColors.PrimarySolid else ScreenLinkColors.Border,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "avatarBorder"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isActive) 2.dp else 1.dp,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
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
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) ScreenLinkColors.PrimarySolid else ScreenLinkColors.SurfaceElevatedSecondary,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "switchTrack"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) ScreenLinkColors.PrimarySolidText else ScreenLinkColors.TextSecondary,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "switchThumb"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 18.dp else 0.dp,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "switchOffset"
    )

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .width(42.dp)
            .height(24.dp)
            .clip(CircleShape)
            .background(trackColor)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(18.dp)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@Composable
fun ScreenLinkSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    step: Float = 0f,
    enabled: Boolean = true
) {
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val normalized = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    var dragging by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val thumbScale by animateFloatAsState(
        targetValue = if (dragging) 1.22f else 1f,
        animationSpec = tween(140, easing = FastOutSlowInEasing),
        label = "sliderThumbScale"
    )

    fun updateFromPx(xPx: Float) {
        val ratio = (xPx / trackWidthPx).coerceIn(0f, 1f)
        val raw = valueRange.start + ratio * span
        val next = if (step > 0f) {
            (valueRange.start + ((raw - valueRange.start) / step).roundToInt() * step)
                .coerceIn(valueRange.start, valueRange.endInclusive)
        } else {
            raw.coerceIn(valueRange.start, valueRange.endInclusive)
        }
        currentOnValueChange(next)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(30.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .pointerInput(enabled, valueRange, step) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    trackWidthPx = size.width.toFloat().coerceAtLeast(1f)
                    updateFromPx(offset.x)
                }
            }
            .pointerInput(enabled, valueRange, step) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        trackWidthPx = size.width.toFloat().coerceAtLeast(1f)
                        updateFromPx(offset.x)
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        trackWidthPx = size.width.toFloat().coerceAtLeast(1f)
                        updateFromPx(change.position.x)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val thumbBaseRadius = 7.dp.toPx()
            val pad = thumbBaseRadius + 2.dp.toPx()
            val usableWidth = (size.width - pad * 2f).coerceAtLeast(1f)
            val centerY = size.height / 2f
            val trackHeight = 4.dp.toPx()
            val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

            drawRoundRect(
                color = ScreenLinkColors.SurfaceElevatedSecondary,
                topLeft = Offset(pad, centerY - trackHeight / 2f),
                size = Size(usableWidth, trackHeight),
                cornerRadius = corner
            )

            val activeWidth = usableWidth * normalized
            if (activeWidth > 0.5f) {
                drawRoundRect(
                    color = ScreenLinkColors.PrimarySolid,
                    topLeft = Offset(pad, centerY - trackHeight / 2f),
                    size = Size(activeWidth, trackHeight),
                    cornerRadius = corner
                )
            }

            val thumbX = pad + activeWidth
            val radius = thumbBaseRadius * thumbScale
            if (dragging) {
                drawCircle(
                    color = Color(0x28FFFFFF),
                    radius = radius + 5.dp.toPx(),
                    center = Offset(thumbX, centerY)
                )
            }
            drawCircle(
                color = ScreenLinkColors.PrimarySolid,
                radius = radius,
                center = Offset(thumbX, centerY)
            )
        }
    }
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
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(120, easing = FastOutSlowInEasing),
        label = "codePillScale"
    )
    val bgColor by animateColorAsState(
        targetValue = if (copied) Color(0x24FFFFFF) else ScreenLinkColors.SurfaceElevated,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "codePillBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (copied) ScreenLinkColors.BorderStrong else ScreenLinkColors.Border,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "codePillBorder"
    )

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(999.dp))
            .clickable(
                enabled = joinCode.isNotBlank(),
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        AnimatedContent(
            targetState = copied,
            transitionSpec = {
                (fadeIn(tween(160)) + scaleIn(tween(180, easing = FastOutSlowInEasing), initialScale = 0.72f)) togetherWith
                    (fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.72f))
            },
            label = "copyIconSwap"
        ) { isCopied ->
            Icon(
                imageVector = if (isCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                contentDescription = if (isCopied) "Código copiado" else "Copiar código",
                tint = if (isCopied) ScreenLinkColors.PrimarySolid else ScreenLinkColors.TextSecondary,
                modifier = Modifier.size(14.dp)
            )
        }

        AnimatedContent(
            targetState = copied,
            transitionSpec = {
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
                    fontWeight = FontWeight.Medium,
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
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(120, easing = FastOutSlowInEasing),
        label = "actionBtnScale"
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            filled -> ScreenLinkColors.PrimarySolid
            active -> ScreenLinkColors.SurfaceElevatedSecondary
            else -> ScreenLinkColors.SurfaceSecondary
        },
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "actionBtnBg"
    )
    val fgColor = if (filled) ScreenLinkColors.PrimarySolidText else ScreenLinkColors.TextPrimary

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(
                1.dp,
                if (filled) Color.Transparent else if (active) ScreenLinkColors.BorderStrong else ScreenLinkColors.Border,
                RoundedCornerShape(12.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        AnimatedContent(
            targetState = active,
            transitionSpec = {
                (fadeIn(tween(150)) + scaleIn(tween(160), initialScale = 0.75f)) togetherWith
                    (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.75f))
            },
            label = "actionIconSwap"
        ) { isActive ->
            Icon(
                imageVector = if (isActive) activeIcon else icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(16.dp)
            )
        }
        Box(modifier = Modifier.width(6.dp))
        AnimatedContent(
            targetState = active,
            transitionSpec = {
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
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(12.dp))
            .background(ScreenLinkColors.SurfaceTertiary)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for ((value, label) in options) {
            val isSelected = value == selected
            val itemBg by animateColorAsState(
                targetValue = if (isSelected) ScreenLinkColors.SurfaceElevated else Color.Transparent,
                animationSpec = tween(160, easing = FastOutSlowInEasing),
                label = "segBg"
            )
            val textColor by animateColorAsState(
                targetValue = when {
                    !enabled -> ScreenLinkColors.TextDisabled
                    isSelected -> ScreenLinkColors.TextPrimary
                    else -> ScreenLinkColors.TextSecondary
                },
                animationSpec = tween(160, easing = FastOutSlowInEasing),
                label = "segText"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(itemBg)
                    .clickable(enabled = enabled) { onSelect(value) }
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
