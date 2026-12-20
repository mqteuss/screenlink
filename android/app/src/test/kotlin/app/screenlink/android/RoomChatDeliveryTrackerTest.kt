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
    fun soloRoomMessageIsMarkedSentWithoutTrackingFailure() {
        val tracker = RoomChatDeliveryTracker()
        val m = msg("m-solo")

        assertEquals(ChatDelivery.SENT, tracker.trackOutgoing(m, emptySet()))
        assertNull(tracker.getTrackedState("m-solo"))
        assertTrue(tracker.checkTimeouts(timestampMs = 999_999L).isEmpty())
    }

    @Test
    fun offlineThenReconnectRetriesIdempotentlyWithSameIdAndDeduplicates() {
        var clock = 1_000L
        val tracker = RoomChatDeliveryTracker(nowMs = { clock }, recoveryTimeoutMs = 12_000L)
        val original = msg("m-1", "mensagem importante")

        assertEquals(ChatDelivery.PENDING, tracker.trackOutgoing(original, setOf("peer-1")))
        assertEquals(ChatDelivery.RECOVERING, tracker.markSendResult("m-1", sentAny = false))
        assertEquals(ChatDelivery.RECOVERING, tracker.getTrackedState("m-1"))

        // Signaling/DataChannel recovers at t=4s -> returns EXACT original message ID
        clock = 4_000L
        val retries = tracker.markTransportRecovered(setOf("peer-1"))
        assertEquals(1, retries.size)
        assertEquals("m-1", retries.single().id)
        assertEquals("mensagem importante", retries.single().text)

        assertEquals(ChatDelivery.SENT, tracker.markSendResult("m-1", sentAny = true))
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
        assertEquals(ChatDelivery.SENT, tracker.markSendResult("m-drop", sentAny = true))

        clock = 2_000L
        assertEquals(listOf("m-drop"), tracker.onSignalingDisconnected())
        assertEquals(ChatDelivery.RECOVERING, tracker.getTrackedState("m-drop"))

        // Not expired yet at 13_999ms
        assertTrue(tracker.checkTimeouts(timestampMs = 13_999L).isEmpty())
        // Expired at 14_000ms (2_000 + 12_000)
        assertEquals(listOf("m-drop"), tracker.checkTimeouts(timestampMs = 14_000L))
        assertEquals(ChatDelivery.FAILED, tracker.getTrackedState("m-drop"))
    }

    @Test
    fun manualRetryAfterFailurePreservesExactOriginalMessageId() {
        var clock = 0L
        val tracker = RoomChatDeliveryTracker(nowMs = { clock }, recoveryTimeoutMs = 5_000L)
        val m = msg("m-retry", "tentar de novo")

        tracker.trackOutgoing(m, setOf("peer-1"))
        tracker.markSendResult("m-retry", sentAny = false)

        clock = 5_000L
        assertEquals(listOf("m-retry"), tracker.checkTimeouts())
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

        assertEquals(ChatDelivery.SENT, tracker.markSendResult("m-retry", sentAny = true))
        assertEquals(ChatDelivery.DELIVERED, tracker.acknowledge("m-retry", "peer-1"))
    }

    @Test
    fun peerDisconnectWithoutAckMarksFailedAndWithPartialAckMarksDelivered() {
        val tracker = RoomChatDeliveryTracker()
        val m1 = msg("m-alone-peer")
        val m2 = msg("m-partial")

        tracker.trackOutgoing(m1, setOf("peer-a"))
        tracker.markSendResult("m-alone-peer", sentAny = true)

        tracker.trackOutgoing(m2, setOf("peer-a", "peer-b"))
        tracker.markSendResult("m-partial", sentAny = true)
        assertNull(tracker.acknowledge("m-partial", "peer-b"))

        val result = tracker.onPeerDisconnected("peer-a")
        assertEquals(listOf("m-alone-peer"), result.failedIds)
        assertEquals(listOf("m-partial"), result.deliveredIds)
        assertTrue(result.recoveringIds.isEmpty())
        assertEquals(ChatDelivery.FAILED, tracker.getTrackedState("m-alone-peer"))
        assertNull(tracker.getTrackedState("m-partial"))
    }
}
