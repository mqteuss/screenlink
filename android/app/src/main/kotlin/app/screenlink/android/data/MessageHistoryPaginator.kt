package app.screenlink.android.data

import app.screenlink.android.model.ChatMessage
import java.util.Locale

data class MessagePageCursor(
    val sentAt: Long,
    val rowId: String
)

data class MessagePageResult(
    val messages: List<ChatMessage>,
    val hasMore: Boolean,
    val nextCursor: MessagePageCursor?
)

data class MessageSearchResult(
    val messages: List<ChatMessage>,
    val totalMatches: Int,
    val hasMore: Boolean,
    val nextCursor: MessagePageCursor?
)

data class MessageAroundResult(
    val found: Boolean,
    val messages: List<ChatMessage>,
    val hasOlder: Boolean,
    val olderCursor: MessagePageCursor?,
    val hasNewer: Boolean,
    val newerCursor: MessagePageCursor?
)

data class IndexedMessageRecord(
    val ownerAccountId: String,
    val conversationId: String,
    val rowId: String,
    val message: ChatMessage
)

object MessageHistoryPaginator {
    const val DEFAULT_PAGE_SIZE = 80
    const val DEFAULT_SEARCH_PAGE_SIZE = 50
    const val DEFAULT_AROUND_BEFORE = 40
    const val DEFAULT_AROUND_AFTER = 60

    private val DESC_COMPARATOR = compareByDescending<IndexedMessageRecord> { it.message.sentAt }
        .thenByDescending { it.rowId }

    private val ASC_COMPARATOR = compareBy<IndexedMessageRecord> { it.message.sentAt }
        .thenBy { it.rowId }

    private val MESSAGE_ASC_COMPARATOR = compareBy<ChatMessage> { it.sentAt }
        .thenBy { it.id }

    fun isStrictlyBefore(sentAt: Long, rowId: String, cursor: MessagePageCursor): Boolean {
        return sentAt < cursor.sentAt || (sentAt == cursor.sentAt && rowId < cursor.rowId)
    }

    fun isStrictlyAfter(sentAt: Long, rowId: String, targetSentAt: Long, targetRowId: String): Boolean {
        return sentAt > targetSentAt || (sentAt == targetSentAt && rowId > targetRowId)
    }

    fun matchesQuery(text: String, mediaName: String?, normalizedLowerQuery: String): Boolean {
        if (normalizedLowerQuery.isEmpty()) return false
        if (text.lowercase(Locale.ROOT).contains(normalizedLowerQuery)) return true
        if (!mediaName.isNullOrEmpty() && mediaName.lowercase(Locale.ROOT).contains(normalizedLowerQuery)) {
            return true
        }
        return false
    }

    fun mergeOlderPage(
        current: List<ChatMessage>,
        olderPage: List<ChatMessage>
    ): Pair<List<ChatMessage>, Int> {
        if (olderPage.isEmpty()) return current to 0

        val existingIds = HashSet<String>(current.size * 2)
        for (msg in current) {
            existingIds.add(msg.id)
        }

        val uniqueOlder = ArrayList<ChatMessage>(olderPage.size)
        val seenOlder = HashSet<String>(olderPage.size * 2)
        for (msg in olderPage) {
            if (!existingIds.contains(msg.id) && seenOlder.add(msg.id)) {
                uniqueOlder.add(msg)
            }
        }

        if (uniqueOlder.isEmpty()) return current to 0
        if (current.isEmpty()) {
            val sortedOlder = uniqueOlder.sortedWith(MESSAGE_ASC_COMPARATOR)
            return sortedOlder to sortedOlder.size
        }

        val firstCurrentId = current.first().id
        val firstCurrent = current.first()
        val lastOlder = uniqueOlder.last()
        val alreadyOrderedAcrossBoundary =
            lastOlder.sentAt < firstCurrent.sentAt ||
                (lastOlder.sentAt == firstCurrent.sentAt && lastOlder.id < firstCurrent.id)

        val merged = if (alreadyOrderedAcrossBoundary && isSortedChronologically(uniqueOlder) && isSortedChronologically(current)) {
            ArrayList<ChatMessage>(uniqueOlder.size + current.size).apply {
                addAll(uniqueOlder)
                addAll(current)
            }
        } else {
            ArrayList<ChatMessage>(uniqueOlder.size + current.size).apply {
                addAll(uniqueOlder)
                addAll(current)
                sortWith(MESSAGE_ASC_COMPARATOR)
            }
        }

        val prependedCount = merged.indexOfFirst { it.id == firstCurrentId }.let { idx ->
            if (idx >= 0) idx else uniqueOlder.size
        }
        return merged to prependedCount
    }

