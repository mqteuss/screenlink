package app.screenlink.android.ui.components

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import java.io.ByteArrayOutputStream
import java.util.Base64
import org.junit.Rule
import org.junit.Test

class AvatarBadgeTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun reusedAvatarSwitchesBetweenPhotoAndInitial() {
        val bytes = ByteArrayOutputStream()
        Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, bytes)
        val photo = "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray())
        val avatar = mutableStateOf(photo)
        ui.setContent { AvatarBadge(avatar.value, "Demo") }
        ui.waitUntil(5000) {
            ui.onAllNodesWithContentDescription("Demo").fetchSemanticsNodes().isNotEmpty()
        }
        ui.runOnIdle { avatar.value = "orbit" }
        ui.onNodeWithContentDescription("Demo").assertDoesNotExist()
        ui.onNodeWithText("D").assertIsDisplayed()
        ui.runOnIdle { avatar.value = photo }
        ui.onNodeWithContentDescription("Demo").assertIsDisplayed()
        ui.onNodeWithText("D").assertDoesNotExist()
    }
}
