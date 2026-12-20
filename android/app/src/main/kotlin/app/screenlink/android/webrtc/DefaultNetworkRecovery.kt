package app.screenlink.android.webrtc

/** Observes default network identity, never modifies transport or system settings. Main-thread only. */
internal class DefaultNetworkRecovery<T : Any> {
    private var last: T? = null
    private var lostDefault = false

    fun lost(network: T) {
        if (last == network) lostDefault = true
    }

    /** Ignore initial registration and duplicate callbacks, but recover even if the old net ID returns. */
    fun available(network: T): Boolean {
        val changed = last != null && (lostDefault || last != network)
        last = network
        lostDefault = false
        return changed
    }
}
