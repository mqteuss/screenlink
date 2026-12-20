package app.screenlink.android.ui.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.screenlink.android.data.AvailableAppUpdate
import app.screenlink.android.model.AppUpdateUiState
import app.screenlink.android.ui.theme.ScreenLinkTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppUpdatesSectionCardTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyAConfirmedNewerOfferHasADownloadAction() {
        val state = mutableStateOf(AppUpdateUiState(statusMessage = "Seu ScreenLink está atualizado. Nenhum download necessário."))
        var downloadClicks = 0
        var checkClicks = 0
        compose.setContent {
            ScreenLinkTheme {
                AppUpdatesSectionCard(state.value, { checkClicks++ }, { downloadClicks++ })
            }
        }
        compose.onNodeWithText("Seu ScreenLink está atualizado. Nenhum download necessário.").assertIsDisplayed()
        compose.onNodeWithText("Baixar", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Verificar atualizações").performClick()
        compose.runOnIdle { assertEquals(1, checkClicks) }

        val next = AvailableAppUpdate("1.0.22", "https://example.invalid/22.apk", 100L, "")
        compose.runOnIdle { state.value = AppUpdateUiState(available = next, checking = true) }
        compose.onNodeWithText("Verificando…").assertIsNotEnabled()
        compose.onNodeWithText("Baixar", substring = true).assertDoesNotExist()

        compose.runOnIdle { state.value = AppUpdateUiState(available = next, updateOfferUnverified = true, updateCheckError = "Sem conexão") }
        compose.onNodeWithText("Baixar", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Verificar atualizações").assertIsDisplayed()

        compose.runOnIdle { state.value = AppUpdateUiState(available = next) }
        compose.onNodeWithText("Baixar v1.0.22").performClick()
        compose.runOnIdle { assertEquals(1, downloadClicks) }
    }
}