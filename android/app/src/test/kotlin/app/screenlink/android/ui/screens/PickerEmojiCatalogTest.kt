package app.screenlink.android.ui.screens

import org.junit.Assert.*
import org.junit.Test

class PickerEmojiCatalogTest {
    private fun item(group: Int, glyph: String, title: String) =
        PickerEmoji(group, glyph, title, pickerSearchTerm(title))
    private val smile = item(0, "😀", "Rosto risonho")
    private val party = item(3, "🥳", "Celebração, coração")
    private val heart = item(8, "❤️", "Coração vermelho")
    private val entries = listOf(smile, party, heart)

    @Test fun categoryKeepsCatalogOrderAndDoesNotFallBackToRecents() {
        assertEquals(listOf(smile), pickerRows(entries, 0, "", listOf(heart.glyph)))
        assertTrue(pickerRows(entries, 2, "", emptyList()).isEmpty())
    }

    @Test fun accentedSearchAcrossCategoriesIgnoresCaseWhitespaceAndVisibleGroup() {
        val expected = listOf(party, heart)
        for (q in listOf("  CORAÇÃO ", "coracao", "cOraÇÃo")) {
            assertEquals(expected, pickerRows(entries, 0, pickerSearchTerm(q), emptyList()))
            assertEquals(expected, pickerRows(entries, -1, pickerSearchTerm(q), listOf(smile.glyph)))
        }
        assertTrue(pickerRows(entries, 0, pickerSearchTerm("sem resultado"), emptyList()).isEmpty())
    }

    @Test fun recentsRespectStoredOrderAndIgnoreMissingGlyphs() {
        assertEquals(listOf(heart, smile), pickerRows(entries, -1, "", listOf(heart.glyph, "missing", smile.glyph)))
    }

    @Test fun pickingPlacesWholeGlyphFirstDeduplicatesAndCapsAt36() {
        val old = listOf("😀", "👩🏽‍💻") + (1..40).map { it.toString() }
        val now = updatedRecentEmoji("👩🏽‍💻", old)
        assertEquals(36, now.size)
        assertEquals(listOf("👩🏽‍💻", "😀", "1"), now.take(3))
        assertEquals(1, now.count { it == "👩🏽‍💻" })
    }
}
