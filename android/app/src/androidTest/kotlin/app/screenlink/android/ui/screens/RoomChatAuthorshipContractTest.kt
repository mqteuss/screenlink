package app.screenlink.android.ui.screens

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import app.screenlink.android.data.AccountScopePolicy
import app.screenlink.android.data.ConversationMeta
import app.screenlink.android.data.LocalMessageDatabase
import app.screenlink.android.model.ChatDelivery
import app.screenlink.android.model.ChatMessage
import app.screenlink.android.ui.theme.ScreenLinkTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test

/** A sandbox SQLite file and the actual joined-room ChatBottomSheet; no signaling or real account. */
class RoomChatAuthorshipContractTest {
    @get:Rule val compose = createComposeRule()

    private val owner = "account-a"
    private val room = "room-alpha"
    private val title = ConversationMeta(kind = "room", title = "Sala de teste")

    @Test fun reopenedRoomPlacesOwnOldFailedAndNewMessagesOnRightWithoutTrustingThePeer() =
        withIsolatedDb { context ->
            LocalMessageDatabase(context).use { db ->
                // Simulate the 1.0.22-era persisted shape, when only outgoing statuses
                // prove ownership. The unknown legacy solo row must remain ambiguous.
                db.saveMessage(owner, roomConversation(), message("legacy-failed", "guest-old", "Minha antiga", 1, ChatDelivery.FAILED), false)
                db.saveMessage(owner, roomConversation(), message("legacy-solo", "guest-old", "Origem antiga incerta", 2), false)
                assertTrue(db.saveRoomChatMessage(owner, room, message("solo", "guest-old", "Minha sem destinatário", 3), true, title))
                assertTrue(db.saveRoomChatMessage(owner, room,
                    message("lookalike", "guest-new", "Outro com o mesmo nome", 4, ChatDelivery.DELIVERED), false, title))
                assertTrue(db.saveRoomChatMessage("account-b", room, message("other-acct", "guest-old", "De outra conta", 5), true, title))
                assertTrue(db.saveRoomChatMessage(owner, "room-beta", message("other-room", "guest-old", "De outra sala", 6), true, title))
            }

            val stored = LocalMessageDatabase(context).use { it.getRoomChatHistory(owner, room) }
            assertEquals(setOf("legacy-failed", "solo"), stored.locallyAuthoredIds)
            assertEquals(listOf("legacy-failed", "legacy-solo", "solo", "lookalike"), stored.messages.map { it.id })

            val current = message("current", "guest-new", "Minha nesta sessão", 7)
            compose.setContent {
                ScreenLinkTheme {
                    ChatBottomSheet(
                        messages = stored.messages + current,
                        selfId = "guest-new",
                        locallyAuthoredMessageIds = stored.locallyAuthoredIds + "current",
                        roomCode = "ABC234", canSend = true,
                        onSend = { error("Synthetic history does not send") },
                        onRetry = { fail("An archived transient sender must not retry") }, onDismiss = {}
                    )
                }
            }
            val otherAt = compose.onNodeWithText("Outro com o mesmo nome").getUnclippedBoundsInRoot().left
            assertTrue(compose.onNodeWithText("Minha antiga").getUnclippedBoundsInRoot().left > otherAt)
            assertTrue(compose.onNodeWithText("Minha sem destinatário").getUnclippedBoundsInRoot().left > otherAt)
            assertTrue(compose.onNodeWithText("Minha nesta sessão").getUnclippedBoundsInRoot().left > otherAt)
            assertEquals(otherAt, compose.onNodeWithText("Origem antiga incerta").getUnclippedBoundsInRoot().left)
            compose.onAllNodesWithContentDescription("Falhou").assertCountEquals(1)
            compose.onNodeWithContentDescription("Reenviar mensagem").assertDoesNotExist()
        }

