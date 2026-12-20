package app.screenlink.android.viewmodel

/**
 * Binds queued friend room invites to the exact room creation generation that
 * originated them. Prevents stale invites from leaking into a subsequent room
 * after an error, cancellation, room leave, or switch to joining another room.
 */
class PendingRoomInviteQueue {

    private var generationCounter: Long = 0L
    private var activeCreationGeneration: Long? = null
    private val queuedRecipientIds = LinkedHashSet<String>()

    @Synchronized
    fun beginRoomCreation(): Long {
        generationCounter += 1L
        queuedRecipientIds.clear()
        activeCreationGeneration = generationCounter
        return generationCounter
    }

    @Synchronized
    fun beginOtherSession(): Long {
        generationCounter += 1L
        queuedRecipientIds.clear()
        activeCreationGeneration = null
        return generationCounter
    }

    @Synchronized
    fun activeCreationGeneration(): Long? = activeCreationGeneration

    @Synchronized
    fun enqueueForGeneration(generation: Long, recipientId: String): Boolean {
        val normalized = recipientId.trim()
        if (normalized.isEmpty()) return false
        if (activeCreationGeneration != generation) return false
        queuedRecipientIds.add(normalized)
        return true
    }

    @Synchronized
    fun consumeForRoomReady(generation: Long, roomId: String, roomToken: String): List<String> {
        if (activeCreationGeneration != generation) return emptyList()
        if (roomId.isBlank() || roomToken.isBlank()) return emptyList()
        val recipients = queuedRecipientIds.toList()
        queuedRecipientIds.clear()
        activeCreationGeneration = null
        return recipients
    }

    @Synchronized
    fun discardAll() {
        queuedRecipientIds.clear()
        activeCreationGeneration = null
    }

    @Synchronized
    fun pendingCount(): Int = queuedRecipientIds.size
}
