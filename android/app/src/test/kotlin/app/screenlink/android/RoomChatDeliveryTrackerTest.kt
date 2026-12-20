package app.screenlink.android

import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.viewmodel.RoomChatDeliveryTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomChatDeliveryTrackerTest {

    private fun msg(id: String, text: String = "oi", sentAt: Long = 1000L): ChatMessage = ChatMessage(
        id = id,
        senderId = "self",
        senderName = "Eu",
        text = text,
        sentAt = sentAt,
        delivery = ChatDelivery.PENDING
    )

    @Test
    fun soloRoomMessageRemainsLocalWithoutClaimingItWasSent() {
        val tracker = RoomChatDeliveryTracker()
        val m = msg("m-solo")

        assertNull(tracker.trackOutgoing(m, emptySet()))
        assertNull(tracker.getTrackedState("m-solo"))
        assertFalse(tracker.expireUnconfirmed("m-solo"))
        assertFalse(tracker.shouldAcceptIncoming("m-solo"))
    }

    @Test
    fun offlineThenReconnectRetriesIdempotentlyWithSameIdAndDeduplicates() {
        var clock = 1_000L
        val tracker = RoomChatDeliveryTracker(nowMs = { clock }, recoveryTimeoutMs = 12_000L)
        val original = msg("m-1", "mensagem importante")

        assertEquals(ChatDelivery.PENDING, tracker.trackOutgoing(original, setOf("peer-1")))
        assertEquals(ChatDelivery.RECOVERING, tracker.markSendResult("m-1", emptySet()))
        assertEquals(ChatDelivery.RECOVERING, tracker.getTrackedState("m-1"))

        // Signaling/DataChannel recovers at t=4s -> returns EXACT original message ID
        clock = 4_000L
        val retries = tracker.markTransportRecovered(setOf("peer-1"))
        assertEquals(1, retries.size)
        assertEquals("m-1", retries.single().message.id)
        assertEquals("mensagem importante", retries.single().message.text)
        assertEquals(listOf("peer-1"), retries.single().recipientIds)

        assertEquals(ChatDelivery.SENT, tracker.markSendResult("m-1", setOf("peer-1")))
        assertEquals(ChatDelivery.DELIVERED, tracker.acknowledge("m-1", "peer-1"))
        assertNull(tracker.getTrackedState("m-1"))

        // Receiver-side dedup rejects duplicate delivery of the same messageId
        val receiverTracker = RoomChatDeliveryTracker()
        assertTrue(receiverTracker.shouldAcceptIncoming("m-1"))
        assertFalse(receiverTracker.shouldAcceptIncoming("m-1"))
    }

    @Test
    fun signalingDisconnectMovesSentMessageToRecoveringUntilAckOrTimeout() {
        var clock = 0L
        val tracker = RoomChatDeliveryTracker(nowMs = { clock }, recoveryTimeoutMs = 12_000L)
        val m = msg("m-drop")

        tracker.trackOutgoing(m, setOf("peer-1"))
        assertEquals(ChatDelivery.SENT, tracker.markSendResult("m-drop", setOf("peer-1")))

        clock = 2_000L
        assertEquals(listOf("m-drop"), tracker.onSignalingDisconnected())
        assertEquals(ChatDelivery.RECOVERING, tracker.getTrackedState("m-drop"))

        // Signaling and dispatch must not extend the original confirmation deadline.
        clock = 11_999L
        assertEquals(1L, tracker.remainingConfirmationTimeMs("m-drop"))
        assertFalse(tracker.expireUnconfirmed("m-drop"))
        clock = 12_000L
        assertTrue(tracker.expireUnconfirmed("m-drop"))
        assertEquals(ChatDelivery.FAILED, tracker.getTrackedState("m-drop"))
    }

    @Test
    fun manualRetryAfterFailurePreservesExactOriginalMessageId() {
        var clock = 0L
        val tracker = RoomChatDeliveryTracker(nowMs = { clock }, recoveryTimeoutMs = 5_000L)
        val m = msg("m-retry", "tentar de novo")

        tracker.trackOutgoing(m, setOf("peer-1"))
        tracker.markSendResult("m-retry", emptySet())

        clock = 5_000L
        assertTrue(tracker.expireUnconfirmed("m-retry"))
        assertEquals(ChatDelivery.FAILED, tracker.getTrackedState("m-retry"))

        // Cannot retry with zero recipients
        assertNull(tracker.prepareManualRetry("m-retry", emptySet()))
        assertEquals(ChatDelivery.FAILED, tracker.getTrackedState("m-retry"))

        // Manual retry with peer-1 present preserves exact ID and resets to PENDING -> SENT -> DELIVERED
        clock = 6_000L
        val retried = tracker.prepareManualRetry("m-retry", setOf("peer-1"))
        assertNotNull(retried)
        assertEquals("m-retry", retried!!.id)
        assertEquals("tentar de novo", retried.text)
        assertEquals(ChatDelivery.PENDING, retried.delivery)

        assertEquals(ChatDelivery.SENT, tracker.markSendResult("m-retry", setOf("peer-1")))
        assertEquals(ChatDelivery.DELIVERED, tracker.acknowledge("m-retry", "peer-1"))
    }

    @Test
    fun transportAcceptedButMissingAckExpiresWithoutAReconnect() {
        var clock = 0L
        val tracker = RoomChatDeliveryTracker(nowMs = { clock }, recoveryTimeoutMs = 1_000L)
        val message = msg("m-partial-ack")
        tracker.trackOutgoing(message, setOf("peer-a", "peer-b"))

        assertEquals(ChatDelivery.SENT, tracker.markSendResult(message.id, setOf("peer-a", "peer-b")))
        assertNull(tracker.acknowledge(message.id, "peer-a"))
        clock = 999L
        assertFalse(tracker.expireUnconfirmed(message.id))
        assertEquals(ChatDelivery.SENT, tracker.getTrackedState(message.id))
        clock = 1_000L
        assertTrue(tracker.expireUnconfirmed(message.id))
        assertEquals(ChatDelivery.FAILED, tracker.getTrackedState(message.id))
        assertFalse(tracker.expireUnconfirmed(message.id))
    }

    @Test
    fun completedAcknowledgmentsCannotBeDowngradedByTimeoutOrSendResult() {
        var clock = 0L
        val tracker = RoomChatDeliveryTracker(nowMs = { clock }, recoveryTimeoutMs = 1_000L)
        val message = msg("m-ack")
        tracker.trackOutgoing(message, setOf("peer"))

        assertFalse(tracker.shouldAcceptIncoming(message.id))
        assertEquals(ChatDelivery.DELIVERED, tracker.acknowledge(message.id, "peer"))
        assertNull(tracker.markSendResult(message.id, setOf("peer")))
        clock = 1_000L
        assertFalse(tracker.expireUnconfirmed(message.id))
        assertNull(tracker.remainingConfirmationTimeMs(message.id))
    }

    @Test
    fun recoveryTargetsOnlyUnconfirmedOriginalRecipientsAndCannotExtendDeadline() {
        var clock = 0L
        val tracker = RoomChatDeliveryTracker(nowMs = { clock }, recoveryTimeoutMs = 1_000L)
        val message = msg("m-recipient")
        tracker.trackOutgoing(message, setOf("acked", "waiting"))
        assertNull(tracker.acknowledge(message.id, "acked"))
        tracker.markSendResult(message.id, emptySet())

        clock = 999L
        val retry = tracker.markTransportRecovered(setOf("acked", "waiting", "new")).single()
        assertEquals(message, retry.message)
        assertEquals(listOf("waiting"), retry.recipientIds)
        tracker.markSendResult(message.id, emptySet())
        clock = 1_000L
        assertTrue(tracker.markTransportRecovered(setOf("waiting")).isEmpty())
        assertTrue(tracker.expireUnconfirmed(message.id))
    }

    @Test
    fun partialTransportSuccessRetriesOnlyTheUnreachedPeerAndWaitsForItsAck() {
        val tracker = RoomChatDeliveryTracker()
        val message = msg("m-partial")
        tracker.trackOutgoing(message, setOf("peer-a", "peer-b"))

        // A accepts the direct send; B has no channel and the fallback is unavailable.
        assertEquals(ChatDelivery.SENT, tracker.markSendResult(message.id, setOf("peer-a")))
        assertTrue(tracker.markTransportRecovered(setOf("peer-a")).isEmpty())
        assertNull(tracker.acknowledge(message.id, "peer-a"))

        val retry = tracker.markTransportRecovered(setOf("peer-a", "peer-b", "new")).single()
        assertEquals(message.id, retry.message.id)
        assertEquals(listOf("peer-b"), retry.recipientIds)
        assertEquals(ChatDelivery.SENT, tracker.markSendResult(message.id, setOf("peer-b")))
        assertNull(tracker.acknowledge(message.id, "peer-a"))
        assertEquals(ChatDelivery.DELIVERED, tracker.acknowledge(message.id, "peer-b"))
    }

    @Test
    fun signalingReconnectRetriesUnconfirmedPeerEvenIfAnotherPeerAlreadyLeft() {
        var clock = 0L
        val tracker = RoomChatDeliveryTracker(nowMs = { clock }, recoveryTimeoutMs = 1_000L)
        val message = msg("m-remaining")
        tracker.trackOutgoing(message, setOf("peer-a", "peer-b"))
        tracker.markSendResult(message.id, setOf("peer-a"))
        assertEquals(listOf(message.id), tracker.onPeerDisconnected("peer-b").recoveringIds)
        assertTrue(tracker.markTransportRecovered(setOf("peer-a")).isEmpty())

        clock = 700L
        tracker.onSignalingDisconnected()
        val retry = tracker.markTransportRecovered(setOf("peer-a")).single()
        assertEquals(message.id, retry.message.id)
        assertEquals(listOf("peer-a"), retry.recipientIds)
        assertEquals(300L, tracker.remainingConfirmationTimeMs(message.id))
    }

    @Test
    fun terminalRoomFailureSettlesOnlyUnconfirmedMessagesAndDoesNotRecoverThem() {
        val tracker = RoomChatDeliveryTracker()
        val peer = setOf("peer")
        tracker.trackOutgoing(msg("pending"), peer)
        tracker.trackOutgoing(msg("recovering"), peer)
        tracker.markSendResult("recovering", emptySet())
        tracker.trackOutgoing(msg("sent"), peer)
        tracker.markSendResult("sent", peer)
        tracker.trackOutgoing(msg("delivered"), peer)
        assertEquals(ChatDelivery.DELIVERED, tracker.acknowledge("delivered", "peer"))

        assertEquals(listOf("pending", "recovering", "sent"), tracker.failAllUnconfirmed())
        assertEquals(ChatDelivery.FAILED, tracker.getTrackedState("pending"))
        assertEquals(ChatDelivery.FAILED, tracker.getTrackedState("recovering"))
        assertEquals(ChatDelivery.FAILED, tracker.getTrackedState("sent"))
        assertNull(tracker.getTrackedState("delivered"))
        assertNull(tracker.acknowledge("sent", "peer"))
        assertTrue(tracker.markTransportRecovered(peer).isEmpty())
        assertTrue(tracker.failAllUnconfirmed().isEmpty())
    }

    @Test
    fun clearingRoomDropsOldPendingIdsAndTimeouts() {
        var clock = 0L
        val tracker = RoomChatDeliveryTracker(nowMs = { clock }, recoveryTimeoutMs = 1_000L)
        tracker.trackOutgoing(msg("old-room"), setOf("peer"))
        tracker.clear()
        tracker.trackOutgoing(msg("new-room"), setOf("peer"))

        clock = 1_000L
        assertNull(tracker.acknowledge("old-room", "peer"))
        assertFalse(tracker.expireUnconfirmed("old-room"))
        assertTrue(tracker.expireUnconfirmed("new-room"))
    }

    @Test
    fun peerDisconnectWithoutAckMarksFailedAndWithPartialAckMarksDelivered() {
        val tracker = RoomChatDeliveryTracker()
        val m1 = msg("m-alone-peer")
        val m2 = msg("m-partial")

        tracker.trackOutgoing(m1, setOf("peer-a"))
        tracker.markSendResult("m-alone-peer", setOf("peer-a"))

        tracker.trackOutgoing(m2, setOf("peer-a", "peer-b"))
        tracker.markSendResult("m-partial", setOf("peer-a", "peer-b"))
        assertNull(tracker.acknowledge("m-partial", "peer-b"))

        val result = tracker.onPeerDisconnected("peer-a")
        assertEquals(listOf("m-alone-peer"), result.failedIds)
        assertEquals(listOf("m-partial"), result.deliveredIds)
        assertTrue(result.recoveringIds.isEmpty())
        assertEquals(ChatDelivery.FAILED, tracker.getTrackedState("m-alone-peer"))
        assertNull(tracker.getTrackedState("m-partial"))
    }
}
