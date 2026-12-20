package app.screenlink.android.ui.components

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test

class GlassSegmentInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fastRetargetChangesOneSemanticSelectionWithoutWaitingForAnimation() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            var current by remember { mutableStateOf(0) }
            SegmentedOptionRow(listOf(0 to "Mídia", 1 to "Áudio", 2 to "Links"),
                selected = current, onSelect = { current = it },
                modifier = Modifier.testTag("segments"), itemRole = Role.Tab)
        }
        compose.onNodeWithText("Links").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Áudio").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Áudio").assertIsSelected()
        compose.onNodeWithText("Links").assertIsNotSelected()
        compose.onNodeWithText("Mídia").assertIsNotSelected()
        compose.mainClock.advanceTimeBy(600)
        compose.onAllNodes(isSelected()).assertCountEquals(1)
    }
}
