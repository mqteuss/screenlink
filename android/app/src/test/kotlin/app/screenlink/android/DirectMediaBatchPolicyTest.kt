package app.screenlink.android

import app.screenlink.android.model.ReplyPreview
import app.screenlink.android.viewmodel.DirectMediaBatchPolicy
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectMediaBatchPolicyTest {
    private val reply = ReplyPreview("quoted-id", "Ana", "Texto citado")

    @Test
    fun mixedAttachmentsArePreparedSeriallyWithIncreasingDatesAndOneCaptionAndReply() = runTest {
        val selection = listOf("2.png", "1.mp4", "4.jpg", "3.mov", "5.jpg", "6.png", "7.mp4", "8.jpg")
        val committed = mutableListOf<DirectMediaBatchPolicy.Planned<String>>()
        val progress = mutableListOf<Int>()
        var preparing = 0
        var peak = 0

        val accepted = DirectMediaBatchPolicy.acceptPrefix(
            items = selection,
            firstSentAt = 1_000L,
            caption = "Legendas só na primeira",
            reply = reply,
            persist = {
                preparing++
                peak = maxOf(preparing, peak)
                delay(4)
                preparing--
                committed += it
                it
            },
            onAccepted = { count, _ -> progress += count }
        )
        assertEquals(8, accepted)
        assertEquals(1, peak)
        assertEquals(selection, committed.map { it.item })
        assertEquals((1_000L..1_007L).toList(), committed.map { it.sentAt })
        assertEquals("Legendas só na primeira", committed.first().caption)
        assertEquals(reply, committed.first().reply)
        assertTrue(committed.drop(1).all { it.caption.isEmpty() && it.reply == null })
        assertEquals((1..8).toList(), progress)
    }

    @Test
    fun stopsAtFirstRejectedLocalWriteAndLeavesSuffixUntouched() = runTest {
        val attempted = mutableListOf<String>()
        val committed = mutableListOf<String>()
        val selection = listOf("foto.jpg", "vazio.mp4", "restante.png")
        val accepted = DirectMediaBatchPolicy.acceptPrefix(
            items = selection,
            firstSentAt = 2_000L,
            caption = "Cena",
            reply = reply,
            persist = { item ->
                attempted += item.item
                if (item.item == "vazio.mp4") null else item
            },
            onAccepted = { _, item -> committed += item.item }
        )
        assertEquals(1, accepted)
        assertEquals(listOf("foto.jpg", "vazio.mp4"), attempted)
        assertEquals(listOf("foto.jpg"), committed)
        assertEquals(listOf("vazio.mp4", "restante.png"), selection.drop(accepted))
    }

    @Test
    fun refreshFailureDoesNotUndoCommittedMediaOrRepeatIt() = runTest {
        val rows = linkedMapOf<Long, String>()
        val progress = mutableListOf<Int>()
        val accepted = DirectMediaBatchPolicy.acceptPrefix(
            items = listOf("foto.jpg", "video.mp4"),
            firstSentAt = 3_000L,
            caption = "Texto",
            reply = reply,
            persist = { item ->
                assertNull(rows.put(item.sentAt, item.item))
                item
            },
            onAccepted = { count, _ -> progress += count },
            refreshAfterCommit = { throw IOException("Next page temporarily unreadable") }
        )
        assertEquals(2, accepted)
        assertEquals(listOf("foto.jpg", "video.mp4"), rows.values.toList())
        assertEquals(listOf(1, 2), progress)
    }

    @Test
    fun cancellationAfterInsertStillConsumesTheCommittedDraftPrefix() = runTest {
        val disk = StandardTestDispatcher(testScheduler, name = "fake-disk")
        val insertFinished = CompletableDeferred<Unit>()
        val letDiskReturn = CompletableDeferred<Unit>()
        val opened = mutableListOf<String>()
        val rows = mutableListOf<String>()
        val draft = mutableListOf("first.jpg", "second.mp4")
        val receipts = mutableListOf<String>()

        val send = launch {
            DirectMediaBatchPolicy.acceptPrefix(
                items = draft.toList(),
                firstSentAt = 5_000L,
                caption = "Primeiro",
                reply = reply,
                persist = { item ->
                    yield() // Preparation is cancellable before any durable operation.
                    opened += item.item
                    DirectMediaBatchPolicy.commitWithReceipt(
                        commit = {
                            withContext(disk) {
                                rows += item.item
                                insertFinished.complete(Unit)
                                // A route is destroyed after SQLite reports success but before
                                // this continuation would ordinarily return to Main.
                                letDiskReturn.await()
                                item
                            }
                        },
                        emitReceipt = {
                            receipts += it.item
                            draft.remove(it.item)
                        }
                    )
                }
            )
        }
        insertFinished.await()
        send.cancel()
        letDiskReturn.complete(Unit)
        send.join()

        assertEquals(listOf("first.jpg"), opened)
        assertEquals(listOf("first.jpg"), rows)
        assertEquals(listOf("first.jpg"), receipts)
        assertEquals(listOf("second.mp4"), draft)
    }

    @Test
    fun refusesOversizedBatchBeforeOpeningAnyFile() = runTest {
        val accepted = DirectMediaBatchPolicy.acceptPrefix(
            items = List(9) { "file-$it" },
            firstSentAt = 4_000L,
            caption = "",
            reply = null,
            persist = { _: DirectMediaBatchPolicy.Planned<String> -> error("No file should be opened") },
            onAccepted = { _, _ -> error("No file should be accepted") }
        )
        assertEquals(0, accepted)
    }
}
