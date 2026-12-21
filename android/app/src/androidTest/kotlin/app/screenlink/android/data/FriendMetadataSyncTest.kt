package app.screenlink.android.data

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import app.screenlink.android.model.CloudProfile
import app.screenlink.android.model.FriendEntry
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.model.ChatDelivery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FriendMetadataSyncTest {
    @Test fun readingUsesProtocolIdsAndCannotClearLaterArrivals() = withDb { db ->
        val owner = "owner-a"
        val peer = "peer-0"
        val conversation = AccountScopePolicy.scopedConversationId(owner, peer)
        db.syncFriendConversationMetadata(owner, listOf(
            FriendEntry("friend-0", CloudProfile(peer, "handle", "Name", "orbit", "", 100), online = true)
        ))
        db.saveMessage(owner, conversation, ChatMessage("first", peer, "Ana", "Olá", 100), true)
        db.saveMessage(owner, conversation, ChatMessage("second", peer, "Ana", "Oi", 200), true)
        assertTrue(!db.markConversationReadIfLatest(owner, conversation, "first", 2))
        assertTrue(!db.markConversationReadIfLatest(owner, conversation, "second", 1))
        assertTrue(db.markConversationReadIfLatest(owner, conversation, "second", 2))
        assertEquals(0, db.listConversations(owner).single().unreadCount)
        db.saveMessage(owner, conversation, ChatMessage("out", owner, "Eu", "Oi", 300, delivery = ChatDelivery.SENT), false)
        db.applyReadReceipt(owner, conversation, listOf("out", "second"))
        db.updateMessageDelivery(owner, "out", ChatDelivery.DELIVERED)
        assertEquals(ChatDelivery.READ, db.getMessageById(owner, "out")?.delivery)
        assertTrue(db.getMessageById(owner, "second")?.delivery != ChatDelivery.READ)
    }

    private fun withDb(test: (LocalMessageDatabase) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = Files.createTempDirectory(base.cacheDir.toPath(), "friend-metadata-").toFile()
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String): File = File(folder, name)
            override fun getFilesDir(): File = folder
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
                SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?,
                errorHandler: DatabaseErrorHandler?): SQLiteDatabase =
                SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).absolutePath, factory, errorHandler)
        }
        try {
            LocalMessageDatabase(context).use(test)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun identicalPollLeavesConversationStateAloneButUpdatesRealMetadataInScope() {
            withDb { db ->
                val friends = List(100) { i ->
                    FriendEntry("friend-$i", CloudProfile("peer-$i", "handle$i", "Name $i", "orbit", "", 100), online = true)
                }
                db.syncFriendConversationMetadata("owner-a", friends)
                db.syncFriendConversationMetadata("owner-b", friends.take(1))
                val peerZero = AccountScopePolicy.scopedConversationId("owner-a", friends[0].profile.id)
                val localAvatar = "data:image/jpeg;base64,bG9jYWw="
                db.updateConversationAvatar("owner-a", peerZero, localAvatar)
                db.writableDatabase.execSQL("UPDATE conversations SET updated_at = 123")
                val before = db.listConversations("owner-a")
                val otherOwnerBefore = db.listConversations("owner-b")
                assertEquals(100, before.size)

                // Count actual SQLite row mutations, not Kotlin operations/intent.
                db.writableDatabase.execSQL("CREATE TABLE fixture_updates (conversation_id TEXT NOT NULL)")
                db.writableDatabase.execSQL(
                    "CREATE TRIGGER fixture_conversation_update AFTER UPDATE ON conversations BEGIN " +
                        "INSERT INTO fixture_updates VALUES (NEW.id); END"
                )

                val sameRenderedMetadata = friends.mapIndexed { index, row ->
                    row.copy(profile = row.profile.copy(
                        username = if (index == 0) " " else row.profile.username,
                        lastSeenAtMs = 1_000
                    ), online = false)
                }
                repeat(2) { db.syncFriendConversationMetadata("owner-a", sameRenderedMetadata) }
                assertEquals(before, db.listConversations("owner-a"))
                assertEquals(emptyList<String>(), recordedUpdates(db))

                val renamed = sameRenderedMetadata.toMutableList().apply {
                    this[12] = this[12].copy(profile = this[12].profile.copy(displayName = "Renamed", username = "new_handle"))
                }
                db.syncFriendConversationMetadata("owner-a", renamed)
                val renamedId = AccountScopePolicy.scopedConversationId("owner-a", friends[12].profile.id)
                assertEquals(listOf(renamedId), recordedUpdates(db))
                val updated = db.listConversations("owner-a").associateBy { it.id }
                assertEquals("Renamed", updated.getValue(renamedId).title)
                assertEquals("new_handle", updated.getValue(renamedId).handle)
                assertTrue(updated.getValue(renamedId).updatedAt > 123L)
                assertEquals(localAvatar, updated.getValue(peerZero).avatar)
                assertEquals("handle0", updated.getValue(peerZero).handle)
                assertEquals(otherOwnerBefore, db.listConversations("owner-b"))

                db.syncFriendConversationMetadata("owner-a", renamed)
                assertEquals(listOf(renamedId), recordedUpdates(db))
            }
    }

    private fun recordedUpdates(db: LocalMessageDatabase): List<String> =
        db.readableDatabase.rawQuery("SELECT conversation_id FROM fixture_updates ORDER BY rowid", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
}
