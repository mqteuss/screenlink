package app.screenlink.android.alerts

internal enum class AlertRoute { NONE, IN_APP_SOUND, SYSTEM }

internal object SocialAlertPolicy {
    fun route(newEvent: Boolean, muted: Boolean, foreground: Boolean,
              alreadyReading: Boolean, optedIn: Boolean): AlertRoute = when {
        !newEvent || muted -> AlertRoute.NONE
        foreground && alreadyReading -> AlertRoute.NONE
        foreground -> AlertRoute.IN_APP_SOUND
        optedIn -> AlertRoute.SYSTEM
        else -> AlertRoute.NONE
    }

    // A snapshot can contain older, still-joinable rooms. Keep them in the UI, but
    // don't ring on every relaunch or treat an old room invitation as a new call.
    fun inviteAlertLifetime(createdMs: Long, expiresMs: Long, now: Long, startedMs: Long): Long {
        if (createdMs <= 0 || createdMs < startedMs || createdMs > now + 5_000L || expiresMs <= now) return 0
        return minOf(expiresMs - now, 60_000L - (now - createdMs).coerceAtLeast(0)).coerceAtLeast(0)
    }
}
