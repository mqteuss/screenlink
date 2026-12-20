package app.screenlink.android.ui.motion

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Exercises the app's transition and AndroidX dispatcher without launching a room or fetching data. */
class ScreenLinkBackTransitionTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    private enum class Page { HOME, CHAT, SETTINGS }

    private var destination by mutableStateOf(Page.CHAT)
    private var routeIdentity by mutableStateOf("peer-1")
    private var menu by mutableStateOf(false)
    private var backs = 0
    private var dismissals = 0
    private var homeTaps = 0
    private val mounted = mutableMapOf<Page, Int>()

    private fun render(reducedMotion: Boolean = false) {
        ui.setContent {
            MaterialTheme {
                ScreenLinkBackTransition(
                    destination = destination,
                    backDestination = when (destination) {
                        Page.SETTINGS -> Page.CHAT
                        Page.CHAT -> Page.HOME
                        Page.HOME -> null
                    },
                    routeIdentity = routeIdentity,
                    reducedMotion = reducedMotion,
                    isBack = { from, to -> from.ordinal > to.ordinal },
                    onBack = { from, to ->
                        if (destination != from) false else {
                            backs++
                            destination = to
                            true
                        }
                    }
                ) { page ->
                    DisposableEffect(page) {
                        mounted[page] = (mounted[page] ?: 0) + 1
                        onDispose {}
                    }
                    BackHandler(enabled = LocalScreenBackEnabled.current && page == Page.CHAT && menu) {
                        dismissals++
                        menu = false
                    }
                    val testPage = Modifier.testTag(page.name)
                    Text(
                        page.name,
                        if (page == Page.HOME) testPage.fillMaxSize().clickable { homeTaps++ } else testPage
                    )
                }
            }
        }
    }

    private fun progress(edge: Int = BackEventCompat.EDGE_RIGHT) {
        ui.runOnIdle {
            val dispatcher = ui.activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, edge))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(12f, 0f, 0.58f, edge))
        }
    }

    @Test
    fun cancelledAndCompletedGestureHaveDistinctOutcomes() {
        render()
        progress()
        ui.runOnIdle { assertEquals(0, backs) }
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        ui.onNodeWithTag(Page.CHAT.name).assertIsDisplayed()
        ui.onNodeWithTag(Page.HOME.name).assertDoesNotExist()
        ui.runOnIdle { assertEquals(0, backs) }

        progress(BackEventCompat.EDGE_LEFT)
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithTag(Page.HOME.name).assertIsDisplayed()
        ui.onNodeWithTag(Page.CHAT.name).assertDoesNotExist()
        ui.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun aGestureStartedInAnotherConversationDoesNotCloseItsReplacement() {
        render()
        progress()
        ui.runOnIdle { routeIdentity = "peer-2" }
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithTag(Page.CHAT.name).assertIsDisplayed()
        ui.runOnIdle { assertEquals(0, backs) }
    }

    @Test
    fun panelConsumesBackBeforeDestinationEvenWithReducedMotion() {
        menu = true
        destination = Page.SETTINGS
        render(reducedMotion = true)
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithTag(Page.CHAT.name).assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(1, backs)
            assertEquals(0, dismissals)
            ui.activity.onBackPressedDispatcher.onBackPressed()
        }
        ui.onNodeWithTag(Page.CHAT.name).assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(1, backs)
            assertEquals(1, dismissals)
        }
    }

    @Test
    fun warmPageIsPromotedWithoutRemountAndASecondBackDoesNotInterruptCommit() {
        render()
        ui.runOnIdle {
            assertEquals(1, mounted[Page.HOME])
            assertEquals(1, mounted[Page.CHAT])
        }
        ui.mainClock.autoAdvance = false
        try {
            progress(BackEventCompat.EDGE_RIGHT)
            ui.mainClock.advanceTimeByFrame()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.mainClock.advanceTimeByFrame()
            ui.runOnIdle {
                assertEquals(0, backs)
                ui.activity.onBackPressedDispatcher.onBackPressed()
            }
            ui.mainClock.advanceTimeBy(320)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithTag(Page.HOME.name).assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(1, backs)
            assertEquals(1, mounted[Page.HOME])
        }
    }

    @Test
    fun restingFrontPageDoesNotAllowPointerThroughToTheWarmPage() {
        render()
        ui.onRoot().performTouchInput { click(center) }
        ui.runOnIdle {
            assertEquals(0, homeTaps)
            assertEquals(0, backs)
        }
    }


}
