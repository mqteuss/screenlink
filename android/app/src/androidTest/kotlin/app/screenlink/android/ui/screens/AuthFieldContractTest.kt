package app.screenlink.android.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.screenlink.android.model.FriendsUiState
import org.junit.Rule
import org.junit.Test

class AuthFieldContractTest {
    @get:Rule val compose = createComposeRule()

    @Test fun passwordIsMaskedByDefaultAndSwitchingModeResetsReveal() {
        compose.setContent {
            MaterialTheme {
                AuthBottomSheet(FriendsUiState(), { _, _ -> }, { _, _, _ -> }, {}, {})
            }
        }
        val password = SemanticsMatcher.expectValue(SemanticsProperties.ContentType, ContentType.Password)
        compose.onNode(password).performScrollTo().performTextInput("not-a-real-password")
        compose.onNodeWithContentDescription("Mostrar senha").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Ocultar senha").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ocultar senha").performClick()
        compose.onNodeWithContentDescription("Mostrar senha").performClick()
        compose.onNodeWithText("Criar conta").performScrollTo().performClick()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ContentType, ContentType.NewPassword))
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Mostrar senha").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Ocultar senha").assertDoesNotExist()
    }
}
