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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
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

private val groups = listOf("Carinhas e emoções", "Pessoas e corpo", "Componentes", "Animais e natureza",
    "Comida e bebida", "Viagens e lugares", "Atividades", "Objetos", "Símbolos", "Bandeiras")
private data class Catalog(val rows: List<PickerEmoji>, val font: FontFamily)
@Volatile private var cachedCatalog: Catalog? = null

private fun loadCatalog(context: Context): Catalog {
    cachedCatalog?.let { return it }
    val rows = context.assets.open("emoji.tsv").bufferedReader().useLines { lines ->
        lines.filter { it.isNotEmpty() }.map { line ->
            val cells = line.split('\t')
            PickerEmoji(cells[0].toInt(), cells[1], cells[2], pickerSearchTerm(cells.drop(1).joinToString(" ")))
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
    onRoomSticker: ((String) -> Boolean)? = null,
    embedded: Boolean = false,
    returningToKeyboard: Boolean = false
) {
    var stickers by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val reduced = rememberReducedMotionEnabled()
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp
    val body: @Composable () -> Unit = {
        val height = minOf(320.dp, maxHeight * .40f)
        val ime = WindowInsets.ime
        val nav = WindowInsets.navigationBars
        val tray = Modifier.layout { measurable, constraints ->
            // The parent consumes IME insets. Reserve only the remainder during keyboard handoff.
            val occupied = (ime.getBottom(this) - nav.getBottom(this)).coerceAtLeast(0)
            val desired = if (searchOpen && !returningToKeyboard) minOf(height.roundToPx(), 206.dp.roundToPx())
                else (height.roundToPx() - occupied).coerceAtLeast(0)
            val full = minOf(if (searchOpen && !returningToKeyboard) desired else height.roundToPx(), constraints.maxHeight)
            val child = measurable.measure(constraints.copy(minHeight = full, maxHeight = full))
            layout(child.width, minOf(desired, full)) { child.place(0, 0) }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).then(tray).background(C.SurfaceElevated)) {
            PickerToolbar(stickers, searchOpen, query, { query = it },
                onSearch = { open -> searchOpen = open; if (!open) query = "" },
                onTab = { next -> if (next != stickers) { stickers = next; query = ""; searchOpen = false } },
                onDismiss = onDismiss)
            androidx.compose.animation.Crossfade(stickers, animationSpec = if (reduced) androidx.compose.animation.core.snap()
                else androidx.compose.animation.core.tween(135), label = "pickerTab") { stickerTab ->
                Column(Modifier.fillMaxSize()) {
                    if (stickerTab) Column(Modifier.padding(horizontal = 10.dp)) { StickerTab(owner, onSticker, onRoomSticker, onDismiss) }
                    else EmojiTab(owner, query, { query = ""; searchOpen = false }) {
                        onEmoji(it)
                        if (!embedded) onDismiss()
                    }
                }
            }
        }
    }
    if (embedded) body()
    else ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.SurfaceElevated, contentColor = C.TextPrimary, tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), dragHandle = { GlassSheetHandle() }) { body() }
}

@Composable
internal fun ColumnScope.EmojiTab(owner: String?, query: String, onCategory: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val catalog by produceState(initialValue = cachedCatalog) {
        value = withContext(Dispatchers.IO) { loadCatalog(context) }
    }
    val data = catalog ?: return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(26.dp), color = C.IconPrimary, strokeWidth = 2.dp)
    }
    val prefs = remember { context.getSharedPreferences("recent-emoji", Context.MODE_PRIVATE) }
    val key = owner ?: "room"
    var recent by remember(key) {
        mutableStateOf(prefs.getString(key, "").orEmpty().split(' ').filter { it.isNotEmpty() })
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var group by remember { mutableIntStateOf(0) }
    val term = pickerSearchTerm(query)
    val grid = rememberLazyGridState()
    val visibleRecent = if (group < 0 && term.isEmpty()) recent else emptyList()
    val rows = remember(data, group, term, visibleRecent) { pickerRows(data.rows, group, term, visibleRecent) }
    val opacity = remember { androidx.compose.animation.core.Animatable(1f) }
    val reduced = rememberReducedMotionEnabled()
    LaunchedEffect(group, term) {
        grid.scrollToItem(0)
        if (!reduced && term.isBlank()) {
            opacity.snapTo(.55f)
            opacity.animateTo(1f, androidx.compose.animation.core.tween(135))
        } else opacity.snapTo(1f)
    }
    PickerHeading(if (term.isNotEmpty()) "Resultados da busca" else if (group < 0) "Recentes" else groups[group])
    if (rows.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(if (group < 0 && term.isEmpty()) "Nenhum emoji recente." else "Nenhum emoji encontrado.",
            color = C.TextSecondary, style = MaterialTheme.typography.bodyMedium)
    } else LazyVerticalGrid(GridCells.Adaptive(44.dp), state = grid,
        modifier = Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = opacity.value }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
        items(rows, key = { it.glyph }) { row ->
            Box(Modifier.height(48.dp).clickable(onClickLabel = row.title) {
                // The embedded tray stays open across picks, including during search.
                recent = updatedRecentEmoji(row.glyph, recent)
                prefs.edit().putString(key, recent.joinToString(" ")).apply()
                onPick(row.glyph)
            }, contentAlignment = Alignment.Center) {
                Text(row.glyph, modifier = Modifier.clearAndSetSemantics { contentDescription = row.title }, fontFamily = data.font, fontSize = 26.sp, lineHeight = 36.sp, maxLines = 1)
            }
        }
    }
    HorizontalDivider(color = C.HairlineSubtle)
    PickerCategories(groups, if (term.isEmpty()) group else null) {
        group = it
        if (query.isNotEmpty()) { keyboard?.hide(); focus.clearFocus() }
        onCategory()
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