    @Test fun opensLegacyV4AtomicallyWritesProvenanceAndDeletesOnlyMatchingAccountRoom() =
        withIsolatedDb { context ->
            val dbFile = context.getDatabasePath(LocalMessageDatabase.DB_NAME)
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { old ->
                old.execSQL(LocalMessageDatabase.CREATE_CONVERSATIONS_TABLE_SQL)
                old.execSQL(LocalMessageDatabase.CREATE_MESSAGES_TABLE_SQL)
                old.version = 4
                val legacy = ContentValues().apply {
                    put("id", AccountScopePolicy.scopedMessageRowId(owner, "legacy"))
                    put("protocol_id", "legacy")
                    put("owner_account_id", owner)
                    put("conversation_id", roomConversation())
                    put("sender_id", "old-session")
                    put("sender_name", "Mesmo nome")
                    put("text", "Linha anterior")
                    put("sent_at", 1L)
                    put("delivery", ChatDelivery.SENT.name)
                }
                old.insertOrThrow("messages", null, legacy)
            }
            LocalMessageDatabase(context).use { db ->
                assertEquals(setOf("legacy"), db.getRoomChatHistory(owner, room).locallyAuthoredIds)
                assertEquals(4, db.readableDatabase.version)
                db.writableDatabase.execSQL(
                    "CREATE TRIGGER fail_provenance BEFORE INSERT ON room_chat_authorship " +
                        "BEGIN SELECT RAISE(ABORT, 'fixture rollback'); END"
                )
                try {
                    db.saveRoomChatMessage(owner, room, message("rolled-back", "old-session", "não fica", 2), true, title)
                    fail("The forced sidecar failure must roll back the whole write")
                } catch (_: SQLiteException) {
                    assertEquals(listOf("legacy"), db.getRoomChatHistory(owner, room).messages.map { it.id })
                }
                db.writableDatabase.execSQL("DROP TRIGGER fail_provenance")
                assertTrue(db.saveRoomChatMessage(owner, room, message("clear-me", "old-session", "apaga", 3), true, title))
                assertTrue(db.saveRoomChatMessage("account-b", room, message("keep-account", "other", "fica conta", 4), true, title))
                assertTrue(db.saveRoomChatMessage(owner, "room-beta", message("keep-room", "other", "fica sala", 5), true, title))
                db.clearConversation(owner, roomConversation())
                assertTrue(db.getRoomChatHistory(owner, room).messages.isEmpty())
                db.readableDatabase.rawQuery("SELECT COUNT(*) FROM room_chat_authorship WHERE conversation_id = ?",
                    arrayOf(roomConversation())).use {
                    assertTrue(it.moveToFirst())
                    assertEquals(0, it.getInt(0))
                }
            }
            // An older app/external read still sees v4, not a forced downgrade.
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use {
                assertEquals(4, it.version)
            }
            LocalMessageDatabase(context).use { db ->
                assertTrue(db.getRoomChatHistory(owner, room).locallyAuthoredIds.isEmpty())
                assertEquals(setOf("keep-account"), db.getRoomChatHistory("account-b", room).locallyAuthoredIds)
                assertEquals(setOf("keep-room"), db.getRoomChatHistory(owner, "room-beta").locallyAuthoredIds)
            }
        }

    private fun roomConversation() = AccountScopePolicy.scopedRoomConversationId(owner, room)

    private fun message(id: String, sender: String, text: String, sentAt: Long, delivery: ChatDelivery? = null) =
        ChatMessage(id, sender, "Mesmo nome", text, sentAt, delivery = delivery)

    private fun withIsolatedDb(test: (Context) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = java.nio.file.Files.createTempDirectory(base.cacheDir.toPath(), "room-authorship-").toFile()
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String): File = File(dir, name)
            override fun getFilesDir(): File = dir
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
                SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?,
                errorHandler: DatabaseErrorHandler?): SQLiteDatabase =
                SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).absolutePath, factory, errorHandler)
        }
        try {
            test(context)
        } finally {
            dir.deleteRecursively()
        }
    }
}
