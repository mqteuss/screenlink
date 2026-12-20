package app.screenlink.android

import app.screenlink.android.ui.motion.ChatPanelMotionPolicy
import app.screenlink.android.ui.motion.PredictiveBackMotionPolicy
import app.screenlink.android.ui.motion.PredictiveBackSessionController
import app.screenlink.android.ui.motion.VoiceWaveformBuffer
import app.screenlink.android.ui.motion.VoiceWaveformPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionPrototypePolicyTest {

    @Test
    fun predictiveBackCancelPreservesStateWithoutNavigating() {
        val controller = PredictiveBackSessionController()
        var navigations = 0

        controller.onStart(PredictiveBackMotionPolicy.EDGE_LEFT)
        controller.onProgress(0.45f, PredictiveBackMotionPolicy.EDGE_LEFT)
        assertTrue(controller.inProgress)
        assertEquals(0.45f, controller.progress, 0.0001f)

        controller.onCancel()

        assertFalse(controller.inProgress)
        assertEquals(0f, controller.progress, 0.0001f)
        assertEquals(0, navigations)
    }

    @Test
    fun predictiveBackCommitNavigatesExactlyOncePerGesture() {
        val controller = PredictiveBackSessionController()
        var navigations = 0

        controller.onStart(PredictiveBackMotionPolicy.EDGE_RIGHT)
        controller.onProgress(0.8f, PredictiveBackMotionPolicy.EDGE_RIGHT)

        assertTrue(controller.onCommit { navigations += 1 })
        assertFalse(controller.onCommit { navigations += 1 }) // duplicate commit blocked
        assertFalse(controller.inProgress)
        assertEquals(0f, controller.progress, 0.0001f)
        assertEquals(1, navigations)

        // Fresh gesture can commit normally
        controller.onStart(PredictiveBackMotionPolicy.EDGE_LEFT)
        controller.onProgress(1.0f, PredictiveBackMotionPolicy.EDGE_LEFT)
        assertTrue(controller.onCommit { navigations += 1 })
        assertEquals(2, navigations)
    }

    @Test
    fun predictiveBackTransformFollowsEdgeAndDisablesDisplacementUnderReducedMotion() {
        val left = PredictiveBackMotionPolicy.computeTransform(
            progress = 0.5f,
            swipeEdge = PredictiveBackMotionPolicy.EDGE_LEFT,
            reducedMotion = false
        )
        assertTrue(left.translationFractionX > 0f)
        assertTrue(left.scale < 1f && left.scale > 0.94f)
        assertTrue(left.scrimAlpha > 0f)

        val right = PredictiveBackMotionPolicy.computeTransform(
            progress = 0.5f,
            swipeEdge = PredictiveBackMotionPolicy.EDGE_RIGHT,
            reducedMotion = false
        )
        assertTrue(right.translationFractionX < 0f)

        val reduced = PredictiveBackMotionPolicy.computeTransform(
            progress = 0.5f,
            swipeEdge = PredictiveBackMotionPolicy.EDGE_LEFT,
            reducedMotion = true
        )
        assertEquals(0f, reduced.translationFractionX, 0.0001f)
        assertEquals(1f, reduced.scale, 0.0001f)
        assertEquals(0f, reduced.scrimAlpha, 0.0001f)
        assertEquals(0f, reduced.underLayerOffsetFractionX, 0.0001f)
    }

    @Test
    fun chatPanelUsesSingleStateAndZeroZoomUnderReducedMotion() {
        val closed = ChatPanelMotionPolicy.computeVisualState(
            progress = 0f,
            targetVisible = false,
            reducedMotion = false
        )
        assertFalse(closed.visibleInTree)

        // Mid-flight interruption (closing back from 0.6f) keeps single state in tree cleanly
        val midFlight = ChatPanelMotionPolicy.computeVisualState(
            progress = 0.6f,
            targetVisible = false,
            reducedMotion = false
        )
        assertTrue(midFlight.visibleInTree)
        assertTrue(midFlight.scale < 1f && midFlight.scale > 0.92f)
        assertTrue(midFlight.scrimAlpha > 0f)

        // Reduced motion never zooms or translates vertically
        val reducedMid = ChatPanelMotionPolicy.computeVisualState(
            progress = 0.5f,
            targetVisible = true,
            reducedMotion = true
        )
        assertTrue(reducedMid.visibleInTree)
        assertEquals(1f, reducedMid.scale, 0.0001f)
        assertEquals(0f, reducedMid.translationYDp, 0.0001f)
        assertEquals(0.5f, reducedMid.cardAlpha, 0.0001f)
    }

    @Test
    fun voiceWaveformBufferMaintainsFixedCapacityAndRespectsReducedMotion() {
        val buffer = VoiceWaveformBuffer()
        assertEquals(VoiceWaveformPolicy.BAR_COUNT, buffer.capacity)
        assertEquals(0, buffer.revision)

        buffer.pushRawAmplitude(8_000)
        buffer.pushRawAmplitude(32_000) // clamps to 1.0f
        assertEquals(2, buffer.revision)

        val liveLevels = buffer.copyResolvedLevels(reducedMotion = false)
        assertEquals(VoiceWaveformPolicy.BAR_COUNT, liveLevels.size)
        assertEquals(0.5f, liveLevels[liveLevels.lastIndex - 1], 0.01f)
        assertEquals(1.0f, liveLevels.last(), 0.001f)

        // Reduced motion yields calm uniform bars and solid indicator dot without stopping recording
        val reducedLevels = buffer.copyResolvedLevels(reducedMotion = true)
        assertEquals(VoiceWaveformPolicy.BAR_COUNT, reducedLevels.size)
        assertTrue(reducedLevels.all { it == VoiceWaveformPolicy.REDUCED_MOTION_LEVEL })
        assertEquals(1f, VoiceWaveformPolicy.resolveIndicatorDotAlpha(0.25f, reducedMotion = true), 0.0001f)
        assertEquals(0.25f, VoiceWaveformPolicy.resolveIndicatorDotAlpha(0.25f, reducedMotion = false), 0.0001f)

        buffer.reset()
        val afterReset = buffer.copyResolvedLevels(reducedMotion = false)
        assertTrue(afterReset.all { it == VoiceWaveformPolicy.MIN_LEVEL })
    }
}
