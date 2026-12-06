package kiwi.ashley.nicole.beatstudio.core

import kotlin.math.floor
import kotlin.math.roundToInt

/** A colour as hue (0 to 360), saturation and value (0 to 1). */
data class Hsv(val hue: Float, val saturation: Float, val value: Float) {
    /** The colour as 0xRRGGBB, each channel rounded to the nearest step. */
    fun toRgb(): Int {
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val top = (v * 255).roundToInt()
        if (s <= 1f / 4096) return (top shl 16) or (top shl 8) or top
        val h = if (hue < 0f || hue >= 360f) 0f else hue / 60f
        val sector = floor(h).toInt()
        val f = h - sector
        val p = ((1 - s) * v * 255).roundToInt()
        val q = ((1 - s * f) * v * 255).roundToInt()
        val t = ((1 - s * (1 - f)) * v * 255).roundToInt()
        val (r, g, b) = when (sector) {
            0 -> Triple(top, t, p)
            1 -> Triple(q, top, p)
            2 -> Triple(p, top, t)
            3 -> Triple(p, q, top)
            4 -> Triple(t, p, top)
            else -> Triple(top, p, q)
        }
        return (r shl 16) or (g shl 8) or b
    }

    companion object {
        /** [rgb] (0xRRGGBB; any alpha is ignored) as hue, saturation and value. Greys have hue 0. */
        fun of(rgb: Int): Hsv {
            val r = (rgb shr 16) and 0xFF
            val g = (rgb shr 8) and 0xFF
            val b = rgb and 0xFF
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val delta = max - min
            if (delta == 0) return Hsv(0f, 0f, max / 255f)
            val sector = when (max) {
                r -> (g - b).toFloat() / delta
                g -> 2 + (b - r).toFloat() / delta
                else -> 4 + (r - g).toFloat() / delta
            }
            val hue = (sector * 60).let { if (it < 0) it + 360 else it }
            return Hsv(hue, delta.toFloat() / max, max / 255f)
        }
    }
}
