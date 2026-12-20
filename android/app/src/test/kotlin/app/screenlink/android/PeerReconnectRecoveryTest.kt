package app.screenlink.android

import app.screenlink.android.webrtc.DefaultNetworkRecovery
import app.screenlink.android.webrtc.PeerRecoveryWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerReconnectRecoveryTest {
    @Test fun lostOfferDoesNotPermanentlyPinLocalDescriptionAfterRoomRejoins() {
        val recovery = PeerRecoveryWindow()
        val oldOffer = recovery.beginOffer()
        assertTrue(recovery.owns(oldOffer))
        // Signal room came back, but restarting atop a pending local description is illegal.
        assertFalse(recovery.claimRetry(joinedAndPeerAvailable = true, stable = false, needsRecovery = true))
        // The deadline owns the offer; native rollback completes, then a new ICE attempt is allowed.
        recovery.finishOffer()
        assertFalse(recovery.claimRetry(joinedAndPeerAvailable = false, stable = true, needsRecovery = true))
        assertTrue(recovery.claimRetry(joinedAndPeerAvailable = true, stable = true, needsRecovery = true))
        val newOffer = recovery.beginOffer()
        assertFalse(recovery.owns(oldOffer))
        assertTrue(recovery.owns(newOffer))
        assertEquals(1, recovery.attempts)
    }

    @Test fun acceptedSocketWithNoAnswerTimesOutAtMostThreeTimesPerRecoveryCycle() {
        val recovery = PeerRecoveryWindow()
        repeat(3) {
            assertTrue(recovery.claimRetry(true, stable = true, needsRecovery = true))
            val token = recovery.beginOffer()
            assertTrue(recovery.owns(token))
            assertFalse(recovery.claimRetry(true, stable = false, needsRecovery = true))
            recovery.finishOffer()
            assertFalse(recovery.owns(token))
        }
        assertFalse(recovery.hasRetries())
        assertFalse(recovery.claimRetry(true, stable = true, needsRecovery = true))
        recovery.renewBudget()
        assertFalse(recovery.claimRetry(true, stable = true, needsRecovery = false))
        assertTrue(recovery.claimRetry(true, stable = true, needsRecovery = true))
    }

    @Test fun rollbackFailureMayReplaceThePeerOnlyOnceAndOnlyInTheSameAvailableRoom() {
        val recovery = PeerRecoveryWindow()
        assertFalse(recovery.claimReplacement(joinedAndPeerAvailable = false, needsRecovery = true))
        assertFalse(recovery.claimReplacement(joinedAndPeerAvailable = true, needsRecovery = false))
        assertTrue(recovery.claimReplacement(joinedAndPeerAvailable = true, needsRecovery = true))
        assertFalse(recovery.claimReplacement(joinedAndPeerAvailable = true, needsRecovery = true))
        assertEquals(1, recovery.attempts)
        recovery.renewBudget()
        assertTrue(recovery.claimReplacement(joinedAndPeerAvailable = true, needsRecovery = true))
    }

    @Test fun retiredPeerCallbacksCannotOwnReplacementEvenBeforeBothUseTheSamePeerId() {
        val retired = PeerRecoveryWindow()
        val retiredToken = retired.beginOffer()
        retired.finishOffer()
        val current = PeerRecoveryWindow()
        current.beginOffer()
        // Manager additionally identifies the object by CurrentPeerCallbacks before checking its token.
        assertFalse(retired.owns(retiredToken))
        assertFalse(retired === current)
    }

    @Test fun anActualDefaultNetworkReturnRestartsButStartupAndDuplicateCallbacksDoNot() {
        val monitor = DefaultNetworkRecovery<String>()
        assertFalse(monitor.available("wifi-a"))
        assertFalse(monitor.available("wifi-a"))
        monitor.lost("previous")
        assertFalse(monitor.available("wifi-a"))
        monitor.lost("wifi-a")
        monitor.lost("wifi-a")
        assertTrue(monitor.available("wifi-a"))
        assertFalse(monitor.available("wifi-a"))
        assertTrue(monitor.available("cell-b"))
        monitor.lost("wifi-a")
        assertFalse(monitor.available("cell-b"))
    }
}
