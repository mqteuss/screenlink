package app.screenlink.android.viewmodel

/**
 * Deadline is tied to the logical attempt, not to a socket. Opening replacement sockets or
 * receiving temporary room-not-found responses must not extend it.
 */
internal class RoomConnectionDeadline(private val elapsedRealtime: () -> Long) {
    enum class Phase(val durationMs: Long) {
        JOINING(25_000L),
        RECOVERING(30_000L)
    }

    class Attempt internal constructor(val phase: Phase, internal val expiresAt: Long)

    var active: Attempt? = null
        private set

    fun begin(phase: Phase): Attempt = active?.takeIf { it.phase == phase }
        ?: Attempt(phase, elapsedRealtime() + phase.durationMs).also { active = it }

    fun remainingMs(attempt: Attempt): Long? =
        if (active === attempt) (attempt.expiresAt - elapsedRealtime()).coerceAtLeast(0L) else null

    fun takeExpired(): Attempt? {
        val attempt = active ?: return null
        if (remainingMs(attempt) != 0L) return null
        active = null
        return attempt
    }

    fun reset() {
        active = null
    }

    fun shouldWaitForRoom(code: String, hasJoined: Boolean, isOwner: Boolean): Boolean =
        code == "ROOM_NOT_FOUND" && hasJoined && !isOwner
}
