package app.screenlink.android

import app.screenlink.android.ui.screens.MAX_VOICE_RECORDING_MS
import app.screenlink.android.ui.screens.MIN_VOICE_RECORDING_MS
import app.screenlink.android.ui.screens.MSG_VOICE_EMPTY
import app.screenlink.android.ui.screens.MSG_VOICE_STOP_FAILED
import app.screenlink.android.ui.screens.MSG_VOICE_TOO_SHORT
import app.screenlink.android.ui.screens.VoiceDiscardReason
import app.screenlink.android.ui.screens.VoiceFinalizeOutcome
import app.screenlink.android.ui.screens.evaluateVoiceRecordingFinalize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceRecordingPolicyTest {

    private val dummyFile = File("rec_test.m4a")

    @Test
    fun readyToSendWhenStoppedCleanlyWithValidDurationAndBytes() {
        val outcome = evaluateVoiceRecordingFinalize(
            file = dummyFile,
            fileExists = true,
            fileSizeBytes = 12_345L,
            elapsedMs = 2_400L,
            stopSucceeded = true,
            cancelled = false
        )

        assertTrue(outcome is VoiceFinalizeOutcome.ReadyToSend)
        val ready = outcome as VoiceFinalizeOutcome.ReadyToSend
        assertEquals(dummyFile, ready.file)
        assertEquals(2_400L, ready.durationMs)
    }

    @Test
    fun clampsDurationToMaxRecordingLimit() {
        val outcome = evaluateVoiceRecordingFinalize(
            file = dummyFile,
            fileExists = true,
            fileSizeBytes = 500_000L,
            elapsedMs = MAX_VOICE_RECORDING_MS + 15_000L,
            stopSucceeded = true,
            cancelled = false
        )

        assertTrue(outcome is VoiceFinalizeOutcome.ReadyToSend)
        assertEquals(MAX_VOICE_RECORDING_MS, (outcome as VoiceFinalizeOutcome.ReadyToSend).durationMs)
    }

    @Test
    fun discardsTooShortRecordingWithHonestMessage() {
        val outcome = evaluateVoiceRecordingFinalize(
            file = dummyFile,
            fileExists = true,
            fileSizeBytes = 4_000L,
            elapsedMs = MIN_VOICE_RECORDING_MS - 1L,
            stopSucceeded = true,
            cancelled = false
        )

        assertTrue(outcome is VoiceFinalizeOutcome.Discarded)
        val discarded = outcome as VoiceFinalizeOutcome.Discarded
        assertEquals(VoiceDiscardReason.TOO_SHORT, discarded.reason)
        assertEquals(MSG_VOICE_TOO_SHORT, discarded.userMessage)
    }

    @Test
    fun discardsWhenMediaRecorderStopFailsEvenIfFileExistsAndLong() {
        val outcome = evaluateVoiceRecordingFinalize(
            file = dummyFile,
            fileExists = true,
            fileSizeBytes = 80_000L,
            elapsedMs = 5_000L,
            stopSucceeded = false,
            cancelled = false
        )

        assertTrue(outcome is VoiceFinalizeOutcome.Discarded)
        val discarded = outcome as VoiceFinalizeOutcome.Discarded
        assertEquals(VoiceDiscardReason.STOP_FAILED, discarded.reason)
        assertEquals(MSG_VOICE_STOP_FAILED, discarded.userMessage)
    }

    @Test
    fun discardsWhenFileIsMissingOrEmpty() {
        val missing = evaluateVoiceRecordingFinalize(
            file = dummyFile,
            fileExists = false,
            fileSizeBytes = 10_000L,
            elapsedMs = 1_500L,
            stopSucceeded = true,
            cancelled = false
        )
        assertTrue(missing is VoiceFinalizeOutcome.Discarded)
        assertEquals(VoiceDiscardReason.EMPTY_FILE, (missing as VoiceFinalizeOutcome.Discarded).reason)
        assertEquals(MSG_VOICE_EMPTY, missing.userMessage)

        val empty = evaluateVoiceRecordingFinalize(
            file = dummyFile,
            fileExists = true,
            fileSizeBytes = 0L,
            elapsedMs = 1_500L,
            stopSucceeded = true,
            cancelled = false
        )
        assertTrue(empty is VoiceFinalizeOutcome.Discarded)
        assertEquals(VoiceDiscardReason.EMPTY_FILE, (empty as VoiceFinalizeOutcome.Discarded).reason)
        assertEquals(MSG_VOICE_EMPTY, empty.userMessage)
    }

    @Test
    fun cancelledRecordingIsSilentlyDiscarded() {
        val outcome = evaluateVoiceRecordingFinalize(
            file = dummyFile,
            fileExists = true,
            fileSizeBytes = 20_000L,
            elapsedMs = 3_000L,
            stopSucceeded = true,
            cancelled = true
        )

        assertTrue(outcome is VoiceFinalizeOutcome.Discarded)
        val discarded = outcome as VoiceFinalizeOutcome.Discarded
        assertEquals(VoiceDiscardReason.CANCELLED, discarded.reason)
        assertEquals("", discarded.userMessage)
    }
}
