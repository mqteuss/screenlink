package app.screenlink.android.viewmodel

import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage

/**
 * Pure JVM tracker for room-chat delivery state, peer disconnect recovery,
 * idempotent retry (preserving original message.id), timeout transitions to FAILED,
 * and receiver-side deduplication. Strictly scoped to live room chat (never DMs).
 */
class RoomChatDeliveryTracker(
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val recoveryTimeoutMs: Long = DEFAULT_RECOVERY_TIMEOUT_MS
) {
    data class PeerDisconnectResult(
        val deliveredIds: List<String>,
        val recoveringIds: List<String>,
        val failedIds: List<String>
    )

    private class TrackedEntry(
        val message: ChatMessage,
        val remainingRecipients: MutableSet<String>,
        var ackedCount: Int = 0,
        var state: ChatDelivery,
        var lastAttemptAtMs: Long,
        var attempts: Int = 1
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
    ): ChatDelivery = synchronized(lock) {
        seenIds.add(message.id)
        failedMessages.remove(message.id)
        if (recipients.isEmpty()) {
            tracked.remove(message.id)
            return ChatDelivery.SENT
        }
        tracked[message.id] = TrackedEntry(
            message = message,
            remainingRecipients = recipients.toMutableSet(),
            ackedCount = 0,
            state = ChatDelivery.PENDING,
            lastAttemptAtMs = timestampMs,
            attempts = 1
        )
        ChatDelivery.PENDING
    }

    fun markSendResult(
        messageId: String,
        sentAny: Boolean,
        timestampMs: Long = nowMs()
    ): ChatDelivery? = synchronized(lock) {
        val entry = tracked[messageId] ?: return null
        entry.lastAttemptAtMs = timestampMs
        val next = if (sentAny) ChatDelivery.SENT else ChatDelivery.RECOVERING
        entry.state = next
        next
    }

    fun acknowledge(messageId: String, peerId: String): ChatDelivery? = synchronized(lock) {
        val entry = tracked[messageId] ?: return null
        if (!entry.remainingRecipients.remove(peerId)) {
            return null
        }
        entry.ackedCount += 1
        if (entry.remainingRecipients.isEmpty()) {
            tracked.remove(messageId)
            failedMessages.remove(messageId)
            ChatDelivery.DELIVERED
        } else {
            null
        }
    }

    fun onSignalingDisconnected(timestampMs: Long = nowMs()): List<String> = synchronized(lock) {
        val recovering = mutableListOf<String>()
        for ((id, entry) in tracked) {
            if (entry.state == ChatDelivery.PENDING || entry.state == ChatDelivery.SENT) {
                entry.state = ChatDelivery.RECOVERING
                entry.lastAttemptAtMs = timestampMs
                recovering.add(id)
            }
        }
        recovering
    }

    fun onPeerDisconnected(peerId: String, timestampMs: Long = nowMs()): PeerDisconnectResult = synchronized(lock) {
        val delivered = mutableListOf<String>()
        val recovering = mutableListOf<String>()
        val failed = mutableListOf<String>()
        val toRemove = mutableListOf<String>()

        for ((id, entry) in tracked) {
            if (!entry.remainingRecipients.remove(peerId)) continue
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
                entry.lastAttemptAtMs = timestampMs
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
     * Returns all pending/recovering messages eligible for idempotent resend when transport
     * recovers (DataChannel open or signaling resumed). The exact original message ID is preserved.
     */
    fun markTransportRecovered(
        connectedPeerIds: Set<String>,
        timestampMs: Long = nowMs()
    ): List<ChatMessage> = synchronized(lock) {
        if (connectedPeerIds.isEmpty()) return emptyList()
        val toRetry = mutableListOf<ChatMessage>()
        for (entry in tracked.values) {
            if (entry.state == ChatDelivery.PENDING || entry.state == ChatDelivery.RECOVERING) {
                val hasReachableTarget = entry.remainingRecipients.any { it in connectedPeerIds }
                if (hasReachableTarget) {
                    entry.lastAttemptAtMs = timestampMs
                    entry.attempts += 1
                    toRetry.add(entry.message)
                }
            }
        }
        toRetry
    }

    /**
     * Transitions expired PENDING/RECOVERING messages to FAILED so they never hang indefinitely.
     */
    fun checkTimeouts(
        timestampMs: Long = nowMs(),
        timeoutMs: Long = recoveryTimeoutMs
    ): List<String> = synchronized(lock) {
        val expired = mutableListOf<String>()
        val iterator = tracked.entries.iterator()
        while (iterator.hasNext()) {
            val (id, entry) = iterator.next()
            val waiting = entry.state == ChatDelivery.PENDING || entry.state == ChatDelivery.RECOVERING
            if (waiting && (timestampMs - entry.lastAttemptAtMs) >= timeoutMs) {
                expired.add(id)
                failedMessages[id] = entry.message.copy(delivery = ChatDelivery.FAILED)
                iterator.remove()
            }
        }
        expired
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
        val attempts = (tracked[messageId]?.attempts ?: 1) + 1
        val normalized = source.copy(delivery = ChatDelivery.PENDING)
        seenIds.add(normalized.id)
        tracked[messageId] = TrackedEntry(
            message = normalized,
            remainingRecipients = currentRecipients.toMutableSet(),
            ackedCount = 0,
            state = ChatDelivery.PENDING,
            lastAttemptAtMs = timestampMs,
            attempts = attempts
        )
        normalized
    }

    fun markFailed(messageId: String): Boolean = synchronized(lock) {
        val entry = tracked.remove(messageId) ?: return false
        failedMessages[messageId] = entry.message.copy(delivery = ChatDelivery.FAILED)
        true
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
