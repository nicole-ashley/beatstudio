package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.compose.TapCalibration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TapCalibrationTest {
    @Test
    fun `needs a bar of taps`() {
        val c = TapCalibration()
        for (i in 1..3) c.tap(i * 0.5 + 0.08)
        assertNull(c.delaySeconds)
        c.tap(4 * 0.5 + 0.08)
        assertEquals(0.08, c.delaySeconds!!, 1e-9)
    }

    @Test
    fun `averages only the last bar`() {
        val c = TapCalibration()
        // Early taps far off, then a bar 40 ms late with some spread.
        for (i in 1..4) c.tap(i * 0.5 + 0.2)
        val lateness = listOf(0.03, 0.05, 0.04, 0.04)
        for ((n, late) in lateness.withIndex()) c.tap((5 + n) * 0.5 + late)
        assertEquals(0.04, c.delaySeconds!!, 1e-3)
        assertEquals(8, c.tapCount)
    }

    @Test
    fun `early taps and long Bluetooth delays`() {
        val early = TapCalibration()
        for (i in 1..4) early.tap(i * 0.5 - 0.05)
        assertEquals(-0.05, early.delaySeconds!!, 1e-9)
        // 300 ms late at 120 BPM is more than half a beat: still read as late.
        val late = TapCalibration()
        for (i in 1..4) late.tap(i * 0.5 + 0.3)
        assertEquals(0.3, late.delaySeconds!!, 1e-9)
    }

    @Test
    fun `a pause starts again`() {
        val c = TapCalibration()
        for (i in 1..4) c.tap(i * 0.5)
        c.tap(10.0)
        assertEquals(1, c.tapCount)
        assertNull(c.delaySeconds)
    }
}
