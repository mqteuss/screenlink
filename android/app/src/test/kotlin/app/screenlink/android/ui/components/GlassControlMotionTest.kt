package app.screenlink.android.ui.components

import org.junit.Assert.*
import org.junit.Test

class GlassControlMotionTest {
    @Test fun indicatorIsOneSurfaceBetweenEqualSegmentsAndMirrorsInRtl() {
        val left = segmentBounds(306f, 3f, 0f, 3, false)
        val mid = segmentBounds(306f, 3f, .5f, 3, false)
        assertEquals(100f, left.width, .001f)
        assertEquals(51.5f, mid.left, .001f)
        assertEquals(206f, segmentBounds(306f, 3f, 0f, 3, true).left, .001f)
        assertEquals(0f, segmentBounds(306f, 3f, 3.8f, 3, true).left, .001f)
        assertEquals(SegmentBounds(0f, 0f), segmentBounds(0f, 3f, .5f, 0, false))
    }

    @Test fun photoLaunchUsesVisibleImageBoundsNotLetterboxedDialog() {
        val dialog = MediaMotionBounds(0f, 84f, 1000f, 1800f)
        val fit = fittedMediaBounds(dialog, 2000, 1000)!!
        assertEquals(MediaMotionBounds(0f, 734f, 1000f, 500f), fit)
        val thumb = MediaMotionBounds(50f, 300f, 200f, 100f)
        assertEquals(-350f, mediaMotionPose(thumb, fit, 0f).dx, .001f)
        val pose = mediaMotionPose(thumb, fit, 0f)
        assertEquals(.2f, pose.scale, .001f)
        assertEquals(-634f, pose.dy, .001f)
        val end = mediaMotionPose(thumb, fit, 1f)
        assertEquals(1f, end.scale, .001f)
        assertEquals(0f, end.dx, .001f)
        assertEquals(0f, end.dy, .001f)
        val half = mediaMotionPose(thumb, fit, .5f)
        assertEquals(.6f, half.scale, .001f)
        assertEquals(-175f, half.dx, .001f)
    }

    @Test fun invalidOrDetachedAnchorLeavesViewerAtRest() {
        val invalid = MediaMotionBounds(Float.NaN, 0f, 80f, 100f)
        assertEquals(MediaMotionPose(1f, 0f, 0f), mediaMotionPose(null, invalid, .2f))
        assertNull(fittedMediaBounds(invalid, 4, 3))
        assertNull(fittedMediaBounds(MediaMotionBounds(0f, 0f, 120f, 80f), 0, 1))
    }
}
