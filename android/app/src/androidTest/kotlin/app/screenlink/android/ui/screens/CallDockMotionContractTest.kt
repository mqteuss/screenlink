package app.screenlink.android.ui.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.ui.theme.ScreenLinkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Synthetic RoomUiState: no account, microphone, display, or network. */
class CallDockMotionContractTest {
    @get:Rule val compose = createComposeRule()

    @Test fun sharingChangesOnlyOneRealActionAndPreservesTheConversationBadge() {
        val state = mutableStateOf(RoomUiState(unreadMessages = 4))
        var shareRequests = 0
        compose.setContent {
            ScreenLinkTheme {
                CallDock(state.value, moreOpen = false, chatOpen = false,
                    onToggleMicrophone = {}, onToggleScreenShare = { shareRequests++ },
                    onOpenChat = {}, onOpenMore = {}, onHangupClick = {})
            }
        }
        val pending = "Preparando compartilhamento de tela"
        val begin = "Compartilhar tela"
        val stopped = "Parar compartilhamento"
        compose.onNodeWithContentDescription(begin).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, shareRequests) }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { state.value = state.value.copy(screenSharePending = true) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription(begin).assertDoesNotExist()
        compose.onNodeWithContentDescription(pending).assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Preparando"))
        compose.runOnIdle { state.value = state.value.copy(screenSharePending = false, sharingScreen = true) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription(pending).assertDoesNotExist()
        compose.onNodeWithContentDescription(stopped).assertIsEnabled().apply {
            // Comparing rounded dp coordinates separately can turn an exact 144 px
            // target at density 3 into 47.99999 dp after subtraction.
            val node = fetchSemanticsNode()
            val minPx = with(node.layoutInfo.density) { 48.dp.roundToPx() }
            assertTrue("Touch target ${node.size} must be at least ${minPx}px on both axes",
                node.size.width >= minPx && node.size.height >= minPx)
        }.performTouchInput { click(center) }
        compose.onNodeWithContentDescription("Chat, 4 mensagens não lidas").assertIsEnabled()
        compose.runOnIdle { assertEquals(2, shareRequests) }
    }
}
