package kiwi.ashley.nicole.beatstudio.core.image

/**
 * ETC1 texture encoder. Gives the same bytes as Android's `android.opengl.ETC1.encodeImage`
 * (the AOSP etc1 encoder, Apache-2.0), so covers stay the same as before it moved here.
 *
 * Each 4 x 4 block is tried as two 2 x 4 halves and as two 4 x 2 halves, with differential base
 * colours when the two halves are close enough and individual ones otherwise, and every modifier
 * table; the combination with the smallest weighted error (green 6, red 3, blue 1) is kept.
 */
object Etc1 {
    private val MODIFIERS = intArrayOf(
        2, 8, -2, -8,
        5, 17, -5, -17,
        9, 29, -9, -29,
        13, 42, -13, -42,
        18, 60, -18, -60,
        24, 80, -24, -80,
        33, 106, -33, -106,
        47, 183, -47, -183,
    )
    private val Y_MASK = intArrayOf(0x0, 0xf, 0xff, 0xfff, 0xffff)
    private val X_MASK = intArrayOf(0x0, 0x1111, 0x3333, 0x7777, 0xffff)

    /** Bytes [encode] returns for a [width] x [height] picture: 8 per 4 x 4 block. */
    fun encodedSize(width: Int, height: Int): Int = (((width + 3) and 3.inv()) * ((height + 3) and 3.inv())) shr 1

    /**
     * Encodes [rgb], 3 bytes per pixel (red, green, blue), rows [stride] bytes apart, top row first.
     * Blocks are written left to right, then top to bottom.
     */
    fun encode(rgb: ByteArray, width: Int, height: Int, stride: Int = width * 3): ByteArray {
        require(width > 0 && height > 0) { "Empty picture" }
        require(rgb.size >= stride * (height - 1) + width * 3) { "Expected ${width}x$height RGB pixels" }
        val out = ByteArray(encodedSize(width, height))
        val block = IntArray(48)
        var o = 0
        for (y in 0 until (height + 3) / 4 * 4 step 4) {
            val yEnd = minOf(height - y, 4)
            for (x in 0 until (width + 3) / 4 * 4 step 4) {
                val xEnd = minOf(width - x, 4)
                val mask = Y_MASK[yEnd] and X_MASK[xEnd]
                for (cy in 0 until yEnd) {
                    val p = x * 3 + stride * (y + cy)
                    for (i in 0 until xEnd * 3) block[cy * 12 + i] = rgb[p + i].toInt() and 0xff
                }
                val (high, low) = encodeBlock(block, mask)
                writeBigEndian(out, o, high)
                writeBigEndian(out, o + 4, low)
                o += 8
            }
        }
        return out
    }

    private class Candidate(var high: Int, var low: Int, var score: Long) {
        fun copyFrom(other: Candidate) {
            high = other.high
            low = other.low
            score = other.score
        }
    }

    /** [pixels]: 16 RGB pixels, row by row; bit x + 4y of [mask] marks the pixels that exist. */
    private fun encodeBlock(pixels: IntArray, mask: Int): Pair<Int, Int> {
        val colors = IntArray(6)
        val flippedColors = IntArray(6)
        averageHalf(pixels, mask, colors, 0, flipped = false, second = false)
        averageHalf(pixels, mask, colors, 3, flipped = false, second = true)
        averageHalf(pixels, mask, flippedColors, 0, flipped = true, second = false)
        averageHalf(pixels, mask, flippedColors, 3, flipped = true, second = true)
        val a = encodeBlockWith(pixels, mask, colors, flipped = false)
        val b = encodeBlockWith(pixels, mask, flippedColors, flipped = true)
        val best = if (a.score > b.score) b else a
        return best.high to best.low
    }

    /** Calls [visit] with the index (x + 4y) of each pixel of one half that exists, in the encoder's order. */
    private inline fun forEachInHalf(mask: Int, flipped: Boolean, second: Boolean, visit: (i: Int, bit: Int) -> Unit) {
        if (flipped) {
            val by = if (second) 2 else 0
            for (y in 0 until 2) {
                val yy = by + y
                for (x in 0 until 4) {
                    val i = x + 4 * yy
                    if (mask and (1 shl i) != 0) visit(i, yy + x * 4)
                }
            }
        } else {
            val bx = if (second) 2 else 0
            for (y in 0 until 4) {
                for (x in 0 until 2) {
                    val xx = bx + x
                    val i = xx + 4 * y
                    if (mask and (1 shl i) != 0) visit(i, y + xx * 4)
                }
            }
        }
    }

    private fun averageHalf(pixels: IntArray, mask: Int, out: IntArray, at: Int, flipped: Boolean, second: Boolean) {
        var r = 0
        var g = 0
        var b = 0
        forEachInHalf(mask, flipped, second) { i, _ ->
            r += pixels[i * 3]
            g += pixels[i * 3 + 1]
            b += pixels[i * 3 + 2]
        }
        // Always over 8 pixels, as the reference encoder does.
        out[at] = ((r + 4) shr 3) and 0xff
        out[at + 1] = ((g + 4) shr 3) and 0xff
        out[at + 2] = ((b + 4) shr 3) and 0xff
    }

