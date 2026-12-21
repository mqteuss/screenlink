package app.screenlink.android.ui.motion

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import app.screenlink.android.ui.theme.ScreenLinkColors
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate

internal val LocalScreenBackEnabled = staticCompositionLocalOf { true }

internal object ScreenLinkBackSlide {
    private const val MaxPreviewOffset = 0.22f

    fun previewOffset(start: Float, rawProgress: Float, fromRight: Boolean): Float {
        val progress = if (rawProgress.isFinite()) rawProgress.coerceIn(0f, 1f) else 0f
        val goal = if (fromRight) -MaxPreviewOffset else MaxPreviewOffset
        return start + (goal - start) * progress
    }

    fun settleDurationMs(from: Float, to: Float): Int =
        if (to == 0f) (90 + 120f * abs(from)).roundToInt().coerceAtMost(170)
        else (160 + 70f * abs(from - to)).roundToInt().coerceAtMost(250)
}

private enum class BackPhase { Dragging, Returning, Finishing, Navigated }

private data class BackSlide<S>(
    val token: Any,
    val source: S,
    val target: S,
    val identity: Any?,
    val fromRight: Boolean,
    val phase: BackPhase
)

private class BackPaneOffset {
    // Read in draw/layer lambdas, never from the host's composition. One value per frame.
    var fraction by mutableFloatStateOf(0f)
}

/**
 * The real previous page stays mounted but inert, behind the single opaque foreground page.
 * Gesture progress only modifies its layer position; no per-event composition, crossfade,
 * retargeted Compose transition, or navigation while any of the outgoing page is visible.
 */
