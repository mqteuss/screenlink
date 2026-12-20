package app.screenlink.android.ui.screens

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import app.screenlink.android.model.ReplyPreview
import app.screenlink.android.ui.theme.ScreenLinkTheme
import app.screenlink.android.viewmodel.DirectComposerDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Real composer, fake picker and local acceptance receipts. Never starts an actual picker,
 * account, database, call or upload.
 */
@OptIn(ExperimentalTestApi::class)
class DirectChatMultiAttachmentComposerTest {
    @get:Rule val compose = createComposeRule()

    private val mounted = mutableStateOf(true)
    private val ring = (1..11).map { Uri.parse("content://screenlink.synthetic-fixture/picture-$it.jpg") }
    private var latestDraft = DirectComposerDraft()

    @Test
    fun selectionsStayOrderedDeduplicatedAndCappedWithAnAccessibleRemoval() {
        render(
            picks = listOf(
                listOf(ring[0], ring[0]) + ring.drop(1).take(9),
                listOf(ring[1]),
                listOf(ring[8])
            ),
            send = { _, _, _, _ -> error("The test does not send") }
        )

        compose.onNodeWithTag("dm-media-add").performClick()
        val count = compose.onNodeWithTag("dm-media-count")
        count.assertIsDisplayed().assertTextEquals("8 de 8 anexos")
        compose.onNodeWithTag("dm-media-add").assertIsNotEnabled()
        compose.runOnIdle { assertSelected(ring.take(8)) }

        compose.onNodeWithTag("dm-media-remove-0")
            .assertIsDisplayed()
            .assertHasClickAction()
            .apply {
                val bounds = getUnclippedBoundsInRoot()
                assertTrue(bounds.bottom - bounds.top >= 48.dp)
            }
            .performClick()
        count.assertTextEquals("7 de 8 anexos")
        compose.runOnIdle { assertSelected(ring.subList(1, 8)) }

        compose.onNodeWithTag("dm-media-add").assertIsEnabled().performClick()
        count.assertTextEquals("7 de 8 anexos")
        compose.runOnIdle { assertSelected(ring.subList(1, 8)) }

        compose.onNodeWithTag("dm-media-add").assertIsEnabled().performClick()
        count.assertIsDisplayed().assertTextEquals("8 de 8 anexos")
        compose.runOnIdle { assertSelected(ring.subList(1, 9)) }
    }

    @Test
    fun partiallyAcceptedBatchRetainsOnlyTheUnsentSuffixAcrossRouteRemount() {
        val requested = ring.take(3)
        val submissions = mutableListOf<Submission>()
        val reply = ReplyPreview("original", "Pessoa de teste", "Mensagem de teste")
        latestDraft = DirectComposerDraft("Legenda inicial", reply)

        render(picks = listOf(requested), send = { items, caption, quoted, report ->
            submissions += Submission(items.map(Uri::toString), caption, quoted)
            val accepted = if (submissions.size == 1) 1 else items.size
            report(accepted)
            accepted
        })

        compose.onNodeWithTag("dm-media-add").performClick()
        compose.onNodeWithTag("dm-media-send").performClick()
        compose.runOnIdle {
            assertEquals(listOf(Submission(requested.map(Uri::toString), "Legenda inicial", reply)), submissions)
            assertSelected(requested.drop(1))
            assertEquals("", latestDraft.text)
        }

        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.onNodeWithTag("dm-media-count").assertDoesNotExist()
        compose.runOnIdle { mounted.value = true }
        compose.onNodeWithTag("dm-media-count").assertIsDisplayed()
        compose.runOnIdle { assertSelected(requested.drop(1)) }
        compose.onNodeWithTag("dm-media-send").performClick()
        compose.runOnIdle {
            assertEquals(2, submissions.size)
            assertEquals(requested.drop(1).map(Uri::toString), submissions.last().items)
            assertEquals("", submissions.last().caption)
            assertNull(submissions.last().reply)
            assertSelected(emptyList())
        }
    }

    @Test
    fun zeroAcceptedPreservesTheEditorDraftAndAttachmentsWhenSentViaImeAt320Dp() {
        val requested = ring.take(2)
        val reply = ReplyPreview("original", "Pessoa de teste", "Mensagem de teste")
        val submissions = mutableListOf<Submission>()
        latestDraft = DirectComposerDraft(reply = reply)

        render(picks = listOf(requested), fontScale = 2f, send = { items, caption, quoted, _ ->
            submissions += Submission(items.map(Uri::toString), caption, quoted)
            0
        })

        compose.onNodeWithTag("dm-media-add").performClick()
        val editor = compose.onNode(hasSetTextAction())
        editor.performTextReplacement("Legenda editada")
        compose.onNodeWithTag("dm-media-count").assertIsDisplayed()
        compose.onNodeWithTag("dm-media-send")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertIsDisplayed()
            .assertIsEnabled()
        editor.performImeAction()

        compose.runOnIdle {
            assertEquals(listOf(Submission(requested.map(Uri::toString), "Legenda editada", reply)), submissions)
            assertSelected(requested)
            assertEquals("Legenda editada", latestDraft.text)
            assertEquals(reply, latestDraft.reply)
        }
        compose.onNodeWithTag("dm-media-count").assertIsDisplayed()
    }

    private fun render(
        picks: List<List<Uri>>,
        fontScale: Float = 1f,
        send: suspend (List<Uri>, String, ReplyPreview?, (Int) -> Unit) -> Int
    ) {
        val registryOwner = ScriptedPickerOwner(picks)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides registryOwner,
                LocalDensity provides Density(density.density, fontScale)
            ) {
                if (mounted.value) {
                    val initial = remember { latestDraft }
                    ScreenLinkTheme {
                        Box(contentAlignment = Alignment.TopCenter) {
                            Box(Modifier.widthIn(max = 320.dp)) {
                                DirectChatScreen(
                                    peerName = "Pessoa de teste",
                                    peerHandle = "fixture",
                                    peerAvatar = "orbit",
                                    peerOnline = false,
                                    selfUserId = "synthetic-user",
                                    messages = emptyList(),
                                    initialDraft = initial,
                                    onDraftChanged = { latestDraft = it },
                                    onBack = { mounted.value = false },
                                    onCallPeer = {},
                                    onSendMessage = { _, _ -> error("Only test media should be sent") },
                                    onSendMediaBatch = send,
                                    onClearConversation = {}
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun assertSelected(expected: List<Uri>) {
        assertEquals(expected.map(Uri::toString), latestDraft.mediaUris)
    }

    private data class Submission(val items: List<String>, val caption: String, val reply: ReplyPreview?)

    private class ScriptedPickerOwner(picks: List<List<Uri>>) : ActivityResultRegistryOwner {
        private val remaining = ArrayDeque(picks)
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?
            ) {
                val picked = remaining.removeFirst()
                val picker: ActivityResultContract<*, *> = contract
                when (picker) {
                    is ActivityResultContracts.PickVisualMedia ->
                        dispatchResult(requestCode, picked.single())
                    is ActivityResultContracts.PickMultipleVisualMedia ->
                        dispatchResult(requestCode, picked)
                    else -> error("The fixture only handles Android photo picker contracts")
                }
            }
        }
    }
}
