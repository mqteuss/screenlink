package app.screenlink.android.ui.screens

import android.graphics.Bitmap
import android.graphics.Typeface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer

@Composable
internal fun ReviewPreview(
    state: ReviewState, source: Source, photo: Bitmap?, font: Typeface?, player: ExoPlayer?
) {
    val edits = state.edits
    val width = photo?.width ?: source.width
    val height = photo?.height ?: source.height
    val ratio = if (edits.aspect == 0f) edits.ratio(width, height) else edits.aspect
    val draw = state.tool == Tool.Draw
    val labelMode = state.tool == Tool.Text || state.tool == Tool.Emoji
    Box(Modifier.aspectRatio(ratio).clipToBounds()
        .semantics { contentDescription = if (photo != null) "Prévia da foto" else "Prévia do vídeo" }
        .pointerInput(state) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                state.endGesture()
            }
        }
        .pointerInput(state, state.tool, width, height) {
            fun fraction(p: Offset) = Offset(p.x / size.width, p.y / size.height)
            if (draw) {
                var line: PhotoMark.Line? = null
                detectDragGestures(
                    onDragStart = { p ->
                        line = PhotoMark.Line(listOf(fraction(p)), state.ink, state.pen)
                        state.change(state.edits.copy(marks = state.edits.marks + checkNotNull(line)))
                    },
                    onDragCancel = { line = null }, onDragEnd = { line = null }
                ) { change, _ ->
                    change.consume()
                    line?.let { current ->
                        val updated = current.copy(points = current.points + fraction(change.position))
                        line = updated
                        state.replaceLast(updated)
                    }
                }
            } else detectTransformGestures { centroid, pan, scale, _ ->
                val before = state.edits
                val label = before.marks.lastOrNull() as? PhotoMark.Label
                if (labelMode && label != null) {
                    val at = label.at + fraction(pan)
                    state.change(before.copy(marks = before.marks.dropLast(1) + label.copy(
                        at = Offset(at.x.coerceIn(0f, 1f), at.y.coerceIn(0f, 1f)),
                        size = (label.size * scale).coerceIn(.035f, .65f)
                    )), "labelMove")
                } else {
                    state.change(before.transform(width, height, scale, fraction(pan), fraction(centroid)), "pan")
                }
            }
        }) {
        if (photo != null) {
            Canvas(Modifier.fillMaxSize()) {
                drawIntoCanvas { it.nativeCanvas.renderPhoto(photo, edits, size.width, size.height, font) }
            }
        } else if (player != null) {
            // A texture lets us pan/zoom without recreating the decoder or seeking on every frame.
            AndroidView(factory = { context ->
                TextureView(context).also { player.setVideoTextureView(it) }
            }, modifier = Modifier.fillMaxSize().graphicsLayer {
                val frame = edits.frame(width, height)
                rotationZ = edits.turns * 90f
                if (edits.turns % 2 == 0) {
                    scaleX = 1f / frame.w
                    scaleY = 1f / frame.h
                } else {
                    scaleX = size.height / (size.width * frame.h)
                    scaleY = size.width / (size.height * frame.w)
                }
                translationX = (.5f - frame.x) * size.width / frame.w
                translationY = (.5f - frame.y) * size.height / frame.h
            })
        }
    }
}
