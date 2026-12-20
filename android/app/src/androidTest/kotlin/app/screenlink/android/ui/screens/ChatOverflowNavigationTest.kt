package app.screenlink.android.ui.screens

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Runs the real overflow panel against an empty ComponentActivity, NOT MainActivity.
 * No account, network, WebRTC, microphone, database, real conversation or Android permissions.
 * The dispatcher checks back-handler ownership; it does not simulate a system edge gesture/IME.
 */
class ChatOverflowNavigationTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    private var parentBacks = 0
    private var profileOpens = 0

    private fun renderFixture() {
        ui.setContent {
            MaterialTheme {
                var visible by remember { mutableStateOf(false) }
                var draft by remember { mutableStateOf("rascunho local") }
                val anchor = remember { FocusRequester() }
                val inputMode = LocalInputModeManager.current
                BackHandler { parentBacks++ }
                Box(Modifier.fillMaxSize()) {
                    Column {
                        Button(
                            onClick = {
                                inputMode.requestInputMode(InputMode.Keyboard)
                                visible = true
                            },
                            modifier = Modifier.focusRequester(anchor).testTag("anchor")
                        ) { Text("Abrir opções de teste") }
                        BasicTextField(draft, { draft = it }, Modifier.testTag("draft"))
                    }
                    FloatingChatOverflowMenu(
                        visible = visible,
                        isMuted = false,
                        hasLocalMedia = false,
                        anchorFocusRequester = anchor,
                        onDismiss = { visible = false },
                        onViewProfile = { profileOpens++ },
                        onSearch = {},
                        onOpenGallery = {},
                        onToggleMute = {},
                        onClearMedia = {},
                        onClearConversation = {}
                    )
                }
            }
        }
    }

    @Test
    fun dismissConsumesOneBackAndReturnsFocusWithoutClearingDraft() {
        renderFixture()
        ui.onNodeWithTag("anchor").performClick()
        ui.onNodeWithText("Ver perfil").assertIsDisplayed()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Ver perfil").assertDoesNotExist()
        ui.onNodeWithTag("draft").assertTextEquals("rascunho local")
        ui.onNodeWithTag("anchor").assertIsFocused()
        ui.runOnIdle {
            assertEquals(0, parentBacks)
            ui.activity.onBackPressedDispatcher.onBackPressed()
            assertEquals(1, parentBacks)
        }
    }

    @Test
    fun reopeningAfterDismissActivatesTheProfileActionOnlyOnce() {
        renderFixture()
        ui.onNodeWithTag("anchor").performClick()
        ui.onNodeWithText("Ver perfil").assertIsDisplayed()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Ver perfil").assertDoesNotExist()
        ui.onNodeWithTag("anchor").performClick()
        ui.onNodeWithText("Ver perfil").performClick()
        ui.onNodeWithText("Ver perfil").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(1, profileOpens)
            assertEquals(0, parentBacks)
        }
    }
}
