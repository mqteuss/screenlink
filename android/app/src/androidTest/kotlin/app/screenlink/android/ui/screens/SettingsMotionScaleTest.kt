package app.screenlink.android.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import app.screenlink.android.model.LocalStorageStats
import app.screenlink.android.ui.components.ScreenLinkSlider
import app.screenlink.android.ui.motion.LocalScreenBackEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class SettingsMotionScaleTest {
    @get:Rule val compose = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor = 0f
    })

    @Test
    fun zeroScaleDoesNotDeferTheManualSliderOrLeaveItAccessibleOnClose() {
        val manual = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                Column {
                    SettingsManualBitrateVisibility(visible = manual.value) {
                        Box(Modifier.height(64.dp)) {
                            ScreenLinkSlider(
                                value = 4.5f,
                                onValueChange = {},
                                valueRange = 0.5f..20f,
                                contentDescription = "Bitrate manual"
                            )
                        }
                    }
                    Text("Áudio do sistema")
                }
            }
        }

        val nextSetting = compose.onNodeWithText("Áudio do sistema")
        val baselineY = nextSetting.getUnclippedBoundsInRoot().top
        val slider = compose.onNodeWithContentDescription("Bitrate manual")
        slider.assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { manual.value = true }
            advanceTwoFrames()
            slider.assertIsDisplayed()
            assertTrue(nextSetting.getUnclippedBoundsInRoot().top > baselineY)

            compose.runOnUiThread { manual.value = false }
            advanceTwoFrames()
            slider.assertDoesNotExist()
            assertEquals(baselineY, nextSetting.getUnclippedBoundsInRoot().top)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun zeroScaleDrawsTheNewStorageCategoryInTheSameBounds() {
        val stats = mutableStateOf(sampleUsage(db = 120L, photos = 0L))
        compose.setContent {
            Box(Modifier.width(240.dp)) {
                SettingsStorageUsageBar(stats.value, Color(0xFF9B8CFF), Modifier.testTag("storage-bar"))
            }
        }

        val bar = compose.onNodeWithTag("storage-bar")
        val initialBounds = bar.getUnclippedBoundsInRoot()
        assertEquals(ScreenLinkColors.AccentBlue.toArgb(), centerBarColor())
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { stats.value = sampleUsage(db = 0L, photos = 120L) }
            advanceTwoFrames()
            assertEquals(initialBounds, bar.getUnclippedBoundsInRoot())
            assertEquals(ScreenLinkColors.AccentGreen.toArgb(), centerBarColor())
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }


    @Test
    fun anInactiveSettingsRouteDoesNotLeaveAStorageDialogOverTheActivePage() {
        val settingsActive = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalScreenBackEnabled provides settingsActive.value) {
                PreviewLote2SettingsControls()
            }
        }

        compose.onNodeWithText("Apagar mídias").performScrollTo().performClick()
        val dialogTitle = compose.onNodeWithText("Apagar todas as mídias locais?")
        dialogTitle.assertIsDisplayed()

        compose.runOnIdle { settingsActive.value = false }
        dialogTitle.assertDoesNotExist()

        // Simulate the same mounted route becoming active again: the gate did not reset the flag.
        compose.runOnIdle { settingsActive.value = true }
        dialogTitle.assertIsDisplayed()
        compose.onNodeWithText("Cancelar").performClick()
        dialogTitle.assertDoesNotExist()
    }


    private fun advanceTwoFrames() {
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    private fun centerBarColor(): Int {
        val image = compose.onNodeWithTag("storage-bar").captureToImage()
        return image.toPixelMap()[image.width / 2, image.height / 2].toArgb()
    }

    private fun sampleUsage(db: Long, photos: Long) = LocalStorageStats(
        dbPath = "",
        mediaDirPath = "",
        dbBytes = db,
        photoCount = if (photos > 0L) 1 else 0,
        photoBytes = photos,
        videoCount = 0,
        videoBytes = 0L,
        messageCount = 0,
        conversationCount = 0,
        conversations = emptyList()
    )
}
