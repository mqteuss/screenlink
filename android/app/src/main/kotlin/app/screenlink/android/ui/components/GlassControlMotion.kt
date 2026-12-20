package app.screenlink.android.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors
import kotlin.math.abs
import kotlin.math.min

// Physical pixels, including window origin. The thumbnail can belong to a nested dialog.
internal data class MediaMotionBounds(val x: Float, val y: Float, val w: Float, val h: Float) {
    val valid: Boolean get() = x.isFinite() && y.isFinite() && w > 0f && h > 0f
}

internal fun LayoutCoordinates.glassScreenBounds(): MediaMotionBounds? {
    if (!isAttached) return null
    val origin = localToScreen(Offset.Zero)
    return MediaMotionBounds(origin.x, origin.y, size.width.toFloat(), size.height.toFloat()).takeIf { it.valid }
}

internal fun fittedMediaBounds(view: MediaMotionBounds?, width: Int, height: Int): MediaMotionBounds? {
    if (view?.valid != true || width <= 0 || height <= 0) return null
    val factor = min(view.w / width, view.h / height)
    val w = width * factor
    val h = height * factor
    return MediaMotionBounds(view.x + (view.w - w) / 2f, view.y + (view.h - h) / 2f, w, h)
}

internal data class MediaMotionPose(val scale: Float, val dx: Float, val dy: Float)
internal fun mediaMotionPose(from: MediaMotionBounds?, to: MediaMotionBounds?, progress: Float): MediaMotionPose {
    if (from?.valid != true || to?.valid != true) return MediaMotionPose(1f, 0f, 0f)
    val left = 1f - progress.coerceIn(0f, 1f)
    val sourceScale = min(from.w / to.w, from.h / to.h).coerceIn(0.02f, 1f)
    return MediaMotionPose(1f - (1f - sourceScale) * left,
        (from.x + from.w / 2f - to.x - to.w / 2f) * left,
        (from.y + from.h / 2f - to.y - to.h / 2f) * left)
}

// Apply after the real clickable/semantics boundary; its touch target never shrinks.
@Composable
internal fun Modifier.glassPress(source: InteractionSource, reduced: Boolean): Modifier {
    val pressed by source.collectIsPressedAsState()
    val depth = animateFloatAsState(if (pressed && !reduced) 1f else 0f,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.88f, stiffness = 720f),
        label = "glassPressDepth")
    return graphicsLayer {
        val d = if (reduced) 0f else depth.value.coerceIn(0f, 1f)
        scaleX = 1f - 0.023f * d
        scaleY = 1f - 0.051f * d
    }
}

internal data class SegmentBounds(val left: Float, val width: Float)
internal fun segmentBounds(width: Float, gap: Float, index: Float, count: Int, rtl: Boolean): SegmentBounds {
    if (count <= 0 || width <= 0f) return SegmentBounds(0f, 0f)
    val w = ((width - gap * (count - 1)) / count).coerceAtLeast(0f)
    val logical = index.coerceIn(0f, (count - 1).toFloat())
    return SegmentBounds((if (rtl) count - 1f - logical else logical) * (w + gap), w)
}

@Composable
internal fun Modifier.glassSelection(index: Int, count: Int, reduced: Boolean): Modifier {
    val cursor = animateFloatAsState(index.coerceAtLeast(0).toFloat(),
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.92f, stiffness = 540f),
        label = "sharedSelectionCursor")
    return drawBehind {
        if (index !in 0 until count) return@drawBehind
        val at = if (reduced) index.toFloat() else cursor.value
        val b = segmentBounds(size.width, 3.dp.toPx(), at, count, layoutDirection == LayoutDirection.Rtl)
        if (b.width <= 1f || size.height <= 1f) return@drawBehind
        val stroke = 1.dp.toPx()
        val squeeze = if (reduced) 0f else min(abs(index - at), 1f) * 1.3.dp.toPx()
        val radius = CornerRadius(11.dp.toPx())
        val origin = Offset(b.left + stroke / 2f, squeeze + stroke / 2f)
        val dims = Size((b.width - stroke).coerceAtLeast(0f), (size.height - squeeze * 2f - stroke).coerceAtLeast(0f))
        drawRoundRect(ScreenLinkColors.ControlGraphite, origin, dims, radius)
        drawRoundRect(ScreenLinkColors.ControlBorder, origin, dims, radius, style = Stroke(stroke))
    }
}

internal fun glassMaterializeIn(reduced: Boolean): EnterTransition =
    if (reduced) EnterTransition.None else fadeIn(tween(105)) +
        scaleIn(tween(185, easing = FastOutSlowInEasing), initialScale = 0.935f)
internal fun glassMaterializeOut(reduced: Boolean): ExitTransition =
    if (reduced) ExitTransition.None else fadeOut(tween(95)) + scaleOut(tween(115), targetScale = 0.96f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GlassSheetHandle() {
    val reduced = rememberReducedMotionEnabled()
    val entrance = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) entrance.snapTo(1f)
        else entrance.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 550f))
    }
    // Drag, dismiss, window insets and semantics still belong to the Material sheet.
    BottomSheetDefaults.DragHandle(modifier = Modifier.graphicsLayer {
        val p = if (reduced) 1f else entrance.value.coerceIn(0f, 1f)
        scaleX = 0.68f + 0.32f * p
        scaleY = 1.18f - 0.18f * p
    }, color = ScreenLinkColors.TextSecondary)
}

// Materialize only a small glyph, while the parent owns the clickable and state description.
@Composable
internal fun <T> GlassGlyph(
    value: T,
    reduced: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    if (reduced) {
        Box(modifier) { content(value) }
    } else {
        AnimatedContent(
            targetState = value,
            modifier = modifier,
            transitionSpec = {
                ContentTransform(glassMaterializeIn(false), ExitTransition.None, sizeTransform = null)
            },
            label = "glassGlyph"
        ) { state -> content(state) }
    }
}

// For bounded dialogs/sheets that have no source shape to morph from. No crossfade of
// entire scroll trees and no delayed focus: the system owns window/semantic lifecycle.
@Composable
internal fun Modifier.glassPanelArrival(reduced: Boolean): Modifier {
    val arrival = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) arrival.snapTo(1f)
        else arrival.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 570f))
    }
    if (reduced) return this
    return graphicsLayer {
        val p = arrival.value.coerceIn(0f, 1f)
        scaleX = 0.976f + 0.024f * p
        scaleY = scaleX
        translationY = (1f - p) * 7.dp.toPx()
    }
}

@Composable
internal fun GlassPendingGlyph(
    color: androidx.compose.ui.graphics.Color,
    reduced: Boolean,
    modifier: Modifier = Modifier
) {
    if (reduced) Icon(Icons.Rounded.Schedule, contentDescription = null, tint = color, modifier = modifier)
    else CircularProgressIndicator(modifier = modifier, strokeWidth = 2.dp, color = color)
}
