package app.screenlink.android.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import app.screenlink.android.model.FriendsUiState
import app.screenlink.android.model.RoomProfile
import app.screenlink.android.model.RoomUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GlassEntryFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun authSwitchesModeAndBusyStateBlocksDuplicateAction() {
        val states = mutableStateOf(FriendsUiState())
        compose.setContent { MaterialTheme {
            AuthBottomSheet(states.value, { _, _ -> }, { _, _, _ -> }, {}, {})
        } }
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        compose.onNode(hasText("Entrar") and tab).performScrollTo().assertIsSelected()
        compose.onNode(hasText("Criar conta") and tab).performScrollTo().performClick().assertIsSelected()
        compose.runOnIdle { states.value = FriendsUiState(authBusy = true) }
        compose.onNode(hasText("Entrar") and tab).assertIsNotEnabled()
        compose.onNodeWithText("Criando conta…").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { states.value = FriendsUiState(authError = "E-mail não confirmado") }
        compose.onNode(hasText("E-mail não confirmado") and
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .performScrollTo().assertIsDisplayed()
        compose.runOnIdle { states.value = FriendsUiState(authNotice = "Confira sua caixa de entrada") }
        compose.onNodeWithText("E-mail não confirmado").assertDoesNotExist()
        compose.onNodeWithText("Confira sua caixa de entrada").performScrollTo().assertIsDisplayed()
    }

    @Test fun invalidLobbyCodeIsAnnouncedAndNeverInvokesJoin() {
        val entries = mutableListOf<String>()
        compose.setContent { MaterialTheme {
            LandingScreen(
                state = RoomUiState(), onSelectHomeTab = {}, onOpenDirectChat = { _, _, _, _ -> },
                onCreateRoom = {}, onJoinRoom = { entries.add(it) }, onResumeRoom = {},
                onUpdateProfile = { _, _, _ -> }, onUpdateServerOrigin = {}, onSignIn = { _, _ -> },
                onSignUp = { _, _, _ -> }, onSignOut = {}, onClearAuthMessages = {},
                onCopyUsername = {}, onSendFriendRequest = {}, onAcceptFriendRequest = {},
                onRemoveFriendship = {}, onInviteFriend = {}, onDismissError = {}
            )
        } }
        val field = compose.onNodeWithText("Código ou link")
        // The protocol deliberately excludes ambiguous digit 1.
        field.performScrollTo().performTextInput("ABC123")
        compose.onNodeWithText("Entrar").performScrollTo().performClick()
        compose.onNode(hasText("Cole um código (ex.: ABC234) ou link de sala válido.") and
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<String>(), entries) }
        field.performScrollTo().performTextClearance()
        field.performTextInput("ABC234")
        compose.onNodeWithText("Entrar").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("ABC234"), entries) }
    }

    @Test fun avatarSelectsWithStableSemanticsAndAdvancedAreaCloses() {
        compose.setContent { MaterialTheme {
            ProfileSheet(RoomProfile(), showAdvancedServer = true, onDismiss = {}, onSave = { _, _, _, _ -> })
        } }
        compose.onNodeWithContentDescription("Órbita").performScrollTo().assertIsSelected()
        compose.onNodeWithContentDescription("Nova").performScrollTo().performClick().assertIsSelected()
        val advanced = compose.onNodeWithText("Opções avançadas")
        advanced.performScrollTo().performClick()
        compose.onNodeWithText("Servidor personalizado").performScrollTo().assertIsDisplayed()
        advanced.performScrollTo().performClick()
        compose.onNodeWithText("Servidor personalizado").assertDoesNotExist()
    }
}
