package app.screenlink.android.viewmodel

/**
 * Binds a pending screen-share consent/preparation flow to the exact initiating room session
 * using a monotonic token so late permission results or cancellations from a previous room
 * can never affect a newer session or leave the UI stuck in "Preparando compartilhamento".
 */
class ScreenShareSessionGuard {
    private val lock = Any()
    private var nextToken: Long = 1L
    private var activeToken: Long? = null
    private var activeRoomId: String? = null
    private var pending: Boolean = false

    fun beginPreparation(inRoom: Boolean, roomId: String?): Long? = synchronized(lock) {
        // A single activity-result launcher must never be rebound to a second request.
        // Changing rooms explicitly invalidates the first request before starting a new one.
        if (pending) return null
        val cleanRoomId = roomId?.trim().orEmpty()
        if (!inRoom || cleanRoomId.isEmpty()) {
            activeToken = null
            activeRoomId = null
            pending = false
            return null
        }
        val token = nextToken++
        activeToken = token
        activeRoomId = cleanRoomId
        pending = true
        token
    }

    /**
     * Cancels preparation. When [token] is provided, only cancels if it matches the currently
     * active preparation token so a stale callback cannot clear a newer room's preparation.
     */
    fun cancelPreparation(token: Long? = null): Boolean = synchronized(lock) {
        if (token != null && token != activeToken) {
            return false
        }
        val wasActive = pending || activeToken != null
        activeToken = null
        activeRoomId = null
        pending = false
        wasActive
    }

    fun validateConsent(token: Long?, inRoom: Boolean, currentRoomId: String?): Boolean = synchronized(lock) {
        val cleanRoomId = currentRoomId?.trim().orEmpty()
        token != null &&
            pending &&
            token == activeToken &&
            inRoom &&
            cleanRoomId.isNotEmpty() &&
            activeRoomId == cleanRoomId
    }

    /**
     * Invalidates any active preparation when leaving, closing, switching, or disconnecting
     * from a room session.
     */
    fun invalidateSession(): Long = synchronized(lock) {
        val bumped = nextToken++
        activeToken = null
        activeRoomId = null
        pending = false
        bumped
    }

    fun isPending(): Boolean = synchronized(lock) { pending }

    fun currentToken(): Long? = synchronized(lock) { activeToken }

    fun currentBoundRoomId(): String? = synchronized(lock) { activeRoomId }
}
