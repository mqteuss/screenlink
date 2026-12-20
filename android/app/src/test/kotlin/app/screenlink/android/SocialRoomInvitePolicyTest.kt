package app.screenlink.android

import app.screenlink.android.model.RoomInviteSendStatus
import app.screenlink.android.model.RoomMode
import app.screenlink.android.viewmodel.PendingSocialInviteJoin
import app.screenlink.android.viewmodel.SocialRoomInvitePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialRoomInvitePolicyTest {
    @Test
    fun socialInviteStartsOnlyOnLandingWithNoSession() {
        for (mode in RoomMode.entries) {
            assertFalse(SocialRoomInvitePolicy.canJoin(mode, hasSession = true))
            assertEquals(mode == RoomMode.LANDING, SocialRoomInvitePolicy.canJoin(mode, hasSession = false))
        }
    }

    @Test
    fun waitingOrRecentlySentInviteCannotSendAgain() {
        assertTrue(SocialRoomInvitePolicy.canSend(null))
        assertTrue(SocialRoomInvitePolicy.canSend(RoomInviteSendStatus.RETRY))
        assertFalse(SocialRoomInvitePolicy.canSend(RoomInviteSendStatus.SENDING))
        assertFalse(SocialRoomInvitePolicy.canSend(RoomInviteSendStatus.SENT))
    }

    @Test
    fun onlyBackendConfirmedSendIsSent() {
        assertEquals(RoomInviteSendStatus.SENT, SocialRoomInvitePolicy.sendResult(true))
        assertEquals(RoomInviteSendStatus.RETRY, SocialRoomInvitePolicy.sendResult(false))
    }

    @Test
    fun roomReadyMustMatchInviteRoomGenerationAndAccountEpoch() {
        val pending = PendingSocialInviteJoin("invite-a", "room-a", "account-x", 4L, 7L)
        assertTrue(pending.matches("account-x", 4L, 7L, "room-a"))
        assertFalse(pending.matches("account-y", 4L, 7L, "room-a"))
        assertFalse(pending.matches("account-x", 5L, 7L, "room-a"))
        assertFalse(pending.matches("account-x", 4L, 8L, "room-a"))
        assertFalse(pending.matches("account-x", 4L, 7L, "room-b"))
    }
}
