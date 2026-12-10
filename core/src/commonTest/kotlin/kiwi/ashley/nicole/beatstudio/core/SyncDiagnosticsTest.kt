package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.OutputDelayMeter
import kiwi.ashley.nicole.beatstudio.core.audio.Spread
import kiwi.ashley.nicole.beatstudio.core.audio.SpreadTracker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SyncDiagnosticsTest {
    @Test
    fun spreadKeepsTheLatestLowestAndHighest() {
        val t = SpreadTracker()
        assertNull(t.spread)
        listOf(5.0, 2.0, 9.0, 4.0).forEach(t::add)
        assertEquals(Spread(4.0, 2.0, 9.0), t.spread)
        t.reset()
        assertNull(t.spread)
    }

    /** Chunks of 5 ms rendered for [ms], heard [delayMs] later plus a queue of 0 to 3 chunks. */
    private fun OutputDelayMeter.play(fromMs: Long, ms: Long, delayMs: Long) {
        var t = fromMs
        var i = 0
        while (t < fromMs + ms) {
            val queued = (i % 4) * 5
            record(t * 1_000_000, (t + delayMs + queued) * 1_000_000)
            t += 5
            i++
        }
    }

    @Test
    fun outputDelayIsTheShortestOfEachWindow() {
        val meter = OutputDelayMeter()
        meter.play(0, 990, 180)
        assertNull(meter.spread) // no full window yet
        meter.play(990, 1_010, 180)
        assertEquals(Spread(180.0, 180.0, 180.0), meter.spread)
    }

    @Test
    fun outputDelayShowsAChange() {
        val meter = OutputDelayMeter()
        meter.play(0, 3_000, 180)
        meter.play(3_000, 3_000, 220)
        meter.play(6_000, 2_005, 200)
        assertEquals(Spread(200.0, 180.0, 220.0), meter.spread)
        meter.reset()
        assertNull(meter.spread)
    }
}
