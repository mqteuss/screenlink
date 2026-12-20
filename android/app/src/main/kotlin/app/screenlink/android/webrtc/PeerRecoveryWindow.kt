package app.screenlink.android.webrtc

/** Per-peer, RTC-executor-only ownership and finite recovery budget. */
internal class PeerRecoveryWindow(private val maxAttempts: Int = 3) {
    private var generation = 0L
    private var activeOffer: Long? = null
    private var replaced = false
    var attempts: Int = 0
        private set

    fun beginOffer(): Long = (++generation).also { activeOffer = it }
    fun owns(offer: Long): Boolean = activeOffer == offer
    fun pendingOffer(): Long? = activeOffer
    fun finishOffer() { activeOffer = null }

    fun claimRetry(joinedAndPeerAvailable: Boolean, stable: Boolean, needsRecovery: Boolean): Boolean {
        if (!joinedAndPeerAvailable || !stable || !needsRecovery || activeOffer != null || attempts >= maxAttempts) {
            return false
        }
        attempts++
        return true
    }

    fun claimReplacement(joinedAndPeerAvailable: Boolean, needsRecovery: Boolean): Boolean {
        if (replaced || !claimRetry(joinedAndPeerAvailable, stable = true, needsRecovery = needsRecovery)) return false
        replaced = true
        return true
    }

    fun hasRetries(): Boolean = attempts < maxAttempts
    fun renewBudget() {
        attempts = 0
        replaced = false
    }

    companion object {
        const val ANSWER_DEADLINE_MS = 5_500L
        const val ROLLBACK_DEADLINE_MS = 2_000L
        const val MEDIA_DEADLINE_MS = 6_000L
    }
}
