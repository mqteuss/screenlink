package app.screenlink.android

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import app.screenlink.android.ui.components.ScreenLinkSlider
import app.screenlink.android.ui.screens.PreviewLote2SettingsControls
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsHaveNamedRangeControlsWithoutDuplicateLabelNodes() {
        compose.setContent { PreviewLote2SettingsControls() }
        compose.onNodeWithContentDescription("Volume de sa\u00edda")
            .assert(SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(80f, 0f..150f, 149)
            ))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "80%"))
        compose.onAllNodesWithText("Volume de sa\u00edda").assertCountEquals(0)
        compose.onNodeWithContentDescription("Bitrate manual")
            .assert(SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(4.5f, 0.5f..20f, 38)
            ))
        compose.onAllNodesWithText("Bitrate manual").assertCountEquals(0)
    }

    @Test fun soundSampleAndSwitchRemainSeparateAccessibleActions() {
        compose.setContent { PreviewLote2SettingsControls() }
        compose.onNodeWithContentDescription("Sons da interface")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsOn().assertHasClickAction()
        val sampleButton = compose.onNodeWithText("Testar").assertHasClickAction()
        assertEquals("Testar som da interface",
            sampleButton.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
    }

    @Test fun rangeActionChangesTheRealSliderValue() {
        compose.setContent {
            MaterialTheme {
                var value by remember { mutableFloatStateOf(3f) }
                ScreenLinkSlider(
                    value, { value = it }, 0.5f..20f, step = 0.5f,
                    contentDescription = "Limite"
                )
            }
        }
        val slider = compose.onNodeWithContentDescription("Limite")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(4.5f) }
        slider.assert(SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(4.5f, 0.5f..20f, 38)
        ))
    }
}
