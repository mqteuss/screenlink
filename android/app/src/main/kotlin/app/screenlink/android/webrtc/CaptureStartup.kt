package app.screenlink.android.webrtc

internal enum class CaptureStartupStage(val code: String) {
    TEXTURE("EGL"), SOURCE("SRC"), BRIDGE("BRG"), PROJECTION("PRJ"), CALLBACK("CBK"),
    SURFACE("SRF"), DISPLAY("DSP"), FRAMES("FRM"), TRACK("TRK"), SENDERS("SND"), ENDED("END")
}

internal sealed interface CaptureStartResult {
    data object Started : CaptureStartResult

    data class Failure(val stage: CaptureStartupStage, val reason: Reason) : CaptureStartResult {
        enum class Reason(val code: String) { DENIED("D"), INVALID_STATE("S"), INVALID_ARGUMENT("A"), OTHER("X") }
        val diagnosticCode: String get() = "SL-${stage.code}-${reason.code}"

        companion object {
            fun from(stage: CaptureStartupStage, failure: RuntimeException): Failure {
                // WebRTC wraps exceptions thrown on its texture thread; only report a safe category.
                val reason = generateSequence<Throwable>(failure) { it.cause }.take(8).firstNotNullOfOrNull {
                    when (it) {
                        is SecurityException -> Reason.DENIED
                        is IllegalStateException -> Reason.INVALID_STATE
                        is IllegalArgumentException -> Reason.INVALID_ARGUMENT
                        else -> null
                    }
                }
                return Failure(stage, reason ?: Reason.OTHER)
            }
        }
    }
}

/** WebRTC's setter reports whether state changed, not whether the track is now enabled. */
internal fun ensureScreenTrackEnabled(isEnabled: () -> Boolean, requestEnable: () -> Boolean): Boolean {
    if (isEnabled()) return true
    requestEnable()
    return isEnabled()
}
