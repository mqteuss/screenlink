package app.screenlink.android.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import app.screenlink.android.ui.components.GlassSheetHandle
import app.screenlink.android.ui.theme.ScreenLinkColors as C
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.screenlink.android.data.*
import kotlinx.coroutines.*
import java.io.File
import java.text.Normalizer

private val groups = listOf("Carinhas e emoções", "Pessoas e corpo", "Componentes", "Animais e natureza",
    "Comida e bebida", "Viagens e lugares", "Atividades", "Objetos", "Símbolos", "Bandeiras")
private val marks = Regex("\\p{M}")
private fun normalize(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(marks, "").lowercase().trim()
private data class Emoji(val group: Int, val glyph: String, val title: String, val search: String)
private data class Catalog(val rows: List<Emoji>, val font: FontFamily)
@Volatile private var cachedCatalog: Catalog? = null

private fun loadCatalog(context: Context): Catalog {
    cachedCatalog?.let { return it }
    val rows = context.assets.open("emoji.tsv").bufferedReader().useLines { lines ->
        lines.filter { it.isNotEmpty() }.map { line ->
            val cells = line.split('\t')
            Emoji(cells[0].toInt(), cells[1], cells[2], normalize(cells.drop(1).joinToString(" ")))
        }.toList()
    }
    return Catalog(rows, FontFamily(Typeface.createFromAsset(context.assets, "NotoColorEmoji.ttf")))
        .also { cachedCatalog = it }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatPicker(
    onDismiss: () -> Unit,
    onEmoji: (String) -> Unit,
    owner: String? = null,
    onSticker: (suspend (Uri) -> Boolean)? = null,
    onRoomSticker: ((String) -> Boolean)? = null
) {
    var stickers by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val compact = LocalConfiguration.current.screenHeightDp < 520
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.SurfaceElevated, contentColor = C.TextPrimary, tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), dragHandle = { GlassSheetHandle() }) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(if (compact || searchOpen) .86f else .56f)) {
            PickerToolbar(stickers, searchOpen, query, { query = it },
                onSearch = { open -> searchOpen = open; if (!open) query = "" },
                onTab = { next -> if (next != stickers) { stickers = next; query = ""; searchOpen = false } },
                onDismiss = onDismiss)
            if (stickers) Column(Modifier.padding(horizontal = 12.dp)) { StickerTab(owner, onSticker, onRoomSticker, onDismiss) }
            else EmojiTab(owner, query, { query = ""; searchOpen = false }) { onEmoji(it); onDismiss() }
        }
    }
}

@Composable
private fun ColumnScope.EmojiTab(owner: String?, query: String, onCategory: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val catalog by produceState(initialValue = cachedCatalog) {
        value = withContext(Dispatchers.IO) { loadCatalog(context) }
    }
    val data = catalog ?: return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(26.dp), color = C.IconPrimary, strokeWidth = 2.dp)
    }
    val prefs = remember { context.getSharedPreferences("recent-emoji", Context.MODE_PRIVATE) }
    val key = owner ?: "room"
    val recent = remember(key) { prefs.getString(key, "").orEmpty().split(' ').filter { it.isNotEmpty() } }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var group by remember { mutableIntStateOf(0) }
    val term = normalize(query)
    val grid = rememberLazyGridState()
    val rows = remember(data, group, term) {
        when {
            term.isNotEmpty() -> data.rows.filter { term in it.search }
            group < 0 -> recent.mapNotNull { glyph -> data.rows.firstOrNull { it.glyph == glyph } }
            else -> data.rows.filter { it.group == group }
        }
    }
    LaunchedEffect(group, term) { grid.scrollToItem(0) }
    PickerHeading(if (term.isNotEmpty()) "Resultados da busca" else if (group < 0) "Recentes" else groups[group])
    if (rows.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(if (group < 0 && term.isEmpty()) "Nenhum emoji recente." else "Nenhum emoji encontrado.",
            color = C.TextSecondary, style = MaterialTheme.typography.bodyMedium)
    } else LazyVerticalGrid(GridCells.Adaptive(48.dp), state = grid,
        modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
        items(rows, key = { it.glyph }) { row ->
            Box(Modifier.height(48.dp).clickable(onClickLabel = row.title) {
                prefs.edit().putString(key, (listOf(row.glyph) + recent).distinct().take(36).joinToString(" ")).apply()
                onPick(row.glyph)
            }, contentAlignment = Alignment.Center) {
                Text(row.glyph, modifier = Modifier.clearAndSetSemantics { contentDescription = row.title }, fontFamily = data.font, fontSize = 26.sp, lineHeight = 36.sp, maxLines = 1)
            }
        }
    }
    HorizontalDivider(color = C.HairlineSubtle)
    PickerCategories(groups, if (term.isEmpty()) group else null) {
        group = it; keyboard?.hide(); focus.clearFocus(); onCategory()
    }
}

