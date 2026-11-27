package app.beatcomposer.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.opengl.ETC1
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Turns a picture into ETC1 texture data for an artwork bundle. */
object ArtworkEncoder {
    /**
     * Scales [uri]'s picture to fill [width] x [height] (cropping the long side) and encodes it as
     * ETC1, bottom row first as Unity stores textures.
     */
    fun encode(context: Context, uri: Uri, width: Int, height: Int): ByteArray {
        val source = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: throw IllegalArgumentException("Cannot read this picture")
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(1f, -1f, width / 2f, height / 2f) // Unity textures start at the bottom row
        val scale = maxOf(width.toFloat() / source.width, height.toFloat() / source.height)
        val w = source.width * scale
        val h = source.height * scale
        val left = (width - w) / 2f
        val top = (height - h) / 2f
        canvas.drawBitmap(source, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
        source.recycle()

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        val rgb = ByteBuffer.allocateDirect(width * height * 3).order(ByteOrder.nativeOrder())
        for (p in pixels) {
            rgb.put((p shr 16).toByte())
            rgb.put((p shr 8).toByte())
            rgb.put(p.toByte())
        }
        rgb.position(0)
        val encoded = ByteBuffer.allocateDirect(ETC1.getEncodedDataSize(width, height)).order(ByteOrder.nativeOrder())
        ETC1.encodeImage(rgb, width, height, 3, width * 3, encoded)
        encoded.position(0)
        return ByteArray(encoded.capacity()).also { encoded.get(it) }
    }
}
