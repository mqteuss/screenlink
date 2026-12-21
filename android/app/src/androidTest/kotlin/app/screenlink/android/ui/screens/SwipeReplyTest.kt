package app.screenlink.android.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.ui.theme.ScreenLinkTheme
import org.junit.Assert
import org.junit.Rule
import org.junit.Test

class SwipeReplyTest {
    @get:Rule val ui = createComposeRule()

    @Test fun swipeReplyKeepsDraftAndUsesTheSelectedMessage() {
        val incoming = ChatMessage("a", "peer", "Ana", "Recebida", 1700000000000L)
        val outgoing = ChatMessage("b", "self", "Eu", "Enviada", 1700000000100L)
        var sent: Pair<String, String?>? = null
        ui.setContent {
            ScreenLinkTheme {
                DirectChatScreen(peerName = "Ana", peerHandle = "ana", peerAvatar = "nova",
                    peerOnline = true, selfUserId = "self", messages = listOf(incoming, outgoing),
                    onBack = {}, onCallPeer = {}, onClearConversation = {},
                    onSendMessage = { text, reply -> sent = text to reply?.id; true })
            }
        }
        val first = ui.onNodeWithText("Recebida")
        val cancel = ui.onNodeWithContentDescription("Cancelar resposta")
        first.performTouchInput { swipe(center, center + Offset(26.dp.toPx(), 0f)) }
        cancel.assertDoesNotExist()
        first.performTouchInput {
            down(center)
            moveBy(Offset(76.dp.toPx(), 0f))
            moveBy(Offset(-60.dp.toPx(), 0f))
            up()
        }
        cancel.assertDoesNotExist()
        first.performTouchInput { swipe(center, center + Offset(10.dp.toPx(), -80.dp.toPx())) }
        cancel.assertDoesNotExist()
        first.performTouchInput { swipe(center, center + Offset(82.dp.toPx(), 0f)) }
        cancel.assertIsDisplayed()
        ui.onNode(hasSetTextAction()).assertIsFocused().performTextInput("Rascunho")
        ui.onNodeWithText("Enviada").performTouchInput { swipe(center, center - Offset(82.dp.toPx(), 0f)) }
        ui.onNodeWithText("Você").assertIsDisplayed()
        ui.onNodeWithContentDescription("Enviar mensagem").performClick()
        ui.runOnIdle { Assert.assertEquals("Rascunho" to "b", sent) }
    }
}
