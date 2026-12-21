package app.screenlink.android.ui.screens

import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.screenlink.android.ui.components.GlassPendingGlyph
import app.screenlink.android.ui.components.ScreenLinkSlider
import app.screenlink.android.ui.components.SegmentedOptionRow
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors as C
import kotlinx.coroutines.*
import kotlin.math.roundToInt

internal enum class Tool(val title: String, val icon: ImageVector) {
    Crop("Recorte", Icons.Rounded.Crop),
    Draw("Desenho", Icons.Rounded.Brush),
    Text("Texto", Icons.Rounded.Title),
    Emoji("Emoji", Icons.Rounded.EmojiEmotions),
    Filter("Filtros", Icons.Rounded.FilterVintage),
    Light("Brilho", Icons.Rounded.Brightness6),
    Contrast("Contraste", Icons.Rounded.Contrast),
    Trim("Duração", Icons.Rounded.ContentCut),
    Quality("Qualidade", Icons.Rounded.HighQuality)
}

internal class ReviewState {
    var edits by mutableStateOf(Adjustments())
        private set
    var tool by mutableStateOf(Tool.Crop)
    var ink by mutableIntStateOf(android.graphics.Color.WHITE)
    var pen by mutableFloatStateOf(.012f)
    var text by mutableStateOf("")
    var emojis by mutableStateOf(false)
    private val history = mutableStateListOf<Adjustments>()
    private var group: String? = null
    val canUndo get() = history.isNotEmpty()

    // Keep a single undo step for a continuous slider adjustment or gesture.
    fun change(next: Adjustments, series: String? = null) {
        if (next == edits) return
        if (series == null || group != series) {
            if (history.size >= 40) history.removeAt(0)
            history.add(edits)
        }
        group = series
        edits = next
    }
    fun endGesture() { group = null }
    fun replaceLast(mark: PhotoMark) { edits = edits.copy(marks = edits.marks.dropLast(1) + mark) }
    fun undo() {
        endGesture()
        if (canUndo) edits = history.removeAt(history.lastIndex)
    }
    fun addLabel(value: String, emoji: Boolean) {
        if (value.isBlank()) return
        change(edits.copy(marks = edits.marks + PhotoMark.Label(value, ink, emoji)))
        if (!emoji) text = ""
    }
}

