package app.screenlink.android

import app.screenlink.android.data.AccountScopePolicy
import app.screenlink.android.data.IndexedMessageRecord
import app.screenlink.android.data.MessageHistoryPaginator
import app.screenlink.android.data.MessagePageCursor
import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.MediaAttachment
import app.screenlink.android.model.MediaKind
import app.screenlink.android.model.MediaStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageHistoryPaginationTest {

    private val accountA = "user-account-a"
    private val accountB = "user-account-b"
    private val peerId = "peer-friend-1"
    private val convA = AccountScopePolicy.scopedConversationId(accountA, peerId)
    private val convB = AccountScopePolicy.scopedConversationId(accountB, peerId)

    private fun buildSyntheticDataset(): List<IndexedMessageRecord> {
        val records = mutableListOf<IndexedMessageRecord>()
        val baseTs = 1_700_000_000_000L

        // 300 messages for Account A with intentional timestamp-tie clusters:
        // - Cluster 1: indices 1..10 share exact same sentAt
        // - Cluster 2: indices 145..156 share exact same sentAt
        // - Cluster 3: indices 255..265 share exact same sentAt
        // - Cluster 4: indices 290..300 share exact same sentAt
        for (i in 1..300) {
            val padded = i.toString().padStart(3, '0')
            val msgId = "m-$padded"
            val sentAt = when (i) {
                in 1..10 -> baseTs + 1_000L
                in 145..156 -> baseTs + 150_000L
                in 255..265 -> baseTs + 260_000L
                in 290..300 -> baseTs + 300_000L
                else -> baseTs + (i * 1_000L)
            }
            val text = when (i) {
                1 -> "Primeira mensagem histórica com Café especial"
                6 -> "Cluster inicial Café empate #006"
                150 -> "Meio da conversa com Coração partido"
                152 -> "Cluster meio Café empate #152"
                260 -> "Áudio importante na reunião"
                295 -> "Cluster final Café empate #295"
                300 -> "Última mensagem recente"
                else -> "Mensagem sintética número $padded"
            }
            val media = if (i == 42) {
                MediaAttachment(
                    id = "media-42",
                    kind = MediaKind.IMAGE,
                    mime = "image/jpeg",
                    name = "Comprovante_Relatório.jpg",
                    status = MediaStatus.READY
                )
            } else {
                null
            }
            records.add(
                IndexedMessageRecord(
                    ownerAccountId = accountA,
                    conversationId = convA,
                    rowId = AccountScopePolicy.scopedMessageRowId(accountA, msgId),
                    message = ChatMessage(
                        id = msgId,
                        senderId = if (i % 2 == 0) accountA else peerId,
                        senderName = if (i % 2 == 0) "Eu" else "Amigo",
                        text = text,
                        sentAt = sentAt,
                        delivery = if (i % 2 == 0) ChatDelivery.DELIVERED else null,
                        media = media
                    )
                )
            )
        }

        // System message inside Account A conversation (must be excluded from search)
        records.add(
            IndexedMessageRecord(
                ownerAccountId = accountA,
                conversationId = convA,
                rowId = AccountScopePolicy.scopedMessageRowId(accountA, "sys-001"),
                message = ChatMessage(
                    id = "sys-001",
                    senderId = "system",
                    senderName = "Sistema",
                    text = "Café sistema não deve aparecer",
                    sentAt = baseTs + 150_500L,
                    system = true
                )
            )
        )

        // 40 messages for Account B sharing exact same timestamps & query terms (must never leak!)
        for (i in 1..40) {
            val padded = i.toString().padStart(3, '0')
            val msgId = "b-$padded"
            records.add(
                IndexedMessageRecord(
                    ownerAccountId = accountB,
                    conversationId = convB,
                    rowId = AccountScopePolicy.scopedMessageRowId(accountB, msgId),
                    message = ChatMessage(
                        id = msgId,
                        senderId = accountB,
                        senderName = "Conta B",
                        text = "Segredo da Conta B com Café #$padded",
                        sentAt = baseTs + (i * 1_000L)
                    )
                )
            )
        }

        // Shuffle input order to guarantee paginator never relies on insertion order
        return records.reversed()
    }

    @Test
    fun paginateAll300MessagesWithTimestampTiesAndAccountIsolation() {
        val dataset = buildSyntheticDataset()
        val expectedIdsA = dataset
            .filter { it.ownerAccountId == accountA && it.conversationId == convA }
            .sortedWith(compareBy<IndexedMessageRecord> { it.message.sentAt }.thenBy { it.rowId })
            .map { it.message.id }
        assertEquals(301, expectedIdsA.size) // 300 user + 1 system

        var cursor: MessagePageCursor? = null
        var accumulated = emptyList<ChatMessage>()
        var pageCount = 0

        while (true) {
            val page = MessageHistoryPaginator.paginateRecords(
                records = dataset,
                ownerAccountId = accountA,
                conversationId = convA,
                limit = 40,
                beforeCursor = cursor
            )
            pageCount += 1
            assertTrue("Page $pageCount should never be empty", page.messages.isNotEmpty())
            assertTrue("No page may contain Account B messages", page.messages.none { it.id.startsWith("b-") })

            val (merged, prepended) = MessageHistoryPaginator.mergeOlderPage(accumulated, page.messages)
            assertEquals("Every message in a fresh cursor page must be newly prepended", page.messages.size, prepended)
            accumulated = merged

            if (!page.hasMore) {
                assertNull("Final page must have null nextCursor", page.nextCursor)
                break
            }
            assertNotNull("Non-final page must expose nextCursor", page.nextCursor)
            assertTrue("Cursor must strictly advance backwards", cursor == null || page.nextCursor != cursor)
            cursor = page.nextCursor
        }

        assertEquals("301 rows at limit 40 must span 8 pages", 8, pageCount)
        assertEquals(expectedIdsA.size, accumulated.size)
        assertEquals(expectedIdsA.toSet().size, accumulated.map { it.id }.toSet().size)
        assertEquals(expectedIdsA, accumulated.map { it.id })
    }

    @Test
    fun paginate300UserMessagesOnlyProducesExact8Pages() {
        val dataset = buildSyntheticDataset().filterNot { it.message.system }
        var cursor: MessagePageCursor? = null
        val seenIds = mutableListOf<String>()
        var pages = 0

        do {
            val page = MessageHistoryPaginator.paginateRecords(
                records = dataset,
                ownerAccountId = accountA,
                conversationId = convA,
                limit = 40,
                beforeCursor = cursor
            )
            pages += 1
            seenIds.addAll(page.messages.map { it.id })
            cursor = page.nextCursor
        } while (cursor != null)

        assertEquals(8, pages)
        assertEquals(300, seenIds.size)
        assertEquals(300, seenIds.distinct().size)
        assertTrue(seenIds.none { it.startsWith("b-") })
    }

    @Test
    fun mergeOlderPageAndLiveMessagePreserveScrollAnchorAndOrder() {
        val dataset = buildSyntheticDataset().filterNot { it.message.system }
        val latestPage = MessageHistoryPaginator.paginateRecords(
            records = dataset,
            ownerAccountId = accountA,
            conversationId = convA,
            limit = 80
        )
        assertEquals(80, latestPage.messages.size)
        assertTrue(latestPage.hasMore)

        // Live message #301 arrives right before the older page returns
        val live301 = ChatMessage(
            id = "m-301",
            senderId = peerId,
            senderName = "Amigo",
            text = "Chegou ao vivo durante paginação",
            sentAt = latestPage.messages.last().sentAt + 1_000L
        )
        val afterLive = MessageHistoryPaginator.mergeLiveMessage(
            current = latestPage.messages,
            incoming = live301,
            viewingOlderWindow = false
        )
        assertEquals(81, afterLive.size)
        assertEquals("m-301", afterLive.last().id)

        // Older page arrives (with 1 overlapping duplicate message to verify dedup)
        val olderPage = MessageHistoryPaginator.paginateRecords(
            records = dataset,
            ownerAccountId = accountA,
            conversationId = convA,
            limit = 40,
            beforeCursor = latestPage.nextCursor
        )
        val overlapWithDup = olderPage.messages + listOf(latestPage.messages.first(), olderPage.messages.last())
        val (merged, prependedCount) = MessageHistoryPaginator.mergeOlderPage(afterLive, overlapWithDup)

        assertEquals(40, prependedCount)
        assertEquals(121, merged.size)
        assertEquals(121, merged.map { it.id }.distinct().size)
        assertEquals("m-301", merged.last().id)

        // Verify strict chronological ordering
        for (i in 1 until merged.size) {
            val prev = merged[i - 1]
            val curr = merged[i]
            assertTrue(
                "Out-of-order pair at $i: (${prev.sentAt}, ${prev.id}) vs (${curr.sentAt}, ${curr.id})",
                prev.sentAt < curr.sentAt || (prev.sentAt == curr.sentAt && prev.id < curr.id)
            )
        }

        // Duplicate live message updates existing entry instead of duplicating
        val updatedLive301 = live301.copy(reactions = mapOf("🔥" to listOf(accountA)))
        val afterUpdate = MessageHistoryPaginator.mergeLiveMessage(merged, updatedLive301, viewingOlderWindow = false)
        assertEquals(121, afterUpdate.size)
        assertEquals(mapOf("🔥" to listOf(accountA)), afterUpdate.last().reactions)

        // Viewing older window keeps historical slice completely stable for new live arrivals
        val live302 = live301.copy(id = "m-302", sentAt = live301.sentAt + 1_000L)
        val whileViewingOlder = MessageHistoryPaginator.mergeLiveMessage(afterUpdate, live302, viewingOlderWindow = true)
        assertEquals(afterUpdate, whileViewingOlder)
        assertFalse(whileViewingOlder.any { it.id == "m-302" })

        // Existing message inside the older window still receives in-place updates (reactions/delivery)
        val midMsg = afterUpdate[10]
        val midUpdated = midMsg.copy(delivery = ChatDelivery.DELIVERED, reactions = mapOf("❤️" to listOf(peerId)))
        val afterMidUpdate = MessageHistoryPaginator.mergeLiveMessage(afterUpdate, midUpdated, viewingOlderWindow = true)
        assertEquals(afterUpdate.size, afterMidUpdate.size)
        assertEquals(midUpdated, afterMidUpdate[10])
    }

    @Test
    fun mergeLiveMessageInsertsOutOfOrderMessageChronologically() {
        val t1 = 10_000L
        val current = listOf(
            ChatMessage(id = "m-1", senderId = accountA, senderName = "Eu", text = "a", sentAt = t1),
            ChatMessage(id = "m-3", senderId = accountA, senderName = "Eu", text = "c", sentAt = t1 + 2_000L)
        )
        val late = ChatMessage(id = "m-2", senderId = peerId, senderName = "Amigo", text = "b", sentAt = t1 + 1_000L)
        val merged = MessageHistoryPaginator.mergeLiveMessage(current, late, viewingOlderWindow = false)
        assertEquals(listOf("m-1", "m-2", "m-3"), merged.map { it.id })
    }

    @Test
    fun fullHistorySearchFindsOldestMessageTiedClustersUnicodeAndMediaNames() {
        val dataset = buildSyntheticDataset()

        // Blank query yields empty result
        val emptyResult = MessageHistoryPaginator.searchRecords(dataset, accountA, convA, "   ")
        assertEquals(0, emptyResult.totalMatches)
        assertTrue(emptyResult.messages.isEmpty())
        assertFalse(emptyResult.hasMore)
        assertNull(emptyResult.nextCursor)

        // Case-insensitive Unicode query "café" matches #295, #152, #006, #001 (excludes system & Account B)
        val firstSearchPage = MessageHistoryPaginator.searchRecords(
            records = dataset,
            ownerAccountId = accountA,
            conversationId = convA,
            query = "café",
            limit = 2
        )
        assertEquals(4, firstSearchPage.totalMatches)
        assertEquals(listOf("m-295", "m-152"), firstSearchPage.messages.map { it.id })
        assertTrue(firstSearchPage.hasMore)
        assertNotNull(firstSearchPage.nextCursor)

        val secondSearchPage = MessageHistoryPaginator.searchRecords(
            records = dataset,
            ownerAccountId = accountA,
            conversationId = convA,
            query = "CAFÉ",
            limit = 2,
            beforeCursor = firstSearchPage.nextCursor
        )
        assertEquals(4, secondSearchPage.totalMatches)
        assertEquals(listOf("m-006", "m-001"), secondSearchPage.messages.map { it.id })
        assertFalse(secondSearchPage.hasMore)
        assertNull(secondSearchPage.nextCursor)

        // Unicode accented queries
        val audioResult = MessageHistoryPaginator.searchRecords(dataset, accountA, convA, "áudio")
        assertEquals(listOf("m-260"), audioResult.messages.map { it.id })
        assertEquals(1, audioResult.totalMatches)

        val heartResult = MessageHistoryPaginator.searchRecords(dataset, accountA, convA, "CORAÇÃO")
        assertEquals(listOf("m-150"), heartResult.messages.map { it.id })
        assertEquals(1, heartResult.totalMatches)

        // Media filename search
        val mediaResult = MessageHistoryPaginator.searchRecords(dataset, accountA, convA, "relatório.jpg")
        assertEquals(listOf("m-042"), mediaResult.messages.map { it.id })
        assertEquals(1, mediaResult.totalMatches)

        // Account B isolation check
        val accountBSearch = MessageHistoryPaginator.searchRecords(dataset, accountB, convB, "café", limit = 100)
        assertEquals(40, accountBSearch.totalMatches)
        assertTrue(accountBSearch.messages.all { it.id.startsWith("b-") })
    }

    @Test
    fun windowAroundRecordCoversOldestMiddleNewestTiesAndMissing() {
        val dataset = buildSyntheticDataset().filterNot { it.message.system }

        // Oldest message (#1)
        val oldest = MessageHistoryPaginator.windowAroundRecord(
            records = dataset,
            ownerAccountId = accountA,
            conversationId = convA,
            targetId = "m-001",
            beforeLimit = 40,
            afterLimit = 60
        )
        assertTrue(oldest.found)
        assertFalse(oldest.hasOlder)
        assertNull(oldest.olderCursor)
        assertTrue(oldest.hasNewer)
        assertNotNull(oldest.newerCursor)
        assertEquals(61, oldest.messages.size)
        assertEquals("m-001", oldest.messages.first().id)
        assertEquals("m-061", oldest.messages.last().id)

        // Middle message (#150 inside tied-timestamp cluster 145..156)
        val middle = MessageHistoryPaginator.windowAroundRecord(
            records = dataset,
            ownerAccountId = accountA,
            conversationId = convA,
            targetId = "m-150",
            beforeLimit = 40,
            afterLimit = 60
        )
        assertTrue(middle.found)
        assertTrue(middle.hasOlder)
        assertNotNull(middle.olderCursor)
        assertTrue(middle.hasNewer)
        assertNotNull(middle.newerCursor)
        assertEquals(101, middle.messages.size)
        assertEquals("m-110", middle.messages.first().id)
        assertEquals("m-150", middle.messages[40].id)
        assertEquals("m-210", middle.messages.last().id)
        assertEquals(101, middle.messages.map { it.id }.distinct().size)

        // Newest message (#300)
        val newest = MessageHistoryPaginator.windowAroundRecord(
            records = dataset,
            ownerAccountId = accountA,
            conversationId = convA,
            targetId = "m-300",
            beforeLimit = 40,
            afterLimit = 60
        )
        assertTrue(newest.found)
        assertTrue(newest.hasOlder)
        assertNotNull(newest.olderCursor)
        assertFalse(newest.hasNewer)
        assertNull(newest.newerCursor)
        assertEquals(41, newest.messages.size)
        assertEquals("m-260", newest.messages.first().id)
        assertEquals("m-300", newest.messages.last().id)

        // Nonexistent ID and cross-account ID return found = false
        val missing = MessageHistoryPaginator.windowAroundRecord(dataset, accountA, convA, "does-not-exist")
        assertFalse(missing.found)
        assertTrue(missing.messages.isEmpty())
        assertNull(missing.olderCursor)
        assertNull(missing.newerCursor)

        val crossAccount = MessageHistoryPaginator.windowAroundRecord(dataset, accountA, convA, "b-001")
        assertFalse(crossAccount.found)
        assertTrue(crossAccount.messages.isEmpty())

        // Zero-limit window keeps non-null cursors pointing at target when surrounding rows exist
        val zeroWindow = MessageHistoryPaginator.windowAroundRecord(
            records = dataset,
            ownerAccountId = accountA,
            conversationId = convA,
            targetId = "m-150",
            beforeLimit = 0,
            afterLimit = 0
        )
        assertTrue(zeroWindow.found)
        assertEquals(listOf("m-150"), zeroWindow.messages.map { it.id })
        assertTrue(zeroWindow.hasOlder)
        assertNotNull(zeroWindow.olderCursor)
        assertTrue(zeroWindow.hasNewer)
        assertNotNull(zeroWindow.newerCursor)
    }
}
