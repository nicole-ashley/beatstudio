package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.TempoDetection
import kiwi.ashley.nicole.beatstudio.core.audio.Waveform
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class TempoDetectionTest {
    /** Hit times: [first], then one every beat of the tempo playing, [tempos] being (from seconds, BPM). */
    private fun hits(first: Double, seconds: Double, vararg tempos: Pair<Double, Double>): List<Double> {
        val out = ArrayList<Double>()
        var t = first
        while (t < seconds) {
            out += t
            t += 60.0 / tempos.last { it.first <= t }.second
        }
        return out
    }

    /** A loudness outline with a hit (loud, then fading) at each of [hits]. */
    private fun waveform(hits: List<Double>, seconds: Double, bps: Int = 50): Waveform {
        val peaks = FloatArray((seconds * bps).toInt()) { 0.1f }
        for (t in hits) {
            val i = (t * bps).toInt()
            for (k in 0 until 8) if (i + k < peaks.size) peaks[i + k] = maxOf(peaks[i + k], 1f - k * 0.1f)
        }
        return Waveform(peaks, bps)
    }

    /** What a beat tracker reports for [hits]: a little late and uneven. */
    private fun tracked(hits: List<Double>, seed: Int = 1): DoubleArray {
        val r = Random(seed)
        return hits.map { it + 0.01 + (r.nextDouble() - 0.5) * 0.02 }.toDoubleArray()
    }

    @Test
    fun `finds a steady tempo and its phase`() {
        val hits = hits(0.21, 120.0, 0.0 to 128.37)
        val d = TempoDetection.fromBeats(tracked(hits), waveform(hits, 120.0))!!
        assertEquals(128.37, d.timing.bpm, 0.03)
        assertTrue(d.timing.changes.isEmpty())
        assertEquals(0.21, d.timing.offsetSeconds, 0.015) // within half a beat (0.234 s)
        assertTrue(d.strength > 0.9)
    }

    @Test
    fun `finds a tempo change where the music changes`() {
        val hits = hits(0.4, 60.0, 0.0 to 120.0, 30.0 to 140.0)
        // The tracker keeps the old tempo for 4 s after the change, then follows the new one.
        val heard = hits.filter { it < 30.0 } + hits(30.4, 34.0, 0.0 to 120.0) + hits.filter { it > 34.2 }
        val d = TempoDetection.fromBeats(tracked(heard), waveform(hits, 60.0))!!
        assertEquals(120.0, d.timing.bpm)
        assertEquals(listOf(140.0), d.timing.changes.map { it.bpm })
        assertEquals(30.4, d.timing.secondsAt(d.timing.changes[0].beat), 0.02)
        // The grid is on the hits after the change.
        val last = hits.last()
        val beat = d.timing.beatAt(last)
        assertEquals(Math.round(beat).toDouble(), beat, 0.05)
    }

    @Test
    fun `without a waveform the change goes on the new tempo's phase`() {
        val hits = hits(0.4, 60.0, 0.0 to 120.0, 30.0 to 140.0)
        val d = TempoDetection.fromBeats(tracked(hits))!!
        assertEquals(listOf(140.0), d.timing.changes.map { it.bpm })
        assertEquals(30.4, d.timing.secondsAt(d.timing.changes[0].beat), 0.02)
    }

    @Test
    fun `half time is the same tempo`() {
        // The tracker follows half time for a while.
        val hits = hits(0.5, 60.0, 0.0 to 120.0)
        val heard = hits.filterIndexed { i, t -> t < 20 || t > 40 || i % 2 == 0 }
        val d = TempoDetection.fromBeats(tracked(heard))!!
        assertEquals(120.0, d.timing.bpm)
        assertTrue(d.timing.changes.isEmpty())
    }

    @Test
    fun `a short wobble is not a tempo change`() {
        val hits = hits(0.5, 60.0, 0.0 to 100.0, 20.0 to 104.0, 23.0 to 100.0)
        val d = TempoDetection.fromBeats(tracked(hits))!!
        assertTrue(d.timing.changes.isEmpty())
        assertEquals(100.0, d.timing.bpm, 0.3)
    }

    @Test
    fun `no tempo from a few beats`() {
        assertNull(TempoDetection.fromBeats(doubleArrayOf(1.0, 1.5, 2.0)))
    }
}