    fun mergeLiveMessage(
        current: List<ChatMessage>,
        incoming: ChatMessage,
        viewingOlderWindow: Boolean
    ): List<ChatMessage> {
        val existingIdx = current.indexOfFirst { it.id == incoming.id }
        if (existingIdx >= 0) {
            val updated = current.toMutableList()
            updated[existingIdx] = incoming
            return updated
        }
        if (viewingOlderWindow) {
            return current
        }
        val last = current.lastOrNull()
        if (last == null || incoming.sentAt > last.sentAt || (incoming.sentAt == last.sentAt && incoming.id >= last.id)) {
            return current + incoming
        }
        val sorted = ArrayList<ChatMessage>(current.size + 1)
        sorted.addAll(current)
        sorted.add(incoming)
        sorted.sortWith(MESSAGE_ASC_COMPARATOR)
        return sorted
    }

    fun paginateRecords(
        records: List<IndexedMessageRecord>,
        limit: Int = DEFAULT_PAGE_SIZE,
        beforeCursor: MessagePageCursor? = null
    ): MessagePageResult {
        val safeLimit = limit.coerceIn(1, 1000)
        val filtered = records
            .asSequence()
            .filter { rec ->
                beforeCursor == null || isStrictlyBefore(rec.message.sentAt, rec.rowId, beforeCursor)
            }
            .sortedWith(DESC_COMPARATOR)
            .take(safeLimit + 1)
            .toList()

        val hasMore = filtered.size > safeLimit
        val pageDesc = if (hasMore) filtered.take(safeLimit) else filtered
        val nextCursor = if (hasMore && pageDesc.isNotEmpty()) {
            val oldest = pageDesc.last()
            MessagePageCursor(sentAt = oldest.message.sentAt, rowId = oldest.rowId)
        } else {
            null
        }
        return MessagePageResult(
            messages = pageDesc.asReversed().map { it.message },
            hasMore = hasMore,
            nextCursor = nextCursor
        )
    }

