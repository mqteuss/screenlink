package app.screenlink.android.webrtc

/**
 * Owns the single display allowed by one Android 14+ MediaProjection consent.
 * Operations are confined to the capture texture thread.
 */
internal class ProjectionDisplaySession<D : Any> {
    private var consumed = false
    private var display: D? = null
    private var size: Pair<Int, Int>? = null

    fun start(width: Int, height: Int, create: () -> D) {
        check(!consumed) { "Screen-sharing consent has already been used." }
        require(width > 0 && height > 0)
        consumed = true
        display = create()
        size = width to height
    }

    fun resize(width: Int, height: Int, apply: (D) -> Unit) {
        val current = display ?: return
        require(width > 0 && height > 0)
        val next = width to height
        if (next == size) return
        // If resize fails, leave the size uncommitted so a later request can try again.
        apply(current)
        size = next
    }

    fun release(dispose: (D) -> Unit) {
        val current = display ?: return
        display = null
        size = null
        dispose(current)
    }
}
