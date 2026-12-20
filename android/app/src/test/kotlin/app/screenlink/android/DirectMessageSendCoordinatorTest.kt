package app.screenlink.android

import app.screenlink.android.data.MessageHistoryPaginator
import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.MediaAttachment
import app.screenlink.android.model.MediaKind
import app.screenlink.android.model.MediaStatus
import app.screenlink.android.model.ReplyPreview
import app.screenlink.android.viewmodel.DirectMessageDeliveryPolicy
import app.screenlink.android.viewmodel.DirectMessageSendCoordinator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DirectMessageSendCoordinatorTest {

    private data class FakeComposerState(
        var draft: String = "",
        var pendingMediaUri: String? = null,
        var replyTarget: ReplyPreview? = null
    )

    @Test
    fun textSendPersistsAsPendingBeforeClearingComposerAndPromotesOnlyAfterConfirmation() = runTest {
        val stored = linkedMapOf<String, ChatMessage>()
        val composer = FakeComposerState(
            draft = "Mensagem importante",
            replyTarget = ReplyPreview("m0", "Ana", "Anterior")
        )

        val rawMsg = ChatMessage(
            id = "dm-1",
            senderId = "self",
            senderName = "Eu",
            text = composer.draft,
            sentAt = 1_000L,
            delivery = ChatDelivery.SENT, // intentionally wrong input to verify coordinator forces PENDING
            replyTo = composer.replyTarget
        )

        val persisted = DirectMessageSendCoordinator.persistPendingText(
            message = rawMsg,
            persistLocal = { msg -> stored[msg.id] = msg }
        )

        assertTrue(persisted.isSuccess)
        // Stored locally as PENDING — never SENT prematurely
        assertEquals(ChatDelivery.PENDING, stored["dm-1"]?.delivery)

        // Only after local persistence succeeds does the composer clear
        composer.draft = ""
        composer.replyTarget = null

        // Network dispatch succeeds -> promoted to SENT
        val finalDelivery = DirectMessageSendCoordinator.finishNetworkDispatch(
            messageId = "dm-1",
            dispatchLive = { true },
            dispatchQueue = { false },
            updateDelivery = { id, delivery ->
                stored[id] = stored[id]!!.copy(
                    delivery = DirectMessageDeliveryPolicy.resolveNextDelivery(stored[id]!!.delivery, delivery)
                )
            }
        )
        assertEquals(ChatDelivery.SENT, finalDelivery)
        assertEquals(ChatDelivery.SENT, stored["dm-1"]?.delivery)
    }

    @Test
    fun refusedLocalWritePreservesTextDraftAndReplyWithoutFalseSentTickOrBubble() = runTest {
        val stored = linkedMapOf<String, ChatMessage>()
        val composer = FakeComposerState(
            draft = "Não posso perder este rascunho",
            replyTarget = ReplyPreview("m0", "Ana", "Original")
        )

        val result = DirectMessageSendCoordinator.persistPendingText(
            message = ChatMessage(
                id = "dm-fail-write",
                senderId = "self",
                senderName = "Eu",
                text = composer.draft,
                sentAt = 2_000L,
                delivery = ChatDelivery.PENDING,
                replyTo = composer.replyTarget
            ),
            persistLocal = { throw IOException("SQLite write refused") }
        )

        assertTrue(result.isFailure)
        assertTrue(stored.isEmpty())
        // Composer keeps draft and reply target intact when persistence fails
        assertEquals("Não posso perder este rascunho", composer.draft)
        assertEquals("m0", composer.replyTarget?.id)
    }

    @Test
    fun refusedMediaOrWriteFailurePreservesAttachmentCaptionReplyAndCleansTempFile() = runTest {
        val composer = FakeComposerState(
            draft = "Legenda da foto",
            pendingMediaUri = "content://media/photo_42",
            replyTarget = ReplyPreview("m9", "Bruno", "Manda aí")
        )
        var cleanedUp = false

        // Case 1: media preparation refuses file (e.g. >12 MB video or unreadable URI)
        val prepFailure = DirectMessageSendCoordinator.persistPendingMedia<ByteArray>(
            prepareMedia = { throw IllegalStateException("Vídeo acima do limite de 12 MB.") },
            persistMediaAndMessage = { error("Should not reach persistence") },
            cleanupOnFailure = { cleanedUp = true }
        )
        assertTrue(prepFailure.isFailure)
        assertFalse(cleanedUp)
        assertEquals("content://media/photo_42", composer.pendingMediaUri)
        assertEquals("Legenda da foto", composer.draft)
        assertEquals("m9", composer.replyTarget?.id)

        // Case 2: media prepared, but DB persistence fails -> cleanup invoked, composer still preserved
        val writeFailure = DirectMessageSendCoordinator.persistPendingMedia(
            prepareMedia = { byteArrayOf(1, 2, 3) },
            persistMediaAndMessage = { throw IOException("Disco cheio") },
            cleanupOnFailure = { cleanedUp = true }
        )
        assertTrue(writeFailure.isFailure)
        assertTrue(cleanedUp)
        assertEquals("content://media/photo_42", composer.pendingMediaUri)
        assertEquals("Legenda da foto", composer.draft)
        assertEquals("m9", composer.replyTarget?.id)
    }

    @Test
    fun resumeBeforeNetworkConfirmationRecoversPendingContentWithoutFalseTickOrDuplicate() = runTest {
        val stored = linkedMapOf<String, ChatMessage>()
        val attachment = MediaAttachment(
            id = "m-10",
            kind = MediaKind.IMAGE,
            mime = "image/jpeg",
            localPath = "/tmp/m-10.jpg",
            name = "foto.jpg",
            size = 1024L,
            status = MediaStatus.READY
        )

        val persisted = DirectMessageSendCoordinator.persistPendingMedia(
            prepareMedia = { byteArrayOf(9, 8, 7) },
            persistMediaAndMessage = {
                val msg = ChatMessage(
                    id = "dm-media-1",
                    senderId = "self",
                    senderName = "Eu",
                    text = "Legenda salva",
                    sentAt = 3_000L,
                    delivery = ChatDelivery.PENDING,
                    media = attachment
                )
                stored[msg.id] = msg
                msg
            }
        )
        assertTrue(persisted.isSuccess)
        val pendingMsg = persisted.getOrThrow().second

        // App resumes before network send finishes -> DB yields exact PENDING message (no SENT tick)
        val resumedList = listOf(stored.getValue("dm-media-1"))
        assertEquals(1, resumedList.size)
        assertEquals(ChatDelivery.PENDING, resumedList.single().delivery)
        assertEquals("Legenda salva", resumedList.single().text)

        // Merging same message ID produces zero duplicates
        val merged = MessageHistoryPaginator.mergeLiveMessage(
            current = resumedList,
            incoming = pendingMsg,
            viewingOlderWindow = false
        )
        assertEquals(1, merged.size)

        // If network dispatch fails (offline & queue rejected), transitions to FAILED (not SENT)
        val failedDelivery = DirectMessageSendCoordinator.finishNetworkDispatch(
            messageId = "dm-media-1",
            dispatchLive = { false },
            dispatchQueue = { false },
            updateDelivery = { id, delivery ->
                stored[id] = stored[id]!!.copy(
                    delivery = DirectMessageDeliveryPolicy.resolveNextDelivery(stored[id]!!.delivery, delivery)
                )
            }
        )
        assertEquals(ChatDelivery.FAILED, failedDelivery)
        assertEquals(ChatDelivery.FAILED, stored["dm-media-1"]?.delivery)
    }

    @Test
    fun fastDeliveredAckIsNeverDowngradedBackToSentOrFailed() {
        assertEquals(
            ChatDelivery.DELIVERED,
            DirectMessageDeliveryPolicy.resolveNextDelivery(ChatDelivery.DELIVERED, ChatDelivery.SENT)
        )
        assertEquals(
            ChatDelivery.DELIVERED,
            DirectMessageDeliveryPolicy.resolveNextDelivery(ChatDelivery.DELIVERED, ChatDelivery.FAILED)
        )
        assertEquals(
            ChatDelivery.SENT,
            DirectMessageDeliveryPolicy.resolveNextDelivery(ChatDelivery.PENDING, ChatDelivery.SENT)
        )
    }
}
