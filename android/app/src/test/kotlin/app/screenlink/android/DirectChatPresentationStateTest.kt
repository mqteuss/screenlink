package app.screenlink.android

import app.screenlink.android.model.ReplyPreview
import app.screenlink.android.viewmodel.DirectComposerDraft
import app.screenlink.android.viewmodel.DirectComposerDrafts
import app.screenlink.android.viewmodel.DirectConversationKey
import app.screenlink.android.viewmodel.DirectReadCandidate
import app.screenlink.android.viewmodel.DirectReadVisibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectChatPresentationStateTest {
    private val alice = DirectConversationKey("owner", "acct:owner:dm:alice")
    private val bob = DirectConversationKey("owner", "acct:owner:dm:bob")

    @Test
    fun draftsRestoreTextAndCitationAcrossConversationChangesAndClearOnAccountExit() {
        val drafts = DirectComposerDrafts()
        val aliceDraft = DirectComposerDraft("text A", ReplyPreview("m1", "Alice", "citation A"))
        val bobDraft = DirectComposerDraft("text B")

        drafts.set(alice, aliceDraft)
        assertEquals(DirectComposerDraft(), drafts.get(bob))
        drafts.set(bob, bobDraft)
        assertEquals(aliceDraft, drafts.get(alice))
        assertEquals(bobDraft, drafts.get(bob))
        assertEquals(DirectComposerDraft(), drafts.get(alice.copy(ownerId = "another-owner")))

        drafts.set(alice, DirectComposerDraft())
        assertEquals(DirectComposerDraft(), drafts.get(alice))
        assertEquals(bobDraft, drafts.get(bob))
        drafts.clear()
        assertEquals(DirectComposerDraft(), drafts.get(bob))
    }

    @Test
    fun readRequiresForegroundUncoveredRouteAndDisplayedLatestMessage() {
        val read = DirectReadVisibility()
        read.report(alice, "m1")
        assertNull(read.candidate(alice, true, false, "m1", 1)) // background

        read.foreground = true
        assertNull(read.candidate(alice, false, false, "m1", 1)) // call/settings covers DM
        assertNull(read.candidate(alice, true, true, "m1", 1)) // jumped to older history
        assertNull(read.candidate(alice, true, false, "m2", 2)) // new message is not laid out yet
        assertNull(read.candidate(bob, true, false, "m1", 1)) // another DM
        assertNull(read.candidate(alice, true, false, "m1", 0))
        assertEquals(DirectReadCandidate(alice, "m1", 1), read.candidate(alice, true, false, "m1", 1))

        read.report(alice, null) // scroll/overlay hides latest
        assertNull(read.candidate(alice, true, false, "m1", 1))
    }

    @Test
    fun lateUnregisterFromPreviousConversationCannotHideTheActiveViewport() {
        val read = DirectReadVisibility()
        read.foreground = true
        read.report(alice, "a1")
        read.report(bob, "b1")
        read.report(alice, null)
        assertEquals(DirectReadCandidate(bob, "b1", 1), read.candidate(bob, true, false, "b1", 1))
        read.clearViewport()
        assertNull(read.candidate(bob, true, false, "b1", 1))
    }
}
