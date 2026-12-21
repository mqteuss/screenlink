package app.screenlink.android.ui.screens

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class MediaEditsTest {
    @Test fun zoomKeepsPivotAndClampsOutsideDrags() {
        val original = Adjustments()
        val pivot = Offset(.25f, .75f)
        val zoom = original.transform(800, 600, 2f, Offset.Zero, pivot)
        assertEquals(Frame(.375f, .625f, .5f, .5f), zoom.frame(800, 600))
        val drag = zoom.transform(800, 600, 1f, Offset(2f, -2f), pivot)
        assertEquals(Frame(.25f, .75f, .5f, .5f), drag.frame(800, 600))
        val reset = drag.transform(800, 600, .1f, Offset.Zero, pivot)
        assertEquals(original, reset)
    }

    @Test fun rotatedCropMapsToSourceVideoCoordinates() {
        val frame = Frame(.25f, .625f, .5f, .25f)
        assertEquals(Frame(.625f, .75f, .25f, .5f), frame.unrotate(1))
        assertEquals(Frame(.75f, .375f, .5f, .25f), frame.unrotate(2))
        assertEquals(Frame(.375f, .25f, .25f, .5f), frame.unrotate(3))
        assertEquals(Frame(.5f, .5f, 1f, .5f), Adjustments(turns = 1, aspect = 1f).frame(800, 400))
    }

    @Test fun editedMediaCannotFallBackToOriginalBytes() {
        assertFalse(Adjustments(reduced = true).changed)
        assertTrue(Adjustments(mute = true).changed)
        assertTrue(Adjustments(look = Look.Warm).changed)
        assertTrue(Adjustments(marks = listOf(PhotoMark.Label("Oi", -1, false))).changed)
    }
}
