package app.screenlink.android.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.*
import androidx.media3.transformer.Composition
import app.screenlink.android.ui.theme.ScreenLinkColors as C
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import kotlinx.coroutines.*

private const val MEDIA_LIMIT = 12 * 1024 * 1024L

private fun Context.composerFile(extension: String): File {
    val folder = File(cacheDir, "composer").apply { mkdirs() }
    val expiry = System.currentTimeMillis() - 7 * 86400000L
    folder.listFiles()?.filter { it.lastModified() < expiry }?.forEach { it.delete() }
    return File.createTempFile("sl-", extension, folder)
}

private fun Context.contentUri(file: File) = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)

@Composable
internal fun CaptureMenu(onClose: () -> Unit, onResult: (List<Uri>) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var target by rememberSaveable { mutableStateOf<Uri?>(null) }
    var preparing by remember { mutableStateOf(false) }
    fun complete(ok: Boolean) {
        val uri = target
        if (uri != null && ok) onResult(listOf(uri))
        else if (uri != null) runCatching { context.contentResolver.delete(uri, null, null) }
        onClose()
    }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), ::complete)
    val movie = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo(), ::complete)
    fun capture(video: Boolean) {
        if (preparing) return
        preparing = true
        scope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { context.contentUri(context.composerFile(if (video) ".mp4" else ".jpg")) }
                target = uri
                if (video) movie.launch(uri) else photo.launch(uri)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                onError("Não foi possível abrir a câmera.")
                complete(false)
            }
        }
    }
    if (target == null) Dialog(onDismissRequest = onClose) {
        Column(Modifier.clip(RoundedCornerShape(24.dp)).background(C.SurfaceFloating).padding(12.dp)) {
            listOf(false, true).forEach { video ->
                Row(Modifier.fillMaxWidth().clickable(enabled = !preparing) { capture(video) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(if (video) Icons.Rounded.Videocam else Icons.Rounded.PhotoCamera, null)
                    Text(if (video) "Gravar vídeo" else "Tirar foto")
                }
            }
        }
    }
}

internal data class Source(val mime: String, val width: Int, val height: Int, val duration: Long, val size: Long) {
    val video get() = duration > 0
}

internal fun sourceInfo(context: Context, uri: Uri): Source {
    val resolver = context.contentResolver
    val mime = resolver.getType(uri).orEmpty()
    val size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
    if (mime.startsWith("video/")) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, uri)
            fun number(key: Int) = reader.extractMetadata(key)?.toIntOrNull() ?: 0
            val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val rotated = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            val duration = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
            require(duration > 0 && w > 0 && h > 0)
            return Source(mime, if (rotated) h else w, if (rotated) w else h, duration.toLong(), size)
        } finally { reader.release() }
    }
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
    require(opts.outWidth > 0)
    return Source(mime, opts.outWidth, opts.outHeight, 0L, size)
}

@Volatile private var editorEmojiFont: Typeface? = null
internal fun emojiTypeface(context: Context): Typeface = editorEmojiFont
    ?: Typeface.createFromAsset(context.assets, "NotoColorEmoji.ttf").also { editorEmojiFont = it }


