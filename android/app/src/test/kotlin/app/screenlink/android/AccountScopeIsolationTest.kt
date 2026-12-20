package app.screenlink.android

import app.screenlink.android.data.AccountScopePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountScopeIsolationTest {

    @Test
    fun scopedConversationIdsIsolateAccountsTalkingToSamePeer() {
        val convA = AccountScopePolicy.scopedConversationId("acct-a", "peer-1")
        val convB = AccountScopePolicy.scopedConversationId("acct-b", "peer-1")

        assertEquals("acct:acct-a:dm:peer-1", convA)
        assertEquals("acct:acct-b:dm:peer-1", convB)
        assertNotEquals(convA, convB)
        assertNotEquals("dm:peer-1", convA)
        assertNotEquals("dm:peer-1", convB)
    }

    @Test
    fun scopedConversationIdsTrimWhitespaceAndRejectBlanks() {
        assertEquals(
            "acct:acct-a:dm:peer-1",
            AccountScopePolicy.scopedConversationId("  acct-a  ", "  peer-1  ")
        )
        assertThrowsIllegalArgument { AccountScopePolicy.scopedConversationId("", "peer-1") }
        assertThrowsIllegalArgument { AccountScopePolicy.scopedConversationId("   ", "peer-1") }
        assertThrowsIllegalArgument { AccountScopePolicy.scopedConversationId("acct-a", "") }
    }

    @Test
    fun scopedMessageRowIdsPreventCrossAccountPrimaryKeyCollisions() {
        val protocolId = "msg-shared-123"
        val rowA = AccountScopePolicy.scopedMessageRowId("acct-a", protocolId)
        val rowB = AccountScopePolicy.scopedMessageRowId("acct-b", protocolId)

        assertNotEquals(rowA, rowB)
        assertNotEquals(protocolId, rowA)
        assertNotEquals(protocolId, rowB)
        assertEquals("acct:acct-a:msg:msg-shared-123", rowA)
        assertEquals("acct:acct-b:msg:msg-shared-123", rowB)
    }

    @Test
    fun legacyAndGuestScopesAreStrictlyDistinctFromAuthenticatedAccounts() {
        assertEquals("", AccountScopePolicy.LEGACY_OWNER_ACCOUNT_ID)
        assertTrue(AccountScopePolicy.isLegacyUnscopedOwner(""))
        assertTrue(AccountScopePolicy.isLegacyUnscopedOwner("   "))
        assertTrue(AccountScopePolicy.isLegacyUnscopedOwner(null))
        assertFalse(AccountScopePolicy.isLegacyUnscopedOwner("acct-a"))
        assertFalse(AccountScopePolicy.isLegacyUnscopedOwner(AccountScopePolicy.GUEST_OWNER_ACCOUNT_ID))

        assertFalse(AccountScopePolicy.isAuthenticatedOwner(""))
        assertFalse(AccountScopePolicy.isAuthenticatedOwner(null))
        assertFalse(AccountScopePolicy.isAuthenticatedOwner(AccountScopePolicy.GUEST_OWNER_ACCOUNT_ID))
        assertTrue(AccountScopePolicy.isAuthenticatedOwner("acct-a"))

        // Guest room chat uses dedicated scope, never legacy ""
        val guestRoomOwner = AccountScopePolicy.resolveRoomOwnerScope(null)
        assertEquals(AccountScopePolicy.GUEST_OWNER_ACCOUNT_ID, guestRoomOwner)
        assertNotEquals(AccountScopePolicy.LEGACY_OWNER_ACCOUNT_ID, guestRoomOwner)
        assertEquals("acct-a", AccountScopePolicy.resolveRoomOwnerScope(" acct-a "))

        val guestRoomConv = AccountScopePolicy.scopedRoomConversationId(guestRoomOwner, "room-42")
        val acctRoomConv = AccountScopePolicy.scopedRoomConversationId("acct-a", "room-42")
        assertNotEquals(guestRoomConv, acctRoomConv)
        assertNotEquals("room:room-42", guestRoomConv)
        assertEquals("room", AccountScopePolicy.parseConversationKind(guestRoomConv))
        assertEquals("room", AccountScopePolicy.parseConversationKind("room:legacy"))
        assertEquals("dm", AccountScopePolicy.parseConversationKind("acct:acct-a:dm:peer-1"))
    }

    @Test
    fun extractPeerUserIdHandlesScopedAndLegacyIdsSafely() {
        assertEquals("peer-1", AccountScopePolicy.extractPeerUserIdFromConversationId("acct:acct-a:dm:peer-1"))
        assertEquals("peer-2", AccountScopePolicy.extractPeerUserIdFromConversationId("dm:peer-2"))
        assertNull(AccountScopePolicy.extractPeerUserIdFromConversationId("acct:acct-a:room:r1"))
        assertNull(AccountScopePolicy.extractPeerUserIdFromConversationId("room:r1"))
        assertNull(AccountScopePolicy.extractPeerUserIdFromConversationId("acct:acct-a:dm:"))
        assertNull(AccountScopePolicy.extractPeerUserIdFromConversationId("   "))
    }

    @Test
    fun shouldResetAccountSessionDetectsSignInSignOutAndSwitch() {
        assertFalse(AccountScopePolicy.shouldResetAccountSession(null, null))
        assertFalse(AccountScopePolicy.shouldResetAccountSession("acct-a", " acct-a "))
        assertTrue(AccountScopePolicy.shouldResetAccountSession(null, "acct-a"))
        assertTrue(AccountScopePolicy.shouldResetAccountSession("acct-a", null))
        assertTrue(AccountScopePolicy.shouldResetAccountSession("acct-a", "acct-b"))
    }

    @Test
    fun simulatedAccountStorePreservesLegacyRowsAndIsolatesSwitchAndLogout() {
        data class FakeRow(val owner: String, val convId: String, val protocolId: String, val rowId: String, val text: String)

        val rows = mutableListOf(
            // Pre-v4 legacy row with owner ""
            FakeRow(
                owner = AccountScopePolicy.LEGACY_OWNER_ACCOUNT_ID,
                convId = "dm:peer-legacy",
                protocolId = "legacy-msg-1",
                rowId = "legacy-msg-1",
                text = "old message before v4"
            )
        )

        fun save(owner: String, peerId: String, protocolId: String, text: String) {
            val convId = AccountScopePolicy.scopedConversationId(owner, peerId)
            val rowId = AccountScopePolicy.scopedMessageRowId(owner, protocolId)
            if (rows.none { it.rowId == rowId }) {
                rows.add(FakeRow(owner, convId, protocolId, rowId, text))
            }
        }

        fun readForAccount(owner: String?): List<FakeRow> {
            val clean = AccountScopePolicy.normalizeAccountId(owner)
            if (clean.isEmpty()) return emptyList()
            return rows.filter { it.owner == clean }
        }

        fun countLegacy(): Int = rows.count { AccountScopePolicy.isLegacyUnscopedOwner(it.owner) }

        // Same protocol ID saved by Account A and Account B (e.g. DM between them on same device)
        save("acct-a", "acct-b", "shared-id-1", "Hi from A")
        save("acct-b", "acct-a", "shared-id-1", "Hi from A")
        save("acct-a", "peer-x", "a-only-1", "Secret for A")

        // Guest sees nothing (no leak, no legacy auto-assignment)
        assertTrue(readForAccount(null).isEmpty())
        assertEquals(1, countLegacy())

        // Account A sees only A's messages
        val aRows = readForAccount("acct-a")
        assertEquals(2, aRows.size)
        assertTrue(aRows.all { it.owner == "acct-a" })
        assertTrue(aRows.any { it.protocolId == "shared-id-1" && it.text == "Hi from A" })
        assertTrue(aRows.any { it.protocolId == "a-only-1" })

        // Account B sees only B's message with the exact same protocol ID
        val bRows = readForAccount("acct-b")
        assertEquals(1, bRows.size)
        assertEquals("shared-id-1", bRows.single().protocolId)
        assertEquals("acct-b", bRows.single().owner)

        // Logout clears visible state; signing back into A restores A intact; legacy row untouched
        assertTrue(readForAccount("").isEmpty())
        assertEquals(2, readForAccount("acct-a").size)
        assertEquals(1, countLegacy())
        assertEquals("legacy-msg-1", rows.first().protocolId)
        assertEquals("", rows.first().owner)
    }

    @Test
    fun `v3 to v4 migration alters conversations and messages before creating owner indexes`() {
        val v3ConvCols = setOf(
            "id", "kind", "peer_user_id", "title", "handle", "avatar",
            "last_message_text", "last_message_at", "unread_count", "updated_at"
        )
        val v3MsgCols = setOf(
            "id", "conversation_id", "sender_id", "sender_name", "text", "sent_at",
            "is_system", "delivery", "media_id", "media_kind", "media_mime", "media_path",
            "media_name", "media_size", "media_width", "media_height", "media_duration_ms",
            "media_thumb", "media_status", "media_relay_path", "media_relay_key",
            "media_relay_iv", "reply_to_id", "reply_to_sender", "reply_to_text", "reactions_json"
        )
        val stmts = app.screenlink.android.data.LocalMessageDatabase.buildMigrationStatements(
            existingConversationColumns = v3ConvCols,
            existingMessageColumns = v3MsgCols
        )
        val alterConvIdx = stmts.indexOfFirst { it.startsWith("ALTER TABLE conversations ADD COLUMN owner_account_id") }
        val alterMsgOwnerIdx = stmts.indexOfFirst { it.startsWith("ALTER TABLE messages ADD COLUMN owner_account_id") }
        val alterMsgProtoIdx = stmts.indexOfFirst { it.startsWith("ALTER TABLE messages ADD COLUMN protocol_id") }
        val firstIndexIdx = stmts.indexOfFirst { it.startsWith("CREATE INDEX") }

        assertTrue("Expected ALTER TABLE conversations owner_account_id", alterConvIdx >= 0)
        assertTrue("Expected ALTER TABLE messages owner_account_id", alterMsgOwnerIdx >= 0)
        assertTrue("Expected ALTER TABLE messages protocol_id", alterMsgProtoIdx >= 0)
        assertTrue("Expected CREATE INDEX statements", firstIndexIdx >= 0)
        assertTrue("ALTER conversations must run before CREATE INDEX", alterConvIdx < firstIndexIdx)
        assertTrue("ALTER messages owner_account_id must run before CREATE INDEX", alterMsgOwnerIdx < firstIndexIdx)
        assertTrue("ALTER messages protocol_id must run before CREATE INDEX", alterMsgProtoIdx < firstIndexIdx)
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected IllegalArgumentException", threw)
    }
}
