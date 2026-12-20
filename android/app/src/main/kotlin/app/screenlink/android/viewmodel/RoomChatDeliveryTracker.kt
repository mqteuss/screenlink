package app.screenlink.android.viewmodel

import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage

/**
 * Pure JVM tracker for room-chat delivery state, peer disconnect recovery,
 * idempotent retry (preserving original message.id), timeout transitions to FAILED,
 * and receiver-side deduplication. Strictly scoped to live room chat (never DMs).
 */
class RoomChatDeliveryTracker(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val recoveryTimeoutMs: Long = DEFAULT_RECOVERY_TIMEOUT_MS
) {
    data class PeerDisconnectResult(
        val deliveredIds: List<String>,
        val recoveringIds: List<String>,
        val failedIds: List<String>
    )

    data class RecoveryDispatch(val message: ChatMessage, val recipientIds: List<String>)

    private class TrackedEntry(
        val message: ChatMessage,
        val remainingRecipients: MutableSet<String>,
        val acceptedByTransport: MutableSet<String> = mutableSetOf(),
        var ackedCount: Int = 0,
        var state: ChatDelivery,
        val attemptStartedAtMs: Long
    )

    private val lock = Any()
    private val seenIds = LinkedHashSet<String>()
    private val tracked = LinkedHashMap<String, TrackedEntry>()
    private val failedMessages = LinkedHashMap<String, ChatMessage>()

    fun recordKnownId(messageId: String): Boolean = synchronized(lock) {
        if (messageId.isBlank()) return false
        seenIds.add(messageId)
    }

    fun shouldAcceptIncoming(messageId: String): Boolean = synchronized(lock) {
        if (messageId.isBlank()) return false
        seenIds.add(messageId)
    }

    fun trackOutgoing(
        message: ChatMessage,
        recipients: Set<String>,
        timestampMs: Long = nowMs()
    ): ChatDelivery? = synchronized(lock) {
        seenIds.add(message.id)
        failedMessages.remove(message.id)
        if (recipients.isEmpty()) {
            tracked.remove(message.id)
            return null // Local history only: no recipient has been sent anything.
        }
        tracked[message.id] = TrackedEntry(
            message = message,
            remainingRecipients = recipients.toMutableSet(),
            ackedCount = 0,
            state = ChatDelivery.PENDING,
            attemptStartedAtMs = timestampMs
        )
        ChatDelivery.PENDING
    }

    fun markSendResult(
        messageId: String,
        acceptedRecipientIds: Set<String>
    ): ChatDelivery? = synchronized(lock) {
        val entry = tracked[messageId] ?: return null
        entry.acceptedByTransport.addAll(acceptedRecipientIds.intersect(entry.remainingRecipients))
        val next = if (entry.ackedCount > 0 || entry.acceptedByTransport.isNotEmpty()) {
            ChatDelivery.SENT
        } else {
            ChatDelivery.RECOVERING
        }
        entry.state = next
        next
    }

    fun acknowledge(messageId: String, peerId: String): ChatDelivery? = synchronized(lock) {
        val entry = tracked[messageId] ?: return null
        if (!entry.remainingRecipients.remove(peerId)) {
            return null
        }
        entry.acceptedByTransport.remove(peerId)
        entry.ackedCount += 1
        if (entry.remainingRecipients.isEmpty()) {
            tracked.remove(messageId)
            failedMessages.remove(messageId)
            ChatDelivery.DELIVERED
        } else {
            null
        }
    }

    fun onSignalingDisconnected(): List<String> = synchronized(lock) {
        val recovering = mutableListOf<String>()
        for ((id, entry) in tracked) {
            entry.acceptedByTransport.clear()
            if (entry.state == ChatDelivery.PENDING || entry.state == ChatDelivery.SENT) {
                entry.state = ChatDelivery.RECOVERING
                recovering.add(id)
            }
        }
        recovering
    }

    fun onPeerDisconnected(peerId: String): PeerDisconnectResult = synchronized(lock) {
        val delivered = mutableListOf<String>()
        val recovering = mutableListOf<String>()
        val failed = mutableListOf<String>()
        val toRemove = mutableListOf<String>()

        for ((id, entry) in tracked) {
            if (!entry.remainingRecipients.remove(peerId)) continue
            entry.acceptedByTransport.remove(peerId)
            if (entry.remainingRecipients.isEmpty()) {
                toRemove.add(id)
                if (entry.ackedCount > 0) {
                    delivered.add(id)
                    failedMessages.remove(id)
                } else {
                    failed.add(id)
                    failedMessages[id] = entry.message.copy(delivery = ChatDelivery.FAILED)
                }
            } else if (entry.state != ChatDelivery.RECOVERING) {
                entry.state = ChatDelivery.RECOVERING
                recovering.add(id)
            }
        }

        for (id in toRemove) {
            tracked.remove(id)
        }
        PeerDisconnectResult(
            deliveredIds = delivered,
            recoveringIds = recovering,
            failedIds = failed
        )
    }

    /**
     * Retry original recipients an attempt could not reach when their transport recovers.
     * A partially sent message can still have unreachable recipients; keep the same wire ID.
     */
    fun markTransportRecovered(connectedPeerIds: Set<String>): List<RecoveryDispatch> = synchronized(lock) {
        if (connectedPeerIds.isEmpty()) return emptyList()
        tracked.values.mapNotNull { entry ->
            if (remainingTime(entry, nowMs()) == 0L) return@mapNotNull null
            val recipients = entry.remainingRecipients.filter {
                it in connectedPeerIds && it !in entry.acceptedByTransport
            }
            if (recipients.isEmpty()) null else RecoveryDispatch(entry.message, recipients)
        }
    }

    private fun remainingTime(entry: TrackedEntry, timestampMs: Long): Long =
        (recoveryTimeoutMs - (timestampMs - entry.attemptStartedAtMs)).coerceAtLeast(0L)

    fun remainingConfirmationTimeMs(messageId: String): Long? = synchronized(lock) {
        tracked[messageId]?.let { remainingTime(it, nowMs()) }
    }

    /**
     * SENT only means a transport accepted the send; it still needs confirmation.
     * Reconnects do not extend the attempt deadline. An explicit retry starts a new attempt.
     */
    fun expireUnconfirmed(messageId: String): Boolean = synchronized(lock) {
        val entry = tracked[messageId] ?: return false
        if (remainingTime(entry, nowMs()) != 0L) return false
        markFailed(messageId)
    }

    fun prepareManualRetry(
        messageId: String,
        currentRecipients: Set<String>,
        fallbackMessage: ChatMessage? = null,
        timestampMs: Long = nowMs()
    ): ChatMessage? = synchronized(lock) {
        val source = failedMessages.remove(messageId)
            ?: tracked[messageId]?.message
            ?: fallbackMessage
            ?: return null
        if (currentRecipients.isEmpty()) {
            failedMessages[messageId] = source.copy(delivery = ChatDelivery.FAILED)
            return null
        }
        val normalized = source.copy(delivery = ChatDelivery.PENDING)
        seenIds.add(normalized.id)
        tracked[messageId] = TrackedEntry(
            message = normalized,
            remainingRecipients = currentRecipients.toMutableSet(),
            ackedCount = 0,
            state = ChatDelivery.PENDING,
            attemptStartedAtMs = timestampMs
        )
        normalized
    }

    fun markFailed(messageId: String): Boolean = synchronized(lock) {
        val entry = tracked.remove(messageId) ?: return false
        failedMessages[messageId] = entry.message.copy(delivery = ChatDelivery.FAILED)
        true
    }

    /** A closed room or fatal error will not get ACKs or resume these attempts. */
    fun failAllUnconfirmed(): List<String> = synchronized(lock) {
        val failedIds = tracked.keys.toList()
        for ((id, entry) in tracked) {
            failedMessages[id] = entry.message.copy(delivery = ChatDelivery.FAILED)
        }
        tracked.clear()
        failedIds
    }

    fun getTrackedState(messageId: String): ChatDelivery? = synchronized(lock) {
        tracked[messageId]?.state ?: if (failedMessages.containsKey(messageId)) ChatDelivery.FAILED else null
    }

    fun hasPendingRecoveries(): Boolean = synchronized(lock) {
        tracked.values.any { it.state == ChatDelivery.PENDING || it.state == ChatDelivery.RECOVERING }
    }

    fun clear() = synchronized(lock) {
        seenIds.clear()
        tracked.clear()
        failedMessages.clear()
    }

    companion object {
        const val DEFAULT_RECOVERY_TIMEOUT_MS = 12_000L
    }
}
