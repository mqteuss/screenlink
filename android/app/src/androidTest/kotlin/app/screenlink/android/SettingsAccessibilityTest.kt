package app.screenlink.android

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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
import androidx.compose.ui.test.performClick
import app.screenlink.android.model.AudioSettings
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.ui.components.ScreenLinkSlider
import app.screenlink.android.ui.screens.PreviewLote2SettingsControls
import app.screenlink.android.ui.screens.SettingsScreen
import app.screenlink.android.ui.theme.ScreenLinkTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsHaveNamedRangeControlsWithoutDuplicateLabelNodes() {
        compose.setContent { PreviewLote2SettingsControls() }
        compose.onNodeWithContentDescription("Volume de sa\u00edda")
            .assert(hasRangeValue(80f, 0f..150f, 149))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "80%"))
        compose.onAllNodesWithText("Volume de sa\u00edda").assertCountEquals(0)
        compose.onNodeWithContentDescription("Bitrate manual")
            .assert(hasRangeValue(4.5f, 0.5f..20f, 38))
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
        slider.assert(hasRangeValue(4.5f, 0.5f..20f, 38))
    }

    @Test fun outputVolumeActionUpdatesSettingsCallbackAndAnnouncement() {
        val received = mutableListOf<Int>()
        compose.setContent {
            var volume by remember { mutableIntStateOf(80) }
            ScreenLinkTheme {
                SettingsScreen(
                    state = RoomUiState(audioSettings = AudioSettings(outputVolume = volume)),
                    onBack = {},
                    onUpdateProfile = { _, _, _ -> },
                    onSignIn = { _, _ -> },
                    onSignUp = { _, _, _ -> },
                    onSignOut = {},
                    onClearAuthMessages = {},
                    onRefreshStorage = {},
                    onExportMediaToGallery = {},
                    onShowNotice = {},
                    onClearConversationMedia = {},
                    onClearConversation = {},
                    onClearAllMedia = {},
                    onVacuumDatabase = {},
                    onClearAllLocalData = {},
                    onUpdateAudioSettings = { next, _, _, _, _, _ ->
                        received.add(next)
                        volume = next
                    },
                    onTestInterfaceSound = {},
                    onUpdateScreenSettings = { _, _, _, _, _, _ -> },
                    onUpdateServerOrigin = {}
                )
            }
        }
        compose.onNodeWithText("Áudio").performClick()
        val slider = compose.onNodeWithContentDescription("Volume de sa\u00edda")
        fun assertVolume(value: Int) {
            slider.assert(hasRangeValue(value.toFloat(), 0f..150f, 149))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "$value%"))
        }
        assertVolume(80)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { action ->
            assertTrue(action(115f))
        }
        assertVolume(115)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { action ->
            assertTrue(action(80f))
        }
        assertVolume(80)
        compose.runOnIdle {
            assertEquals(listOf(115, 80), received)
        }
    }

    // Material3 reconstructs current from a normalized Float tick. Keep the exact
    // range and step count while permitting round-trip error far below any real step.
    private fun hasRangeValue(
        current: Float,
        range: ClosedFloatingPointRange<Float>,
        steps: Int
    ): SemanticsMatcher = SemanticsMatcher("Range $range, $steps steps, current $current") { node ->
        val info = node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        info != null && info.range == range && info.steps == steps && abs(info.current - current) <= 0.0001f
    }
}
