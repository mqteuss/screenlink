package app.screenlink.android

import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.MediaAttachment
import app.screenlink.android.model.MediaKind
import app.screenlink.android.model.ReplyPreview
import app.screenlink.android.viewmodel.DirectMessageDeliveryPolicy
import app.screenlink.android.viewmodel.DirectMessageSendCoordinator
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DirectMessageRetryAndVoiceTest {
    @get:Rule val storage = TemporaryFolder()

    private val quote = ReplyPreview("quoted", "Ana", "Mensagem original")

    private fun failedVoice(path: String) = ChatMessage(
        id = "same-dm-id",
        senderId = "owner",
        senderName = "Eu",
        text = "",
        sentAt = 1_700_000_000_000L,
        delivery = ChatDelivery.FAILED,
        replyTo = quote,
        media = MediaAttachment(
            id = "same-media-id",
            kind = MediaKind.AUDIO,
            mime = "audio/mp4",
            localPath = path,
            durationMs = 1_200L
        )
    )

    @Test
    fun retryChangesOnlyDeliveryKeepsOneRowAndDoesNotUndoAck() = runTest {
        val voice = failedVoice("local.m4a")
        val rows = linkedMapOf(voice.id to voice)

        val retry = checkNotNull(DirectMessageSendCoordinator.prepareManualRetry(voice, "owner"))
        rows[retry.id] = retry
        assertEquals(voice.copy(delivery = ChatDelivery.PENDING), rows.values.single())

        // Until the server or live transport accepts it, there is no SENT tick.
        DirectMessageSendCoordinator.finishNetworkDispatch(
            messageId = retry.id,
            dispatchLive = { false },
            dispatchQueue = { false },
            updateDelivery = { id, state -> rows[id] = rows.getValue(id).copy(delivery = state) }
        )
        assertEquals(voice, rows.values.single())

        val acknowledged = voice.copy(delivery = ChatDelivery.DELIVERED)
        assertNull(DirectMessageSendCoordinator.prepareManualRetry(acknowledged, "owner"))
        assertEquals(ChatDelivery.DELIVERED, DirectMessageDeliveryPolicy.resolveNextDelivery(
            acknowledged.delivery, ChatDelivery.FAILED
        ))
    }

    @Test
    fun retryCannotSelectAnotherOwnersMessageOrASecondPendingAttempt() {
        val failed = failedVoice("local.m4a")
        assertNull(DirectMessageSendCoordinator.prepareManualRetry(failed, "other-owner"))
        assertNull(DirectMessageSendCoordinator.prepareManualRetry(failed.copy(delivery = ChatDelivery.PENDING), "owner"))
        assertNull(DirectMessageSendCoordinator.prepareManualRetry(null, "owner"))
    }

    @Test
    fun voiceDatabaseFailureCleansOnlyTheProvisionalCopyThenCanRetryWithTheSameQuote() = runTest {
        val original = storage.newFile("recorded.m4a").apply { writeBytes(byteArrayOf(10, 20, 30)) }
        val provisional = storage.newFile("copy.m4a")
        val voice = failedVoice(provisional.path)
        var stored: ChatMessage? = null
        val failed = DirectMessageSendCoordinator.persistPendingMedia(
            prepareMedia = original::readBytes,
            persistMediaAndMessage = { bytes ->
                provisional.writeBytes(bytes)
                throw IOException("local write refused")
            },
            cleanupOnFailure = { provisional.delete() }
        )

        assertTrue(failed.isFailure)
        assertFalse(provisional.exists())
        assertArrayEquals(byteArrayOf(10, 20, 30), original.readBytes())
        assertNull(stored)

        val retry = DirectMessageSendCoordinator.persistPendingMedia(
            prepareMedia = original::readBytes,
            persistMediaAndMessage = { bytes ->
                provisional.writeBytes(bytes)
                voice.copy(delivery = ChatDelivery.PENDING).also { stored = it }
            }
        )
        assertTrue(retry.isSuccess)
        assertEquals(voice.id, stored?.id)
        assertEquals(quote, stored?.replyTo)
        assertArrayEquals(original.readBytes(), provisional.readBytes())
    }
}
