package app.screenlink.android.ui.motion

import kotlin.math.pow

/**
 * Pure, testable motion policies for Lote 3 (iOS-26-inspired direct manipulation
 * and well-damped transitions on matte AMOLED, zero Liquid Glass).
 */
object PredictiveBackMotionPolicy {
    const val EDGE_LEFT: Int = 0
    const val EDGE_RIGHT: Int = 1

    data class Transform(
        val translationFractionX: Float,
        val scale: Float,
        val scrimAlpha: Float,
        val underLayerOffsetFractionX: Float
    )

    fun computeTransform(
        progress: Float,
        swipeEdge: Int,
        reducedMotion: Boolean
    ): Transform {
        val clamped = progress.coerceIn(0f, 1f)
        if (reducedMotion || clamped == 0f) {
            return Transform(
                translationFractionX = 0f,
                scale = 1f,
                scrimAlpha = 0f,
                underLayerOffsetFractionX = 0f
            )
        }
        val direction = if (swipeEdge == EDGE_RIGHT) -1f else 1f
        val eased = 1f - (1f - clamped).toDouble().pow(1.45).toFloat()
        return Transform(
            translationFractionX = direction * eased * 0.28f,
            scale = 1f - eased * 0.045f,
            scrimAlpha = (1f - eased) * 0.34f,
            underLayerOffsetFractionX = -direction * (1f - eased) * 0.06f
        )
    }
}

/**
 * Tracks a single reversible Predictive Back gesture so cancellation preserves
 * screen/draft/focus without navigating and completion triggers navigation
 * at most once.
 */
class PredictiveBackSessionController {
    var inProgress: Boolean = false
        private set
    var progress: Float = 0f
        private set
    var swipeEdge: Int = PredictiveBackMotionPolicy.EDGE_LEFT
        private set
    private var committedInCurrentGesture: Boolean = false

    fun onStart(edge: Int = PredictiveBackMotionPolicy.EDGE_LEFT) {
        inProgress = true
        progress = 0f
        swipeEdge = edge
        committedInCurrentGesture = false
    }

    fun onProgress(rawProgress: Float, edge: Int = swipeEdge) {
        if (!inProgress) {
            inProgress = true
            committedInCurrentGesture = false
        }
        progress = rawProgress.coerceIn(0f, 1f)
        swipeEdge = edge
    }

    fun onCancel() {
        inProgress = false
        progress = 0f
        committedInCurrentGesture = false
    }

    fun onCommit(onNavigateOnce: () -> Unit): Boolean {
        if (committedInCurrentGesture) return false
        committedInCurrentGesture = true
        inProgress = false
        progress = 0f
        onNavigateOnce()
        return true
    }
}

/**
 * Unified single-state transform for the chat info / overflow panel anchored
 * to its trigger corner, ensuring interruptible reversal without flash and
 * zero zoom/pulse under reduced motion.
 */
object ChatPanelMotionPolicy {
    data class VisualState(
        val scrimAlpha: Float,
        val cardAlpha: Float,
        val scale: Float,
        val translationYDp: Float,
        val visibleInTree: Boolean
    )

    fun computeVisualState(
        progress: Float,
        targetVisible: Boolean,
        reducedMotion: Boolean
    ): VisualState {
        val clamped = progress.coerceIn(0f, 1f)
        val inTree = targetVisible || clamped > 0.001f
        if (!inTree) {
            return VisualState(
                scrimAlpha = 0f,
                cardAlpha = 0f,
                scale = 1f,
                translationYDp = 0f,
                visibleInTree = false
            )
        }
        return if (reducedMotion) {
            VisualState(
                scrimAlpha = 0.34f * clamped,
                cardAlpha = clamped,
                scale = 1f,
                translationYDp = 0f,
                visibleInTree = true
            )
        } else {
            VisualState(
                scrimAlpha = 0.34f * clamped,
                cardAlpha = clamped,
                scale = 0.92f + 0.08f * clamped,
                translationYDp = -8f * (1f - clamped),
                visibleInTree = true
            )
        }
    }
}

/**
 * Fixed-capacity ring buffer & reduced-motion policy for the voice recorder
 * waveform so samples update in the draw phase without triggering Compose
 * measure/layout passes on the surrounding chat screen.
 */
object VoiceWaveformPolicy {
    const val BAR_COUNT: Int = 12
    const val MIN_LEVEL: Float = 0.15f
    const val MAX_LEVEL: Float = 1.0f
    const val REDUCED_MOTION_LEVEL: Float = 0.42f

    fun normalizeAmplitude(rawAmplitude: Int): Float =
        (rawAmplitude.toFloat() / 16_000f).coerceIn(MIN_LEVEL, MAX_LEVEL)

    fun resolveBarLevels(samples: FloatArray, reducedMotion: Boolean): FloatArray {
        val out = FloatArray(BAR_COUNT)
        if (reducedMotion) {
            out.fill(REDUCED_MOTION_LEVEL)
            return out
        }
        val count = minOf(samples.size, BAR_COUNT)
        val offset = BAR_COUNT - count
        for (i in 0 until offset) {
            out[i] = MIN_LEVEL
        }
        for (i in 0 until count) {
            out[offset + i] = samples[i].coerceIn(MIN_LEVEL, MAX_LEVEL)
        }
        return out
    }

    fun resolveIndicatorDotAlpha(animatedAlpha: Float, reducedMotion: Boolean): Float =
        if (reducedMotion) 1f else animatedAlpha.coerceIn(0.25f, 1f)
}
