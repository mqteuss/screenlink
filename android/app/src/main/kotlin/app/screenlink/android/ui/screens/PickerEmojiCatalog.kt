package app.screenlink.android.ui.screens

import java.text.Normalizer

internal data class PickerEmoji(val group: Int, val glyph: String, val title: String, val search: String)
private val combiningMarks = Regex("\\p{M}")

internal fun pickerSearchTerm(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(combiningMarks, "").lowercase().trim()

internal fun pickerRows(entries: List<PickerEmoji>, group: Int, term: String, recent: List<String>): List<PickerEmoji> = when {
    term.isNotEmpty() -> entries.filter { term in it.search }
    group < 0 -> recent.mapNotNull { glyph -> entries.firstOrNull { it.glyph == glyph } }
    else -> entries.filter { it.group == group }
}

internal fun updatedRecentEmoji(glyph: String, recent: List<String>): List<String> =
    (listOf(glyph) + recent).distinct().take(36)
