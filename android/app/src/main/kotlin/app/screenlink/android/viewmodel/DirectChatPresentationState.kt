package app.screenlink.android.viewmodel

import app.screenlink.android.model.ReplyPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Draft scoped to one account and conversation. URI strings reference only picker-selected media. */
data class DirectComposerDraft(
    val text: String = "",
    val reply: ReplyPreview? = null,
    val mediaUris: List<String> = emptyList()
)

internal data class DirectConversationKey(val ownerId: String, val conversationId: String)

internal class DirectComposerDrafts {
    private val drafts = mutableMapOf<DirectConversationKey, DirectComposerDraft>()
    private val observed = mutableMapOf<DirectConversationKey, MutableStateFlow<DirectComposerDraft>>()

    fun get(key: DirectConversationKey): DirectComposerDraft = drafts[key] ?: DirectComposerDraft()

    fun observe(key: DirectConversationKey): StateFlow<DirectComposerDraft> =
        observed.getOrPut(key) { MutableStateFlow(get(key)) }

    fun set(key: DirectConversationKey, draft: DirectComposerDraft) {
        if (draft == DirectComposerDraft()) drafts.remove(key) else drafts[key] = draft
        observed[key]?.value = draft
    }

    fun consumeAcceptedMedia(
        key: DirectConversationKey,
        acceptedUris: List<String>,
        caption: String,
        reply: ReplyPreview?,
        consumeCaption: Boolean = true
    ): List<String> {
        val draft = get(key)
        val consumed = draft.mediaUris.filter { it in acceptedUris }
        if (consumed.isEmpty()) return emptyList()
        val sentCaption = consumeCaption && acceptedUris.firstOrNull()?.let { it in consumed } == true
        set(
            key,
            draft.copy(
                text = if (sentCaption && draft.text == caption) "" else draft.text,
                reply = if (sentCaption && draft.reply == reply) null else draft.reply,
                mediaUris = draft.mediaUris - consumed.toSet()
            )
        )
        return consumed.filterNot { uri -> drafts.values.any { uri in it.mediaUris } }
    }

    fun clear() {
        drafts.clear()
        observed.values.forEach { it.value = DirectComposerDraft() }
        observed.clear()
    }
}

internal data class DirectReadCandidate(
    val key: DirectConversationKey,
    val latestMessageId: String,
    val expectedUnread: Int
)

/** Accepts a read only once the current inbox route actually renders its latest message. */
internal class DirectReadVisibility {
    private data class Viewport(val key: DirectConversationKey, val visibleLatestId: String)

    @Volatile var foreground = false
    @Volatile private var viewport: Viewport? = null

    fun report(key: DirectConversationKey, visibleLatestId: String?) {
        if (visibleLatestId != null) viewport = Viewport(key, visibleLatestId)
        else if (viewport?.key == key) viewport = null
    }

    fun clearViewport() {
        viewport = null
    }

    fun candidate(
        key: DirectConversationKey,
        routeVisible: Boolean,
        hasNewerMessages: Boolean,
        latestMessageId: String?,
        expectedUnread: Int
    ): DirectReadCandidate? {
        if (!foreground || !routeVisible || hasNewerMessages || expectedUnread <= 0 ||
            latestMessageId.isNullOrBlank() || viewport != Viewport(key, latestMessageId)
        ) return null
        return DirectReadCandidate(key, latestMessageId, expectedUnread)
    }
}
