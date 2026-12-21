package app.screenlink.android

import app.screenlink.android.webrtc.CaptureStartResult
import app.screenlink.android.webrtc.CaptureStartupStage
import app.screenlink.android.webrtc.ensureScreenTrackEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureStartupTest {
    @Test fun trackAlreadyEnabledIsNotTreatedAsASetterFailure() {
        assertTrue(ensureScreenTrackEnabled(isEnabled = { true }) { error("Do not set an already enabled track") })
    }

    @Test fun enableUsesFinalNativeStateRatherThanTheSetterReturn() {
        var enabled = false
        assertTrue(ensureScreenTrackEnabled(isEnabled = { enabled }) {
            enabled = true
            false
        })
        assertFalse(ensureScreenTrackEnabled(isEnabled = { false }) { true })
    }

    @Test fun wrappedNativeRejectionExportsOnlyStageAndCategory() {
        val failure = CaptureStartResult.Failure.from(
            CaptureStartupStage.DISPLAY,
            RuntimeException("private runtime details", SecurityException("projection token not to be logged"))
        )
        assertEquals("SL-DSP-D", failure.diagnosticCode)
        assertFalse(failure.toString().contains("projection token"))
    }
}
