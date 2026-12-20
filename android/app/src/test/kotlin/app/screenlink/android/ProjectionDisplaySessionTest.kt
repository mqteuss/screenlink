package app.screenlink.android

import app.screenlink.android.webrtc.ProjectionDisplaySession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class ProjectionDisplaySessionTest {
    @Test fun rotationAndQualityResizeTheSameDisplayWithoutRecreation() {
        val session = ProjectionDisplaySession<Any>()
        val display = Any()
        var created = 0
        var resized = 0
        var released = 0

        session.start(720, 1280) { created++; display }
        session.resize(1280, 720) { assertSame(display, it); resized++ }
        session.resize(1280, 720) { error("Unchanged size must not replace the Surface") }
        session.resize(1920, 1080) { assertSame(display, it); resized++ }
        session.release { assertSame(display, it); released++ }
        session.release { error("Release must be idempotent") }
        session.resize(720, 1280) { error("Stopped sessions cannot resize") }
        assertThrows(IllegalStateException::class.java) { session.start(720, 1280) { error("Consent is single-use") } }
        assertEquals(1, created)
        assertEquals(2, resized)
        assertEquals(1, released)
    }

    @Test fun failedResizeDoesNotCommitTheTargetDimensions() {
        val session = ProjectionDisplaySession<Any>()
        val display = Any()
        session.start(720, 1280) { display }
        assertThrows(IllegalArgumentException::class.java) {
            session.resize(1280, 720) { throw IllegalArgumentException("Simulated platform failure") }
        }
        var retried = 0
        session.resize(1280, 720) { assertSame(display, it); retried++ }
        assertEquals(1, retried)
    }

    @Test fun failedDisplayCreationStillCannotReuseTheConsent() {
        val session = ProjectionDisplaySession<Any>()
        assertThrows(SecurityException::class.java) { session.start(720, 1280) { throw SecurityException() } }
        assertThrows(IllegalStateException::class.java) { session.start(720, 1280) { Any() } }
        session.release { error("Nothing to release") }
    }
}
