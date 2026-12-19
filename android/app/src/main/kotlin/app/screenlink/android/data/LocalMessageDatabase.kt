package app.screenlink.android.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.ConversationStorageSummary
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

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS conversations (
                id TEXT PRIMARY KEY,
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
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS messages (
                id TEXT PRIMARY KEY,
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
                reply_to_id TEXT,
                reply_to_sender TEXT,
                reply_to_text TEXT,
                reactions_json TEXT
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_messages_conv_time ON messages(conversation_id, sent_at ASC)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
        val existingColumns = HashSet<String>()
        db.rawQuery("PRAGMA table_info(messages)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                    existingColumns.add(cursor.getString(nameIdx))
                }
            }
        }
        for ((column, sqlType) in MESSAGE_V2_COLUMNS) {
            if (!existingColumns.contains(column)) {
                db.execSQL("ALTER TABLE messages ADD COLUMN $column $sqlType")
            }
        }
    }

    fun listConversations(): List<LocalConversation> {
        val db = readableDatabase
        val result = mutableListOf<LocalConversation>()
        db.rawQuery(
            """
            SELECT id, kind, peer_user_id, title, handle, avatar,
                   last_message_text, last_message_at, unread_count, updated_at
            FROM conversations
            ORDER BY last_message_at DESC, updated_at DESC
            """.trimIndent(),
            null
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
        id: String,
        kind: String,
        peerUserId: String?,
        title: String,
        handle: String,
        avatar: String,
        forceAvatar: Boolean = false
    ) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            upsertConversationInternal(
                db = db,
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

    fun updateConversationAvatar(conversationId: String, avatar: String) {
        if (conversationId.isBlank()) return
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val safeAvatar = avatar.trim().ifBlank { "orbit" }
        db.beginTransaction()
        try {
            ensureConversationExists(db, conversationId, now)
            val values = ContentValues().apply {
                put("avatar", safeAvatar)
                put("updated_at", now)
            }
            db.update("conversations", values, "id = ?", arrayOf(conversationId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getMessages(conversationId: String, limit: Int = 200): List<ChatMessage> {
        val safeLimit = limit.coerceIn(1, 1000)
        val db = readableDatabase
        val result = mutableListOf<ChatMessage>()
        db.rawQuery(
            """
            SELECT id, sender_id, sender_name, text, sent_at, is_system, delivery,
                   media_id, media_kind, media_mime, media_path, media_name,
                   media_size, media_width, media_height, media_duration_ms,
                   media_thumb, media_status,
                   reply_to_id, reply_to_sender, reply_to_text, reactions_json
            FROM (
                SELECT id, sender_id, sender_name, text, sent_at, is_system, delivery,
                       media_id, media_kind, media_mime, media_path, media_name,
                       media_size, media_width, media_height, media_duration_ms,
                       media_thumb, media_status,
                       reply_to_id, reply_to_sender, reply_to_text, reactions_json
                FROM messages
                WHERE conversation_id = ?
                ORDER BY sent_at DESC, id DESC
                LIMIT ?
            )
            ORDER BY sent_at ASC, id ASC
            """.trimIndent(),
            arrayOf(conversationId, safeLimit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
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
                        status = status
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
                result.add(
                    ChatMessage(
                        id = cursor.getString(0),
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
                )
            }
        }
        return result
    }

    fun saveMessage(
        conversationId: String,
        message: ChatMessage,
        incrementUnread: Boolean,
        conversationMeta: ConversationMeta? = null
    ): Boolean {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        var inserted = false
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("id", message.id)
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

            if (conversationMeta != null) {
                upsertConversationInternal(db, conversationId, conversationMeta, now)
            } else {
                ensureConversationExists(db, conversationId, now)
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
                        WHERE id = ?
                        """.trimIndent(),
                        arrayOf<Any>(
                            message.sentAt,
                            preview,
                            message.sentAt,
                            message.sentAt,
                            unreadDelta,
                            now,
                            conversationId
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

    fun findLocalMediaFileByMediaId(mediaId: String): File? {
        if (mediaId.isBlank()) return null
        val path = readableDatabase.rawQuery(
            "SELECT media_path FROM messages WHERE media_id = ? AND media_path IS NOT NULL LIMIT 1",
            arrayOf(mediaId)
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }
        return getMediaFile(path)
    }

    fun updateMessageMedia(messageId: String, localPath: String, status: MediaStatus, size: Long? = null) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("media_path", localPath)
            put("media_status", status.name)
            if (size != null) put("media_size", size)
        }
        db.update("messages", values, "id = ?", arrayOf(messageId))
    }

    fun updateMessageMediaStatus(messageId: String, status: MediaStatus) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("media_status", status.name)
        }
        db.update("messages", values, "id = ?", arrayOf(messageId))
    }

    fun toggleReaction(messageId: String, emoji: String, userId: String): Map<String, List<String>> {
        if (messageId.isBlank() || emoji.isBlank() || userId.isBlank()) return emptyMap()
        val db = writableDatabase
        var updated: Map<String, List<String>> = emptyMap()
        db.beginTransaction()
        try {
            val currentJson = db.rawQuery(
                "SELECT reactions_json FROM messages WHERE id = ? LIMIT 1",
                arrayOf(messageId)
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
            db.update("messages", values, "id = ?", arrayOf(messageId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return updated
    }

    fun deleteMessage(messageId: String): String? {
        if (messageId.isBlank()) return null
        val db = writableDatabase
        var convId: String? = null
        var mediaPath: String? = null
        db.beginTransaction()
        try {
            db.rawQuery(
                "SELECT conversation_id, media_path FROM messages WHERE id = ? LIMIT 1",
                arrayOf(messageId)
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    convId = if (cursor.isNull(0)) null else cursor.getString(0)
                    mediaPath = if (cursor.isNull(1)) null else cursor.getString(1)
                }
            }
            val deletedConvId = convId
            if (deletedConvId != null) {
                db.delete("messages", "id = ?", arrayOf(messageId))
                recomputeConversationPreview(db, deletedConvId)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        deleteMediaFileIfUnreferenced(mediaPath)
        return convId
    }

    fun updateMessageDelivery(messageId: String, delivery: ChatDelivery) {
        val db = writableDatabase
        val values = ContentValues().apply { put("delivery", delivery.name) }
        db.update("messages", values, "id = ?", arrayOf(messageId))
    }

    fun markConversationRead(conversationId: String) {
        val db = writableDatabase
        val values = ContentValues().apply { put("unread_count", 0) }
        db.update("conversations", values, "id = ?", arrayOf(conversationId))
    }

    fun clearConversation(conversationId: String) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val mediaPaths = mutableListOf<String>()
        db.beginTransaction()
        try {
            db.rawQuery(
                "SELECT media_path FROM messages WHERE conversation_id = ? AND media_path IS NOT NULL",
                arrayOf(conversationId)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(0)) mediaPaths.add(cursor.getString(0))
                }
            }
            db.delete("messages", "conversation_id = ?", arrayOf(conversationId))
            val values = ContentValues().apply {
                put("last_message_text", "")
                put("last_message_at", 0L)
                put("unread_count", 0)
                put("updated_at", now)
            }
            db.update("conversations", values, "id = ?", arrayOf(conversationId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        for (path in mediaPaths.distinct()) {
            deleteMediaFileIfUnreferenced(path)
        }
    }

    fun getStorageStats(): LocalStorageStats {
        val db = readableDatabase
        val dbBytes = listOf(
            dbFile,
            File("${dbFile.absolutePath}-wal"),
            File("${dbFile.absolutePath}-shm")
        ).sumOf { f -> if (f.isFile) f.length() else 0L }

        data class ConvRow(val id: String, val title: String, val handle: String, val avatar: String, val kind: String)
        val convMap = LinkedHashMap<String, ConvRow>()
        db.rawQuery(
            "SELECT id, title, handle, avatar, kind FROM conversations",
            null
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
            "SELECT conversation_id, media_id, media_kind, media_path, media_size FROM messages",
            null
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

        // Count any orphan files sitting on disk inside screenlink_media/
        mediaDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            if (globalCountedFiles.add(canonical)) {
                val len = file.length().coerceAtLeast(0L)
                when {
                    isAudioExtension(file.extension) -> {
                        audioCount += 1
                        audioBytes += len
                    }
                    isVideoExtension(file.extension) -> {
                        videoCount += 1
                        videoBytes += len
                    }
                    else -> {
                        photoCount += 1
                        photoBytes += len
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

    fun clearConversationMedia(conversationId: String): Pair<Int, Long> {
        val db = writableDatabase
        val mediaPaths = mutableListOf<String>()
        db.beginTransaction()
        try {
            db.rawQuery(
                "SELECT media_path FROM messages WHERE conversation_id = ? AND media_path IS NOT NULL",
                arrayOf(conversationId)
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
            db.update("messages", values, "conversation_id = ? AND media_id IS NOT NULL", arrayOf(conversationId))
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

    fun clearAllMedia(): Pair<Int, Long> {
        var removedFiles = 0
        var freedBytes = 0L
        mediaDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                val len = file.length().coerceAtLeast(0L)
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    removedFiles += 1
                    freedBytes += len
                }
            }
        }

        val db = writableDatabase
        val values = ContentValues().apply {
            putNull("media_path")
            put("media_status", MediaStatus.MISSING.name)
            put("media_size", 0L)
        }
        db.update("messages", values, "media_id IS NOT NULL", null)
        vacuumDatabase()
        return removedFiles to freedBytes
    }

    fun clearAllLocalData() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("messages", null, null)
            db.delete("conversations", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        mediaDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                runCatching { file.delete() }
            }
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

    fun listLocalMediaFiles(): List<Triple<File, String, String>> {
        val db = readableDatabase
        val seen = HashSet<String>()
        val result = mutableListOf<Triple<File, String, String>>()
        db.rawQuery(
            """
            SELECT media_path, media_mime, media_name, media_id
            FROM messages
            WHERE media_path IS NOT NULL AND (media_status = 'READY' OR media_status IS NULL)
            ORDER BY sent_at DESC
            """.trimIndent(),
            null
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

    private fun recomputeConversationPreview(db: SQLiteDatabase, conversationId: String) {
        var previewText = ""
        var previewAt = 0L
        db.rawQuery(
            """
            SELECT text, sent_at, media_kind, media_id
            FROM messages
            WHERE conversation_id = ? AND is_system = 0
            ORDER BY sent_at DESC, id DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(conversationId)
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
        db.update("conversations", values, "id = ?", arrayOf(conversationId))
    }

    private fun upsertConversationInternal(
        db: SQLiteDatabase,
        id: String,
        meta: ConversationMeta,
        now: Long,
        forceAvatar: Boolean = false
    ) {
        val incomingAvatar = meta.avatar.trim().ifBlank { "orbit" }
        val insertValues = ContentValues().apply {
            put("id", id)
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
                    "SELECT avatar FROM conversations WHERE id = ? LIMIT 1",
                    arrayOf(id)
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
                put("updated_at", now)
            }
            db.update("conversations", updateValues, "id = ?", arrayOf(id))
        }
    }

    private fun ensureConversationExists(db: SQLiteDatabase, id: String, now: Long) {
        val kind = if (id.startsWith("room:")) "room" else "dm"
        val peerUserId = if (kind == "dm") id.removePrefix("dm:").takeIf { it.isNotBlank() } else null
        val defaultTitle = if (kind == "room") "Sala" else "Conversa"
        val values = ContentValues().apply {
            put("id", id)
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
        const val DB_VERSION = 2
        const val MEDIA_DIR_NAME = "screenlink_media"

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        private val MESSAGE_V2_COLUMNS: List<Pair<String, String>> = listOf(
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

        fun dmConversationId(peerUserId: String): String = "dm:$peerUserId"
        fun roomConversationId(roomId: String): String = "room:$roomId"

        fun computeMessagePreview(text: String, media: MediaAttachment?): String {
            return when {
                text.isNotBlank() -> text
                media?.kind == MediaKind.VIDEO -> "🎬 Vídeo"
                media?.kind == MediaKind.AUDIO -> "🎤 Áudio"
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
