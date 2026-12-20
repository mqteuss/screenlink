package app.screenlink.android.data

object AccountScopePolicy {
    /**
     * Reserved owner marker for pre-v4 legacy rows whose owning account is unknown.
     * Legacy rows MUST NOT be automatically assigned to any account and MUST NOT be deleted.
     */
    const val LEGACY_OWNER_ACCOUNT_ID = ""

    /**
     * Dedicated scope for room chats created while signed out (guest mode), keeping them
     * strictly isolated from both legacy unscoped rows ("") and authenticated accounts.
     */
    const val GUEST_OWNER_ACCOUNT_ID = "__guest__"

    fun normalizeAccountId(accountId: String?): String = accountId?.trim().orEmpty()

    fun isLegacyUnscopedOwner(ownerAccountId: String?): Boolean =
        normalizeAccountId(ownerAccountId) == LEGACY_OWNER_ACCOUNT_ID

    fun isAuthenticatedOwner(ownerAccountId: String?): Boolean {
        val clean = normalizeAccountId(ownerAccountId)
        return clean.isNotEmpty() && clean != GUEST_OWNER_ACCOUNT_ID
    }

    fun scopedConversationId(accountId: String, peerUserId: String): String {
        val acct = accountId.trim()
        val peer = peerUserId.trim()
        require(acct.isNotEmpty()) { "accountId must not be blank for scoped DM conversation" }
        require(peer.isNotEmpty()) { "peerUserId must not be blank for scoped DM conversation" }
        return "acct:$acct:dm:$peer"
    }

    fun scopedRoomConversationId(ownerAccountId: String, roomId: String): String {
        val acct = ownerAccountId.trim()
        val room = roomId.trim()
        require(acct.isNotEmpty()) { "ownerAccountId must not be blank for scoped room conversation" }
        require(room.isNotEmpty()) { "roomId must not be blank for scoped room conversation" }
        return "acct:$acct:room:$room"
    }

    fun scopedMessageRowId(ownerAccountId: String, messageId: String): String {
        val acct = ownerAccountId.trim()
        val msg = messageId.trim()
        require(acct.isNotEmpty()) { "ownerAccountId must not be blank for scoped message row" }
        require(msg.isNotEmpty()) { "messageId must not be blank for scoped message row" }
        return "acct:$acct:msg:$msg"
    }

    fun extractPeerUserIdFromConversationId(conversationId: String): String? {
        val raw = conversationId.trim()
        if (raw.isEmpty()) return null
        val dmMarker = ":dm:"
        if (raw.startsWith("acct:")) {
            val idx = raw.indexOf(dmMarker)
            if (idx > 0) {
                return raw.substring(idx + dmMarker.length).takeIf { it.isNotBlank() }
            }
            return null
        }
        if (raw.startsWith("dm:")) {
            return raw.removePrefix("dm:").takeIf { it.isNotBlank() }
        }
        return null
    }

    fun parseConversationKind(conversationId: String): String {
        val raw = conversationId.trim()
        return if (raw.startsWith("room:") || raw.contains(":room:")) "room" else "dm"
    }

    fun shouldResetAccountSession(previousAccountId: String?, nextAccountId: String?): Boolean {
        return normalizeAccountId(previousAccountId) != normalizeAccountId(nextAccountId)
    }

    fun resolveRoomOwnerScope(authenticatedUserId: String?): String {
        val clean = normalizeAccountId(authenticatedUserId)
        return clean.ifEmpty { GUEST_OWNER_ACCOUNT_ID }
    }
}
