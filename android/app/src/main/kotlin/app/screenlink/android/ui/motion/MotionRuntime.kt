package app.screenlink.android.ui.motion

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalContext
import kotlin.coroutines.coroutineContext

/**
 * Detects reduced-motion / zero animation scale from Android global animator
 * settings (and remains safe in Compose Preview / non-Android runtimes).
 */
@Composable
fun rememberReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Suspend helper that also honors Compose coroutineContext[MotionDurationScale].
 */
suspend fun isCoroutineMotionReduced(): Boolean {
    val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    return scale == 0f
}

/**
 * Stable fixed-capacity amplitude buffer whose [revision] state is read only
 * inside the draw scope of the waveform Canvas, preventing layout passes or
 * chat list recompositions on every audio sample.
 */
@Stable
class VoiceWaveformBuffer(
    val capacity: Int = VoiceWaveformPolicy.BAR_COUNT
) {
    private val samples = FloatArray(capacity) { VoiceWaveformPolicy.MIN_LEVEL }

    var revision by mutableIntStateOf(0)
        private set

    fun pushNormalized(level: Float) {
        val clamped = level.coerceIn(VoiceWaveformPolicy.MIN_LEVEL, VoiceWaveformPolicy.MAX_LEVEL)
        for (i in 0 until capacity - 1) {
            samples[i] = samples[i + 1]
        }
        samples[capacity - 1] = clamped
        revision += 1
    }

    fun pushRawAmplitude(rawAmplitude: Int) {
        pushNormalized(VoiceWaveformPolicy.normalizeAmplitude(rawAmplitude))
    }

    fun reset() {
        samples.fill(VoiceWaveformPolicy.MIN_LEVEL)
        revision += 1
    }

    fun copyResolvedLevels(reducedMotion: Boolean): FloatArray =
        VoiceWaveformPolicy.resolveBarLevels(samples, reducedMotion)
}
