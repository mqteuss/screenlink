package app.screenlink.android

import app.screenlink.android.webrtc.ScreenCaptureAcquisitionScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenCaptureRollbackTest {

    private class FakeCapturer(private val throwOnDispose: Boolean = false) {
        var stopCount = 0
        var disposeCount = 0
        fun stopCapture() { stopCount += 1 }
        fun dispose() {
            disposeCount += 1
            if (throwOnDispose) error("simulated capturer dispose failure")
        }
    }

    private class FakeSurfaceHelper {
        var disposeCount = 0
        fun dispose() { disposeCount += 1 }
    }

    private class FakeVideoSource {
        var disposeCount = 0
        fun dispose() { disposeCount += 1 }
    }

    private class FakeVideoTrack {
        var disableCount = 0
        var disposeCount = 0
        fun disable() { disableCount += 1 }
        fun dispose() { disposeCount += 1 }
    }

    private fun rollback(
        scope: ScreenCaptureAcquisitionScope<FakeCapturer, FakeSurfaceHelper, FakeVideoSource, FakeVideoTrack>
    ) {
        scope.rollbackIfNotTransferred(
            stopCapture = { it.stopCapture() },
            disposeCapturer = { it.dispose() },
            disableTrack = { it.disable() },
            disposeTrack = { it.dispose() },
            disposeVideoSource = { it.dispose() },
            disposeSurfaceHelper = { it.dispose() }
        )
    }

    @Test
    fun failureDuringVideoSourceCreationReleasesCapturerAndHelperOnceEach() {
        val capturer = FakeCapturer()
        val helper = FakeSurfaceHelper()
        val scope = ScreenCaptureAcquisitionScope<FakeCapturer, FakeSurfaceHelper, FakeVideoSource, FakeVideoTrack>()

        scope.trackCapturer(capturer)
        scope.trackSurfaceHelper(helper)
        // Failure happens before videoSource or startCapture

        rollback(scope)
        rollback(scope) // idempotent: second call must be a no-op

        assertFalse(scope.isOwnershipTransferred())
        assertEquals(0, capturer.stopCount)
        assertEquals(1, capturer.disposeCount)
        assertEquals(1, helper.disposeCount)
    }

    @Test
    fun failureAfterStartCaptureReleasesStartedCapturerSourceAndHelperEvenIfCapturerDisposeThrows() {
        val capturer = FakeCapturer(throwOnDispose = true)
        val helper = FakeSurfaceHelper()
        val source = FakeVideoSource()
        val scope = ScreenCaptureAcquisitionScope<FakeCapturer, FakeSurfaceHelper, FakeVideoSource, FakeVideoTrack>()

        scope.trackCapturer(capturer)
        scope.trackSurfaceHelper(helper)
        scope.trackVideoSource(source)
        scope.markCaptureStarted()
        // Failure happens while creating video track

        rollback(scope)
        rollback(scope)

        assertEquals(1, capturer.stopCount)
        assertEquals(1, capturer.disposeCount)
        assertEquals(1, source.disposeCount)
        assertEquals(1, helper.disposeCount)
    }

    @Test
    fun failureAfterTrackCreationBeforeOwnershipTransferReleasesAllFourResourcesOnceAndNextAttemptSucceeds() {
        val firstCapturer = FakeCapturer()
        val firstHelper = FakeSurfaceHelper()
        val firstSource = FakeVideoSource()
        val firstTrack = FakeVideoTrack()
        val firstScope = ScreenCaptureAcquisitionScope<FakeCapturer, FakeSurfaceHelper, FakeVideoSource, FakeVideoTrack>()

        firstScope.trackCapturer(firstCapturer)
        firstScope.trackSurfaceHelper(firstHelper)
        firstScope.trackVideoSource(firstSource)
        firstScope.markCaptureStarted()
        firstScope.trackVideoTrack(firstTrack)
        // Failure occurs right before transferOwnership()

        rollback(firstScope)
        rollback(firstScope)

        assertEquals(1, firstCapturer.stopCount)
        assertEquals(1, firstCapturer.disposeCount)
        assertEquals(1, firstTrack.disableCount)
        assertEquals(1, firstTrack.disposeCount)
        assertEquals(1, firstSource.disposeCount)
        assertEquals(1, firstHelper.disposeCount)

        // Next screen-share attempt acquires fresh resources and transfers ownership normally
        val nextCapturer = FakeCapturer()
        val nextHelper = FakeSurfaceHelper()
        val nextSource = FakeVideoSource()
        val nextTrack = FakeVideoTrack()
        val nextScope = ScreenCaptureAcquisitionScope<FakeCapturer, FakeSurfaceHelper, FakeVideoSource, FakeVideoTrack>()

        nextScope.trackCapturer(nextCapturer)
        nextScope.trackSurfaceHelper(nextHelper)
        nextScope.trackVideoSource(nextSource)
        nextScope.markCaptureStarted()
        nextScope.trackVideoTrack(nextTrack)

        val bundle = nextScope.transferOwnership()
        assertTrue(nextScope.isOwnershipTransferred())
        assertEquals(nextCapturer, bundle.capturer)
        assertEquals(nextHelper, bundle.surfaceHelper)
        assertEquals(nextSource, bundle.videoSource)
        assertEquals(nextTrack, bundle.videoTrack)

        // Rollback after ownership transfer must NEVER double-dispose transferred resources
        rollback(nextScope)
        assertEquals(0, nextCapturer.stopCount)
        assertEquals(0, nextCapturer.disposeCount)
        assertEquals(0, nextTrack.disableCount)
        assertEquals(0, nextTrack.disposeCount)
        assertEquals(0, nextSource.disposeCount)
        assertEquals(0, nextHelper.disposeCount)
    }
}
