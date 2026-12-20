package app.screenlink.android.audio

import android.content.Context
import app.screenlink.android.R
import java.nio.ByteBuffer
import java.nio.ByteOrder
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class CallSoundCue {
    CALL_CONNECTED,
    CALL_DISCONNECTED,
    MICROPHONE_ENABLED,
    MICROPHONE_MUTED,
    OUTPUT_ENABLED,
    OUTPUT_MUTED,
    PARTICIPANT_JOINED,
    PARTICIPANT_LEFT,
    SCREEN_STARTED,
    SCREEN_STOPPED,
    DIRECT_MESSAGE,
    INCOMING_INVITE
}

class CallSoundPlayer(private val context: Context) {
    private data class ToneSpec(
        val offsetMs: Int,
        val durationMs: Int,
        val startHz: Double,
        val endHz: Double = startHz,
        val gain: Double = 0.22
    )

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ScreenLinkSoundThread").apply { isDaemon = true }
    }
    private val lastPlayedMs = ConcurrentHashMap<CallSoundCue, Long>()

    fun play(cue: CallSoundCue, volumePercent: Int, enabled: Boolean, force: Boolean = false) {
        if (!enabled && !force) return
        val clampedVol = volumePercent.coerceIn(0, 100) / 100.0
        if (clampedVol <= 0.01) return

        val now = System.currentTimeMillis()
        val prev = lastPlayedMs[cue] ?: 0L
        if (!force && now - prev < 180L) return
        lastPlayedMs[cue] = now

        if (executor.isShutdown) return
        executor.execute {
            runCatching {
                val alertResource = when (cue) {
                    CallSoundCue.DIRECT_MESSAGE -> R.raw.sl_message
                    CallSoundCue.INCOMING_INVITE -> R.raw.sl_invite
                    else -> null
                }
                val samples = if (alertResource == null) synthesize(tonesFor(cue), clampedVol) else {
                    // Packaged mono 24 kHz PCM16 WAV, canonical 44-byte PCM header.
                    val bytes = context.resources.openRawResource(alertResource).use { it.readBytes() }
                    val pcm = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    ShortArray(pcm.remaining()) { (pcm.get() * clampedVol).toInt().toShort() }
                }
                playPcm(samples, alertResource != null)
            }
        }
    }

    fun release() {
        executor.shutdownNow()
    }

    private fun tonesFor(cue: CallSoundCue): List<ToneSpec> = when (cue) {
        CallSoundCue.DIRECT_MESSAGE, CallSoundCue.INCOMING_INVITE -> error("Packaged alert, not a synthesized UI cue")
        CallSoundCue.CALL_CONNECTED -> listOf(
            ToneSpec(0, 110, 523.25, 523.25, 0.22),
            ToneSpec(85, 160, 659.25, 659.25, 0.24)
        )
        CallSoundCue.CALL_DISCONNECTED -> listOf(
            ToneSpec(0, 110, 523.25, 466.16, 0.20),
            ToneSpec(90, 160, 392.00, 349.23, 0.20)
        )
        CallSoundCue.MICROPHONE_ENABLED -> listOf(
            ToneSpec(0, 85, 587.33, 739.99, 0.20)
        )
        CallSoundCue.MICROPHONE_MUTED -> listOf(
            ToneSpec(0, 85, 587.33, 440.00, 0.18)
        )
        CallSoundCue.OUTPUT_ENABLED -> listOf(
            ToneSpec(0, 85, 523.25, 659.25, 0.20)
        )
        CallSoundCue.OUTPUT_MUTED -> listOf(
            ToneSpec(0, 85, 523.25, 392.00, 0.18)
        )
        CallSoundCue.PARTICIPANT_JOINED -> listOf(
            ToneSpec(0, 95, 587.33, 587.33, 0.18),
            ToneSpec(75, 130, 880.00, 880.00, 0.20)
        )
        CallSoundCue.PARTICIPANT_LEFT -> listOf(
            ToneSpec(0, 95, 659.25, 659.25, 0.16),
            ToneSpec(80, 130, 493.88, 493.88, 0.16)
        )
        CallSoundCue.SCREEN_STARTED -> listOf(
            ToneSpec(0, 90, 493.88, 659.25, 0.18),
            ToneSpec(70, 140, 783.99, 783.99, 0.20)
        )
        CallSoundCue.SCREEN_STOPPED -> listOf(
            ToneSpec(0, 110, 659.25, 493.88, 0.18)
        )
    }

    private fun synthesize(tones: List<ToneSpec>, masterVolume: Double): ShortArray {
        val totalMs = tones.maxOf { it.offsetMs + it.durationMs } + 20
        val totalSamples = (SAMPLE_RATE * totalMs) / 1000
        val mix = DoubleArray(totalSamples)

        for (tone in tones) {
            val startIdx = (SAMPLE_RATE * tone.offsetMs) / 1000
            val len = (SAMPLE_RATE * tone.durationMs) / 1000
            if (len <= 0) continue
            val attackSamples = max(1, (SAMPLE_RATE * 10) / 1000)
            val releaseSamples = max(1, (SAMPLE_RATE * 40) / 1000)
            var phase = 0.0
            for (i in 0 until len) {
                val idx = startIdx + i
                if (idx >= totalSamples) break
                val progress = i.toDouble() / len.toDouble()
                val freq = tone.startHz + (tone.endHz - tone.startHz) * progress
                phase += (2.0 * PI * freq) / SAMPLE_RATE
                val envIn = min(1.0, i.toDouble() / attackSamples.toDouble())
                val envOut = min(1.0, (len - 1 - i).toDouble() / releaseSamples.toDouble())
                val env = envIn * envOut
                mix[idx] += sin(phase) * env * tone.gain * masterVolume
            }
        }

        val pcm = ShortArray(totalSamples)
        for (i in mix.indices) {
            val clamped = mix[i].coerceIn(-0.92, 0.92)
            pcm[i] = (clamped * Short.MAX_VALUE).toInt().toShort()
        }
        return pcm
    }

    private fun playPcm(samples: ShortArray, alert: Boolean) {
        val byteLen = samples.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (alert) AudioAttributes.USAGE_NOTIFICATION else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(max(byteLen, AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        try {
            track.write(samples, 0, samples.size)
            track.play()
            val durationMs = (samples.size * 1000L) / SAMPLE_RATE + 60L
            Thread.sleep(durationMs)
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private companion object {
        const val SAMPLE_RATE = 24_000
    }
}
