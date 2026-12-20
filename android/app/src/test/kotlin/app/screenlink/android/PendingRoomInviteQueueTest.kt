package app.screenlink.android

import app.screenlink.android.viewmodel.PendingRoomInviteQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingRoomInviteQueueTest {

    private data class DispatchedInvite(
        val recipientId: String,
        val roomId: String,
        val roomToken: String
    )

    @Test
    fun creationSuccessDispatchesQueuedMockInvitesOnceForMatchingGeneration() {
        val queue = PendingRoomInviteQueue()
        val dispatched = mutableListOf<DispatchedInvite>()

        val gen1 = queue.beginRoomCreation()
        assertTrue(queue.enqueueForGeneration(gen1, "mock-friend-a"))
        assertTrue(queue.enqueueForGeneration(gen1, "mock-friend-b"))
        assertTrue(queue.enqueueForGeneration(gen1, "mock-friend-a")) // deduped
        assertEquals(2, queue.pendingCount())

        val recipients = queue.consumeForRoomReady(gen1, roomId = "room-1", roomToken = "tok-1")
        recipients.forEach { dispatched.add(DispatchedInvite(it, "room-1", "tok-1")) }

        assertEquals(
            listOf(
                DispatchedInvite("mock-friend-a", "room-1", "tok-1"),
                DispatchedInvite("mock-friend-b", "room-1", "tok-1")
            ),
            dispatched
        )
        assertEquals(0, queue.pendingCount())
        assertNull(queue.activeCreationGeneration())

        // Subsequent RoomReady (e.g., reconnect in same room) must not re-send invites
        assertTrue(queue.consumeForRoomReady(gen1, roomId = "room-1", roomToken = "tok-1").isEmpty())
    }

    @Test
    fun errorOrCancelDiscardsPendingInvitesSoNextRoomNeverReceivesStaleInvites() {
        val queue = PendingRoomInviteQueue()
        val dispatched = mutableListOf<DispatchedInvite>()

        // Room 1 creation fails or user cancels/leaves before RoomReady
        val gen1 = queue.beginRoomCreation()
        assertTrue(queue.enqueueForGeneration(gen1, "mock-friend-a"))
        queue.discardAll()
        assertEquals(0, queue.pendingCount())
        assertNull(queue.activeCreationGeneration())

        // Late enqueue for discarded generation is rejected
        assertFalse(queue.enqueueForGeneration(gen1, "mock-friend-b"))

        // User subsequently creates Room 2 without inviting anyone -> zero invites dispatched
        val gen2 = queue.beginRoomCreation()
        val ready2 = queue.consumeForRoomReady(gen2, roomId = "room-2", roomToken = "tok-2")
        ready2.forEach { dispatched.add(DispatchedInvite(it, "room-2", "tok-2")) }
        assertTrue(dispatched.isEmpty())
    }

    @Test
    fun joiningAnotherRoomClearsPreviousPendingCreationInvites() {
        val queue = PendingRoomInviteQueue()
        val dispatched = mutableListOf<DispatchedInvite>()

        val genCreate = queue.beginRoomCreation()
        assertTrue(queue.enqueueForGeneration(genCreate, "mock-friend-a"))

        // User switches to joining a friend's room by code/invite
        val genJoin = queue.beginOtherSession()
        assertEquals(0, queue.pendingCount())
        assertNull(queue.activeCreationGeneration())

        // RoomReady for joined room or stale generation never dispatches old invite
        queue.consumeForRoomReady(genJoin, roomId = "other-room", roomToken = "tok-other")
            .forEach { dispatched.add(DispatchedInvite(it, "other-room", "tok-other")) }
        queue.consumeForRoomReady(genCreate, roomId = "other-room", roomToken = "tok-other")
            .forEach { dispatched.add(DispatchedInvite(it, "other-room", "tok-other")) }

        assertTrue(dispatched.isEmpty())
    }

    @Test
    fun blankTokenOrRoomIdDoesNotConsumePendingInvites() {
        val queue = PendingRoomInviteQueue()
        val gen = queue.beginRoomCreation()
        assertTrue(queue.enqueueForGeneration(gen, "mock-friend-a"))

        assertTrue(queue.consumeForRoomReady(gen, roomId = "room-1", roomToken = "").isEmpty())
        assertTrue(queue.consumeForRoomReady(gen, roomId = "", roomToken = "tok-1").isEmpty())
        assertEquals(1, queue.pendingCount())
    }
}
