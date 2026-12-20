package app.screenlink.android

import app.screenlink.android.service.ProjectionStartupGate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectionStartupGateTest {
    @Test
    fun failureCompletesOnlyTheCurrentStartupWithoutTimeout() = runBlocking {
        val gate = ProjectionStartupGate()
        val attempt = gate.begin()
        gate.complete(attempt.id, false)

        assertTrue(attempt.ready.isCompleted)
        assertFalse(attempt.ready.await())
        assertFalse(gate.accepts(attempt.id))
    }

    @Test
    fun lateResultCannotStartASupersededRequest() = runBlocking {
        val gate = ProjectionStartupGate()
        val old = gate.begin()
        val current = gate.begin()
        gate.complete(old.id, true)

        assertFalse(old.ready.await())
        assertFalse(gate.isCurrent(old))
        assertTrue(gate.accepts(current.id))
        assertFalse(current.ready.isCompleted)
        gate.complete(current.id, true)
        assertTrue(current.ready.await())
    }

    @Test
    fun stopInvalidatesThePendingPromotion() = runBlocking {
        val gate = ProjectionStartupGate()
        val attempt = gate.begin()
        gate.invalidate()
        gate.complete(attempt.id, true)

        assertFalse(gate.accepts(attempt.id))
        assertFalse(gate.isCurrent(attempt))
        assertFalse(attempt.ready.await())
    }
}
