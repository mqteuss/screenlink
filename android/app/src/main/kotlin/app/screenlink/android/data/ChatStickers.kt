package app.screenlink.android.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import java.io.File
import java.util.UUID

internal const val STICKER_NAME = "screenlink-sticker.webp"
internal const val STICKER_SIZE = 384
internal enum class StickerShape(val label: String) {
    FIT("Inteira"), SQUARE("Quadrada"), CIRCLE("Redonda")
}

internal fun stickerDirectory(context: Context, owner: String): File =
    File(context.filesDir, "stickers/" + UUID.nameUUIDFromBytes(owner.toByteArray()))

internal fun loadStickerSource(context: Context, uri: Uri): Bitmap {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 1024).coerceAtLeast(1))
        }
    }
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
    opts.inJustDecodeBounds = false
    opts.inSampleSize = (maxOf(opts.outWidth, opts.outHeight) / 1024).coerceAtLeast(1)
    return checkNotNull(resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) })
}

internal fun makeSticker(source: Bitmap, shape: StickerShape): Bitmap {
    val size = STICKER_SIZE.toFloat()
    val scale = size / if (shape == StickerShape.FIT) maxOf(source.width, source.height) else minOf(source.width, source.height)
    val x = (size - source.width * scale) / 2
    val y = (size - source.height * scale) / 2
    val bitmap = Bitmap.createBitmap(STICKER_SIZE, STICKER_SIZE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    if (shape == StickerShape.CIRCLE) {
        canvas.clipPath(Path().apply { addCircle(size / 2, size / 2, size / 2, Path.Direction.CW) })
    }
    canvas.drawBitmap(source, null, RectF(x, y, size - x, size - y), Paint(Paint.FILTER_BITMAP_FLAG))
    return bitmap
}

@Suppress("DEPRECATION")
internal fun saveSticker(directory: File, bitmap: Bitmap): File {
    directory.mkdirs()
    val file = File(directory, "mine-${System.currentTimeMillis()}-${UUID.randomUUID()}.webp")
    val temp = File.createTempFile("new", ".tmp", directory)
    try {
        temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.WEBP, 95, it)) }
        check(temp.renameTo(file))
    } finally {
        temp.delete()
    }
    return file
}
