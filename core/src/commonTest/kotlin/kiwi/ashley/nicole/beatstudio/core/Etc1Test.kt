package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.export.ArtworkBundle
import kiwi.ashley.nicole.beatstudio.core.image.Etc1
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Etc1Test {
    /** Decodes ETC1 [data] to RGB, following the format's specification (OES_compressed_ETC1_RGB8_texture). */
    private fun decode(data: ByteArray, width: Int, height: Int): IntArray {
        val tables = arrayOf(
            intArrayOf(2, 8), intArrayOf(5, 17), intArrayOf(9, 29), intArrayOf(13, 42),
            intArrayOf(18, 60), intArrayOf(24, 80), intArrayOf(33, 106), intArrayOf(47, 183),
        )
        val out = IntArray(width * height * 3)
        val blocksWide = (width + 3) / 4
        for (b in 0 until data.size / 8) {
            fun byte(i: Int) = data[b * 8 + i].toInt() and 0xff
            val high = (byte(0) shl 24) or (byte(1) shl 16) or (byte(2) shl 8) or byte(3)
            val low = (byte(4) shl 24) or (byte(5) shl 16) or (byte(6) shl 8) or byte(7)
            val base = Array(2) { IntArray(3) }
            for (c in 0 until 3) {
                val shift = 27 - 8 * c
                if (high and 2 != 0) {
                    val c1 = (high ushr shift) and 0x1f
                    val d = ((high ushr (shift - 3)) and 7).let { if (it >= 4) it - 8 else it }
                    base[0][c] = (c1 shl 3) or (c1 shr 2)
                    val c2 = c1 + d
                    base[1][c] = (c2 shl 3) or (c2 shr 2)
                } else {
                    val c1 = (high ushr (shift + 1)) and 0xf
                    val c2 = (high ushr (shift - 3)) and 0xf
                    base[0][c] = c1 * 17
                    base[1][c] = c2 * 17
                }
            }
            val flipped = high and 1 != 0
            val table = intArrayOf((high ushr 5) and 7, (high ushr 2) and 7)
            val bx = b % blocksWide * 4
            val by = b / blocksWide * 4
            for (x in 0 until 4) for (y in 0 until 4) {
                val half = if (flipped) (if (y >= 2) 1 else 0) else (if (x >= 2) 1 else 0)
                val bit = x * 4 + y
                val lsb = (low ushr bit) and 1
                val msb = (low ushr (bit + 16)) and 1
                val magnitude = tables[table[half]][lsb]
                val modifier = if (msb == 1) -magnitude else magnitude
                val px = bx + x
                val py = by + y
                if (px >= width || py >= height) continue
                for (c in 0 until 3) out[(py * width + px) * 3 + c] = (base[half][c] + modifier).coerceIn(0, 255)
            }
        }
        return out
    }

    private fun meanError(rgb: ByteArray, decoded: IntArray): Double =
        rgb.indices.sumOf { abs((rgb[it].toInt() and 0xff) - decoded[it]).toDouble() } / rgb.size

    /**
     * The test pictures the reference files were made from: [kind] 0 is noise, 1 a gradient with
     * light noise, 2 8 x 8 cells of flat colour. A 32-bit LCG gives the same numbers as the C
     * program that made them.
     */
    private fun picture(kind: Int, w: Int, h: Int): ByteArray {
        var s = 1 + kind
        fun rnd(): Int {
            s = s * 1103515245 + 12345
            return (s ushr 16) and 255
        }
        val cells = Array(64) { IntArray(3) { rnd() } }
        val rgb = ByteArray(w * h * 3)
        var p = 0
        for (y in 0 until h) for (x in 0 until w) for (c in 0 until 3) {
            val v = when (kind) {
                0 -> rnd()
                1 -> (if (c == 0) x * 4 else if (c == 1) y * 4 else (x + y) * 2) + (rnd() and 7)
                else -> cells[((y / 8) * 8 + x / 8) and 63][c]
            }
            rgb[p++] = minOf(v, 255).toByte()
        }
        return rgb
    }

    /**
     * Same bytes as Android's encoder. The files in etc1/ come from AOSP's etc1.cpp (the code
     * behind android.opengl.ETC1), compiled on a PC and run on [picture].
     */
    @Test
    fun `matches the Android encoder byte for byte`() {
        for (kind in 0..2) for ((w, h) in listOf(64 to 64, 37 to 21)) {
            val name = "etc1/k$kind-${w}x$h.etc1"
            assertContentEquals(TestResources.bytes(name), Etc1.encode(picture(kind, w, h), w, h), name)
        }
    }

    @Test
    fun `sizes round up to whole blocks`() {
        assertEquals(8, Etc1.encodedSize(1, 1))
        assertEquals(8 * 10 * 6, Etc1.encodedSize(37, 21))
        assertEquals(ArtworkBundle.ETC1_SIZE, Etc1.encodedSize(ArtworkBundle.SIZE, ArtworkBundle.SIZE))
    }

    @Test
    fun `flat colours come back close`() {
        for (colour in listOf(0x000000, 0xffffff, 0x2e8c88, 0x1b1b26, 0xff0000, 0x80ff40)) {
            val rgb = ByteArray(8 * 8 * 3) { (colour shr (16 - 8 * (it % 3))).toByte() }
            val decoded = decode(Etc1.encode(rgb, 8, 8), 8, 8)
            assertTrue(meanError(rgb, decoded) <= 4.0, "colour ${hex(colour, 6)}: error ${meanError(rgb, decoded)}")
        }
    }

    @Test
    fun `gradients and odd sizes come back close`() {
        for ((w, h) in listOf(64 to 64, 37 to 21)) {
            val rgb = ByteArray(w * h * 3) { i ->
                val p = i / 3
                when (i % 3) { 0 -> p % w * 4; 1 -> p / w * 4; else -> 128 }.toByte()
            }
            val error = meanError(rgb, decode(Etc1.encode(rgb, w, h), w, h))
            assertTrue(error < 5.0, "${w}x$h: error $error")
        }
    }

    @Test
    fun `covers are flipped to bottom row first`() {
        val size = ArtworkBundle.SIZE
        // Red on the top half, blue on the bottom half.
        val argb = IntArray(size * size) { if (it / size < size / 2) 0xffff0000.toInt() else 0xff0000ff.toInt() }
        val decoded = decode(ArtworkBundle.encodeCover(argb), size, size)
        assertTrue(decoded[2] > 200 && decoded[0] < 50, "first row is the bottom one (blue)")
        val last = (size * size - 1) * 3
        assertTrue(decoded[last] > 200 && decoded[last + 2] < 50, "last row is the top one (red)")
    }
}