@Composable
private fun StickerTab(owner: String?, send: (suspend (Uri) -> Boolean)?, room: ((String) -> Boolean)?, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val directory = remember(owner) { owner?.let { stickerDirectory(context, it) } }
    val scope = rememberCoroutineScope()
    var mine by remember(directory) { mutableStateOf(emptyList<File>()) }
    var pack by remember { mutableStateOf(emptyList<String>()) }
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var shape by remember { mutableStateOf(StickerShape.FIT) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = false
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    LaunchedEffect(directory) {
        pack = withContext(Dispatchers.IO) { context.assets.open("stickers.txt").bufferedReader().use { it.readLines() } }
        mine = withContext(Dispatchers.IO) {
            directory?.listFiles().orEmpty().filter { it.name.startsWith("mine-") && it.extension == "webp" }.sortedByDescending { it.name }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) perform {
            shape = StickerShape.FIT
            source = withContext(Dispatchers.IO) { loadStickerSource(context, uri) }
        }
    }
    if (error) Text("Não foi possível concluir. Tente novamente.", color = MaterialTheme.colorScheme.error)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = C.IconPrimary, trackColor = C.ControlGraphite)
    val photo = source
    if (photo != null && directory != null) {
        val preview = remember(photo, shape) { makeSticker(photo, shape) }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(preview.asImageBitmap(), "Prévia sem bordas", Modifier.weight(1f).fillMaxWidth())
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(StickerShape.entries.size) { i ->
                    val option = StickerShape.entries[i]
                    FilterChip(option == shape, { shape = option }, { Text(option.label) },
                        shape = CircleShape, colors = FilterChipDefaults.filterChipColors(
                            containerColor = C.ControlDockSurface, labelColor = C.TextSecondary,
                            selectedContainerColor = C.ControlGraphiteActive, selectedLabelColor = C.TextPrimary))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { source = null }) { Text("Cancelar") }
                Button(enabled = !busy, onClick = { perform {
                    val file = withContext(Dispatchers.IO) { saveSticker(directory, preview) }
                    mine = listOf(file) + mine
                    source = null
                } }) { Text("Salvar figurinha") }
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Figurinhas", Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge, color = C.TextSecondary)
        if (directory != null && send != null) {
            TextButton(enabled = !busy, onClick = { pick.launch("image/*") },
                colors = ButtonDefaults.textButtonColors(contentColor = C.TextPrimary)) { Text("＋ Criar figurinha") }
        }
    }
    LazyVerticalGrid(GridCells.Adaptive(94.dp)) {
        if (send != null) items(mine, key = { it.name }) { file ->
            Box {
                StickerArt(file, "Enviar minha figurinha", Modifier.fillMaxWidth().aspectRatio(1f).clickable {
                    perform { if (send(Uri.fromFile(file))) close() else error = true }
                })
                IconButton(onClick = { perform {
                    check(withContext(Dispatchers.IO) { file.delete() })
                    mine = mine - file
                } }, modifier = Modifier.align(Alignment.TopEnd).size(48.dp)) {
                    Box(Modifier.size(28.dp).background(C.ControlVideoScrim, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Close, "Excluir figurinha", Modifier.size(16.dp), tint = C.IconPrimary)
                    }
                }
            }
        }
        items(pack.size) { i ->
            val asset = "cat-$i.webp"
            StickerArt(asset, pack[i], Modifier.fillMaxWidth().aspectRatio(1f).clickable {
                perform {
                    val sent = if (room != null) room("🐾 [Gato ${i + 1} · ${pack[i]}]")
                    else if (directory != null && send != null) {
                        val file = withContext(Dispatchers.IO) {
                            directory.mkdirs()
                            File(directory, asset).also { out ->
                                context.assets.open(asset).use { input -> out.outputStream().use { input.copyTo(it) } }
                            }
                        }
                        send(Uri.fromFile(file))
                    } else false
                    if (sent) close() else error = true
                }
            })
        }
    }
}

@Composable
internal fun StickerArt(source: Any, label: String, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val bitmap by produceState<Bitmap?>(null, source) {
        value = withContext(Dispatchers.IO) {
            if (source is File) BitmapFactory.decodeFile(source.path)
            else assets.open(source.toString()).use { BitmapFactory.decodeStream(it) }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it.asImageBitmap(), label, Modifier.fillMaxSize()) }
    }
}
