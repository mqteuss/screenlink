package app.screenlink.android.webrtc

/**
 * Tracks locally acquired screen-capture resources prior to ownership transfer
 * into WebRtcManager fields. Ensures partial failures release every acquired
 * resource cleanly in reverse dependency order, at most once (idempotent), and
 * becomes a no-op once ownership is transferred.
 */
class ScreenCaptureAcquisitionScope<C : Any, S : Any, V : Any, T : Any> {

    data class AcquiredBundle<C : Any, S : Any, V : Any, T : Any>(
        val capturer: C,
        val surfaceHelper: S,
        val videoSource: V,
        val videoTrack: T
    )

    private var capturer: C? = null
    private var captureStarted: Boolean = false
    private var surfaceHelper: S? = null
    private var videoSource: V? = null
    private var videoTrack: T? = null
    private var ownershipTransferred: Boolean = false
    private var rolledBack: Boolean = false

    fun trackCapturer(value: C): C {
        capturer = value
        return value
    }

    fun trackSurfaceHelper(value: S): S {
        surfaceHelper = value
        return value
    }

    fun trackVideoSource(value: V): V {
        videoSource = value
        return value
    }

    fun markCaptureStarted() {
        captureStarted = true
    }

    fun trackVideoTrack(value: T): T {
        videoTrack = value
        return value
    }

    fun transferOwnership(): AcquiredBundle<C, S, V, T> {
        check(!rolledBack) { "Cannot transfer ownership after rollback." }
        val bundle = AcquiredBundle(
            capturer = checkNotNull(capturer) { "Capturer not acquired." },
            surfaceHelper = checkNotNull(surfaceHelper) { "SurfaceTextureHelper not acquired." },
            videoSource = checkNotNull(videoSource) { "VideoSource not acquired." },
            videoTrack = checkNotNull(videoTrack) { "VideoTrack not acquired." }
        )
        ownershipTransferred = true
        capturer = null
        surfaceHelper = null
        videoSource = null
        videoTrack = null
        captureStarted = false
        return bundle
    }

    fun isOwnershipTransferred(): Boolean = ownershipTransferred

    fun rollbackIfNotTransferred(
        stopCapture: (C) -> Unit,
        disposeCapturer: (C) -> Unit,
        disableTrack: (T) -> Unit,
        disposeTrack: (T) -> Unit,
        disposeVideoSource: (V) -> Unit,
        disposeSurfaceHelper: (S) -> Unit
    ) {
        if (ownershipTransferred || rolledBack) return
        rolledBack = true

        val localCapturer = capturer
        val wasStarted = captureStarted
        val localTrack = videoTrack
        val localSource = videoSource
        val localHelper = surfaceHelper

        capturer = null
        captureStarted = false
        videoTrack = null
        videoSource = null
        surfaceHelper = null

        if (localCapturer != null) {
            if (wasStarted) {
                runCatching { stopCapture(localCapturer) }
            }
            runCatching { disposeCapturer(localCapturer) }
        }
        if (localTrack != null) {
            runCatching { disableTrack(localTrack) }
            runCatching { disposeTrack(localTrack) }
        }
        if (localSource != null) {
            runCatching { disposeVideoSource(localSource) }
        }
        if (localHelper != null) {
            runCatching { disposeSurfaceHelper(localHelper) }
        }
    }
}
