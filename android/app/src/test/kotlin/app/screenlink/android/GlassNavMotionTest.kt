package app.screenlink.android

import app.screenlink.android.ui.motion.GlassNavMotion
import org.junit.Assert.*
import org.junit.Test

class GlassNavMotionTest {
    @Test fun indicatorHasMatchingRestingBoundsAndReversesWithoutJumping() {
        assertEquals(0f, GlassNavMotion.bridge(0f), 0f)
        assertEquals(0f, GlassNavMotion.bridge(1f), 0f)
        assertEquals(1f, GlassNavMotion.bridge(.5f), .0001f)
        for (i in 0..100) {
            val p = i / 100f
            assertEquals(GlassNavMotion.bridge(p), GlassNavMotion.bridge(1f - p), .0001f)
        }
    }
    @Test fun bothPillsStayBoundedAndReachTheSameEndpointsEvenOnReverse() {
        for (far in listOf(false, true)) {
            val forward = (0..100).map { GlassNavMotion.materialize(it / 100f, far) }
            assertTrue(forward.zipWithNext().all { (a, b) -> a <= b && b <= 1f })
            assertEquals(0f, forward.first(), 0f)
            assertEquals(1f, forward.last(), 0f)
            assertEquals(forward.reversed(), (100 downTo 0).map { GlassNavMotion.materialize(it / 100f, far) })
            assertEquals(0f, GlassNavMotion.materialize(Float.NaN, far), 0f)
        }
    }
    @Test fun leftAndRightBackCannotLeaveTheUnderlayScaledAtRestOrCommit() {
        for (sign in listOf(-1f, 1f)) {
            assertEquals(1f, GlassNavMotion.underlayRecede(0f), 0f)
            assertEquals(1f, GlassNavMotion.underlayRecede(sign), 0f)
            assertTrue(GlassNavMotion.underlayRecede(sign * .5f) in .977f..0.98f)
            assertEquals(1f, GlassNavMotion.underlayRecede(Float.NaN), 0f)
        }
    }
}
