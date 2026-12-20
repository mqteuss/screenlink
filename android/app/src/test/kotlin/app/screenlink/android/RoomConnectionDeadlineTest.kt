package app.screenlink.android

import app.screenlink.android.viewmodel.RoomConnectionDeadline
import app.screenlink.android.viewmodel.RoomConnectionDeadline.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomConnectionDeadlineTest {
    private var now = 100L
    private val deadline = RoomConnectionDeadline { now }

    @Test
    fun replacingSocketsCannotExtendInitialRoomReadyDeadline() {
        val first = deadline.begin(Phase.JOINING)
        now += 23_000L
        assertSame(first, deadline.begin(Phase.JOINING))
        assertEquals(2_000L, deadline.remainingMs(first) ?: -1L)
        assertNull(deadline.takeExpired())
        now += 2_000L
        assertEquals(Phase.JOINING, deadline.takeExpired()?.phase)
        assertNull(deadline.takeExpired())
    }

    @Test
    fun roomReadyOrLeavingInvalidatesTimerAndRetryGetsNewDeadline() {
        val first = deadline.begin(Phase.JOINING)
        deadline.reset()
        now += 25_001L
        assertNull(deadline.remainingMs(first))
        assertNull(deadline.takeExpired())

        val second = deadline.begin(Phase.JOINING)
        assertNotSame(first, second)
        assertNull(deadline.remainingMs(first))
        assertEquals(25_000L, deadline.remainingMs(second) ?: -1L)
    }

    @Test
    fun onlyPreviouslyJoinedGuestWaitsTemporarilyForRoomNotFound() {
        assertTrue(deadline.shouldWaitForRoom("ROOM_NOT_FOUND", hasJoined = true, isOwner = false))
        assertFalse(deadline.shouldWaitForRoom("ROOM_NOT_FOUND", hasJoined = false, isOwner = false))
        assertFalse(deadline.shouldWaitForRoom("ROOM_NOT_FOUND", hasJoined = true, isOwner = true))
        assertFalse(deadline.shouldWaitForRoom("ROOM_FULL", hasJoined = true, isOwner = false))
        assertFalse(deadline.shouldWaitForRoom("HOST_OFFLINE", hasJoined = true, isOwner = false))
    }

    @Test
    fun guestRecoveryKeepsOneThirtySecondWindow() {
        val recovery = deadline.begin(Phase.RECOVERING)
        now += 29_999L
        assertSame(recovery, deadline.begin(Phase.RECOVERING))
        assertNull(deadline.takeExpired())
        now++
        assertSame(recovery, deadline.takeExpired())
    }
}
