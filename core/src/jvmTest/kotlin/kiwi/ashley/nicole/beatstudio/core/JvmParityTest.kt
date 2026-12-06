package kiwi.ashley.nicole.beatstudio.core

import java.util.Locale
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** The common replacements for JVM formatting give exactly what the JVM gave. */
class JvmParityTest {
    @Test
    fun `fixed matches String format`() {
        val random = Random(42)
        val values = listOf(0.0, -0.0, 0.15, 1.0005, 0.125, 2.675, 1.005, 5e-4, -5e-4, 1e-7, 9.9995, 123456.7895, 1e20, -3.0) +
            List(20_000) { (random.nextDouble() - 0.5) * 10.0.pow(random.nextInt(-6, 9)) } +
            List(2_000) { random.nextInt(-100_000, 100_000) / 1000.0 + 0.0005 }
        for (v in values) for (d in 0..4) {
            assertEquals(String.format(Locale.ROOT, "%.${d}f", v), fixed(v, d), "$v to $d places")
        }
    }

    @Test
    fun `hex matches String format`() {
        for (v in listOf(0, 1, 15, 255, 0xFFFF, 0x123456, Int.MAX_VALUE, -1, Int.MIN_VALUE)) {
            assertEquals("%02x".format(v), hex(v, 2))
            assertEquals("%06x".format(v), hex(v, 6))
        }
    }

    @Test
    fun `SeededRandom matches java util Random`() {
        for (seed in listOf(0L, 7L, 42L, -1L, Long.MAX_VALUE)) {
            val ours = SeededRandom(seed)
            val theirs = java.util.Random(seed)
            repeat(1000) {
                assertEquals(theirs.nextDouble(), ours.nextDouble())
                // Java takes the log and root with StrictMath: the last bit can differ.
                assertEquals(theirs.nextGaussian(), ours.nextGaussian(), 1e-12)
            }
        }
    }

    @Test
    fun `sha256 matches MessageDigest`() {
        val random = Random(7)
        for (size in listOf(0, 1, 55, 56, 63, 64, 65, 119, 120, 1000, 100_000)) {
            val data = ByteArray(size) { random.nextInt(256).toByte() }
            assertContentEquals(java.security.MessageDigest.getInstance("SHA-256").digest(data), sha256(data), "size $size")
        }
    }

    @Test
    fun `degrees matches Math toDegrees`() {
        val random = Random(7)
        repeat(10_000) {
            val r = (random.nextDouble() - 0.5) * 20
            assertEquals(Math.toDegrees(r), degrees(r))
        }
    }

    @Test
    fun `radians matches Math toRadians`() {
        val random = Random(7)
        repeat(10_000) {
            val d = (random.nextDouble() - 0.5) * 1000
            assertEquals(Math.toRadians(d), radians(d))
        }
    }

    @Test
    fun `grouped and zeroPadded match String format`() {
        val random = Random(7)
        val values = listOf(0L, 7L, -7L, 999L, 1000L, -1000L, 123456789L, Long.MAX_VALUE, Long.MIN_VALUE) + List(2000) { random.nextLong() shr random.nextInt(64) }
        for (v in values) {
            assertEquals(String.format(Locale.ENGLISH, "%,d", v), grouped(v))
            assertEquals(String.format(Locale.ROOT, "%02d", v), zeroPadded(v, 2))
            assertEquals(String.format(Locale.ROOT, "%05d", v), zeroPadded(v, 5))
        }
    }

    @Test
    fun `Hsv matches java awt Color`() {
        val random = Random(7)
        repeat(5000) {
            val rgb = random.nextInt() and 0xFFFFFF
            val hsb = java.awt.Color.RGBtoHSB((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF, null)
            val ours = Hsv.of(rgb)
            assertEquals(hsb[0] * 360, ours.hue, 0.01f)
            assertEquals(hsb[1], ours.saturation, 1e-5f)
            assertEquals(hsb[2], ours.value, 1e-5f)
        }
    }

    private fun Double.pow(n: Int) = Math.pow(this, n.toDouble())
}
