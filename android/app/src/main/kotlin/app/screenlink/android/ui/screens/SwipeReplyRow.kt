package app.screenlink.android.ui.screens

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.screenlink.android.ui.theme.ScreenLinkColors as C
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

@Composable
internal fun SwipeReplyRow(
    modifier: Modifier,
    horizontalAlignment: Alignment.Horizontal,
    enabled: Boolean,
    reduced: Boolean,
    onReply: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val reply by rememberUpdatedState(onReply)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var settle by remember { mutableStateOf<Job?>(null) }
    var distance by remember { mutableFloatStateOf(0f) }
    val visible by remember { derivedStateOf { distance != 0f } }
    val armed by remember { derivedStateOf { abs(distance) >= 1f } }
    val right by remember { derivedStateOf { distance > 0f } }

    // Keep hit testing stationary while the bubble and its reactions move together.
    Box(modifier.fillMaxWidth().wrapContentWidth(horizontalAlignment)
        .pointerInput(enabled, reduced) {
            if (!enabled) return@pointerInput
            val threshold = 56.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var dragging = false
                var vibrated = false
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed) break
                        val delta = change.position - down.position
                        if (!dragging) {
                            if (!change.pressed || change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) break
                            if (delta.getDistance() <= viewConfiguration.touchSlop) continue
                            // Leave vertical and ambiguous movement to the conversation list.
                            if (abs(delta.x) <= abs(delta.y) * 1.25f) break
                            settle?.cancel()
                            dragging = true
                        }
                        change.consume()
                        distance = delta.x / threshold
                        if (abs(distance) >= 1f && !vibrated) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            vibrated = true
                        }
                        if (!change.pressed) {
                            if (abs(distance) >= 1f) reply()
                            break
                        }
                    }
                } finally {
                    if (dragging) {
                        if (reduced) distance = 0f
                        else settle = scope.launch {
                            animate(distance.coerceIn(-1.5f, 1.5f), 0f,
                                animationSpec = spring(dampingRatio = .9f, stiffness = 540f)
                            ) { value, _ -> distance = value }
                            distance = 0f
                        }
                    }
                }
            }
        }) {
        if (visible) {
            Box(Modifier.matchParentSize(),
                contentAlignment = if (right) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight) {
                Box(Modifier.size(32.dp).graphicsLayer {
                    val progress = abs(distance).coerceAtMost(1f)
                    alpha = progress
                    scaleX = if (reduced) 1f else .68f + .32f * progress
                    scaleY = scaleX
                    translationX = sign(distance) * 6.dp.toPx()
                }.background(if (armed) C.PrimarySolid else C.ControlGraphite, CircleShape)
                    .border(Dp.Hairline, C.ControlBorderStrong, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.Reply, null, modifier = Modifier.size(18.dp),
                        tint = if (armed) C.PrimarySolidText else C.IconPrimary)
                }
            }
        }
        Column(modifier = if (!visible) Modifier else Modifier.graphicsLayer {
            val progress = abs(distance)
            val travel = minOf(progress, 1f) + (progress - 1f).coerceIn(0f, .5f) * .32f
            translationX = sign(distance) * travel * minOf(56.dp.toPx(), size.width * .74f)
        }, horizontalAlignment = horizontalAlignment, content = content)
    }
}