    fun paginateRecords(
        records: List<IndexedMessageRecord>,
        ownerAccountId: String,
        conversationId: String,
        limit: Int = DEFAULT_PAGE_SIZE,
        beforeCursor: MessagePageCursor? = null
    ): MessagePageResult {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank()) {
            return MessagePageResult(messages = emptyList(), hasMore = false, nextCursor = null)
        }
        val scoped = records.filter { it.ownerAccountId == owner && it.conversationId == conversationId }
        return paginateRecords(scoped, limit, beforeCursor)
    }

    fun searchRecords(
        records: List<IndexedMessageRecord>,
        query: String,
        limit: Int = DEFAULT_SEARCH_PAGE_SIZE,
        beforeCursor: MessagePageCursor? = null
    ): MessageSearchResult {
        val normalized = query.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) {
            return MessageSearchResult(messages = emptyList(), totalMatches = 0, hasMore = false, nextCursor = null)
        }
        val safeLimit = limit.coerceIn(1, 500)
        val allMatches = records
            .asSequence()
            .filter { rec ->
                !rec.message.system && matchesQuery(rec.message.text, rec.message.media?.name, normalized)
            }
            .sortedWith(DESC_COMPARATOR)
            .toList()

        val totalMatches = allMatches.size
        val candidates = if (beforeCursor == null) {
            allMatches
        } else {
            allMatches.filter { rec -> isStrictlyBefore(rec.message.sentAt, rec.rowId, beforeCursor) }
        }
        val hasMore = candidates.size > safeLimit
        val pageSlice = if (hasMore) candidates.take(safeLimit) else candidates
        val nextCursor = if (hasMore && pageSlice.isNotEmpty()) {
            val oldest = pageSlice.last()
            MessagePageCursor(sentAt = oldest.message.sentAt, rowId = oldest.rowId)
        } else {
            null
        }
        return MessageSearchResult(
            messages = pageSlice.map { it.message },
            totalMatches = totalMatches,
            hasMore = hasMore,
            nextCursor = nextCursor
        )
    }

    fun searchRecords(
        records: List<IndexedMessageRecord>,
        ownerAccountId: String,
        conversationId: String,
        query: String,
        limit: Int = DEFAULT_SEARCH_PAGE_SIZE,
        beforeCursor: MessagePageCursor? = null
    ): MessageSearchResult {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank()) {
            return MessageSearchResult(messages = emptyList(), totalMatches = 0, hasMore = false, nextCursor = null)
        }
        val scoped = records.filter { it.ownerAccountId == owner && it.conversationId == conversationId }
        return searchRecords(scoped, query, limit, beforeCursor)
    }

    fun windowAroundRecord(
        records: List<IndexedMessageRecord>,
        targetId: String,
        beforeLimit: Int = DEFAULT_AROUND_BEFORE,
        afterLimit: Int = DEFAULT_AROUND_AFTER
    ): MessageAroundResult {
        if (targetId.isBlank()) {
            return MessageAroundResult(false, emptyList(), false, null, false, null)
        }
        val target = records.firstOrNull { it.message.id == targetId || it.rowId == targetId }
            ?: return MessageAroundResult(false, emptyList(), false, null, false, null)

        val safeBefore = beforeLimit.coerceIn(0, 500)
        val safeAfter = afterLimit.coerceIn(0, 500)
        val targetSentAt = target.message.sentAt
        val targetRowId = target.rowId
        val targetCursor = MessagePageCursor(sentAt = targetSentAt, rowId = targetRowId)

        val olderRaw = records
            .asSequence()
            .filter { isStrictlyBefore(it.message.sentAt, it.rowId, targetCursor) }
            .sortedWith(DESC_COMPARATOR)
            .take(safeBefore + 1)
            .toList()
        val hasOlder = olderRaw.size > safeBefore
        val olderDesc = if (hasOlder) olderRaw.take(safeBefore) else olderRaw
        val olderCursor = if (hasOlder) {
            olderDesc.lastOrNull()?.let { MessagePageCursor(it.message.sentAt, it.rowId) } ?: targetCursor
        } else {
            null
        }

        val newerRaw = records
            .asSequence()
            .filter { isStrictlyAfter(it.message.sentAt, it.rowId, targetSentAt, targetRowId) }
            .sortedWith(ASC_COMPARATOR)
            .take(safeAfter + 1)
            .toList()
        val hasNewer = newerRaw.size > safeAfter
        val newerAsc = if (hasNewer) newerRaw.take(safeAfter) else newerRaw
        val newerCursor = if (hasNewer) {
            newerAsc.lastOrNull()?.let { MessagePageCursor(it.message.sentAt, it.rowId) } ?: targetCursor
        } else {
            null
        }

        val combined = ArrayList<ChatMessage>(olderDesc.size + 1 + newerAsc.size)
        for (i in olderDesc.indices.reversed()) {
            combined.add(olderDesc[i].message)
        }
        combined.add(target.message)
        for (rec in newerAsc) {
            combined.add(rec.message)
        }

        return MessageAroundResult(
            found = true,
            messages = combined,
            hasOlder = hasOlder,
            olderCursor = olderCursor,
            hasNewer = hasNewer,
            newerCursor = newerCursor
        )
    }

    fun windowAroundRecord(
        records: List<IndexedMessageRecord>,
        ownerAccountId: String,
        conversationId: String,
        targetId: String,
        beforeLimit: Int = DEFAULT_AROUND_BEFORE,
        afterLimit: Int = DEFAULT_AROUND_AFTER
    ): MessageAroundResult {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank()) {
            return MessageAroundResult(false, emptyList(), false, null, false, null)
        }
        val scoped = records.filter { it.ownerAccountId == owner && it.conversationId == conversationId }
        return windowAroundRecord(scoped, targetId, beforeLimit, afterLimit)
    }

    private fun isSortedChronologically(list: List<ChatMessage>): Boolean {
        for (i in 1 until list.size) {
            val prev = list[i - 1]
            val curr = list[i]
            if (prev.sentAt > curr.sentAt || (prev.sentAt == curr.sentAt && prev.id > curr.id)) {
                return false
            }
        }
        return true
    }
}
