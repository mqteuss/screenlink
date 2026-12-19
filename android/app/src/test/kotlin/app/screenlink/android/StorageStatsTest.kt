package app.screenlink.android

import app.screenlink.android.model.ConversationStorageSummary
import app.screenlink.android.model.LocalStorageStats
import app.screenlink.android.model.formatStorageBytes
import org.junit.Assert.assertEquals
import org.junit.Test

class StorageStatsTest {

    @Test
    fun formatStorageBytesFormatsAcrossUnits() {
        assertEquals("0 B", formatStorageBytes(0L))
        assertEquals("0 B", formatStorageBytes(-512L))
        assertEquals("512 B", formatStorageBytes(512L))
        assertEquals("1.0 KB", formatStorageBytes(1024L))
        assertEquals("1.5 KB", formatStorageBytes(1536L))
        assertEquals("250 KB", formatStorageBytes(250L * 1024L))
        assertEquals("1.0 MB", formatStorageBytes(1024L * 1024L))
        assertEquals("12.5 MB", formatStorageBytes((12.5 * 1024.0 * 1024.0).toLong()))
        assertEquals("150 MB", formatStorageBytes(150L * 1024L * 1024L))
        assertEquals("1.50 GB", formatStorageBytes((1.5 * 1024.0 * 1024.0 * 1024.0).toLong()))
    }

    @Test
    fun localStorageStatsComputesTotalsCorrectly() {
        val stats = LocalStorageStats(
            dbPath = "/data/user/0/app.screenlink.android/databases/screenlink_messages.db",
            mediaDirPath = "/data/user/0/app.screenlink.android/files/screenlink_media",
            dbBytes = 64_000L,
            photoCount = 5,
            photoBytes = 2_400_000L,
            videoCount = 2,
            videoBytes = 8_100_000L,
            audioCount = 4,
            audioBytes = 500_000L,
            messageCount = 142,
            conversationCount = 3,
            conversations = listOf(
                ConversationStorageSummary(
                    id = "dm:u1",
                    title = "Ana",
                    handle = "ana",
                    avatar = "nova",
                    kind = "dm",
                    messageCount = 90,
                    mediaCount = 4,
                    mediaBytes = 7_000_000L
                ),
                ConversationStorageSummary(
                    id = "dm:u2",
                    title = "João",
                    handle = "joao",
                    avatar = "orbit",
                    kind = "dm",
                    messageCount = 52,
                    mediaCount = 3,
                    mediaBytes = 3_500_000L
                )
            )
        )

        assertEquals(11, stats.totalMediaCount)
        assertEquals(11_000_000L, stats.totalMediaBytes)
        assertEquals(11_064_000L, stats.totalBytes)
    }
}
