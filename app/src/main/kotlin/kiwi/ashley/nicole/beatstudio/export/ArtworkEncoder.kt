package kiwi.ashley.nicole.beatstudio.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.opengl.ETC1
import kiwi.ashley.nicole.beatstudio.core.export.ArtworkBundle
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Makes the cover picture for an artwork bundle: 512 x 512, ETC1. */
object ArtworkEncoder {
    private const val SIZE = ArtworkBundle.SIZE

    /** Any picture Android can read (PNG, JPEG, WebP...), scaled to fill the square (the long side is cropped). */
    fun fromPicture(context: Context, uri: Uri): ByteArray {
        val source = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: throw IllegalArgumentException("Cannot read this picture")
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val scale = maxOf(SIZE.toFloat() / source.width, SIZE.toFloat() / source.height)
        val w = source.width * scale
        val h = source.height * scale
        val left = (SIZE - w) / 2f
        val top = (SIZE - h) / 2f
        canvas.drawBitmap(source, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
        source.recycle()
        return etc1(bitmap)
    }

    /** A plain cover with the title and artist, for songs without a picture. */
    fun placeholder(title: String, artist: String): ByteArray {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val background = Paint().apply {
            shader = LinearGradient(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), 0xFF1B1B26.toInt(), 0xFF2E8C88.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), background)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 56f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val artistPaint = Paint(titlePaint).apply {
            textSize = 36f
            typeface = Typeface.DEFAULT
            color = 0xFFDDDDE8.toInt()
        }
        fun fit(text: String, paint: Paint): String {
            var t = text
            while (t.length > 1 && paint.measureText(t) > SIZE - 48) t = t.dropLast(2) + "…"
            return t
        }
        canvas.drawText(fit(title.ifBlank { "Custom song" }, titlePaint), SIZE / 2f, SIZE / 2f, titlePaint)
        if (artist.isNotBlank()) canvas.drawText(fit(artist, artistPaint), SIZE / 2f, SIZE / 2f + 60f, artistPaint)
        return etc1(bitmap)
    }

    /** ETC1 blocks, bottom row first as Unity stores textures. */
    private fun etc1(bitmap: Bitmap): ByteArray {
        val pixels = IntArray(SIZE * SIZE)
        bitmap.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        bitmap.recycle()
        val rgb = ByteBuffer.allocateDirect(SIZE * SIZE * 3).order(ByteOrder.nativeOrder())
        for (y in SIZE - 1 downTo 0) {
            for (x in 0 until SIZE) {
                val p = pixels[y * SIZE + x]
                rgb.put((p shr 16).toByte())
                rgb.put((p shr 8).toByte())
                rgb.put(p.toByte())
            }
        }
        rgb.position(0)
        val encoded = ByteBuffer.allocateDirect(ETC1.getEncodedDataSize(SIZE, SIZE)).order(ByteOrder.nativeOrder())
        ETC1.encodeImage(rgb, SIZE, SIZE, 3, SIZE * 3, encoded)
        encoded.position(0)
        return ByteArray(encoded.capacity()).also { encoded.get(it) }
    }
}
