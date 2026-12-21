package app.screenlink.android.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import kotlin.math.min

internal enum class Look(val title: String) {
    Normal("Natural"), Mono("P&B"), Vivid("Vivo"), Warm("Quente"), Cool("Frio")
}

internal sealed interface PhotoMark {
    data class Line(val points: List<Offset>, val color: Int, val width: Float) : PhotoMark
    data class Label(val value: String, val color: Int, val emoji: Boolean, val at: Offset = Offset(.5f, .5f),
        val size: Float = if (emoji) .19f else .09f) : PhotoMark
}

// Coordinates are fractions of the rotated, upright image. This same window drives the
// on-screen preview, the full-resolution bitmap and the Media3 crop in source coordinates.
internal data class Frame(val x: Float, val y: Float, val w: Float, val h: Float) {
    fun unrotate(turns: Int) = when (turns) {
        1 -> Frame(y, 1f - x, h, w)
        2 -> Frame(1f - x, 1f - y, w, h)
        3 -> Frame(1f - y, x, h, w)
        else -> this
    }
}

internal data class Adjustments(
    val turns: Int = 0, val aspect: Float = 0f, val reduced: Boolean = false,
    val zoom: Float = 1f, val x: Float = .5f, val y: Float = .5f,
    val look: Look = Look.Normal, val brightness: Float = 0f, val contrast: Float = 0f,
    val marks: List<PhotoMark> = emptyList(),
    val mute: Boolean = false, val from: Long = 0L, val until: Long? = null
) {
    val changed get() = turns != 0 || aspect != 0f || zoom != 1f || look != Look.Normal ||
        brightness != 0f || contrast != 0f || marks.isNotEmpty() || mute

    fun ratio(width: Int, height: Int) = if (turns % 2 == 0) width.toFloat() / height else height.toFloat() / width

    fun frame(width: Int, height: Int): Frame {
        val ratio = ratio(width, height)
        val factor = if (aspect == 0f) 1f else aspect / ratio
        val w = min(1f, factor) / zoom
        val h = min(1f, 1f / factor) / zoom
        return Frame(x.coerceIn(w / 2, 1f - w / 2), y.coerceIn(h / 2, 1f - h / 2), w, h)
    }

    fun transform(width: Int, height: Int, scale: Float, pan: Offset, pivot: Offset): Adjustments {
        val before = frame(width, height)
        val next = copy(zoom = (zoom * scale).coerceIn(1f, 5f))
        val after = next.frame(width, height)
        val cx = before.x + (pivot.x - .5f) * (before.w - after.w) - pan.x * after.w
        val cy = before.y + (pivot.y - .5f) * (before.h - after.h) - pan.y * after.h
        return next.copy(x = cx.coerceIn(after.w / 2, 1f - after.w / 2),
            y = cy.coerceIn(after.h / 2, 1f - after.h / 2))
    }

    fun colorFilter(): ColorMatrixColorFilter? {
        if (look == Look.Normal && brightness == 0f && contrast == 0f) return null
        val gain = 1f + contrast
        val shift = 128f * (brightness - contrast)
        val warmth = when (look) { Look.Warm -> 15f; Look.Cool -> -15f; else -> 0f }
        val matrix = ColorMatrix()
        matrix.setSaturation(when (look) { Look.Mono -> 0f; Look.Vivid -> 1.48f; else -> 1f })
        matrix.postConcat(ColorMatrix(floatArrayOf(
            gain, 0f, 0f, 0f, shift + warmth,
            0f, gain, 0f, 0f, shift,
            0f, 0f, gain, 0f, shift - warmth,
            0f, 0f, 0f, 1f, 0f
        )))
        return ColorMatrixColorFilter(matrix)
    }
}

internal fun Canvas.renderPhoto(
    source: Bitmap, edits: Adjustments, width: Float, height: Float, emojiFont: Typeface?,
    exifTurns: Int = 0, flipped: Boolean = false
) {
    val swapped = exifTurns % 2 != 0
    val w = if (swapped) source.height else source.width
    val h = if (swapped) source.width else source.height
    val frame = edits.frame(w, h)
    val rotated = edits.turns % 2 != 0
    val rw = if (rotated) h else w
    val rh = if (rotated) w else h
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    save()
    clipRect(0f, 0f, width, height)
    save()
    scale(width / (frame.w * rw), height / (frame.h * rh))
    translate(rw * (.5f + frame.w / 2 - frame.x), rh * (.5f + frame.h / 2 - frame.y))
    rotate(90f * (exifTurns + edits.turns))
    if (flipped) scale(-1f, 1f)
    paint.colorFilter = edits.colorFilter()
    drawBitmap(source, -source.width / 2f, -source.height / 2f, paint)
    restore()
    paint.colorFilter = null
    val base = min(width, height)
    for (mark in edits.marks) {
        when (mark) {
            is PhotoMark.Line -> {
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                paint.strokeWidth = base * mark.width
                paint.color = mark.color
                val path = Path()
                mark.points.forEachIndexed { i, pt ->
                    if (i == 0) path.moveTo(pt.x * width, pt.y * height)
                    else path.lineTo(pt.x * width, pt.y * height)
                }
                if (mark.points.size == 1) drawPoint(mark.points[0].x * width, mark.points[0].y * height, paint)
                else drawPath(path, paint)
            }
            is PhotoMark.Label -> {
                paint.style = Paint.Style.FILL
                paint.typeface = if (mark.emoji) emojiFont else Typeface.DEFAULT_BOLD
                paint.color = mark.color
                paint.textAlign = Paint.Align.CENTER
                paint.textSize = mark.size * base
                val length = paint.measureText(mark.value)
                if (length > width * .96f) paint.textSize *= width * .96f / length
                val tx = mark.at.x * width
                val ty = mark.at.y * height - (paint.ascent() + paint.descent()) / 2
                if (!mark.emoji) {
                    paint.strokeWidth = paint.textSize * .065f
                    paint.style = Paint.Style.STROKE
                    paint.color = if (mark.color == android.graphics.Color.BLACK) -1 else android.graphics.Color.BLACK
                    drawText(mark.value, tx, ty, paint)
                    paint.style = Paint.Style.FILL
                    paint.color = mark.color
                }
                drawText(mark.value, tx, ty, paint)
            }
        }
    }
    restore()
}
