package kiwi.ashley.nicole.beatstudio.player

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri

/** The cover's main colour: the average of its more colourful pixels, from a small copy of it. */
fun coverColour(context: Context, uri: Uri): Int? = runCatching {
    val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 16 }) } ?: return null
    var r = 0.0; var g = 0.0; var b = 0.0; var weight = 0.0
    val hsv = FloatArray(3)
    for (y in 0 until bmp.height) for (x in 0 until bmp.width) {
        val p = bmp.getPixel(x, y)
        android.graphics.Color.colorToHSV(p, hsv)
        // Grey, black and white pixels count little.
        val w = (hsv[1] * hsv[2]).toDouble().let { it * it } + 0.01
        r += w * ((p shr 16) and 0xFF); g += w * ((p shr 8) and 0xFF); b += w * (p and 0xFF); weight += w
    }
    bmp.recycle()
    if (weight == 0.0) null else ((r / weight).toInt() shl 16) or ((g / weight).toInt() shl 8) or (b / weight).toInt()
}.getOrNull()
