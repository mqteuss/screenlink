package app.screenlink.android.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class StickerTransparencyTest {
    @Test fun roundTripKeepsTransparentPixelsInAllCrops() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "stickers-").toFile()
        try {
            val source = Bitmap.createBitmap(100, 60, Bitmap.Config.ARGB_8888)
            source.eraseColor(Color.MAGENTA)
            for (x in 40..60) for (y in 20..40) source.setPixel(x, y, Color.TRANSPARENT)
            StickerShape.entries.forEach { shape ->
                val file = saveSticker(dir, makeSticker(source, shape))
                val result = BitmapFactory.decodeFile(file.path)
                assertEquals(STICKER_SIZE, result.width)
                assertEquals(0, Color.alpha(result.getPixel(192, 192)))
                assertEquals(if (shape == StickerShape.SQUARE) 255 else 0, Color.alpha(result.getPixel(1, 1)))
                assertEquals(255, Color.alpha(result.getPixel(64, 192)))
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