@Composable
private fun RoundAction(icon: ImageVector, title: String, enabled: Boolean = true, active: Boolean = false,
                        onClick: () -> Unit) {
    IconButton(enabled = enabled, onClick = onClick, modifier = Modifier.size(48.dp)) {
        Box(Modifier.size(39.dp).clip(CircleShape)
            .background(if (active) C.PrimarySolid else C.SurfaceElevated)
            .border(Dp.Hairline, C.ControlBorderStrong, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, title, tint = when { !enabled -> C.TextTertiary; active -> C.PrimarySolidText; else -> C.IconPrimary },
                modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun PillField(value: String, placeholder: String, onChange: (String) -> Unit, modifier: Modifier) {
    BasicTextField(value, onChange, modifier = modifier.clip(CircleShape).background(C.ControlGraphite)
        .border(Dp.Hairline, C.ControlBorderStrong, CircleShape).heightIn(min = 46.dp)
        .semantics { contentDescription = placeholder }.padding(horizontal = 16.dp, vertical = 10.dp),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = C.TextPrimary),
        cursorBrush = SolidColor(C.PrimarySolid), singleLine = true,
        decorationBox = { input ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge,
                    color = C.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                input()
            }
        })
}

@Composable
private fun Chip(label: String, chosen: Boolean, click: () -> Unit) {
    Box(Modifier.heightIn(min = 46.dp).clip(CircleShape).clickable(onClick = click)
        .semantics { selected = chosen }, contentAlignment = Alignment.Center) {
        Text(label, Modifier.clip(CircleShape).background(if (chosen) C.PrimarySolid else C.ControlGraphite)
            .padding(horizontal = 14.dp, vertical = 9.dp), color = if (chosen) C.PrimarySolidText else C.TextPrimary,
            style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ToolStrip(state: ReviewState, video: Boolean) {
    val choices = if (video) listOf(Tool.Trim, Tool.Crop, Tool.Quality) else Tool.entries.filter { it != Tool.Trim }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = if (video) Arrangement.SpaceEvenly else Arrangement.spacedBy(5.dp)) {
        choices.forEach { item ->
            val chosen = item == state.tool
            val ink = if (chosen) C.PrimarySolidText else C.IconSecondary
            val reveal = remember(item) { BringIntoViewRequester() }
            LaunchedEffect(chosen) { if (chosen) reveal.bringIntoView() }
            Column(Modifier.bringIntoViewRequester(reveal).clip(RoundedCornerShape(18.dp))
                .background(if (chosen) C.PrimarySolid else Color.Transparent)
                .clickable {
                    state.endGesture()
                    state.tool = item
                    if (item == Tool.Emoji) state.emojis = true
                }.semantics { selected = chosen }.widthIn(min = if (video) 92.dp else 66.dp)
                .padding(vertical = 8.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(item.icon, null, tint = ink, modifier = Modifier.size(21.dp))
                Text(item.title, color = ink, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun Swatches(state: ReviewState) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((tone, name) in listOf(Color.White to "Branco", Color.Black to "Preto",
            C.AccentRed to "Vermelho", Color(0xFFFFCE58) to "Amarelo", Color(0xFF6CDFA7) to "Verde",
            Color(0xFF6DBAFF) to "Azul", Color(0xFFC699FF) to "Lilás", Color(0xFFFF92C0) to "Rosa")) {
            val chosen = tone.toArgb() == state.ink
            Box(Modifier.size(44.dp).clip(CircleShape).clickable { state.ink = tone.toArgb() }
                .semantics { selected = chosen; contentDescription = name }.padding(6.dp)
                .border(if (chosen) 2.dp else Dp.Hairline, if (chosen) C.PrimarySolid else C.ControlBorderStrong, CircleShape)
                .padding(4.dp).background(tone, CircleShape))
        }
    }
}

@Composable
private fun ToolOptions(state: ReviewState, info: Source) {
    val edit = state.edits
    Column(Modifier.fillMaxWidth().heightIn(min = 96.dp), verticalArrangement = Arrangement.Center) {
        when (state.tool) {
            Tool.Crop -> {
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoundAction(Icons.Rounded.RotateRight, "Girar 90 graus") {
                        state.change(edit.copy(turns = (edit.turns + 1) % 4, x = 1f - edit.y, y = edit.x,
                            aspect = if (edit.aspect == 0f) 0f else 1f / edit.aspect))
                    }
                    for ((ratio, name) in listOf(0f to "Livre", 1f to "1:1", 4f/3 to "4:3", 3f/4 to "3:4",
                        9f/16 to "9:16", 16f/9 to "16:9")) {
                        Chip(name, ratio == edit.aspect) { state.change(edit.copy(aspect = ratio, x = .5f, y = .5f)) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ZoomIn, null, tint = C.IconSecondary, modifier = Modifier.size(20.dp))
                    ScreenLinkSlider(edit.zoom, { state.change(edit.copy(zoom = it), "zoom") }, 1f..5f,
                        Modifier.weight(1f), contentDescription = "Zoom")
                    Text("${(edit.zoom * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = C.TextSecondary)
                }
            }
            Tool.Quality -> {
                Text(if (edit.reduced) "Arquivo menor para enviar mais rápido" else "Preservar a qualidade original",
                    style = MaterialTheme.typography.bodySmall, color = C.TextSecondary)
                Spacer(Modifier.height(8.dp))
                SegmentedOptionRow(listOf(false to "Original", true to "Reduzida"), edit.reduced,
                    onSelect = { state.change(edit.copy(reduced = it)) })
            }
            Tool.Draw -> {
                Swatches(state)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Traço", color = C.TextSecondary, style = MaterialTheme.typography.labelMedium)
                    ScreenLinkSlider(state.pen, { state.pen = it }, .004f.. .05f, Modifier.weight(1f),
                        contentDescription = "Espessura do traço")
                    Box(Modifier.size((state.pen * 420).dp).background(Color(state.ink), CircleShape))
                }
            }
            Tool.Text -> {
                Swatches(state)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PillField(state.text, "Texto na foto", { state.text = it.take(80) }, Modifier.weight(1f))
                    RoundAction(Icons.Rounded.Add, "Inserir texto", state.text.isNotBlank()) { state.addLabel(state.text.trim(), false) }
                }
            }
            Tool.Emoji -> {
                Text("Arraste para mover e use dois dedos para redimensionar.", style = MaterialTheme.typography.bodySmall,
                    color = C.TextSecondary)
                Chip("Adicionar emoji", false) { state.emojis = true }
            }
            Tool.Filter -> {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Look.entries.forEach { look -> Chip(look.title, edit.look == look) { state.change(edit.copy(look = look)) } }
                }
            }
            Tool.Light, Tool.Contrast -> {
                val light = state.tool == Tool.Light
                val value = if (light) edit.brightness else edit.contrast
                Text("${state.tool.title}   ${(value * 100).roundToInt()}", color = C.TextSecondary, style = MaterialTheme.typography.labelMedium)
                ScreenLinkSlider(value, { state.change(if (light) edit.copy(brightness = it) else edit.copy(contrast = it),
                    state.tool.name) }, -1f..1f, contentDescription = state.tool.title)
            }
            Tool.Trim -> TrimControls(state, info)
        }
    }
}

private fun timestamp(ms: Long) = "%d:%02d.%d".format(ms / 60000, (ms / 1000) % 60, (ms / 100) % 10)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrimControls(state: ReviewState, info: Source) {
    val edit = state.edits
    val end = edit.until ?: info.duration
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${timestamp(edit.from)}  –  ${timestamp(end)}", Modifier.weight(1f),
            color = C.TextPrimary, style = MaterialTheme.typography.labelLarge)
        Text("${timestamp(end - edit.from)}", style = MaterialTheme.typography.labelMedium, color = C.TextSecondary)
        RoundAction(Icons.Rounded.RestartAlt, "Restaurar duração") {
            state.change(edit.copy(from = 0L, until = null))
        }
    }
    RangeSlider(value = edit.from.toFloat()..end.toFloat(), valueRange = 0f..info.duration.toFloat(),
        onValueChange = {
            val from = it.start.toLong().coerceAtLeast(0)
            val to = it.endInclusive.toLong().coerceAtMost(info.duration)
            if (to - from >= minOf(350L, info.duration))
                state.change(edit.copy(from = from, until = to), "trim")
        }, onValueChangeFinished = state::endGesture,
        colors = SliderDefaults.colors(thumbColor = C.PrimarySolid, activeTrackColor = C.PrimarySolid,
            inactiveTrackColor = C.ControlGraphiteActive),
        modifier = Modifier.semantics { contentDescription = "Início e fim do vídeo" })
}

@Composable
private fun Playback(player: ExoPlayer, state: ReviewState, info: Source, uri: Uri) {
    val edit = state.edits
    val start = edit.from
    val end = edit.until ?: info.duration
    var play by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(player, edit.mute) { player.volume = if (edit.mute) 0f else 1f }
    LaunchedEffect(player, start, end) {
        player.pause()
        ready = false
        position = 0
        // Coalesce trim events so the codec is prepared once after dragging.
        delay(130)
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start).setEndPositionMs(end).build()
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.setMediaItem(MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build())
        player.prepare()
        ready = true
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { play = playWhenReady }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player, play) {
        while (play && isActive) {
            position = player.currentPosition
            delay(100)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RoundAction(if (play) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (play) "Pausar" else "Reproduzir trecho", enabled = ready) {
            if (player.playWhenReady) player.pause() else player.play()
        }
        ScreenLinkSlider(position.toFloat(), { position = it.toLong(); player.seekTo(position) },
            0f..(end - start).toFloat(), Modifier.weight(1f), enabled = ready, contentDescription = "Posição do vídeo")
        Text(timestamp(start + position), color = C.TextSecondary, style = MaterialTheme.typography.labelMedium)
        RoundAction(if (edit.mute) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
            if (edit.mute) "Ativar som" else "Remover som", active = edit.mute) { state.change(edit.copy(mute = !edit.mute)) }
    }
}

@Composable
private fun EmojiSheet(state: ReviewState) {
    var query by remember { mutableStateOf("") }
    Dialog(onDismissRequest = { state.emojis = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.72f).padding(10.dp)
            .clip(RoundedCornerShape(24.dp)).background(C.SurfaceElevated).padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PillField(query, "Buscar emoji", { query = it }, Modifier.weight(1f))
                RoundAction(Icons.Rounded.Close, "Fechar emojis") { state.emojis = false }
            }
            EmojiTab(null, query, { query = "" }) {
                state.addLabel(it, true)
                state.emojis = false
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun MediaReview(
    input: Uri, caption: String, onDismiss: () -> Unit, onCaption: (String) -> Unit,
    onApply: (Uri) -> Unit, onRemove: () -> Unit
) {
    val context = LocalContext.current
    val uri = remember(input) { input.buildUpon().fragment(null).build() }
    val scope = rememberCoroutineScope()
    val state = remember(uri) { ReviewState() }
    val reduced = rememberReducedMotionEnabled()
    var busy by remember(uri) { mutableStateOf(false) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var photo by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var font by remember(uri) { mutableStateOf<Typeface?>(null) }
    var source by remember(uri) { mutableStateOf<Source?>(null) }
    LaunchedEffect(uri) {
        try {
            val info = withContext(Dispatchers.IO) { sourceInfo(context, uri) }
            if (info.video) state.tool = Tool.Trim
            else photo = withContext(Dispatchers.IO) { photoBitmap(context, uri, 1280, Adjustments()) }
            source = info
            if (!info.video) font = withContext(Dispatchers.IO) { runCatching { emojiTypeface(context) }.getOrNull() }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "Não foi possível abrir esta mídia." }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val info = source
        val player = if (info?.video == true && !busy) {
            remember(uri) { ExoPlayer.Builder(context).build() }.also {
                DisposableEffect(it) { onDispose { it.release() } }
                androidx.lifecycle.compose.LifecycleResumeEffect(it) { onPauseOrDispose { it.pause() } }
            }
        } else null
        val edit = state.edits
        BoxWithConstraints(Modifier.fillMaxSize().background(C.SurfaceAmoled).systemBarsPadding().imePadding()
            .padding(horizontal = 10.dp, vertical = 4.dp)) {
            // Short windows and a raised IME still need room for the preview and the focused input.
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .height(maxOf(maxHeight, if (info?.video == true) 460.dp else 408.dp)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    RoundAction(Icons.Rounded.Close, "Voltar", onClick = onDismiss)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(when (info?.video) { true -> "Editar vídeo"; false -> "Editar foto"; else -> "Revisar mídia" },
                            style = MaterialTheme.typography.titleMedium, color = C.TextPrimary, maxLines = 1)
                        if (info != null) Text(if (edit.reduced) "Qualidade reduzida" else "Qualidade original",
                            style = MaterialTheme.typography.labelSmall, color = C.TextSecondary)
                    }
                    RoundAction(Icons.AutoMirrored.Rounded.Undo, "Desfazer", state.canUndo && !busy, onClick = state::undo)
                    RoundAction(Icons.Rounded.DeleteOutline, "Remover anexo", !busy, onClick = onRemove)
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(20.dp)).background(C.SurfaceBar),
                    contentAlignment = Alignment.Center) {
                    when {
                        busy || info == null && error == null -> GlassPendingGlyph(C.IconPrimary, reduced, Modifier.size(28.dp))
                        info != null -> ReviewPreview(state, info, photo, font, player)
                    }
                }
                error?.let { Text(it, color = C.AccentRed, style = MaterialTheme.typography.bodySmall) }
                if (info != null && !busy) {
                    if (player != null) Playback(player, state, info, uri)
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.SurfaceSecondary)
                        .border(Dp.Hairline, C.ControlBorder, RoundedCornerShape(24.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)) {
                        ToolOptions(state, info)
                        ToolStrip(state, info.video)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PillField(caption, "Legenda", onCaption, Modifier.weight(1f))
                        RoundAction(Icons.Rounded.Check, "Aplicar", active = true) {
                            if (busy) return@RoundAction
                            if (state.text.isNotBlank()) state.addLabel(state.text.trim(), false)
                            val snapshot = state.edits
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    onApply(applyEdits(context, uri, info, snapshot, snapshot.from, snapshot.until ?: info.duration))
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) {
                                    error = if (e is IllegalArgumentException && (e.message?.startsWith("Acima") == true ||
                                        e.message?.startsWith("Foto muito") == true)) e.message
                                    else "Não foi possível aplicar. Tente outra qualidade ou recorte."
                                } finally { busy = false }
                            }
                        }
                    }
                }
            }
        }
        if (state.emojis) EmojiSheet(state)
    }
}
