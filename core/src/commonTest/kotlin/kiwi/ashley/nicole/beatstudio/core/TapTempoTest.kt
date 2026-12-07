package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.compose.TempoEstimate
import kotlin.math.roundToLong
import kiwi.ashley.nicole.beatstudio.core.compose.TapTempo
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.random.Random

class TapTempoTest {
    @Test
    fun `needs four taps`() {
        val t = TapTempo()
        assertNull(t.tap(1.0))
        assertNull(t.tap(1.5))
        assertNull(t.tap(2.0))
        val e = t.tap(2.5)!!
        assertEquals(120.0, e.bpm, 1e-9)
        assertEquals(0.0, e.offsetSeconds, 1e-9)
    }

    @Test
    fun `finds tempo and offset from jittery taps`() {
        val rnd = Random(7)
        val t = TapTempo()
        val beat = 60.0 / 128
        var e: kiwi.ashley.nicole.beatstudio.core.compose.TempoEstimate? = null
        for (i in 0 until 24) e = t.tap(3.1 + i * beat + (rnd.nextDouble() - 0.5) * 0.03)
        assertEquals(128.0, e!!.bpm, 0.3)
        assertEquals(128.0, TapTempo.roundBpm(e.bpm))
        // About 0.1 BPM uncertainty with 24 jittery taps; it shrinks with more taps.
        assertTrue(e.bpmError in 0.01..0.3, "bpmError ${e.bpmError}")
        // 3.1 s is 6.6 beats after 0: the phase is 0.6 beat, wrapped to -0.4 beat.
        assertEquals(3.1 - 7 * beat, e.offsetSeconds, 0.01)
    }

    @Test
    fun `the offset for a rounded bpm stays on the taps`() {
        // Taps late in the song at 127.6 BPM; Apply would round to 128.
        val t = TapTempo()
        val beat = 60.0 / 127.6
        for (i in 0 until 16) t.tap(90.0 + i * beat)
        val offset = t.offsetFor(128.0)
        val grid = 60.0 / 128
        // Every tap is within a few ms of the 128 BPM grid with this offset.
        for (i in 0 until 16) {
            val time = 90.0 + i * beat
            val phase = ((time - offset) / grid).let { it - it.roundToLong() } * grid
            assertEquals(0.0, phase, 0.02)
        }
    }

    @Test
    fun `skipped beats do not change the tempo`() {
        val t = TapTempo()
        for (b in listOf(0, 1, 2, 4, 5, 6, 8)) t.tap(10.0 + b * 0.5)
        assertEquals(120.0, t.estimate()!!.bpm, 1e-9)
    }

    @Test
    fun `a long pause starts again`() {
        val t = TapTempo()
        for (i in 0 until 5) t.tap(i * 0.5)
        t.tap(10.0)
        assertEquals(1, t.tapCount)
    }

    @Test
    fun `rounds near whole bpm`() {
        assertEquals(140.0, TapTempo.roundBpm(139.9))
        assertEquals(139.5, TapTempo.roundBpm(139.5))
    }

    @Test
    fun `the drift grows with the BPM error and the song length`() {
        assertEquals(0.5, TempoEstimate(bpm = 120.0, offsetSeconds = 0.0, tapCount = 8, bpmError = 0.5).driftSeconds(120.0), 1e-9)
        assertEquals(0.0, TempoEstimate(bpm = 120.0, offsetSeconds = 0.0, tapCount = 8).driftSeconds(120.0))
    }
}
