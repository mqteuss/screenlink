package app.screenlink.android.viewmodel

import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage

/**
 * Guards DM delivery status transitions so messages never claim SENT before
 * confirmation and never downgrade DELIVERED back to SENT/PENDING/FAILED.
 */
object DirectMessageDeliveryPolicy {
    fun resolveNextDelivery(current: ChatDelivery?, target: ChatDelivery): ChatDelivery {
        if (current == ChatDelivery.READ || target == ChatDelivery.READ) return ChatDelivery.READ
        if (current == ChatDelivery.DELIVERED && target != ChatDelivery.DELIVERED) {
            return ChatDelivery.DELIVERED
        }
        return target
    }
}

/**
 * Coordinates local-first persistence (as ChatDelivery.PENDING) before clearing
 * composer draft/attachments, and only promotes delivery after transport
 * confirmation.
 */
object DirectMessageSendCoordinator {

    fun prepareManualRetry(message: ChatMessage?, senderId: String): ChatMessage? =
        message?.takeIf { it.senderId == senderId && it.delivery == ChatDelivery.FAILED }
            ?.copy(delivery = ChatDelivery.PENDING)

    suspend fun persistPendingText(
        message: ChatMessage,
        persistLocal: suspend (ChatMessage) -> Unit
    ): Result<ChatMessage> {
        val pendingMessage = message.copy(delivery = ChatDelivery.PENDING)
        return runCatching {
            persistLocal(pendingMessage)
            pendingMessage
        }
    }

    suspend fun <T> persistPendingMedia(
        prepareMedia: suspend () -> T,
        persistMediaAndMessage: suspend (T) -> ChatMessage,
        cleanupOnFailure: suspend (T) -> Unit = {}
    ): Result<Pair<T, ChatMessage>> {
        val prepared = runCatching { prepareMedia() }.getOrElse { return Result.failure(it) }
        return runCatching {
            val saved = persistMediaAndMessage(prepared)
            val pending = if (saved.delivery == ChatDelivery.PENDING) {
                saved
            } else {
                saved.copy(delivery = ChatDelivery.PENDING)
            }
            prepared to pending
        }.onFailure {
            runCatching { cleanupOnFailure(prepared) }
        }
    }

    suspend fun finishNetworkDispatch(
        messageId: String,
        dispatchLive: suspend () -> Boolean,
        dispatchQueue: suspend () -> Boolean,
        updateDelivery: suspend (messageId: String, delivery: ChatDelivery) -> Unit
    ): ChatDelivery {
        val liveOk = runCatching { dispatchLive() }.getOrDefault(false)
        val queueOk = runCatching { dispatchQueue() }.getOrDefault(false)
        val finalDelivery = if (liveOk || queueOk) ChatDelivery.SENT else ChatDelivery.FAILED
        updateDelivery(messageId, finalDelivery)
        return finalDelivery
    }
}
