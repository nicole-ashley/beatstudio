package kiwi.ashley.nicole.beatstudio.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import android.net.Uri

/** [Images] with BitmapFactory and Canvas. */
class AndroidImages(private val context: Context) : Images {
    override fun decode(ref: DocRef, minSide: Int): Pixels? = decodeSampled(context, ref.toUri(), minSide)?.toPixels()

    override fun decode(bytes: ByteArray): Pixels? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.toPixels()

    override fun titleCard(title: String, artist: String, size: Int): Pixels {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val background = Paint().apply {
            shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), 0xFF1B1B26.toInt(), 0xFF2E8C88.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), background)
        // Sizes for a 512 pixel cover, scaled to [size].
        val scale = size / 512f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 56f * scale
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val artistPaint = Paint(titlePaint).apply {
            textSize = 36f * scale
            typeface = Typeface.DEFAULT
            color = 0xFFDDDDE8.toInt()
        }
        fun fit(text: String, paint: Paint): String {
            var t = text
            while (t.length > 1 && paint.measureText(t) > size - 48 * scale) t = t.dropLast(2) + "…"
            return t
        }
        canvas.drawText(fit(title, titlePaint), size / 2f, size / 2f, titlePaint)
        if (artist.isNotBlank()) canvas.drawText(fit(artist, artistPaint), size / 2f, size / 2f + 60f * scale, artistPaint)
        return bitmap.toPixels()
    }

    override fun bitmap(pixels: Pixels): ImageBitmap =
        Bitmap.createBitmap(pixels.argb, pixels.width, pixels.height, Bitmap.Config.ARGB_8888).asImageBitmap()

    private fun Bitmap.toPixels(): Pixels {
        val argb = IntArray(width * height)
        getPixels(argb, 0, width, 0, 0, width, height)
        val pixels = Pixels(width, height, argb)
        recycle()
        return pixels
    }
}

/**
 * The picture at [uri], decoded at a power-of-two fraction of its size that keeps its short side
 * at [minSide] pixels or more, so a large photo never needs its full size in memory. Null when it
 * cannot be read. Blocking: call off the main thread.
 */
private fun decodeSampled(context: Context, uri: Uri, minSide: Int): Bitmap? = try {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val shortSide = minOf(bounds.outWidth, bounds.outHeight)
    if (shortSide <= 0) {
        null
    } else {
        var sample = 1
        while (shortSide / (sample * 2) >= minSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
} catch (e: Exception) {
    null
}
