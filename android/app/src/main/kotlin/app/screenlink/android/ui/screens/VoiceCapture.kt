package app.screenlink.android.ui.screens

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.*
import java.io.File

// One owner for the recorder. A release during prepare or a cancelled screen must never
// leave the microphone running or start a second recording on top of the first one.
internal class VoiceCapture {
    private val send = CompletableDeferred<Boolean>()
    fun finish(keep: Boolean) { send.complete(keep) }

    suspend fun record(
        context: Context,
        interval: Long,
        onSample: (Long, Int) -> Unit,
        onLimit: () -> Unit,
        onReady: (VoiceFinalizeOutcome) -> Unit
    ) {
        var draft: File? = null
        var delivered = false
        try {
            val outcome = withContext(Dispatchers.IO) {
                val folder = File(context.filesDir, "voice-drafts")
                check(folder.isDirectory || folder.mkdirs())
                val file = File.createTempFile("voice-", ".m4a", folder)
                draft = file
                @Suppress("DEPRECATION")
                val recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
                try {
                    recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                    recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    recorder.setAudioSamplingRate(44_100)
                    recorder.setAudioEncodingBitRate(48_000)
                    recorder.setAudioChannels(1)
                    recorder.setMaxDuration(MAX_VOICE_RECORDING_MS.toInt())
                    recorder.setOutputFile(file.absolutePath)
                    recorder.prepare()
                    ensureActive()
                    if (send.isCompleted) return@withContext null
                    recorder.start()
                    val started = SystemClock.elapsedRealtime()
                    while (!send.isCompleted) {
                        val elapsed = SystemClock.elapsedRealtime() - started
                        if (elapsed >= MAX_VOICE_RECORDING_MS) {
                            withContext(Dispatchers.Main.immediate) { onLimit() }
                            break
                        }
                        val amplitude = runCatching { recorder.maxAmplitude }.getOrDefault(0)
                        withContext(Dispatchers.Main.immediate) {
                            if (!send.isCompleted) onSample(elapsed, amplitude)
                        }
                        withTimeoutOrNull(interval) { send.await() }
                    }
                    val elapsed = SystemClock.elapsedRealtime() - started
                    val stopped = runCatching { recorder.stop() }.isSuccess
                    evaluateVoiceRecordingFinalize(file, file.isFile, file.length(), elapsed,
                        stopSucceeded = stopped, cancelled = !send.await())
                } finally {
                    runCatching { recorder.release() }
                }
            }
            if (outcome != null) {
                onReady(outcome)
                delivered = outcome is VoiceFinalizeOutcome.ReadyToSend
            } else if (send.await()) {
                onReady(VoiceFinalizeOutcome.Discarded(VoiceDiscardReason.TOO_SHORT, MSG_VOICE_TOO_SHORT))
            }
        } finally {
            if (!delivered) withContext(NonCancellable + Dispatchers.IO) { draft?.delete() }
        }
    }
}
