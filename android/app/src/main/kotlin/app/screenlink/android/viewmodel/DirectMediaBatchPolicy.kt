package app.screenlink.android.viewmodel

import app.screenlink.android.model.ReplyPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** A batch is an ordered prefix of independent DM messages, not a new wire format. */
internal object DirectMediaBatchPolicy {
    const val MAX_ITEMS = 8

    /** Preparation stays cancellable; only the durable insert and its receipt are one unit. */
    suspend fun <Saved : Any> commitWithReceipt(
        commit: suspend () -> Saved?,
        emitReceipt: (Saved) -> Unit
    ): Saved? {
        coroutineContext.ensureActive()
        // Keep the caller dispatcher here; switching to IO happens inside commit. This allows
        // a successful insert to resume on the caller dispatcher and emit its receipt after cancel.
        return withContext(NonCancellable) {
            val saved = commit() ?: return@withContext null
            emitReceipt(saved)
            saved
        }
    }

    data class Planned<T>(
        val item: T,
        val sentAt: Long,
        val caption: String,
        val reply: ReplyPreview?
    )

    suspend fun <T, Saved : Any> acceptPrefix(
        items: List<T>,
        firstSentAt: Long,
        caption: String,
        reply: ReplyPreview?,
        persist: suspend (Planned<T>) -> Saved?,
        onAccepted: (count: Int, saved: Saved) -> Unit = { _, _ -> },
        refreshAfterCommit: suspend (Saved) -> Unit = {}
    ): Int {
        if (items.size !in 1..MAX_ITEMS) return 0
        var accepted = 0
        for ((index, item) in items.withIndex()) {
            val planned = Planned(
                item = item,
                sentAt = firstSentAt + index,
                caption = caption.takeIf { index == 0 }.orEmpty(),
                reply = reply.takeIf { index == 0 }
            )
            val saved = persist(planned) ?: break
            accepted++
            onAccepted(accepted, saved)
            // Window/summary refresh is not part of the durable insert.
            try {
                refreshAfterCommit(saved)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // An already committed attachment must not be offered as a new send again.
            }
        }
        return accepted
    }
}
