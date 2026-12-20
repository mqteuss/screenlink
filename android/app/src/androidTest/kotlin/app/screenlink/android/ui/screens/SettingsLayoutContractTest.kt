package app.screenlink.android.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class SettingsLayoutContractTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun settingsHeadingsKeepTheirFullTextAtCompactWidthWithLargeFont() {
        openCompactSettings()

        assertHeadingFullyLaidOut("Armazenamento local")
        compose.onNodeWithContentDescription("Atualizar uso").performScrollTo().assertIsDisplayed()

        assertHeadingFullyLaidOut("Vídeo e compartilhamento")
        compose.onNodeWithText("720p · 30 FPS").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun unsupportedSystemAudioIsExplainedWithoutAnIneffectiveSwitch() {
        openCompactSettings()

        compose.onNodeWithText("Áudio do sistema")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHasNoClickAction()
        compose.onNodeWithText("No app Android, compartilhar a tela ainda não envia o som do aparelho. O microfone funciona separadamente.")
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText("Incluir som ao compartilhar a tela").assertDoesNotExist()
    }

    private fun openCompactSettings() {
        compose.setContent {
            val displayDensity = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(displayDensity, 2f)) {
                Box(contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 320.dp)) {
                        PreviewLote2SettingsControls()
                    }
                }
            }
        }
    }

    private fun assertHeadingFullyLaidOut(title: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(title)
            .performScrollTo()
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { readLayout ->
                readLayout(layouts)
            }

        assertEquals("Expected one layout for $title", 1, layouts.size)
        assertFalse("Text is clipped: $title", layouts.single().hasVisualOverflow)
    }
}
