package app.screenlink.android.ui.motion

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import app.screenlink.android.model.HomeTab
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GlassHomePagerTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun onlyTheTargetOwnsActionsAndBothViewportsSurviveRepeatedSwitches() {
        val tab = mutableStateOf(HomeTab.CHATS)
        val value = mutableFloatStateOf(0f)
        val live = mutableSetOf<HomeTab>()
        val mounts = mutableListOf<HomeTab>()
        val clicks = mutableListOf<HomeTab>()
        ui.setContent {
            GlassHomePager(tab.value, value, Modifier.fillMaxSize()) { page ->
                DisposableEffect(page) {
                    mounts.add(page)
                    live.add(page)
                    onDispose { live.remove(page) }
                }
                Box(Modifier.fillMaxSize().testTag(page.name).clickable { clicks.add(page) })
            }
        }
        ui.onNodeWithTag("CALLS").assertDoesNotExist()
        ui.runOnIdle { tab.value = HomeTab.CALLS; value.floatValue = .55f }
        ui.onNodeWithTag("CHATS").assertDoesNotExist()
        ui.onNodeWithTag("CALLS").performClick()
        ui.runOnIdle { assertEquals(setOf(HomeTab.CHATS, HomeTab.CALLS), live); tab.value = HomeTab.CHATS }
        ui.onNodeWithTag("CALLS").assertDoesNotExist()
        ui.onNodeWithTag("CHATS").performClick()
        ui.runOnIdle { value.floatValue = 0f }
        ui.onNodeWithTag("CALLS").assertDoesNotExist()
        ui.runOnIdle { tab.value = HomeTab.CALLS; value.floatValue = 1f }
        ui.onNodeWithTag("CHATS").assertDoesNotExist()
        ui.runOnIdle { tab.value = HomeTab.CHATS; value.floatValue = 0f }
        ui.onNodeWithTag("CALLS").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(HomeTab.entries.toSet(), live)
            assertEquals(HomeTab.entries.toList(), mounts)
            assertEquals(listOf(HomeTab.CALLS, HomeTab.CHATS), clicks)
        }
    }
}
