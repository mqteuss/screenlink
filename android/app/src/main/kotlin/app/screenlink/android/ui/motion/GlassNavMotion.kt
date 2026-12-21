package app.screenlink.android.ui.motion

/** Bounded original geometry, without backdrop capture, Apple code or shaders. */
internal object GlassNavMotion {
    private fun unit(value: Float) = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

    fun bridge(fraction: Float): Float {
        val p = unit(fraction)
        return 4f * p * (1f - p)
    }

    fun materialize(fraction: Float, farther: Boolean): Float {
        val p = unit(fraction)
        return if (farther) p * p * (3f - 2f * p) else p
    }

    fun underlayRecede(offset: Float): Float = 1f - 0.022f * bridge(kotlin.math.abs(offset))
}
