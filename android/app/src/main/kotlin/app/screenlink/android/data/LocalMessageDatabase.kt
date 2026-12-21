package app.screenlink.android.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.ConversationStorageSummary
import app.screenlink.android.model.FriendEntry
import app.screenlink.android.model.LocalConversation
import app.screenlink.android.model.LocalStorageStats
import app.screenlink.android.model.MediaAttachment
import app.screenlink.android.model.MediaKind
import app.screenlink.android.model.MediaStatus
import app.screenlink.android.model.ReplyPreview
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File

data class ConversationMeta(
    val kind: String,
    val peerUserId: String? = null,
    val title: String,
    val handle: String = "",
    val avatar: String = "orbit"
)

data class StoredRoomChat(val messages: List<ChatMessage>, val locallyAuthoredIds: Set<String>)

class LocalMessageDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    private val dbFile: File = context.applicationContext.getDatabasePath(DB_NAME)
    private val mediaDir: File = File(context.applicationContext.filesDir, MEDIA_DIR_NAME).apply {
        if (!exists()) mkdirs()
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        // No version change: existing v4 installs and older APKs ignore the sidecar.
        if (!db.isReadOnly) {
            db.execSQL(CREATE_ROOM_CHAT_AUTHORSHIP_SQL)
            db.execSQL(CREATE_ROOM_CHAT_AUTHORSHIP_DELETE_TRIGGER_SQL)
        }
    }

    private fun createTables(db: SQLiteDatabase) {
        db.execSQL(CREATE_CONVERSATIONS_TABLE_SQL)
        db.execSQL(CREATE_MESSAGES_TABLE_SQL)
    }

    override fun onCreate(db: SQLiteDatabase) {
        createTables(db)
        createIndexes(db)
    }

    private fun createIndexes(db: SQLiteDatabase) {
        for (sql in INDEX_STATEMENTS) {
            db.execSQL(sql)
        }
    }

    private fun readTableColumns(db: SQLiteDatabase, table: String): Set<String> {
        val columns = HashSet<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                    columns.add(cursor.getString(nameIdx))
                }
            }
        }
        return columns
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Ensure tables exist WITHOUT creating v4 indexes yet — existing v1/v2/v3 tables
        // do not have owner_account_id / protocol_id until ALTER TABLE runs below.
        createTables(db)
        val existingConvColumns = readTableColumns(db, "conversations")
        val existingColumns = readTableColumns(db, "messages")
        // Additive migration only: legacy rows keep owner_account_id = '' intact and untouched.
        for (sql in buildMigrationStatements(existingConvColumns, existingColumns)) {
            db.execSQL(sql)
        }
    }

    fun countLegacyUnscopedConversations(): Int {
        return readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM conversations WHERE owner_account_id = ?",
            arrayOf(AccountScopePolicy.LEGACY_OWNER_ACCOUNT_ID)
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun countLegacyUnscopedMessages(): Int {
        return readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM messages WHERE owner_account_id = ?",
            arrayOf(AccountScopePolicy.LEGACY_OWNER_ACCOUNT_ID)
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun listConversations(ownerAccountId: String): List<LocalConversation> {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty()) return emptyList()
        val db = readableDatabase
        val result = mutableListOf<LocalConversation>()
        db.rawQuery(
            """
            SELECT id, kind, peer_user_id, title, handle, avatar,
                   last_message_text, last_message_at, unread_count, updated_at
            FROM conversations
            WHERE owner_account_id = ?
            ORDER BY last_message_at DESC, updated_at DESC
            """.trimIndent(),
            arrayOf(owner)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    LocalConversation(
                        id = cursor.getString(0),
                        kind = cursor.getString(1),
                        peerUserId = if (cursor.isNull(2)) null else cursor.getString(2),
                        title = cursor.getString(3),
                        handle = cursor.getString(4),
                        avatar = cursor.getString(5),
                        lastMessageText = cursor.getString(6),
                        lastMessageAt = cursor.getLong(7),
                        unreadCount = cursor.getInt(8),
                        updatedAt = cursor.getLong(9)
                    )
                )
            }
        }
        return result
    }

    fun upsertConversation(
        ownerAccountId: String,
        id: String,
        kind: String,
        peerUserId: String?,
        title: String,
        handle: String,
        avatar: String,
        forceAvatar: Boolean = false
    ) {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || id.isBlank()) return
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            upsertConversationInternal(
                db = db,
                ownerAccountId = owner,
                id = id,
                meta = ConversationMeta(
                    kind = kind,
                    peerUserId = peerUserId,
                    title = title,
                    handle = handle,
                    avatar = avatar
                ),
                now = now,
                forceAvatar = forceAvatar
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }


    /** Presence polling is not conversation activity. Refresh only changed friend metadata. */
    fun syncFriendConversationMetadata(ownerAccountId: String, friends: List<FriendEntry>) {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (!AccountScopePolicy.isAuthenticatedOwner(owner) || friends.isEmpty()) return
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            for (friend in friends) {
                val profile = friend.profile
                if (profile.id.isBlank()) continue
                upsertConversationInternal(
                    db = db,
                    ownerAccountId = owner,
                    id = AccountScopePolicy.scopedConversationId(owner, profile.id),
                    meta = ConversationMeta(
                        kind = "dm",
                        peerUserId = profile.id,
                        title = profile.displayName,
                        handle = profile.username,
                        avatar = profile.avatar
                    ),
                    now = now,
                    skipUnchangedMetadata = true
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun updateConversationAvatar(ownerAccountId: String, conversationId: String, avatar: String) {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank()) return
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val safeAvatar = avatar.trim().ifBlank { "orbit" }
        db.beginTransaction()
        try {
            ensureConversationExists(db, owner, conversationId, now)
            val values = ContentValues().apply {
                put("avatar", safeAvatar)
                put("updated_at", now)
            }
            db.update("conversations", values, "id = ? AND owner_account_id = ?", arrayOf(conversationId, owner))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getMessages(ownerAccountId: String, conversationId: String, limit: Int = 200): List<ChatMessage> {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank()) return emptyList()
        val safeLimit = limit.coerceIn(1, 1000)
        val db = readableDatabase
        val result = mutableListOf<ChatMessage>()
        db.rawQuery(
            """
            SELECT $MESSAGE_SELECT_COLUMNS
            FROM (
                SELECT $MESSAGE_SELECT_COLUMNS
                FROM messages
                WHERE owner_account_id = ? AND conversation_id = ?
                ORDER BY sent_at DESC, id DESC
                LIMIT ?
            )
            ORDER BY sent_at ASC, id ASC
            """.trimIndent(),
            arrayOf(owner, conversationId, safeLimit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(parseMessageCursor(cursor))
            }
        }
        return result
    }


    /** Scope and authorship are local only: neither a peer's name nor wire fields are proof. */
    fun getRoomChatHistory(ownerAccountId: String, roomId: String, limit: Int = 200): StoredRoomChat {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || roomId.isBlank()) return StoredRoomChat(emptyList(), emptySet())
        val conversationId = AccountScopePolicy.scopedRoomConversationId(owner, roomId)
        val db = readableDatabase
        val originColumn = if (!db.isReadOnly || hasRoomAuthorshipTable(db)) {
            """
            (SELECT a.authored_locally FROM room_chat_authorship a
             WHERE a.storage_row_id = m.id AND a.owner_account_id = m.owner_account_id
                 AND a.conversation_id = m.conversation_id)
            """.trimIndent()
        } else {
            // A pre-provenance database opened read-only can still show its old history.
            "NULL"
        }
        val messages = ArrayList<ChatMessage>()
        val authors = LinkedHashSet<String>()
        db.rawQuery(
            """
            SELECT $MESSAGE_SELECT_COLUMNS, $originColumn AS local_origin
            FROM (
                SELECT $MESSAGE_SELECT_COLUMNS, owner_account_id, conversation_id
                FROM messages
                WHERE owner_account_id = ? AND conversation_id = ?
                ORDER BY sent_at DESC, id DESC
                LIMIT ?
            ) m
            ORDER BY sent_at ASC, id ASC
            """.trimIndent(),
            arrayOf(owner, conversationId, limit.coerceIn(1, 1000).toString())
        ).use { cursor ->
            val provenanceIdx = cursor.getColumnIndexOrThrow("local_origin")
            while (cursor.moveToNext()) {
                val message = parseMessageCursor(cursor)
                // Only local room outbound writes assigned delivery in older builds. Unknown
                // legacy solo rows stay unclassified. An explicit inbound marker wins.
                val authoredHere = if (cursor.isNull(provenanceIdx)) message.delivery != null
                    else cursor.getInt(provenanceIdx) == 1
                if (!message.system && authoredHere) authors += message.id
                messages += message
            }
        }
        return StoredRoomChat(messages, authors)
    }

    private fun hasRoomAuthorshipTable(db: SQLiteDatabase): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'room_chat_authorship'", null)
            .use { it.moveToFirst() }

    fun getMessagesPage(
        ownerAccountId: String,
        conversationId: String,
        limit: Int = MessageHistoryPaginator.DEFAULT_PAGE_SIZE,
        beforeCursor: MessagePageCursor? = null
    ): MessagePageResult {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank()) {
            return MessagePageResult(messages = emptyList(), hasMore = false, nextCursor = null)
        }
        val safeLimit = limit.coerceIn(1, 1000)
        val fetchLimit = safeLimit + 1
        val whereClause = if (beforeCursor != null) {
            "owner_account_id = ? AND conversation_id = ? AND (sent_at < ? OR (sent_at = ? AND id < ?))"
        } else {
            "owner_account_id = ? AND conversation_id = ?"
        }
        val args = if (beforeCursor != null) {
            arrayOf(
                owner,
                conversationId,
                beforeCursor.sentAt.toString(),
                beforeCursor.sentAt.toString(),
                beforeCursor.rowId,
                fetchLimit.toString()
            )
        } else {
            arrayOf(owner, conversationId, fetchLimit.toString())
        }
        val rowsDesc = ArrayList<Pair<String, ChatMessage>>(fetchLimit)
        readableDatabase.rawQuery(
            """
            SELECT $MESSAGE_SELECT_COLUMNS
            FROM messages
            WHERE $whereClause
            ORDER BY sent_at DESC, id DESC
            LIMIT ?
            """.trimIndent(),
            args
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rowsDesc.add(parseMessageRow(cursor))
            }
        }
        val hasMore = rowsDesc.size > safeLimit
        val pageDesc = if (hasMore) rowsDesc.subList(0, safeLimit) else rowsDesc
        val nextCursor = if (hasMore && pageDesc.isNotEmpty()) {
            val (storageId, oldestMsg) = pageDesc.last()
            MessagePageCursor(sentAt = oldestMsg.sentAt, rowId = storageId)
        } else {
            null
        }
        val messagesAsc = ArrayList<ChatMessage>(pageDesc.size)
        for (i in pageDesc.indices.reversed()) {
            messagesAsc.add(pageDesc[i].second)
        }
        return MessagePageResult(
            messages = messagesAsc,
            hasMore = hasMore,
            nextCursor = nextCursor
        )
    }

    fun searchMessages(
        ownerAccountId: String,
        conversationId: String,
        query: String,
        limit: Int = MessageHistoryPaginator.DEFAULT_SEARCH_PAGE_SIZE,
        beforeCursor: MessagePageCursor? = null
    ): MessageSearchResult {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        val normalizedQuery = query.trim().lowercase(java.util.Locale.ROOT)
        if (owner.isEmpty() || conversationId.isBlank() || normalizedQuery.isEmpty()) {
            return MessageSearchResult(messages = emptyList(), totalMatches = 0, hasMore = false, nextCursor = null)
        }
        val safeLimit = limit.coerceIn(1, 500)
        val db = readableDatabase

        // Single-pass scan over lightweight columns ordered by the composite cursor index
        // so Unicode case-insensitive matching (e.g. á/Á, ç/Ç) and totalMatches are 100% exact.
        var totalMatches = 0
        var hasMore = false
        val pageRowIds = ArrayList<String>(safeLimit)
        var lastPageCursor: MessagePageCursor? = null

        db.rawQuery(
            """
            SELECT id, sent_at, text, media_name
            FROM messages
            WHERE owner_account_id = ? AND conversation_id = ? AND is_system = 0
            ORDER BY sent_at DESC, id DESC
            """.trimIndent(),
            arrayOf(owner, conversationId)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val rowId = cursor.getString(0)
                val sentAt = cursor.getLong(1)
                val text = if (cursor.isNull(2)) "" else cursor.getString(2)
                val mediaName = if (cursor.isNull(3)) null else cursor.getString(3)
                if (!MessageHistoryPaginator.matchesQuery(text, mediaName, normalizedQuery)) {
                    continue
                }
                totalMatches += 1
                if (beforeCursor != null && !MessageHistoryPaginator.isStrictlyBefore(sentAt, rowId, beforeCursor)) {
                    continue
                }
                if (pageRowIds.size < safeLimit) {
                    pageRowIds.add(rowId)
                    lastPageCursor = MessagePageCursor(sentAt = sentAt, rowId = rowId)
                } else {
                    hasMore = true
                }
            }
        }

        if (pageRowIds.isEmpty()) {
            return MessageSearchResult(messages = emptyList(), totalMatches = totalMatches, hasMore = false, nextCursor = null)
        }

        val placeholders = pageRowIds.joinToString(",") { "?" }
        val fetchArgs = Array(pageRowIds.size + 2) { idx ->
            when (idx) {
                0 -> owner
                1 -> conversationId
                else -> pageRowIds[idx - 2]
            }
        }
        val fetchedByRowId = HashMap<String, ChatMessage>(pageRowIds.size * 2)
        db.rawQuery(
            """
            SELECT $MESSAGE_SELECT_COLUMNS
            FROM messages
            WHERE owner_account_id = ? AND conversation_id = ? AND id IN ($placeholders)
            """.trimIndent(),
            fetchArgs
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val (storageId, msg) = parseMessageRow(cursor)
                fetchedByRowId[storageId] = msg
            }
        }

        val orderedResults = ArrayList<ChatMessage>(pageRowIds.size)
        for (rowId in pageRowIds) {
            fetchedByRowId[rowId]?.let { orderedResults.add(it) }
        }
        return MessageSearchResult(
            messages = orderedResults,
            totalMatches = totalMatches,
            hasMore = hasMore,
            nextCursor = if (hasMore) lastPageCursor else null
        )
    }

    fun getMessagesAround(
        ownerAccountId: String,
        conversationId: String,
        targetMessageId: String,
        beforeLimit: Int = MessageHistoryPaginator.DEFAULT_AROUND_BEFORE,
        afterLimit: Int = MessageHistoryPaginator.DEFAULT_AROUND_AFTER
    ): MessageAroundResult {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank() || targetMessageId.isBlank()) {
            return MessageAroundResult(false, emptyList(), false, null, false, null)
        }
        val safeBefore = beforeLimit.coerceIn(0, 500)
        val safeAfter = afterLimit.coerceIn(0, 500)
        val db = readableDatabase

        val targetPair = db.rawQuery(
            """
            SELECT $MESSAGE_SELECT_COLUMNS
            FROM messages
            WHERE owner_account_id = ? AND conversation_id = ? AND (protocol_id = ? OR id = ?)
            LIMIT 1
            """.trimIndent(),
            arrayOf(owner, conversationId, targetMessageId, targetMessageId)
        ).use { cursor ->
            if (cursor.moveToFirst()) parseMessageRow(cursor) else null
        } ?: return MessageAroundResult(false, emptyList(), false, null, false, null)

        val (targetRowId, targetMsg) = targetPair
        val targetSentAt = targetMsg.sentAt
        val targetCursor = MessagePageCursor(sentAt = targetSentAt, rowId = targetRowId)

        val olderRaw = ArrayList<Pair<String, ChatMessage>>(safeBefore + 1)
        db.rawQuery(
            """
            SELECT $MESSAGE_SELECT_COLUMNS
            FROM messages
            WHERE owner_account_id = ? AND conversation_id = ?
              AND (sent_at < ? OR (sent_at = ? AND id < ?))
            ORDER BY sent_at DESC, id DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(
                owner,
                conversationId,
                targetSentAt.toString(),
                targetSentAt.toString(),
                targetRowId,
                (safeBefore + 1).toString()
            )
        ).use { cursor ->
            while (cursor.moveToNext()) {
                olderRaw.add(parseMessageRow(cursor))
            }
        }
        val hasOlder = olderRaw.size > safeBefore
        val olderDesc = if (hasOlder) olderRaw.subList(0, safeBefore) else olderRaw
        val olderCursor = if (hasOlder) {
            olderDesc.lastOrNull()?.let { (id, msg) -> MessagePageCursor(sentAt = msg.sentAt, rowId = id) } ?: targetCursor
        } else {
            null
        }

        val newerRaw = ArrayList<Pair<String, ChatMessage>>(safeAfter + 1)
        db.rawQuery(
            """
            SELECT $MESSAGE_SELECT_COLUMNS
            FROM messages
            WHERE owner_account_id = ? AND conversation_id = ?
              AND (sent_at > ? OR (sent_at = ? AND id > ?))
            ORDER BY sent_at ASC, id ASC
            LIMIT ?
            """.trimIndent(),
            arrayOf(
                owner,
                conversationId,
                targetSentAt.toString(),
                targetSentAt.toString(),
                targetRowId,
                (safeAfter + 1).toString()
            )
        ).use { cursor ->
            while (cursor.moveToNext()) {
                newerRaw.add(parseMessageRow(cursor))
            }
        }
        val hasNewer = newerRaw.size > safeAfter
        val newerAsc = if (hasNewer) newerRaw.subList(0, safeAfter) else newerRaw
        val newerCursor = if (hasNewer) {
            newerAsc.lastOrNull()?.let { (id, msg) -> MessagePageCursor(sentAt = msg.sentAt, rowId = id) } ?: targetCursor
        } else {
            null
        }

        val combined = ArrayList<ChatMessage>(olderDesc.size + 1 + newerAsc.size)
        for (i in olderDesc.indices.reversed()) {
            combined.add(olderDesc[i].second)
        }
        combined.add(targetMsg)
        for (pair in newerAsc) {
            combined.add(pair.second)
        }

        return MessageAroundResult(
            found = true,
            messages = combined,
            hasOlder = hasOlder,
            olderCursor = olderCursor,
            hasNewer = hasNewer,
            newerCursor = newerCursor
        )
    }

    private fun parseMessageRow(cursor: Cursor): Pair<String, ChatMessage> {
        val storageId = cursor.getString(0)
        return storageId to parseMessageCursor(cursor)
    }

    fun getMessageById(ownerAccountId: String, messageId: String): ChatMessage? {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || messageId.isBlank()) return null
        val rowIdKey = AccountScopePolicy.scopedMessageRowId(owner, messageId)
        return readableDatabase.rawQuery(
            """
            SELECT $MESSAGE_SELECT_COLUMNS
            FROM messages
            WHERE owner_account_id = ? AND (id = ? OR protocol_id = ?)
            LIMIT 1
            """.trimIndent(),
            arrayOf(owner, rowIdKey, messageId)
        ).use { cursor ->
            if (cursor.moveToFirst()) parseMessageCursor(cursor) else null
        }
    }

    private fun parseMessageCursor(cursor: Cursor): ChatMessage {
        val deliveryRaw = if (cursor.isNull(6)) null else cursor.getString(6)
        val delivery = deliveryRaw?.let { raw ->
            runCatching { ChatDelivery.valueOf(raw) }.getOrNull()
        }
        val mediaId = if (cursor.isNull(7)) null else cursor.getString(7)
        val media = if (!mediaId.isNullOrBlank()) {
            val kindRaw = if (cursor.isNull(8)) "IMAGE" else cursor.getString(8)
            val kind = when {
                kindRaw.equals("VIDEO", ignoreCase = true) -> MediaKind.VIDEO
                kindRaw.equals("AUDIO", ignoreCase = true) -> MediaKind.AUDIO
                else -> MediaKind.IMAGE
            }
            val mime = if (cursor.isNull(9)) {
                when (kind) {
                    MediaKind.VIDEO -> "video/mp4"
                    MediaKind.AUDIO -> "audio/mp4"
                    MediaKind.IMAGE -> "image/jpeg"
                }
            } else {
                cursor.getString(9)
            }
            val localPath = if (cursor.isNull(10)) null else cursor.getString(10)
            val statusRaw = if (cursor.isNull(17)) null else cursor.getString(17)
            val status = statusRaw?.let { raw ->
                runCatching { MediaStatus.valueOf(raw) }.getOrNull()
            } ?: if (localPath != null) MediaStatus.READY else MediaStatus.MISSING
            MediaAttachment(
                id = mediaId,
                kind = kind,
                mime = mime,
                localPath = localPath,
                name = if (cursor.isNull(11)) "" else cursor.getString(11),
                size = if (cursor.isNull(12)) 0L else cursor.getLong(12),
                width = if (cursor.isNull(13)) 0 else cursor.getInt(13),
                height = if (cursor.isNull(14)) 0 else cursor.getInt(14),
                durationMs = if (cursor.isNull(15)) 0L else cursor.getLong(15),
                thumbBase64 = if (cursor.isNull(16)) null else cursor.getString(16),
                status = status,
                relayPath = if (cursor.isNull(22)) "" else cursor.getString(22),
                relayKeyB64 = if (cursor.isNull(23)) "" else cursor.getString(23),
                relayIvB64 = if (cursor.isNull(24)) "" else cursor.getString(24)
            )
        } else {
            null
        }
        val replyId = if (cursor.isNull(18)) null else cursor.getString(18)
        val replyTo = if (!replyId.isNullOrBlank()) {
            ReplyPreview(
                id = replyId,
                senderName = if (cursor.isNull(19)) "" else cursor.getString(19),
                text = if (cursor.isNull(20)) "" else cursor.getString(20)
            )
        } else {
            null
        }
        val reactionsRaw = if (cursor.isNull(21)) null else cursor.getString(21)
        val reactions = parseReactionsJson(reactionsRaw)
        val protocolId = if (cursor.columnCount > 25 && !cursor.isNull(25)) {
            cursor.getString(25).takeIf { it.isNotBlank() }
        } else {
            null
        }
        return ChatMessage(
            id = protocolId ?: cursor.getString(0),
            senderId = cursor.getString(1),
            senderName = cursor.getString(2),
            text = cursor.getString(3),
            sentAt = cursor.getLong(4),
            system = cursor.getInt(5) != 0,
            delivery = delivery,
            media = media,
            replyTo = replyTo,
            reactions = reactions
        )
    }

    fun saveMessage(
        ownerAccountId: String,
        conversationId: String,
        message: ChatMessage,
        incrementUnread: Boolean,
        conversationMeta: ConversationMeta? = null
    ): Boolean = saveMessageInternal(ownerAccountId, conversationId, message, incrementUnread, conversationMeta)

    /** Room-only sidecar is kept in the same transaction as the persisted message. */
    fun saveRoomChatMessage(
        ownerAccountId: String,
        roomId: String,
        message: ChatMessage,
        authoredLocally: Boolean,
        conversationMeta: ConversationMeta
    ): Boolean {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || roomId.isBlank() || message.system) return false
        require(conversationMeta.kind == "room")
        return saveMessageInternal(
            owner, AccountScopePolicy.scopedRoomConversationId(owner, roomId),
            message, false, conversationMeta, roomAuthoredLocally = authoredLocally
        )
    }

    private fun saveMessageInternal(
        ownerAccountId: String,
        conversationId: String,
        message: ChatMessage,
        incrementUnread: Boolean,
        conversationMeta: ConversationMeta?,
        roomAuthoredLocally: Boolean? = null
    ): Boolean {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank() || message.id.isBlank()) return false
        val rowIdKey = AccountScopePolicy.scopedMessageRowId(owner, message.id)
        val db = writableDatabase
        val now = System.currentTimeMillis()
        var inserted = false
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("id", rowIdKey)
                put("owner_account_id", owner)
                put("protocol_id", message.id)
                put("conversation_id", conversationId)
                put("sender_id", message.senderId)
                put("sender_name", message.senderName)
                put("text", message.text)
                put("sent_at", message.sentAt)
                put("is_system", if (message.system) 1 else 0)
                if (message.delivery != null) put("delivery", message.delivery.name) else putNull("delivery")
                val media = message.media
                if (media != null) {
                    put("media_id", media.id)
                    put("media_kind", media.kind.name)
                    put("media_mime", media.mime)
                    if (media.localPath != null) put("media_path", media.localPath) else putNull("media_path")
                    put("media_name", media.name)
                    put("media_size", media.size)
                    put("media_width", media.width)
                    put("media_height", media.height)
                    put("media_duration_ms", media.durationMs)
                    if (media.thumbBase64 != null) put("media_thumb", media.thumbBase64) else putNull("media_thumb")
                    put("media_status", media.status.name)
                    if (media.relayPath.isNotBlank()) put("media_relay_path", media.relayPath) else putNull("media_relay_path")
                    if (media.relayKeyB64.isNotBlank()) put("media_relay_key", media.relayKeyB64) else putNull("media_relay_key")
                    if (media.relayIvB64.isNotBlank()) put("media_relay_iv", media.relayIvB64) else putNull("media_relay_iv")
                }
                val reply = message.replyTo
                if (reply != null) {
                    put("reply_to_id", reply.id)
                    put("reply_to_sender", reply.senderName)
                    put("reply_to_text", reply.text)
                }
                if (message.reactions.isNotEmpty()) {
                    put("reactions_json", serializeReactionsJson(message.reactions))
                }
            }
            val rowId = db.insertWithOnConflict("messages", null, values, SQLiteDatabase.CONFLICT_IGNORE)
            inserted = rowId != -1L
            if (inserted && roomAuthoredLocally != null) {
                val origin = ContentValues().apply {
                    put("storage_row_id", rowIdKey)
                    put("owner_account_id", owner)
                    put("conversation_id", conversationId)
                    put("authored_locally", if (roomAuthoredLocally) 1 else 0)
                }
                db.insertOrThrow("room_chat_authorship", null, origin)
            }

            if (conversationMeta != null) {
                upsertConversationInternal(db, owner, conversationId, conversationMeta, now)
            } else {
                ensureConversationExists(db, owner, conversationId, now)
            }

            if (inserted) {
                val unreadDelta = if (incrementUnread && !message.system) 1 else 0
                if (!message.system) {
                    val preview = computeMessagePreview(message.text, message.media)
                    db.execSQL(
                        """
                        UPDATE conversations
                        SET last_message_text = CASE WHEN ? >= last_message_at THEN ? ELSE last_message_text END,
                            last_message_at = CASE WHEN ? >= last_message_at THEN ? ELSE last_message_at END,
                            unread_count = MIN(999, unread_count + ?),
                            updated_at = ?
                        WHERE id = ? AND owner_account_id = ?
                        """.trimIndent(),
                        arrayOf<Any>(
                            message.sentAt,
                            preview,
                            message.sentAt,
                            message.sentAt,
                            unreadDelta,
                            now,
                            conversationId,
                            owner
                        )
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return inserted
    }

    fun saveMediaBytes(mediaId: String, bytes: ByteArray, mime: String): File {
        if (!mediaDir.exists()) mediaDir.mkdirs()
        val safeId = mediaId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80).ifBlank { "media_${System.currentTimeMillis()}" }
        val ext = extensionForMime(mime)
        val target = File(mediaDir, "$safeId.$ext")
        val baseCanonical = mediaDir.canonicalPath + File.separator
        val targetCanonical = target.canonicalPath
        require(targetCanonical.startsWith(baseCanonical)) { "Invalid media path" }

        val temp = File(mediaDir, "$safeId.$ext.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(target)) {
            target.writeBytes(bytes)
            temp.delete()
        }
        return target
    }

    fun getMediaFile(localPath: String?): File? {
        if (localPath.isNullOrBlank()) return null
        return runCatching {
            val file = File(localPath)
            val baseCanonical = mediaDir.canonicalPath + File.separator
            if (file.canonicalPath.startsWith(baseCanonical) && file.isFile) file else null
        }.getOrNull()
    }

    fun findLocalMediaFileByMediaId(ownerAccountId: String, mediaId: String): File? {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || mediaId.isBlank()) return null
        val path = readableDatabase.rawQuery(
            "SELECT media_path FROM messages WHERE owner_account_id = ? AND media_id = ? AND media_path IS NOT NULL LIMIT 1",
            arrayOf(owner, mediaId)
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }
        return getMediaFile(path)
    }

    fun updateMessageMedia(ownerAccountId: String, messageId: String, localPath: String, status: MediaStatus, size: Long? = null) {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || messageId.isBlank()) return
        val rowIdKey = AccountScopePolicy.scopedMessageRowId(owner, messageId)
        val db = writableDatabase
        val values = ContentValues().apply {
            put("media_path", localPath)
            put("media_status", status.name)
            if (size != null) put("media_size", size)
            if (status == MediaStatus.READY) {
                putNull("media_relay_path")
                putNull("media_relay_key")
                putNull("media_relay_iv")
            }
        }
        db.update("messages", values, MESSAGE_OWNER_LOOKUP_WHERE, arrayOf(owner, rowIdKey, messageId))
    }

    fun updateMessageMediaStatus(ownerAccountId: String, messageId: String, status: MediaStatus) {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || messageId.isBlank()) return
        val rowIdKey = AccountScopePolicy.scopedMessageRowId(owner, messageId)
        val db = writableDatabase
        val values = ContentValues().apply {
            put("media_status", status.name)
        }
        db.update("messages", values, MESSAGE_OWNER_LOOKUP_WHERE, arrayOf(owner, rowIdKey, messageId))
    }

    fun toggleReaction(ownerAccountId: String, messageId: String, emoji: String, userId: String): Map<String, List<String>> {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || messageId.isBlank() || emoji.isBlank() || userId.isBlank()) return emptyMap()
        val rowIdKey = AccountScopePolicy.scopedMessageRowId(owner, messageId)
        val db = writableDatabase
        var updated: Map<String, List<String>> = emptyMap()
        db.beginTransaction()
        try {
            val currentJson = db.rawQuery(
                "SELECT reactions_json FROM messages WHERE $MESSAGE_OWNER_LOOKUP_WHERE LIMIT 1",
                arrayOf(owner, rowIdKey, messageId)
            ).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
            }
            val map = parseReactionsJson(currentJson).mapValues { it.value.toMutableList() }.toMutableMap()
            val users = map[emoji] ?: mutableListOf()
            if (users.contains(userId)) {
                users.remove(userId)
            } else {
                users.add(userId)
            }
            if (users.isEmpty()) {
                map.remove(emoji)
            } else {
                map[emoji] = users
            }
            updated = map.mapValues { it.value.toList() }
            val values = ContentValues().apply {
                if (updated.isEmpty()) putNull("reactions_json")
                else put("reactions_json", serializeReactionsJson(updated))
            }
            db.update("messages", values, MESSAGE_OWNER_LOOKUP_WHERE, arrayOf(owner, rowIdKey, messageId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return updated
    }

    fun deleteMessage(ownerAccountId: String, messageId: String): String? {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || messageId.isBlank()) return null
        val rowIdKey = AccountScopePolicy.scopedMessageRowId(owner, messageId)
        val db = writableDatabase
        var convId: String? = null
        var mediaPath: String? = null
        db.beginTransaction()
        try {
            db.rawQuery(
                "SELECT conversation_id, media_path FROM messages WHERE $MESSAGE_OWNER_LOOKUP_WHERE LIMIT 1",
                arrayOf(owner, rowIdKey, messageId)
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    convId = if (cursor.isNull(0)) null else cursor.getString(0)
                    mediaPath = if (cursor.isNull(1)) null else cursor.getString(1)
                }
            }
            val deletedConvId = convId
            if (deletedConvId != null) {
                db.delete("messages", MESSAGE_OWNER_LOOKUP_WHERE, arrayOf(owner, rowIdKey, messageId))
                recomputeConversationPreview(db, owner, deletedConvId)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        deleteMediaFileIfUnreferenced(mediaPath)
        return convId
    }

    fun updateMessageDelivery(ownerAccountId: String, messageId: String, delivery: ChatDelivery) {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || messageId.isBlank()) return
        val rowIdKey = AccountScopePolicy.scopedMessageRowId(owner, messageId)
        val db = writableDatabase
        val values = ContentValues().apply { put("delivery", delivery.name) }
        val whereClause = when (delivery) {
            ChatDelivery.READ -> MESSAGE_OWNER_LOOKUP_WHERE
            ChatDelivery.DELIVERED -> "($MESSAGE_OWNER_LOOKUP_WHERE) AND COALESCE(delivery,'') != 'READ'"
            else -> "($MESSAGE_OWNER_LOOKUP_WHERE) AND COALESCE(delivery,'') NOT IN ('READ','DELIVERED')"
        }
        db.update("messages", values, whereClause, arrayOf(owner, rowIdKey, messageId))
    }

    fun applyReadReceipt(owner: String, conversationId: String, ids: List<String>) {
        if (ids.isEmpty() || ids.size > 64 || owner.isBlank()) return
        val placeholders = ids.joinToString(",") { "?" }
        writableDatabase.update("messages", ContentValues().apply { put("delivery", ChatDelivery.READ.name) },
            "owner_account_id = ? AND conversation_id = ? AND sender_id = ? AND COALESCE(protocol_id,id) IN ($placeholders)",
            arrayOf(owner, conversationId, owner, *ids.toTypedArray()))
    }

    fun markConversationRead(ownerAccountId: String, conversationId: String) {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank()) return
        val db = writableDatabase
        val values = ContentValues().apply { put("unread_count", 0) }
        db.update("conversations", values, "id = ? AND owner_account_id = ?", arrayOf(conversationId, owner))
    }

    /** Compare the displayed tail and unread counter atomically so a later arrival isn't cleared. */
    fun markConversationReadIfLatest(
        ownerAccountId: String,
        conversationId: String,
        visibleLatestId: String,
        expectedUnread: Int
    ): Boolean {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank() || visibleLatestId.isBlank() || expectedUnread <= 0) return false
        val values = ContentValues().apply { put("unread_count", 0) }
        return writableDatabase.update(
            "conversations",
            values,
            """
            owner_account_id = ? AND id = ? AND unread_count = ? AND
            (SELECT COALESCE(protocol_id, id) FROM messages
             WHERE owner_account_id = ? AND conversation_id = ? AND is_system = 0
             ORDER BY sent_at DESC, id DESC LIMIT 1) = ?
            """.trimIndent(),
            arrayOf(owner, conversationId, expectedUnread.toString(), owner, conversationId, visibleLatestId)
        ) > 0
    }

    fun clearConversation(ownerAccountId: String, conversationId: String) {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank()) return
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val mediaPaths = mutableListOf<String>()
        db.beginTransaction()
        try {
            db.rawQuery(
                "SELECT media_path FROM messages WHERE owner_account_id = ? AND conversation_id = ? AND media_path IS NOT NULL",
                arrayOf(owner, conversationId)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(0)) mediaPaths.add(cursor.getString(0))
                }
            }
            db.delete("messages", "owner_account_id = ? AND conversation_id = ?", arrayOf(owner, conversationId))
            val values = ContentValues().apply {
                put("last_message_text", "")
                put("last_message_at", 0L)
                put("unread_count", 0)
                put("updated_at", now)
            }
            db.update("conversations", values, "id = ? AND owner_account_id = ?", arrayOf(conversationId, owner))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        for (path in mediaPaths.distinct()) {
            deleteMediaFileIfUnreferenced(path)
        }
    }

    fun getStorageStats(ownerAccountId: String): LocalStorageStats {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        val db = readableDatabase
        val dbBytes = listOf(
            dbFile,
            File("${dbFile.absolutePath}-wal"),
            File("${dbFile.absolutePath}-shm")
        ).sumOf { f -> if (f.isFile) f.length() else 0L }

        if (owner.isEmpty()) {
            return LocalStorageStats(
                dbPath = dbFile.absolutePath,
                mediaDirPath = mediaDir.absolutePath,
                dbBytes = dbBytes,
                photoCount = 0,
                photoBytes = 0L,
                videoCount = 0,
                videoBytes = 0L,
                audioCount = 0,
                audioBytes = 0L,
                messageCount = 0,
                conversationCount = 0,
                conversations = emptyList()
            )
        }

        data class ConvRow(val id: String, val title: String, val handle: String, val avatar: String, val kind: String)
        val convMap = LinkedHashMap<String, ConvRow>()
        db.rawQuery(
            "SELECT id, title, handle, avatar, kind FROM conversations WHERE owner_account_id = ?",
            arrayOf(owner)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                convMap[id] = ConvRow(
                    id = id,
                    title = if (cursor.isNull(1)) "Conversa" else cursor.getString(1),
                    handle = if (cursor.isNull(2)) "" else cursor.getString(2),
                    avatar = if (cursor.isNull(3)) "orbit" else cursor.getString(3),
                    kind = if (cursor.isNull(4)) "dm" else cursor.getString(4)
                )
            }
        }

        val perConvMsgCount = HashMap<String, Int>()
        val perConvMediaCount = HashMap<String, Int>()
        val perConvMediaBytes = HashMap<String, Long>()
        val perConvSeenFiles = HashMap<String, MutableSet<String>>()
        val globalCountedFiles = HashSet<String>()

        var messageCount = 0
        var photoCount = 0
        var photoBytes = 0L
        var videoCount = 0
        var videoBytes = 0L
        var audioCount = 0
        var audioBytes = 0L

        db.rawQuery(
            "SELECT conversation_id, media_id, media_kind, media_path, media_size FROM messages WHERE owner_account_id = ?",
            arrayOf(owner)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                messageCount += 1
                val convId = cursor.getString(0)
                perConvMsgCount[convId] = (perConvMsgCount[convId] ?: 0) + 1

                val mediaId = if (cursor.isNull(1)) null else cursor.getString(1)
                if (!mediaId.isNullOrBlank()) {
                    val kindRaw = if (cursor.isNull(2)) "IMAGE" else cursor.getString(2)
                    val localPath = if (cursor.isNull(3)) null else cursor.getString(3)
                    val file = getMediaFile(localPath)
                    if (file != null) {
                        val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                        val fileLen = file.length().coerceAtLeast(0L)

                        val convSeen = perConvSeenFiles.getOrPut(convId) { HashSet() }
                        if (convSeen.add(canonical)) {
                            perConvMediaCount[convId] = (perConvMediaCount[convId] ?: 0) + 1
                            perConvMediaBytes[convId] = (perConvMediaBytes[convId] ?: 0L) + fileLen
                        }

                        if (globalCountedFiles.add(canonical)) {
                            when {
                                kindRaw.equals("VIDEO", ignoreCase = true) -> {
                                    videoCount += 1
                                    videoBytes += fileLen
                                }
                                kindRaw.equals("AUDIO", ignoreCase = true) -> {
                                    audioCount += 1
                                    audioBytes += fileLen
                                }
                                else -> {
                                    photoCount += 1
                                    photoBytes += fileLen
                                }
                            }
                        }
                    }
                }
            }
        }

        val summaries = convMap.values
            .mapNotNull { conv ->
                val msgCount = perConvMsgCount[conv.id] ?: 0
                val mCount = perConvMediaCount[conv.id] ?: 0
                val mBytes = perConvMediaBytes[conv.id] ?: 0L
                if (msgCount == 0 && mCount == 0) {
                    null
                } else {
                    ConversationStorageSummary(
                        id = conv.id,
                        title = conv.title.ifBlank { "Conversa" },
                        handle = conv.handle,
                        avatar = conv.avatar.ifBlank { "orbit" },
                        kind = conv.kind,
                        messageCount = msgCount,
                        mediaCount = mCount,
                        mediaBytes = mBytes
                    )
                }
            }
            .sortedWith(
                compareByDescending<ConversationStorageSummary> { it.mediaBytes }
                    .thenByDescending { it.messageCount }
                    .thenBy { it.title.lowercase() }
            )

        return LocalStorageStats(
            dbPath = dbFile.absolutePath,
            mediaDirPath = mediaDir.absolutePath,
            dbBytes = dbBytes,
            photoCount = photoCount,
            photoBytes = photoBytes,
            videoCount = videoCount,
            videoBytes = videoBytes,
            audioCount = audioCount,
            audioBytes = audioBytes,
            messageCount = messageCount,
            conversationCount = convMap.size,
            conversations = summaries
        )
    }

    fun clearConversationMedia(ownerAccountId: String, conversationId: String): Pair<Int, Long> {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty() || conversationId.isBlank()) return 0 to 0L
        val db = writableDatabase
        val mediaPaths = mutableListOf<String>()
        db.beginTransaction()
        try {
            db.rawQuery(
                "SELECT media_path FROM messages WHERE owner_account_id = ? AND conversation_id = ? AND media_path IS NOT NULL",
                arrayOf(owner, conversationId)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(0)) mediaPaths.add(cursor.getString(0))
                }
            }
            val values = ContentValues().apply {
                putNull("media_path")
                put("media_status", MediaStatus.MISSING.name)
                put("media_size", 0L)
            }
            db.update(
                "messages",
                values,
                "owner_account_id = ? AND conversation_id = ? AND media_id IS NOT NULL",
                arrayOf(owner, conversationId)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        var removedFiles = 0
        var freedBytes = 0L
        for (path in mediaPaths.distinct()) {
            val file = getMediaFile(path) ?: continue
            val stillUsed = readableDatabase.rawQuery(
                "SELECT 1 FROM messages WHERE media_path = ? LIMIT 1",
                arrayOf(path)
            ).use { cursor -> cursor.moveToFirst() }
            if (!stillUsed) {
                val len = file.length().coerceAtLeast(0L)
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    removedFiles += 1
                    freedBytes += len
                }
            }
        }
        return removedFiles to freedBytes
    }

    fun clearAllMedia(ownerAccountId: String): Pair<Int, Long> {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty()) return 0 to 0L
        val db = writableDatabase
        val mediaPaths = mutableListOf<String>()
        db.beginTransaction()
        try {
            db.rawQuery(
                "SELECT media_path FROM messages WHERE owner_account_id = ? AND media_path IS NOT NULL",
                arrayOf(owner)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(0)) mediaPaths.add(cursor.getString(0))
                }
            }
            val values = ContentValues().apply {
                putNull("media_path")
                put("media_status", MediaStatus.MISSING.name)
                put("media_size", 0L)
            }
            db.update("messages", values, "owner_account_id = ? AND media_id IS NOT NULL", arrayOf(owner))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        var removedFiles = 0
        var freedBytes = 0L
        for (path in mediaPaths.distinct()) {
            val file = getMediaFile(path) ?: continue
            val stillUsed = readableDatabase.rawQuery(
                "SELECT 1 FROM messages WHERE media_path = ? LIMIT 1",
                arrayOf(path)
            ).use { cursor -> cursor.moveToFirst() }
            if (!stillUsed) {
                val len = file.length().coerceAtLeast(0L)
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    removedFiles += 1
                    freedBytes += len
                }
            }
        }
        vacuumDatabase()
        return removedFiles to freedBytes
    }

    fun clearAllLocalData(ownerAccountId: String) {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty()) return
        val db = writableDatabase
        val mediaPaths = mutableListOf<String>()
        db.beginTransaction()
        try {
            db.rawQuery(
                "SELECT media_path FROM messages WHERE owner_account_id = ? AND media_path IS NOT NULL",
                arrayOf(owner)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(0)) mediaPaths.add(cursor.getString(0))
                }
            }
            db.delete("messages", "owner_account_id = ?", arrayOf(owner))
            db.delete("conversations", "owner_account_id = ?", arrayOf(owner))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        for (path in mediaPaths.distinct()) {
            deleteMediaFileIfUnreferenced(path)
        }
        vacuumDatabase()
    }

    fun vacuumDatabase() {
        val db = writableDatabase
        runCatching {
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        }
        runCatching {
            db.execSQL("VACUUM")
        }
    }

    fun listLocalMediaFiles(ownerAccountId: String): List<Triple<File, String, String>> {
        val owner = AccountScopePolicy.normalizeAccountId(ownerAccountId)
        if (owner.isEmpty()) return emptyList()
        val db = readableDatabase
        val seen = HashSet<String>()
        val result = mutableListOf<Triple<File, String, String>>()
        db.rawQuery(
            """
            SELECT media_path, media_mime, media_name, media_id
            FROM messages
            WHERE owner_account_id = ? AND media_path IS NOT NULL AND (media_status = 'READY' OR media_status IS NULL)
            ORDER BY sent_at DESC
            """.trimIndent(),
            arrayOf(owner)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val path = if (cursor.isNull(0)) null else cursor.getString(0)
                val file = getMediaFile(path) ?: continue
                val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                if (!seen.add(canonical)) continue

                val rawMime = if (cursor.isNull(1)) "" else cursor.getString(1)
                val mime = rawMime.ifBlank { mimeForExtension(file.extension) }
                val rawName = if (cursor.isNull(2)) "" else cursor.getString(2)
                val mediaId = if (cursor.isNull(3)) "" else cursor.getString(3)
                val ext = extensionForMime(mime)
                val idTag = mediaId.ifBlank { file.nameWithoutExtension }
                    .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                    .takeLast(8)
                    .trim('_')
                val cleanBase = rawName.ifBlank { mediaId.ifBlank { file.nameWithoutExtension } }
                    .substringBeforeLast('.')
                    .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    .trim('_')
                    .take(48)
                    .ifBlank { "media" }
                val baseWithId = if (idTag.isNotBlank() && !cleanBase.endsWith(idTag)) {
                    "${cleanBase}_$idTag"
                } else {
                    cleanBase
                }
                val displayName = if (baseWithId.startsWith("ScreenLink_", ignoreCase = true)) {
                    "$baseWithId.$ext"
                } else {
                    "ScreenLink_$baseWithId.$ext"
                }
                result.add(Triple(file, mime, displayName))
            }
        }
        return result
    }

    private fun deleteMediaFileIfUnreferenced(localPath: String?) {
        val file = getMediaFile(localPath) ?: return
        val stillUsed = readableDatabase.rawQuery(
            "SELECT 1 FROM messages WHERE media_path = ? LIMIT 1",
            arrayOf(localPath)
        ).use { cursor -> cursor.moveToFirst() }
        if (!stillUsed) {
            runCatching { file.delete() }
        }
    }

    private fun recomputeConversationPreview(db: SQLiteDatabase, ownerAccountId: String, conversationId: String) {
        var previewText = ""
        var previewAt = 0L
        db.rawQuery(
            """
            SELECT text, sent_at, media_kind, media_id, media_name
            FROM messages
            WHERE owner_account_id = ? AND conversation_id = ? AND is_system = 0
            ORDER BY sent_at DESC, id DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(ownerAccountId, conversationId)
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val text = if (cursor.isNull(0)) "" else cursor.getString(0)
                previewAt = if (cursor.isNull(1)) 0L else cursor.getLong(1)
                val kindRaw = if (cursor.isNull(2)) null else cursor.getString(2)
                val mediaId = if (cursor.isNull(3)) null else cursor.getString(3)
                previewText = when {
                    text.isNotBlank() -> text
                    !mediaId.isNullOrBlank() && kindRaw.equals("VIDEO", ignoreCase = true) -> "🎬 Vídeo"
                    !mediaId.isNullOrBlank() && kindRaw.equals("AUDIO", ignoreCase = true) -> "🎤 Áudio"
                    cursor.getString(4) == STICKER_NAME -> "Figurinha"
                    !mediaId.isNullOrBlank() -> "📷 Foto"
                    else -> ""
                }
            }
        }
        val values = ContentValues().apply {
            put("last_message_text", previewText)
            put("last_message_at", previewAt)
            put("updated_at", System.currentTimeMillis())
        }
        db.update("conversations", values, "id = ? AND owner_account_id = ?", arrayOf(conversationId, ownerAccountId))
    }

    private fun upsertConversationInternal(
        db: SQLiteDatabase,
        ownerAccountId: String,
        id: String,
        meta: ConversationMeta,
        now: Long,
        forceAvatar: Boolean = false,
        skipUnchangedMetadata: Boolean = false
    ) {
        val incomingAvatar = meta.avatar.trim().ifBlank { "orbit" }
        val insertValues = ContentValues().apply {
            put("id", id)
            put("owner_account_id", ownerAccountId)
            put("kind", meta.kind)
            if (meta.peerUserId != null) put("peer_user_id", meta.peerUserId) else putNull("peer_user_id")
            put("title", meta.title.ifBlank { "Conversa" })
            put("handle", meta.handle)
            put("avatar", incomingAvatar)
            put("last_message_text", "")
            put("last_message_at", 0L)
            put("unread_count", 0)
            put("updated_at", now)
        }
        val inserted = db.insertWithOnConflict("conversations", null, insertValues, SQLiteDatabase.CONFLICT_IGNORE)
        if (inserted == -1L) {
            val shouldPreserveExistingAvatar = if (forceAvatar || incomingAvatar.startsWith("data:image/", ignoreCase = true)) {
                false
            } else {
                val existingAvatar = db.rawQuery(
                    "SELECT avatar FROM conversations WHERE id = ? AND owner_account_id = ? LIMIT 1",
                    arrayOf(id, ownerAccountId)
                ).use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
                }
                existingAvatar?.startsWith("data:image/", ignoreCase = true) == true
            }
            val updateValues = ContentValues().apply {
                put("kind", meta.kind)
                if (meta.peerUserId != null) put("peer_user_id", meta.peerUserId)
                put("title", meta.title.ifBlank { "Conversa" })
                if (meta.handle.isNotBlank()) put("handle", meta.handle)
                if (!shouldPreserveExistingAvatar) {
                    put("avatar", incomingAvatar)
                }

            }
            val ownerWhere = "id = ? AND owner_account_id = ?"
            val ownerArgs = arrayOf(id, ownerAccountId)
            if (skipUnchangedMetadata) {
                // Only the effective fields being written are compared. In particular,
                // a preserved local avatar and a blank incoming handle are not changes.
                val metadataColumns = updateValues.keySet().sorted()
                val changed = metadataColumns.joinToString(" OR ") { "$it IS NOT ?" }
                val metadataArgs = metadataColumns.map { requireNotNull(updateValues.getAsString(it)) }
                updateValues.put("updated_at", now)
                db.update("conversations", updateValues, "$ownerWhere AND ($changed)",
                    ownerArgs + metadataArgs)
            } else {
                updateValues.put("updated_at", now)
                db.update("conversations", updateValues, ownerWhere, ownerArgs)
            }
        }
    }

    private fun ensureConversationExists(db: SQLiteDatabase, ownerAccountId: String, id: String, now: Long) {
        val kind = AccountScopePolicy.parseConversationKind(id)
        val peerUserId = if (kind == "dm") AccountScopePolicy.extractPeerUserIdFromConversationId(id) else null
        val defaultTitle = if (kind == "room") "Sala" else "Conversa"
        val values = ContentValues().apply {
            put("id", id)
            put("owner_account_id", ownerAccountId)
            put("kind", kind)
            if (peerUserId != null) put("peer_user_id", peerUserId) else putNull("peer_user_id")
            put("title", defaultTitle)
            put("handle", "")
            put("avatar", "orbit")
            put("last_message_text", "")
            put("last_message_at", 0L)
            put("unread_count", 0)
            put("updated_at", now)
        }
        db.insertWithOnConflict("conversations", null, values, SQLiteDatabase.CONFLICT_IGNORE)
    }

    companion object {
        const val DB_NAME = "screenlink_messages.db"
        const val DB_VERSION = 4
        const val MEDIA_DIR_NAME = "screenlink_media"

        private const val MESSAGE_OWNER_LOOKUP_WHERE = "owner_account_id = ? AND (id = ? OR protocol_id = ?)"

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        private const val MESSAGE_SELECT_COLUMNS =
            "id, sender_id, sender_name, text, sent_at, is_system, delivery, " +
                "media_id, media_kind, media_mime, media_path, media_name, " +
                "media_size, media_width, media_height, media_duration_ms, " +
                "media_thumb, media_status, " +
                "reply_to_id, reply_to_sender, reply_to_text, reactions_json, " +
                "media_relay_path, media_relay_key, media_relay_iv, protocol_id"

        internal val CREATE_CONVERSATIONS_TABLE_SQL: String =
            """
            CREATE TABLE IF NOT EXISTS conversations (
                id TEXT PRIMARY KEY,
                owner_account_id TEXT NOT NULL DEFAULT '',
                kind TEXT NOT NULL,
                peer_user_id TEXT,
                title TEXT NOT NULL,
                handle TEXT NOT NULL DEFAULT '',
                avatar TEXT NOT NULL DEFAULT 'orbit',
                last_message_text TEXT NOT NULL DEFAULT '',
                last_message_at INTEGER NOT NULL DEFAULT 0,
                unread_count INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()

        internal val CREATE_MESSAGES_TABLE_SQL: String =
            """
            CREATE TABLE IF NOT EXISTS messages (
                id TEXT PRIMARY KEY,
                owner_account_id TEXT NOT NULL DEFAULT '',
                protocol_id TEXT,
                conversation_id TEXT NOT NULL,
                sender_id TEXT NOT NULL,
                sender_name TEXT NOT NULL,
                text TEXT NOT NULL,
                sent_at INTEGER NOT NULL,
                is_system INTEGER NOT NULL DEFAULT 0,
                delivery TEXT,
                media_id TEXT,
                media_kind TEXT,
                media_mime TEXT,
                media_path TEXT,
                media_name TEXT,
                media_size INTEGER,
                media_width INTEGER,
                media_height INTEGER,
                media_duration_ms INTEGER,
                media_thumb TEXT,
                media_status TEXT,
                media_relay_path TEXT,
                media_relay_key TEXT,
                media_relay_iv TEXT,
                reply_to_id TEXT,
                reply_to_sender TEXT,
                reply_to_text TEXT,
                reactions_json TEXT
            )
            """.trimIndent()


        private val CREATE_ROOM_CHAT_AUTHORSHIP_SQL =
            """
            CREATE TABLE IF NOT EXISTS room_chat_authorship (
                storage_row_id TEXT PRIMARY KEY,
                owner_account_id TEXT NOT NULL,
                conversation_id TEXT NOT NULL,
                authored_locally INTEGER NOT NULL CHECK (authored_locally IN (0, 1))
            )
            """.trimIndent()

        private val CREATE_ROOM_CHAT_AUTHORSHIP_DELETE_TRIGGER_SQL =
            """
            CREATE TRIGGER IF NOT EXISTS room_chat_forget_author_on_delete
            AFTER DELETE ON messages
            WHEN OLD.conversation_id LIKE 'acct:%:room:%'
            BEGIN
                DELETE FROM room_chat_authorship WHERE storage_row_id = OLD.id
                    AND owner_account_id = OLD.owner_account_id
                    AND conversation_id = OLD.conversation_id;
            END
            """.trimIndent()

        internal val INDEX_STATEMENTS: List<String> = listOf(
            "CREATE INDEX IF NOT EXISTS idx_messages_conv_time ON messages(conversation_id, sent_at ASC)",
            "CREATE INDEX IF NOT EXISTS idx_conversations_owner ON conversations(owner_account_id, last_message_at DESC, updated_at DESC)",
            "CREATE INDEX IF NOT EXISTS idx_messages_owner_conv_time ON messages(owner_account_id, conversation_id, sent_at ASC)",
            "CREATE INDEX IF NOT EXISTS idx_messages_owner_protocol ON messages(owner_account_id, protocol_id)",
            "CREATE INDEX IF NOT EXISTS idx_messages_owner_conv_sent_id ON messages(owner_account_id, conversation_id, sent_at DESC, id DESC)"
        )

        internal val CONVERSATION_V4_COLUMNS: List<Pair<String, String>> = listOf(
            "owner_account_id" to "TEXT NOT NULL DEFAULT ''"
        )

        internal val MESSAGE_V2_COLUMNS: List<Pair<String, String>> = listOf(
            "media_id" to "TEXT",
            "media_kind" to "TEXT",
            "media_mime" to "TEXT",
            "media_path" to "TEXT",
            "media_name" to "TEXT",
            "media_size" to "INTEGER",
            "media_width" to "INTEGER",
            "media_height" to "INTEGER",
            "media_duration_ms" to "INTEGER",
            "media_thumb" to "TEXT",
            "media_status" to "TEXT",
            "reply_to_id" to "TEXT",
            "reply_to_sender" to "TEXT",
            "reply_to_text" to "TEXT",
            "reactions_json" to "TEXT"
        )

        internal val MESSAGE_V3_COLUMNS: List<Pair<String, String>> = listOf(
            "media_relay_path" to "TEXT",
            "media_relay_key" to "TEXT",
            "media_relay_iv" to "TEXT"
        )

        internal val MESSAGE_V4_COLUMNS: List<Pair<String, String>> = listOf(
            "owner_account_id" to "TEXT NOT NULL DEFAULT ''",
            "protocol_id" to "TEXT"
        )

        internal fun buildMigrationStatements(
            existingConversationColumns: Set<String>,
            existingMessageColumns: Set<String>
        ): List<String> = buildList {
            for ((column, sqlType) in CONVERSATION_V4_COLUMNS) {
                if (!existingConversationColumns.contains(column)) {
                    add("ALTER TABLE conversations ADD COLUMN $column $sqlType")
                }
            }
            for ((column, sqlType) in MESSAGE_V2_COLUMNS + MESSAGE_V3_COLUMNS + MESSAGE_V4_COLUMNS) {
                if (!existingMessageColumns.contains(column)) {
                    add("ALTER TABLE messages ADD COLUMN $column $sqlType")
                }
            }
            addAll(INDEX_STATEMENTS)
        }

        fun dmConversationId(peerUserId: String): String = "dm:$peerUserId"
        fun roomConversationId(roomId: String): String = "room:$roomId"
        fun scopedDmConversationId(ownerAccountId: String, peerUserId: String): String =
            AccountScopePolicy.scopedConversationId(ownerAccountId, peerUserId)
        fun scopedRoomConversationId(ownerAccountId: String, roomId: String): String =
            AccountScopePolicy.scopedRoomConversationId(ownerAccountId, roomId)

        fun computeMessagePreview(text: String, media: MediaAttachment?): String {
            return when {
                text.isNotBlank() -> text
                media?.kind == MediaKind.VIDEO -> "🎬 Vídeo"
                media?.kind == MediaKind.AUDIO -> "🎤 Áudio"
                media?.name == STICKER_NAME -> "Figurinha"
                media != null -> "📷 Foto"
                else -> ""
            }
        }

        private fun extensionForMime(mime: String): String {
            val clean = mime.lowercase().substringBefore(';').trim()
            return when (clean) {
                "image/jpeg", "image/jpg" -> "jpg"
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                "video/mp4" -> "mp4"
                "video/webm" -> "webm"
                "video/quicktime" -> "mov"
                "video/3gpp" -> "3gp"
                "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
                "audio/webm" -> "webm"
                "audio/ogg", "audio/opus" -> "ogg"
                "audio/mpeg", "audio/mp3" -> "mp3"
                "audio/wav", "audio/x-wav" -> "wav"
                else -> when {
                    clean.startsWith("video/") -> "mp4"
                    clean.startsWith("audio/") -> "m4a"
                    else -> "jpg"
                }
            }
        }

        private fun isVideoExtension(ext: String): Boolean {
            return when (ext.lowercase()) {
                "mp4", "webm", "mov", "3gp", "mkv", "avi" -> true
                else -> false
            }
        }

        private fun isAudioExtension(ext: String): Boolean {
            return when (ext.lowercase()) {
                "m4a", "aac", "ogg", "opus", "mp3", "wav" -> true
                else -> false
            }
        }

        private fun mimeForExtension(ext: String): String {
            return when (ext.lowercase()) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "mp4" -> "video/mp4"
                "webm" -> "video/webm"
                "mov" -> "video/quicktime"
                "3gp" -> "video/3gpp"
                "m4a" -> "audio/mp4"
                "aac" -> "audio/aac"
                "ogg", "opus" -> "audio/ogg"
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                else -> "image/jpeg"
            }
        }

        fun parseReactionsJson(raw: String?): Map<String, List<String>> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                val obj = json.parseToJsonElement(raw).jsonObject
                buildMap {
                    for ((emoji, value) in obj) {
                        val arr = (value as? JsonArray) ?: value.jsonArray
                        val users = arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter { it.isNotBlank() }.distinct()
                        if (emoji.isNotBlank() && users.isNotEmpty()) {
                            put(emoji, users)
                        }
                    }
                }
            }.getOrDefault(emptyMap())
        }

        fun serializeReactionsJson(reactions: Map<String, List<String>>): String {
            return buildJsonObject {
                for ((emoji, users) in reactions) {
                    val clean = users.filter { it.isNotBlank() }.distinct()
                    if (emoji.isNotBlank() && clean.isNotEmpty()) {
                        put(emoji, buildJsonArray {
                            for (u in clean) add(JsonPrimitive(u))
                        })
                    }
                }
            }.toString()
        }
    }
}
