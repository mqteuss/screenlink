package app.screenlink.android.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.screenlink.android.ui.motion.LocalScreenBackEnabled
import app.screenlink.android.ui.theme.ScreenLinkTheme
import org.junit.Rule
import org.junit.Test

class ChatPanelFocusHandoffTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun menuExitDoesNotStealFocusFromNewSearchField() {
        ui.setContent {
            ScreenLinkTheme {
                var open by remember { mutableStateOf(false) }
                var searching by remember { mutableStateOf(false) }
                val anchor = remember { FocusRequester() }
                val search = remember { FocusRequester() }
                val inputMode = LocalInputModeManager.current
                Box(Modifier.fillMaxSize()) {
                    Column {
                        Button(
                            onClick = {
                                inputMode.requestInputMode(InputMode.Keyboard)
                                open = true
                            },
                            modifier = Modifier.focusRequester(anchor).testTag("open-options")
                        ) { Text("Opções") }

                        if (searching) {
                            BasicTextField("", {}, Modifier.focusRequester(search).testTag("new-search"))
                            LaunchedEffect(Unit) { search.requestFocus() }
                        }
                    }
                    FloatingChatOverflowMenu(
                        visible = open,
                        isMuted = false,
                        hasLocalMedia = false,
                        anchorFocusRequester = anchor,
                        onDismiss = { open = false },
                        onViewProfile = {},
                        onSearch = { searching = true },
                        onOpenGallery = {},
                        onToggleMute = {},
                        onClearMedia = {},
                        onClearConversation = {}
                    )
                }
            }
        }

        ui.onNodeWithTag("open-options").performClick()
        ui.onNodeWithText("Buscar na conversa").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Buscar na conversa").assertDoesNotExist()
        ui.onNodeWithTag("new-search").assertIsFocused()
    }

    @Test
    fun inactiveBackLayerUnmountsPlatformDialogAndReactivationPreservesIt() {
        val active = mutableStateOf(true)
        ui.setContent {
            ScreenLinkTheme {
                CompositionLocalProvider(LocalScreenBackEnabled provides active.value) {
                    DirectChatScreen(
                        peerName = "Perfil de teste",
                        peerHandle = "demo",
                        peerAvatar = "nova",
                        peerOnline = false,
                        selfUserId = "local",
                        messages = emptyList(),
                        onBack = {},
                        onCallPeer = {},
                        onSendMessage = { _, _ -> true },
                        onClearConversation = {}
                    )
                }
            }
        }

        ui.onNodeWithText("Perfil de teste").performClick()
        ui.onNodeWithContentDescription("Fechar").assertIsDisplayed()

        ui.runOnIdle { active.value = false }
        ui.onNodeWithContentDescription("Fechar").assertDoesNotExist()

        ui.runOnIdle { active.value = true }
        ui.onNodeWithContentDescription("Fechar").assertIsDisplayed()
    }
}