    private fun encodeBlockWith(pixels: IntArray, mask: Int, colors: IntArray, flipped: Boolean): Candidate {
        val base = IntArray(6)
        val originalHigh = (if (flipped) 1 else 0) or encodeBaseColors(base, colors)
        val best = Candidate(originalHigh, 0, UINT_MAX)
        val temp = Candidate(0, 0, 0)
        for (t in 0 until 8) {
            temp.high = originalHigh or (t shl 5)
            temp.low = 0
            temp.score = 0
            encodeHalf(pixels, mask, temp, flipped, second = false, base, 0, t)
            if (best.score > temp.score) best.copyFrom(temp)
        }
        val firstHalf = Candidate(best.high, best.low, best.score)
        for (t in 0 until 8) {
            temp.high = firstHalf.high or (t shl 2)
            temp.low = firstHalf.low
            temp.score = firstHalf.score
            encodeHalf(pixels, mask, temp, flipped, second = true, base, 3, t)
            if (t == 0 || best.score > temp.score) best.copyFrom(temp)
        }
        return best
    }

    private fun encodeHalf(pixels: IntArray, mask: Int, c: Candidate, flipped: Boolean, second: Boolean, base: IntArray, at: Int, table: Int) {
        var score = c.score
        forEachInHalf(mask, flipped, second) { i, bit ->
            score += chooseModifier(base, at, pixels, i * 3, c, bit, table * 4)
        }
        c.score = score and UINT_MAX
    }

    private fun chooseModifier(base: IntArray, at: Int, pixels: IntArray, p: Int, c: Candidate, bit: Int, table: Int): Long {
        var bestScore = UINT_MAX
        var bestIndex = 0
        val pixelR = pixels[p]
        val pixelG = pixels[p + 1]
        val pixelB = pixels[p + 2]
        for (i in 0 until 4) {
            val modifier = MODIFIERS[table + i]
            var score = 6L * square(clamp(base[at + 1] + modifier) - pixelG)
            if (score >= bestScore) continue
            score += 3L * square(clamp(base[at] + modifier) - pixelR)
            if (score >= bestScore) continue
            score += square(clamp(base[at + 2] + modifier) - pixelB).toLong()
            if (score < bestScore) {
                bestScore = score
                bestIndex = i
            }
        }
        c.low = c.low or ((((bestIndex shr 1) shl 16) or (bestIndex and 1)) shl bit)
        return bestScore
    }

    /** Fills [base] with the two decoded base colours and returns their bits of the block's high word. */
    private fun encodeBaseColors(base: IntArray, colors: IntArray): Int {
        val r51 = convert8To5(colors[0])
        val g51 = convert8To5(colors[1])
        val b51 = convert8To5(colors[2])
        val dr = convert8To5(colors[3]) - r51
        val dg = convert8To5(colors[4]) - g51
        val db = convert8To5(colors[5]) - b51
        return if (dr in -4..3 && dg in -4..3 && db in -4..3) {
            base[0] = convert5To8(r51)
            base[1] = convert5To8(g51)
            base[2] = convert5To8(b51)
            base[3] = convert5To8(r51 + dr)
            base[4] = convert5To8(g51 + dg)
            base[5] = convert5To8(b51 + db)
            (r51 shl 27) or ((7 and dr) shl 24) or (g51 shl 19) or ((7 and dg) shl 16) or (b51 shl 11) or ((7 and db) shl 8) or 2
        } else {
            val c4 = IntArray(6) { convert8To4(colors[it]) }
            for (i in 0 until 6) base[i] = convert4To8(c4[i])
            (c4[0] shl 28) or (c4[3] shl 24) or (c4[1] shl 20) or (c4[4] shl 16) or (c4[2] shl 12) or (c4[5] shl 8)
        }
    }

    private const val UINT_MAX = 0xffffffffL

    private fun square(x: Int) = x * x

    private fun clamp(x: Int) = x.coerceIn(0, 255)

    private fun convert4To8(b: Int): Int {
        val c = b and 0xf
        return (c shl 4) or c
    }

    private fun convert5To8(b: Int): Int {
        val c = b and 0x1f
        return (c shl 3) or (c shr 2)
    }

    private fun divideBy255(d: Int) = (d + 128 + (d shr 8)) shr 8

    private fun convert8To4(b: Int) = divideBy255((b and 0xff) * 15)

    private fun convert8To5(b: Int) = divideBy255((b and 0xff) * 31)

    private fun writeBigEndian(out: ByteArray, at: Int, d: Int) {
        out[at] = (d ushr 24).toByte()
        out[at + 1] = (d ushr 16).toByte()
        out[at + 2] = (d ushr 8).toByte()
        out[at + 3] = d.toByte()
    }
}