internal fun photoBitmap(context: Context, uri: Uri, edge: Int, edits: Adjustments): Bitmap {
    val resolver = context.contentResolver
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
    val originalEdge = maxOf(options.outWidth, options.outHeight)
    if (edge > 2000 && options.outWidth.toLong() * options.outHeight > 16000000L) {
        throw IllegalArgumentException("Foto muito grande para editar em alta resolução. Use Reduzida.")
    }
    options.inJustDecodeBounds = false
    while (originalEdge / options.inSampleSize.coerceAtLeast(1) > edge * 2) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    val source = checkNotNull(resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) })
    val exif = runCatching { resolver.openInputStream(uri)?.use { androidx.exifinterface.media.ExifInterface(it) } }.getOrNull()
    val exifTurns = (exif?.rotationDegrees ?: 0) / 90
    val w = if (exifTurns % 2 == 0) source.width else source.height
    val h = if (exifTurns % 2 == 0) source.height else source.width
    val frame = edits.frame(w, h)
    val width = frame.w * (if (edits.turns % 2 == 0) w else h)
    val height = frame.h * (if (edits.turns % 2 == 0) h else w)
    val scale = minOf(1f, edge.toFloat() / maxOf(width, height))
    if (scale == 1f && !edits.changed && exifTurns == 0 && exif?.isFlipped != true) return source
    try {
        val output = Bitmap.createBitmap((width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val emoji = if (edits.marks.any { it is PhotoMark.Label && it.emoji }) emojiTypeface(context) else null
        android.graphics.Canvas(output).renderPhoto(source, edits, output.width.toFloat(), output.height.toFloat(),
            emoji, exifTurns, exif?.isFlipped == true)
        return output
    } finally { source.recycle() }
}

@UnstableApi
private fun videoEffects(source: Source, edits: Adjustments): List<Effect> = buildList {
    val frame = edits.frame(source.width, source.height)
    if (edits.aspect > 0f || edits.zoom > 1f) {
        val crop = frame.unrotate(edits.turns)
        val cx = 2 * crop.x - 1
        val cy = 1 - 2 * crop.y
        add(Crop(maxOf(-1f, cx - crop.w), minOf(1f, cx + crop.w),
            maxOf(-1f, cy - crop.h), minOf(1f, cy + crop.h)))
    }
    if (edits.turns != 0) add(ScaleAndRotateTransformation.Builder().setRotationDegrees(-90f * edits.turns).build())
    val height = frame.h * (if (edits.turns % 2 == 0) source.height else source.width)
    if (edits.reduced && height > 720) add(Presentation.createForHeight(720))
}

@UnstableApi
private suspend fun exportVideo(context: Context, item: MediaItem, effects: List<Effect>, reduced: Boolean, mute: Boolean, file: File) =
    suspendCancellableCoroutine { result ->
        val builder = Transformer.Builder(context)
        if (reduced) builder.setVideoMimeType(MimeTypes.VIDEO_H264)
            .setEncoderFactory(DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(1_500_000).build()).build())
        val transformer = builder.addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                if (result.isActive) result.resume(Unit)
            }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                if (result.isActive) result.resumeWithException(exportException)
            }
        }).build()
        result.invokeOnCancellation { android.os.Handler(context.mainLooper).post { transformer.cancel(); file.delete() } }
        transformer.start(EditedMediaItem.Builder(item).setRemoveAudio(mute).setEffects(Effects(emptyList(), effects)).build(), file.path)
    }

private fun Uri.original() = buildUpon().fragment("sl-original").build()

@UnstableApi
internal suspend fun applyEdits(context: Context, uri: Uri, source: Source, edits: Adjustments, start: Long, end: Long): Uri {
    val trimmed = start > 0 || end < source.duration
    val compatible = source.video || source.mime in setOf("image/jpeg", "image/png", "image/webp")
    if (!edits.reduced && !edits.changed && !trimmed && compatible) {
        require(source.size <= MEDIA_LIMIT) { "Acima de 12 MB. Reduza a qualidade ou recorte a mídia." }
        return if (source.video) uri else uri.original()
    }
    val output = withContext(Dispatchers.IO) {
        context.composerFile(if (source.video) ".mp4" else if (source.mime == "image/png" && !edits.reduced) ".png" else ".jpg")
    }
    try {
        if (source.video) {
            val item = MediaItem.Builder().setUri(uri).apply {
                if (trimmed) setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(start).setEndPositionMs(end).build())
            }.build()
            exportVideo(context, item, videoEffects(source, edits), edits.reduced, edits.mute, output)
        } else withContext(Dispatchers.IO) {
            val image = photoBitmap(context, uri, if (edits.reduced) 1440 else 32768, edits)
            try {
                output.outputStream().use {
                    val format = if (output.extension == "png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    check(image.compress(format, if (edits.reduced) 78 else 97, it))
                }
            } finally { image.recycle() }
        }
        require(output.length() in 1..MEDIA_LIMIT) { "Acima de 12 MB. Reduza a qualidade ou encurte a mídia." }
        if (edits.reduced && !edits.changed && !trimmed && compatible && source.size in 1..output.length()) {
            output.delete()
            return if (source.video) uri else uri.original()
        }
        return context.contentUri(output).original()
    } catch (error: Exception) {
        output.delete()
        throw error
    }
}
