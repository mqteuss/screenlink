package app.screenlink.android.webrtc

/**
 * Lifetime fence for async native callbacks. Session installs, removal/disposal and [enqueue]
 * work all use the same serial executor. Checking before enqueueing would still be racy.
 * Never use peerId or structural equality alone: reconnect may reuse the same ID.
 */
internal class CurrentPeerCallbacks<S : Any>(
    private val enqueue: (() -> Unit) -> Unit,
    private val currentSession: (S) -> S?,
) {
    fun post(expected: S, action: () -> Unit) {
        enqueue { if (currentSession(expected) === expected) action() }
    }

    // The factory may deliver an observer event before the created session has been installed.
    fun postFromObserver(resolveOriginal: () -> S?, action: (S) -> Unit) {
        enqueue {
            val expected = resolveOriginal()
            if (expected != null && currentSession(expected) === expected) action(expected)
        }
    }
}