@Composable
internal fun <S : Any> ScreenLinkBackTransition(
    destination: S,
    backDestination: S?,
    routeIdentity: Any? = null,
    keepBackDestinationWarm: Boolean = true,
    reducedMotion: Boolean,
    isBack: (from: S, to: S) -> Boolean,
    onBack: (source: S, target: S) -> Boolean,
    onSettled: (S) -> Unit = {},
    content: @Composable (S) -> Unit
) {
    val savedScreens = rememberSaveableStateHolder()
    val latestDestination by rememberUpdatedState(destination)
    val latestRouteIdentity by rememberUpdatedState(routeIdentity)
    val latestBackDestination by rememberUpdatedState(backDestination)
    val latestOnBack by rememberUpdatedState(onBack)
    val latestOnSettled by rememberUpdatedState(onSettled)
    var settledDestination by remember { mutableStateOf(destination) }
    var slide by remember { mutableStateOf<BackSlide<S>?>(null) }
    val offset = remember { BackPaneOffset() }
    val regularSlide = remember(settledDestination, destination) { Animatable(0f) }
    val regularBack = settledDestination != destination && isBack(settledDestination, destination)

    fun matchesRoute(candidate: BackSlide<S>): Boolean =
        latestDestination == candidate.source && latestBackDestination == candidate.target &&
            latestRouteIdentity == candidate.identity

    PredictiveBackHandler(enabled = backDestination != null) { events ->
        val target = backDestination
        val motionReduced = reducedMotion || isCoroutineMotionReduced()
        val current = slide
        val canStart = target != null &&
            current?.phase != BackPhase.Finishing && current?.phase != BackPhase.Navigated
        var gesture = target?.takeIf { canStart }?.let {
            BackSlide(Any(), destination, it, routeIdentity, fromRight = false, phase = BackPhase.Dragging)
        }
        val initialOffset = when {
            current != null && matchesRoute(current) -> offset.fraction
            settledDestination != destination && !regularBack && !motionReduced -> 1f - regularSlide.value
            else -> 0f
        }

        try {
            events.conflate().collect { event ->
                val candidate = gesture ?: return@collect
                if (!matchesRoute(candidate)) return@collect
                if (!motionReduced) {
                    if (slide?.token !== candidate.token) {
                        gesture = candidate.copy(fromRight = event.swipeEdge == BackEventCompat.EDGE_RIGHT)
                        slide = gesture
                    }
                    offset.fraction = ScreenLinkBackSlide.previewOffset(
                        initialOffset, event.progress, fromRight = gesture?.fromRight == true
                    )
                }
            }
            val candidate = gesture
            if (candidate != null && matchesRoute(candidate)) {
                if (motionReduced) {
                    latestOnBack(candidate.source, candidate.target)
                } else {
                    if (slide?.token !== candidate.token) offset.fraction = initialOffset
                    // No samples (the physical Back button, keyboard, or TalkBack) still use the
                    // same opaque outgoing path, with starting offset zero when already at rest.
                    slide = candidate.copy(phase = BackPhase.Finishing)
                }
            } else if (slide?.token === candidate?.token && candidate != null) {
                slide = null
                offset.fraction = 0f
            }
        } catch (cancelled: CancellationException) {
            val candidate = gesture
            if (candidate != null && slide?.token === candidate.token && slide?.phase == BackPhase.Dragging) {
                slide = candidate.copy(phase = BackPhase.Returning)
            }
            throw cancelled
        }
    }

    LaunchedEffect(destination, backDestination, routeIdentity, reducedMotion) {
        val pending = slide
        if (pending != null) {
            if (pending.phase == BackPhase.Navigated && destination == pending.target) {
                settledDestination = destination
                slide = null
                offset.fraction = 0f
                latestOnSettled(destination)
                return@LaunchedEffect
            }
            if (matchesRoute(pending)) return@LaunchedEffect
            // An account/room/DM route change wins over an old gesture.
            slide = null
            offset.fraction = 0f
            settledDestination = destination
            latestOnSettled(destination)
            return@LaunchedEffect
        }
        if (settledDestination != destination && !reducedMotion && !isCoroutineMotionReduced()) {
            regularSlide.animateTo(1f, tween(210, easing = FastOutSlowInEasing))
            if (slide != null) return@LaunchedEffect
        }
        settledDestination = destination
        latestOnSettled(destination)
    }

    val panel = slide
    LaunchedEffect(panel, reducedMotion) {
        if (panel == null || panel.phase == BackPhase.Dragging) return@LaunchedEffect
        if (panel.phase == BackPhase.Navigated) {
            // Keep the rendered route until the state change is observed. If a callback
            // fails to publish it, restore the source rather than blocking input forever.
            delay(350)
            if (slide === panel && matchesRoute(panel)) slide = panel.copy(phase = BackPhase.Returning)
            return@LaunchedEffect
        }
        val shouldNavigate = panel.phase == BackPhase.Finishing
        val targetOffset = if (!shouldNavigate) 0f else if (panel.fromRight) -1f else 1f
        if (reducedMotion || isCoroutineMotionReduced()) {
            offset.fraction = targetOffset
        } else {
            val fromOffset = offset.fraction
            Animatable(fromOffset).animateTo(
                targetOffset,
                tween(ScreenLinkBackSlide.settleDurationMs(fromOffset, targetOffset), easing = FastOutSlowInEasing)
            ) {
                if (slide?.token === panel.token && slide?.phase == panel.phase) offset.fraction = value
            }
        }
        if (slide?.token !== panel.token) return@LaunchedEffect
        if (shouldNavigate && matchesRoute(panel)) {
            slide = panel.copy(phase = BackPhase.Navigated)
            if (latestOnBack(panel.source, panel.target)) return@LaunchedEffect
            // The view model rejected a stale request. Reveal the source again, without a jump.
            slide = panel.copy(phase = BackPhase.Returning)
            return@LaunchedEffect
        }
        settledDestination = latestDestination
        slide = null
        offset.fraction = 0f
        latestOnSettled(latestDestination)
    }

    val regular = panel == null && settledDestination != destination && !reducedMotion
    val orderedPanes = when {
        panel != null -> listOf(panel.target, panel.source)
        regular && regularBack -> listOf(destination, settledDestination)
        regular -> listOf(settledDestination, destination)
        else -> listOfNotNull(backDestination.takeIf { keepBackDestinationWarm }, destination)
    }.distinct()

    Box(Modifier.fillMaxSize().clipToBounds()) {
        orderedPanes.forEach { rendered ->
            key(rendered) {
                val active = rendered == destination
                val acceptsActions = active && panel == null && !regular
                val warm = !regular && panel == null && !active
                val outgoing = panel?.source == rendered || (regular && regularBack && !active)
                val incoming = regular && !regularBack && active
                val shadeUnderlay = panel?.target == rendered
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer {
                            // Recede the visible target slightly as the real outgoing page
                            // follows the finger. No blur or alpha compositing of that page.
                            val depth = if (shadeUnderlay) GlassNavMotion.underlayRecede(offset.fraction) else 1f
                            scaleX = depth
                            scaleY = depth
                            alpha = if (warm) 0f else 1f
                            translationX = size.width * when {
                                panel != null && outgoing -> offset.fraction
                                regular && outgoing -> regularSlide.value
                                incoming -> 1f - regularSlide.value
                                else -> 0f
                            }
                        }
                        .background(ScreenLinkColors.SurfaceTertiary)
                        .then(if (shadeUnderlay) Modifier.drawWithContent {
                            drawContent()
                            drawRect(Color.Black, alpha = 0.15f * (1f - abs(offset.fraction).coerceAtMost(1f)))
                        } else Modifier)
                        .then(
                            if (acceptsActions) Modifier else Modifier
                                .onPreviewKeyEvent { true }
                                .clearAndSetSemantics { hideFromAccessibility() }
                                .focusProperties { onEnter = { cancelFocusChange() } }
                                .focusGroup()
                        )
                ) {
                    CompositionLocalProvider(LocalScreenBackEnabled provides acceptsActions) {
                        savedScreens.SaveableStateProvider(rendered.toString()) { content(rendered) }
                        if (!active) BackPaneInputShield()
                    }
                }
            }
        }
        if (panel != null || regular) BackPaneInputShield()
    }
}

@Composable
private fun BackPaneInputShield() {
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    })
}
