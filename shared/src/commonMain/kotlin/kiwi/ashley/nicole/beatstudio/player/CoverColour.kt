package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.Images

/** The cover's main colour (0xRRGGBB): the average of its more colourful pixels, from a small copy of it. */
fun coverColour(images: Images, ref: DocRef): Int? = runCatching {
    val picture = images.decode(ref, minSide = 64) ?: return null
    var r = 0.0; var g = 0.0; var b = 0.0; var weight = 0.0
    for (p in picture.argb) {
        val red = (p shr 16) and 0xFF
        val green = (p shr 8) and 0xFF
        val blue = p and 0xFF
        // Saturation times value (HSV): grey, black and white pixels count little.
        val max = maxOf(red, green, blue)
        val min = minOf(red, green, blue)
        val sv = if (max == 0) 0.0 else (max - min).toDouble() / max * (max / 255.0)
        val w = sv * sv + 0.01
        r += w * red; g += w * green; b += w * blue; weight += w
    }
    if (weight == 0.0) null else ((r / weight).toInt() shl 16) or ((g / weight).toInt() shl 8) or (b / weight).toInt()
}.getOrNull()
