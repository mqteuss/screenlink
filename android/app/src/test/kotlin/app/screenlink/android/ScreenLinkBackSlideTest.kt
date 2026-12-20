package app.screenlink.android

import app.screenlink.android.ui.motion.ScreenLinkBackSlide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenLinkBackSlideTest {
    @Test
    fun dragTracksBothEdgesWithoutMovingMoreThanTwentyTwoPercent() {
        assertEquals(0f, ScreenLinkBackSlide.previewOffset(0f, 0f, fromRight = false), 0.0001f)
        assertEquals(0.11f, ScreenLinkBackSlide.previewOffset(0f, 0.5f, fromRight = false), 0.0001f)
        assertEquals(-0.11f, ScreenLinkBackSlide.previewOffset(0f, 0.5f, fromRight = true), 0.0001f)
        assertEquals(0.22f, ScreenLinkBackSlide.previewOffset(0f, 5f, fromRight = false), 0.0001f)
        assertEquals(-0.22f, ScreenLinkBackSlide.previewOffset(0f, 5f, fromRight = true), 0.0001f)
    }

    @Test
    fun quickReversalStartsAtVisibleOffsetRatherThanJumpingAcrossTheScreen() {
        val interrupted = ScreenLinkBackSlide.previewOffset(0f, 0.65f, fromRight = false)
        val resumed = ScreenLinkBackSlide.previewOffset(interrupted, 0f, fromRight = true)
        val midway = ScreenLinkBackSlide.previewOffset(interrupted, 0.5f, fromRight = true)
        assertEquals(interrupted, resumed, 0.0001f)
        assertTrue(midway in -0.22f..interrupted)
        assertEquals(-0.22f, ScreenLinkBackSlide.previewOffset(interrupted, 1f, fromRight = true), 0.0001f)
    }

    @Test
    fun settlementIsBoundedAndCancelIsQuickerThanCommit() {
        val from = 0.16f
        val cancel = ScreenLinkBackSlide.settleDurationMs(from, 0f)
        val commit = ScreenLinkBackSlide.settleDurationMs(from, 1f)
        assertTrue(cancel in 90..170)
        assertTrue(commit in 160..250)
        assertTrue(cancel < commit)
        assertEquals(commit, ScreenLinkBackSlide.settleDurationMs(-from, -1f))
    }
}
