package app.screenlink.android

import app.screenlink.android.webrtc.CurrentPeerCallbacks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.ArrayDeque

class CurrentPeerCallbacksTest {
    // Deliberately value-equal for the same ID; a session means a concrete connection instance.
    private data class Connection(val peerId: String)
    private val queue = ArrayDeque<() -> Unit>()
    private val active = mutableMapOf<String, Connection>()
    private val events = mutableListOf<String>()
    private val callbacks = CurrentPeerCallbacks<Connection>({ queue.addLast(it) }) { active[it.peerId] }
    private fun drain() { while (queue.isNotEmpty()) queue.removeFirst().invoke() }

    @Test fun offerReadyButCleanupRunsFirstDoesNotEnterNativeLayer() {
        val old = Connection("remote")
        active[old.peerId] = old
        queue.addLast { active.remove(old.peerId) }
        callbacks.post(old) { events += "setLocalDescription" }
        drain()
        assertEquals(emptyList<String>(), events)
    }

    @Test fun completionAfterSetLocalDoesNotSignalToReplacement() {
        val old = Connection("remote")
        active[old.peerId] = old
        callbacks.post(old) {
            events += "setLocal"
            queue.addLast { active[old.peerId] = Connection(old.peerId) }
            callbacks.post(old) { events += "sendOffer" }
        }
        drain()
        assertEquals(listOf("setLocal"), events)
    }

    @Test fun staleCloseAndMediaDoNotTouchReplacementWithSameId() {
        val old = Connection("remote")
        val replacement = old.copy()
        active[old.peerId] = replacement
        callbacks.postFromObserver({ old }) { active.remove(it.peerId) }
        callbacks.post(old) { events += "oldMedia" }
        callbacks.post(replacement) { events += "newMedia" }
        drain()
        assertEquals(listOf("newMedia"), events)
        org.junit.Assert.assertSame(replacement, active[old.peerId])
    }

    @Test fun liveSessionNegotiatesInOrderAndCanCloseNormally() {
        val current = Connection("remote")
        active[current.peerId] = current
        callbacks.post(current) {
            events += "setLocal"
            callbacks.post(current) { events += "signal" }
        }
        drain()
        callbacks.postFromObserver({ current }) { active.remove(it.peerId) }
        drain()
        assertEquals(listOf("setLocal", "signal"), events)
        assertNull(active[current.peerId])
    }

    @Test fun observerDuringCreationResolvesOriginalOnExecutorAndDropsFailedCreation() {
        var installed: Connection? = null
        callbacks.postFromObserver({ installed }) { events += "initialEvent" }
        callbacks.postFromObserver({ null }) { events += "failedCreation" }
        installed = Connection("remote")
        active[installed.peerId] = installed
        drain()
        assertEquals(listOf("initialEvent"), events)
    }
}
