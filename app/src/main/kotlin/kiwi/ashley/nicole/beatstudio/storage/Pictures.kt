package kiwi.ashley.nicole.beatstudio.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri

/**
 * The picture at [uri], decoded at a power-of-two fraction of its size that keeps its short side
 * at [minSide] pixels or more, so a large photo never needs its full size in memory. Null when it
 * cannot be read. Blocking: call off the main thread.
 */
fun decodeSampled(context: Context, uri: Uri, minSide: Int): Bitmap? = try {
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
