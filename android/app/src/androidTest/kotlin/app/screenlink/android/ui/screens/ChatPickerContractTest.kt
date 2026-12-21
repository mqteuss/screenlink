package app.screenlink.android.ui.screens

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.ui.theme.ScreenLinkTheme
import app.screenlink.android.viewmodel.DirectComposerDraft
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Uses the actual DM/room entry points with synthetic messages and callbacks; no account or network. */
class ChatPickerContractTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val initial = "Rascunho"
    private val sent = mutableListOf<String>()
    private val attachments = mutableListOf<Uri>()

    private fun dm() {
        ui.setContent {
            ScreenLinkTheme {
                DirectChatScreen(
                    peerName = "Contato de teste", peerHandle = "demo", peerAvatar = "nova", peerOnline = true,
                    selfUserId = "picker-contract-owner",
                    messages = listOf(ChatMessage(id = "demo", senderId = "peer", senderName = "Contato de teste",
                        text = "Conversa de exemplo", sentAt = 1_700_000_000_000L)),
                    initialDraft = DirectComposerDraft(text = initial), onBack = {}, onCallPeer = {},
                    onSendMessage = { body, _ -> sent += body; true }, onClearConversation = {},
                    onSendMedia = { uri, _, _ -> attachments += uri; true }
                )
            }
        }
    }

    private fun waitForLabel(label: String) {
        ui.waitUntil(15_000) {
            ui.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun dmEmojiSearchRecentAndDraftArePreserved() {
        dm()
        ui.onNodeWithTag("dm-emoji").performClick()
        ui.onNodeWithContentDescription("Emojis").assertIsSelected()
        waitForLabel("Recentes")
        ui.onNodeWithContentDescription("Buscar emoji").performClick()
        ui.onNodeWithTag("picker-search-field").performTextInput("zzzzz")
        ui.onNodeWithText("Nenhum emoji encontrado.").assertExists()
        ui.onNodeWithContentDescription("Limpar busca").performClick()
        ui.onNodeWithTag("picker-search-field").performTextInput("rosto risonho")
        waitForLabel("rosto risonho")
        ui.onNodeWithContentDescription("rosto risonho").performClick()
        ui.onNodeWithText(initial + "😀").assertExists()
        ui.onNodeWithContentDescription("rosto risonho com olhos bem abertos").performClick()
        ui.onNodeWithContentDescription("Recentes").performClick().assertIsSelected()
        ui.onNodeWithContentDescription("rosto risonho").assertExists()
        ui.onNodeWithContentDescription("rosto risonho com olhos bem abertos").assertExists()
        ui.onNodeWithContentDescription("Fechar").performClick()
        ui.onNodeWithTag("dm-emoji").performClick()
        waitForLabel("Recentes")
        ui.onNodeWithContentDescription("Recentes").performClick().assertIsSelected()
        ui.onNodeWithContentDescription("rosto risonho").assertExists()
        ui.onNodeWithContentDescription("rosto risonho com olhos bem abertos").assertExists()
        ui.onNodeWithContentDescription("Fechar").performClick()
        ui.onNodeWithText(initial + "😀😃").assertExists()
        ui.runOnIdle { assertTrue(sent.isEmpty()); assertTrue(attachments.isEmpty()) }
    }

    @Test fun directStickerUsesWebpAndKeepsDraft() {
        dm()
        ui.onNodeWithTag("dm-emoji").performClick()
        ui.onNodeWithContentDescription("Figurinhas").performClick().assertIsSelected()
        ui.onNodeWithText("Criar figurinha", substring = true).assertExists()
        waitForLabel("Oi!")
        ui.onNodeWithContentDescription("Oi!").performClick()
        ui.waitUntil(10_000) { attachments.isNotEmpty() }
        ui.runOnIdle {
            assertEquals(1, attachments.size)
            assertEquals("cat-0.webp", File(requireNotNull(attachments.single().path)).name)
            assertTrue(sent.isEmpty())
        }
        ui.onNodeWithText(initial).assertExists()
        ui.onNodeWithContentDescription("Fechar").assertDoesNotExist()
    }

    @Test fun roomStickerFailureKeepsPickerAndSuccessfulRetryOnlyClosesPicker() {
        var parentCloses = 0
        ui.setContent {
            ScreenLinkTheme {
                ChatBottomSheet(messages = emptyList(), selfId = "self", locallyAuthoredMessageIds = emptySet(),
                    roomCode = "FIXTURE", canSend = true,
                    onSend = { sent += it; sent.size > 1 }, onRetry = {}, onDismiss = { parentCloses++ })
            }
        }
        ui.onNodeWithContentDescription("Emojis e figurinhas").performClick()
        ui.onNodeWithContentDescription("Figurinhas").performClick()
        ui.onNodeWithText("Criar figurinha", substring = true).assertDoesNotExist()
        waitForLabel("Oi!")
        ui.onNodeWithContentDescription("Oi!").performClick()
        ui.onNodeWithText("Não foi possível concluir. Tente novamente.").assertExists()
        ui.onNodeWithContentDescription("Oi!").performClick()
        ui.onNodeWithContentDescription("Fechar").assertDoesNotExist()
        ui.onNodeWithContentDescription("Emojis e figurinhas").assertExists()
        ui.runOnIdle { assertEquals(0, parentCloses); assertEquals(2, sent.size); assertEquals(sent[0], sent[1]); assertTrue(sent[1].contains("[Gato 1")) }
    }
}
