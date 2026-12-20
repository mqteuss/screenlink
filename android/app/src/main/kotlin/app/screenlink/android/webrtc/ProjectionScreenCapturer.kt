package app.screenlink.android.webrtc

import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.util.Log
import android.view.Surface
import org.webrtc.CapturerObserver
import org.webrtc.SurfaceTextureHelper
import org.webrtc.ThreadUtils
import org.webrtc.VideoCapturer
import org.webrtc.VideoSink

/**
 * Screen-only adapter for Android 14+: the pinned WebRTC capturer replaces the virtual
 * display on a format change, but Android only permits one display per consent.
 * Uses the application's existing WebRTC texture/observer path without touching codecs.
 */
internal class ProjectionScreenCapturer(
    private val resultData: Intent,
    private val callback: MediaProjection.Callback,
    private val reportStage: (CaptureStartupStage) -> Unit
) : VideoCapturer {
    private lateinit var manager: MediaProjectionManager
    private lateinit var textures: SurfaceTextureHelper
    private lateinit var observer: CapturerObserver
    private var densityDpi = 1
    // Everything below is accessed only on the SurfaceTextureHelper thread.
    private val display = ProjectionDisplaySession<VirtualDisplay>()
    private var projection: MediaProjection? = null
    private var surface: Surface? = null
    private var started = false

    override fun initialize(
        surfaceTextureHelper: SurfaceTextureHelper,
        applicationContext: Context,
        capturerObserver: CapturerObserver
    ) {
        manager = checkNotNull(applicationContext.getSystemService(MediaProjectionManager::class.java))
        textures = surfaceTextureHelper
        observer = capturerObserver
        densityDpi = applicationContext.resources.configuration.densityDpi.coerceAtLeast(1)
    }

    override fun startCapture(width: Int, height: Int, framerate: Int) = onTextureThread {
        display.start(width, height) {
            reportStage(CaptureStartupStage.PROJECTION)
            val accepted = checkNotNull(manager.getMediaProjection(android.app.Activity.RESULT_OK, resultData))
            projection = accepted
            reportStage(CaptureStartupStage.CALLBACK)
            accepted.registerCallback(callback, textures.handler)
            reportStage(CaptureStartupStage.SURFACE)
            textures.setTextureSize(width, height)
            val output = Surface(textures.surfaceTexture)
            surface = output
            reportStage(CaptureStartupStage.DISPLAY)
            checkNotNull(
                accepted.createVirtualDisplay(
                    "ScreenLink capture", width, height, densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, output, null, null
                )
            )
        }
        reportStage(CaptureStartupStage.FRAMES)
        textures.startListening(VideoSink { frame -> observer.onFrameCaptured(frame) })
        started = true
        observer.onCapturerStarted(true)
    }

    override fun changeCaptureFormat(width: Int, height: Int, framerate: Int) = onTextureThread {
        display.resize(width, height) { target ->
            textures.setTextureSize(width, height)
            // Update both the buffer size and the attached Surface without replacing the display.
            val replacement = Surface(textures.surfaceTexture)
            try {
                target.resize(width, height, densityDpi)
                target.surface = replacement
            } catch (failure: RuntimeException) {
                replacement.release()
                throw failure
            }
            val previous = surface
            surface = replacement
            previous?.release()
        }
    }

    override fun stopCapture() {
        if (!::textures.isInitialized) return
        onTextureThread {
            if (started) {
                started = false
                cleanup("texture listener") { textures.stopListening() }
                cleanup("capture observer") { observer.onCapturerStopped() }
            }
            display.release { cleanup("virtual display") { it.release() } }
            val output = surface
            surface = null
            cleanup("projection surface") { output?.release() }
            reportStage(CaptureStartupStage.PROJECTION)
            val accepted = projection
            projection = null
            cleanup("projection callback") { accepted?.unregisterCallback(callback) }
            cleanup("projection session") { accepted?.stop() }
        }
    }

    override fun dispose() = stopCapture()

    override fun isScreencast() = true

    private fun onTextureThread(action: () -> Unit) {
        ThreadUtils.invokeAtFrontUninterruptibly(textures.handler, Runnable { action() })
    }

    private fun cleanup(resource: String, release: () -> Unit) {
        runCatching(release).onFailure { Log.w("ProjectionScreenCapturer", "Could not release $resource", it) }
    }
}
