package app.screenlink.android.ui.screens

import java.io.File

internal const val MAX_VOICE_RECORDING_MS = 300_000L
internal const val MIN_VOICE_RECORDING_MS = 350L

internal const val MSG_VOICE_STOP_FAILED = "Não foi possível finalizar o áudio."
internal const val MSG_VOICE_TOO_SHORT = "Áudio muito curto. Grave por mais tempo."
internal const val MSG_VOICE_EMPTY = "Não foi possível gravar o áudio."
internal const val MSG_MIC_UNAVAILABLE = "Microfone indisponível no momento."
internal const val MSG_MIC_PERMISSION_DENIED =
    "Permissão de microfone negada. Libere o microfone nas configurações do app para gravar áudios."

enum class VoiceDiscardReason {
    TOO_SHORT,
    STOP_FAILED,
    EMPTY_FILE,
    CANCELLED
}

sealed class VoiceFinalizeOutcome {
    data class ReadyToSend(val file: File, val durationMs: Long) : VoiceFinalizeOutcome()
    data class Discarded(val reason: VoiceDiscardReason, val userMessage: String) : VoiceFinalizeOutcome()
}

data class ReleasedVoiceRecording(
    val file: File?,
    val elapsedMs: Long,
    val stopSucceeded: Boolean
)

/**
 * Pure policy deciding whether a finalized voice recording can be sent or must be discarded.
 * Guarantees unfinalized, too-short, empty, or cancelled recordings never create ghost bubbles.
 */
fun evaluateVoiceRecordingFinalize(
    file: File?,
    fileExists: Boolean,
    fileSizeBytes: Long,
    elapsedMs: Long,
    minDurationMs: Long = MIN_VOICE_RECORDING_MS,
    maxDurationMs: Long = MAX_VOICE_RECORDING_MS,
    stopSucceeded: Boolean,
    cancelled: Boolean
): VoiceFinalizeOutcome {
    if (cancelled) {
        return VoiceFinalizeOutcome.Discarded(
            reason = VoiceDiscardReason.CANCELLED,
            userMessage = ""
        )
    }
    if (!stopSucceeded) {
        return VoiceFinalizeOutcome.Discarded(
            reason = VoiceDiscardReason.STOP_FAILED,
            userMessage = MSG_VOICE_STOP_FAILED
        )
    }
    if (elapsedMs < minDurationMs) {
        return VoiceFinalizeOutcome.Discarded(
            reason = VoiceDiscardReason.TOO_SHORT,
            userMessage = MSG_VOICE_TOO_SHORT
        )
    }
    if (file == null || !fileExists || fileSizeBytes <= 0L) {
        return VoiceFinalizeOutcome.Discarded(
            reason = VoiceDiscardReason.EMPTY_FILE,
            userMessage = MSG_VOICE_EMPTY
        )
    }
    return VoiceFinalizeOutcome.ReadyToSend(
        file = file,
        durationMs = elapsedMs.coerceAtMost(maxDurationMs)
    )
}
