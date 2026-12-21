package app.screenlink.android.ui.screens

import app.screenlink.android.model.ChatMessage
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatListItemsTest {
    private val day = LocalDate.of(2024, 4, 23)
    private val midnight = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun groupsBreakAtLocalMidnightAndSystemMessages() {
        val messages = List(7) { index ->
            val sender = if (index < 6) "a" else "b"
            ChatMessage("id$index", sender, sender, "text", midnight + index - 2, system = index == 4)
        }
        val items = buildChatListItems(messages)
        assertEquals(
            listOf("hdr-${day.minusDays(1)}", "id0", "id1", "hdr-$day", "id2", "id3", "id4", "id5", "id6"),
            items.map { it.key }
        )
        val rows = items.filterIsInstance<ChatListItem.MessageRow>()
        assertEquals(listOf(true, false, true, false, true, true, true), rows.map { it.isFirstInGroup })
        assertEquals(listOf(false, true, false, true, true, true, true), rows.map { it.isLastInGroup })
    }

    @Test fun emptyChatHasNoHeaders() {
        assertEquals(emptyList<ChatListItem>(), buildChatListItems(emptyList()))
    }
}
