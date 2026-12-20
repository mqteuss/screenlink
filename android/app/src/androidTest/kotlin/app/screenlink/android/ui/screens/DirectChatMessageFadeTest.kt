package app.screenlink.android.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.ui.theme.ScreenLinkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Exercises the real scrolling viewport and composer with local fixture data only. */
class DirectChatMessageFadeTest {
    @get:Rule val ui = createComposeRule()

    private val lastBubble = "Fim da conversa de teste"
    private val fixture = (0..39).map { index ->
        ChatMessage(
            id = "fade-fixture-$index",
            senderId = if (index % 2 == 0) "peer" else "self",
            senderName = if (index % 2 == 0) "Contato demo" else "Eu",
            text = if (index == 39) lastBubble else "Mensagem de exemplo $index",
            sentAt = 1_700_000_000_000L + index * 30_000L
        )
    }

    private fun render(height: Dp, onSend: (String) -> Unit = {}) {
        ui.setContent {
            ScreenLinkTheme {
                Box(Modifier.size(width = 320.dp, height = height)) {
                    DirectChatScreen(
                        peerName = "Contato demo",
                        peerHandle = "demo",
                        peerAvatar = "nova",
                        peerOnline = true,
                        selfUserId = "self",
                        messages = fixture,
                        onBack = {},
                        onCallPeer = {},
                        onSendMessage = { body, _ ->
                            onSend(body)
                            true
                        },
                        onClearConversation = {}
                    )
                }
            }
        }
    }

    private fun messageList() = ui.onNode(
        SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)
    )

    @Test
    fun lastMessageRestsAboveFadeAndComposerStillSendsByTouch() {
        var sent: String? = null
        render(height = 460.dp, onSend = { sent = it })

        val bubble = ui.onNodeWithText(lastBubble, useUnmergedTree = true).assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val viewport = messageList().fetchSemanticsNode().boundsInRoot
        val pxPerDp = ui.density.density
        val fadeDepthPx = minOf(32f * pxPerDp, viewport.height * 0.22f)
        assertTrue(
            "Last bubble overlaps the faded region",
            bubble.bottom <= viewport.bottom - fadeDepthPx - 5f * pxPerDp
        )

        ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetText))
            .performTextInput("Enviado pelo compositor")
        ui.onNodeWithContentDescription("Enviar mensagem").assertIsDisplayed()
            .performTouchInput { click() }
        ui.runOnIdle { assertEquals("Enviado pelo compositor", sent) }
    }

    @Test
    fun gestureStartingInsideFadeReachesTheListInAShortViewport() {
        render(height = 272.dp)
        val list = messageList()
        list.performScrollToIndex(12)
        val before = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        val insetPx = 5f * ui.density.density
        list.performTouchInput {
            swipe(
                start = Offset(center.x, height.toFloat() - insetPx),
                end = Offset(center.x, center.y),
                durationMillis = 320
            )
        }
        val after = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertTrue("The gesture did not scroll the list from the fade area", after > before)
        ui.onNodeWithContentDescription("Gravar mensagem de voz").assertIsDisplayed()
    }
}
