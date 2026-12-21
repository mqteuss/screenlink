package app.screenlink.android.ui.screens

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VoiceActionTest {
    @get:Rule val ui = createComposeRule()

    @Test fun keepsPointerAcrossRecordingSwapAndHandlesAllFourGestures() {
        var sent = 0
        var discarded = 0
        ui.setContent {
            var recording by remember { mutableStateOf(false) }
            var hold by remember { mutableStateOf(false) }
            VoiceAction(false, 0, true, false, recording, hold,
                onStart = { recording = true; true },
                onHold = { hold = it },
                onFinish = { sent++; recording = false },
                onCancel = { discarded++; recording = false },
                onSend = {})
        }
        fun mic() = ui.onNodeWithContentDescription("Gravar mensagem de voz")
        mic().performTouchInput { click() }
        ui.onNodeWithContentDescription("Enviar áudio").performClick()
        mic().performTouchInput { down(center); advanceEventTime(600); up() }
        mic().performTouchInput { down(center); moveBy(Offset(-width * 2f, 0f)); up() }
        mic().performTouchInput { down(center); moveBy(Offset(0f, -height * 2f)); up() }
        ui.onNodeWithContentDescription("Enviar áudio").assertIsDisplayed()
        assertEquals(2, sent)
        assertEquals(1, discarded)
    }
}
