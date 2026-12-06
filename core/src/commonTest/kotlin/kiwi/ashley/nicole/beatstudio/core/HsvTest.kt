package kiwi.ashley.nicole.beatstudio.core

import kotlin.test.Test
import kotlin.test.assertEquals

class HsvTest {
    @Test
    fun primaryAndGreyColours() {
        assertEquals(Hsv(0f, 1f, 1f), Hsv.of(0xFF0000))
        assertEquals(Hsv(120f, 1f, 1f), Hsv.of(0x00FF00))
        assertEquals(Hsv(240f, 1f, 1f), Hsv.of(0x0000FF))
        assertEquals(Hsv(0f, 0f, 0f), Hsv.of(0x000000))
        assertEquals(Hsv(0f, 0f, 1f), Hsv.of(0xFFFFFF))
        assertEquals(Hsv(300f, 1f, 1f), Hsv.of(0xFF00FF.toInt() or (0xFF shl 24)))
    }

    @Test
    fun everyColourGoesBackToItself() {
        val random = SeededRandom(7)
        repeat(5000) {
            val rgb = (random.nextDouble() * 0x1000000).toInt()
            assertEquals(hex(rgb, 6), hex(Hsv.of(rgb).toRgb(), 6))
        }
    }

    @Test
    fun valuesAreClampedAndHueWraps() {
        assertEquals(0xFF0000, Hsv(360f, 1f, 1f).toRgb())
        assertEquals(0xFFFFFF, Hsv(30f, -1f, 2f).toRgb())
        assertEquals(0x808080, Hsv(200f, 0f, 0.5f).toRgb())
        assertEquals(0x0080FF, Hsv(210f, 1f, 1f).toRgb())
    }
}
