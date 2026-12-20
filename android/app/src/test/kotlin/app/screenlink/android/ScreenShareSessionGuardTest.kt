package app.screenlink.android

import app.screenlink.android.viewmodel.ScreenShareSessionGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenShareSessionGuardTest {

    @Test
    fun normalFlowPreparesValidatesAndCompletes() {
        val guard = ScreenShareSessionGuard()

        val token = guard.beginPreparation(inRoom = true, roomId = "room-1")
        assertNotNull(token)
        assertTrue(guard.isPending())
        assertEquals("room-1", guard.currentBoundRoomId())
        assertTrue(guard.validateConsent(token, inRoom = true, currentRoomId = "room-1"))

        assertTrue(guard.cancelPreparation(token))
        assertFalse(guard.isPending())
        assertNull(guard.currentToken())
        assertFalse(guard.validateConsent(token, inRoom = true, currentRoomId = "room-1"))
    }

    @Test
    fun duplicateTapDoesNotReplaceTheFirstPermissionRequest() {
        val guard = ScreenShareSessionGuard()
        val first = guard.beginPreparation(inRoom = true, roomId = "room-1")

        assertNotNull(first)
        assertNull(guard.beginPreparation(inRoom = true, roomId = "room-1"))
        assertEquals(first, guard.currentToken())
        assertTrue(guard.validateConsent(first, inRoom = true, currentRoomId = "room-1"))
    }

    @Test
    fun cannotBeginPreparationOutsideRoomOrWithBlankRoomId() {
        val guard = ScreenShareSessionGuard()

        assertNull(guard.beginPreparation(inRoom = false, roomId = "room-1"))
        assertFalse(guard.isPending())

        assertNull(guard.beginPreparation(inRoom = true, roomId = "   "))
        assertFalse(guard.isPending())
    }

    @Test
    fun cancelConsentClearsPendingStateCleanly() {
        val guard = ScreenShareSessionGuard()
        val token = guard.beginPreparation(inRoom = true, roomId = "room-1")!!

        assertTrue(guard.cancelPreparation(token))
        assertFalse(guard.isPending())
        assertFalse(guard.validateConsent(token, inRoom = true, currentRoomId = "room-1"))
    }

    @Test
    fun leavingRoomWhilePreparingRejectsLateConsent() {
        val guard = ScreenShareSessionGuard()
        val token = guard.beginPreparation(inRoom = true, roomId = "room-1")!!

        guard.invalidateSession()
        assertFalse(guard.isPending())

        // Even if the user later re-joins the exact same room ID, the old token is rejected
        assertFalse(guard.validateConsent(token, inRoom = false, currentRoomId = null))
        assertFalse(guard.validateConsent(token, inRoom = true, currentRoomId = "room-1"))
    }

    @Test
    fun switchingRoomWhilePreparingRejectsOldConsentAndKeepsNextRoomClean() {
        val guard = ScreenShareSessionGuard()
        val oldToken = guard.beginPreparation(inRoom = true, roomId = "room-A")!!

        // User switches from room-A to room-B
        guard.invalidateSession()
        assertFalse(guard.isPending())
        assertFalse(guard.validateConsent(oldToken, inRoom = true, currentRoomId = "room-B"))

        // User starts preparing a new share in room-B
        val newToken = guard.beginPreparation(inRoom = true, roomId = "room-B")!!
        assertNotEquals(oldToken, newToken)
        assertTrue(guard.isPending())

        // Late cancellation or late grant for room-A MUST NOT affect room-B
        assertFalse(guard.cancelPreparation(oldToken))
        assertTrue(guard.isPending())
        assertFalse(guard.validateConsent(oldToken, inRoom = true, currentRoomId = "room-B"))
        assertTrue(guard.validateConsent(newToken, inRoom = true, currentRoomId = "room-B"))
    }

    @Test
    fun externalStopOrCancelInvalidatesWithoutAffectingNextPreparation() {
        val guard = ScreenShareSessionGuard()
        val firstToken = guard.beginPreparation(inRoom = true, roomId = "room-1")!!

        // External stop (e.g. MediaProjection.Callback.onStop) invalidates current share session
        guard.invalidateSession()
        assertFalse(guard.isPending())
        assertNull(guard.currentToken())
        assertFalse(guard.validateConsent(firstToken, inRoom = true, currentRoomId = "room-1"))

        // User can start a fresh share in the same room right after cancelling/stopping
        val secondToken = guard.beginPreparation(inRoom = true, roomId = "room-1")!!
        assertNotEquals(firstToken, secondToken)
        assertTrue(guard.isPending())
        assertTrue(guard.validateConsent(secondToken, inRoom = true, currentRoomId = "room-1"))

        // Cancelling the MediaProjection picker clears pending without breaking subsequent retries
        assertTrue(guard.cancelPreparation(secondToken))
        assertFalse(guard.isPending())
        val thirdToken = guard.beginPreparation(inRoom = true, roomId = "room-1")
        assertNotNull(thirdToken)
        assertTrue(guard.isPending())
    }
}
