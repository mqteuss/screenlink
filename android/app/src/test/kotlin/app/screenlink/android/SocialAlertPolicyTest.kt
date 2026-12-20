package app.screenlink.android

import app.screenlink.android.alerts.AlertRoute
import app.screenlink.android.alerts.SocialAlertPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class SocialAlertPolicyTest {
    @Test fun backgroundRequiresExplicitConsent() {
        assertEquals(AlertRoute.NONE, SocialAlertPolicy.route(true, false, false, false, false))
        assertEquals(AlertRoute.SYSTEM, SocialAlertPolicy.route(true, false, false, true, true))
    }
    @Test fun noNotificationForAnAlreadyVisibleChat() {
        assertEquals(AlertRoute.NONE, SocialAlertPolicy.route(true, false, true, true, true))
        assertEquals(AlertRoute.IN_APP_SOUND, SocialAlertPolicy.route(true, false, true, false, true))
    }
    @Test fun duplicateOrMutedNeverSounds() {
        for (foreground in listOf(true, false)) for (opt in listOf(true, false)) {
            assertEquals(AlertRoute.NONE, SocialAlertPolicy.route(false, false, foreground, false, opt))
            assertEquals(AlertRoute.NONE, SocialAlertPolicy.route(true, true, foreground, false, opt))
        }
    }
    @Test fun invitesMustBeFreshUnexpiredAndNotFromAPreviousRun() {
        val now = 100_000L
        assertEquals(0L, SocialAlertPolicy.inviteAlertLifetime(500, 110_000, now, 10_000))
        assertEquals(0L, SocialAlertPolicy.inviteAlertLifetime(95_000, now, now, 10_000))
        assertEquals(0L, SocialAlertPolicy.inviteAlertLifetime(30_000, 400_000, now, 10_000))
        assertEquals(0L, SocialAlertPolicy.inviteAlertLifetime(120_000, 400_000, now, 10_000))
        assertEquals(10_000L, SocialAlertPolicy.inviteAlertLifetime(95_000, 110_000, now, 10_000))
        assertEquals(55_000L, SocialAlertPolicy.inviteAlertLifetime(95_000, 400_000, now, 10_000))
    }
}
