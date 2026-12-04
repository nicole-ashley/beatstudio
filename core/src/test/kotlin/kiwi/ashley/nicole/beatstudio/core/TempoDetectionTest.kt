package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.TempoDetection
import kiwi.ashley.nicole.beatstudio.core.audio.Waveform
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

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

    @Test
    fun `finds a steady tempo and its phase`() {
        val hits = hits(0.21, 120.0, 0.0 to 128.37)
        val d = TempoDetection.detect(waveform(hits, 120.0))!!
        assertEquals(128.37, d.timing.bpm, 0.03)
        assertTrue(d.timing.changes.isEmpty())
        assertEquals(0.21, d.timing.offsetSeconds, 0.015) // within half a beat (0.234 s)
    }

    @Test
    fun `finds a tempo change where the music changes`() {
        val hits = hits(0.4, 60.0, 0.0 to 120.0, 30.0 to 140.0)
        val d = TempoDetection.detect(waveform(hits, 60.0))!!
        assertEquals(120.0, d.timing.bpm)
        assertEquals(listOf(140.0), d.timing.changes.map { it.bpm })
        assertEquals(30.4, d.timing.secondsAt(d.timing.changes[0].beat), 0.02)
        // The grid is on the hits after the change.
        val beat = d.timing.beatAt(hits.last())
        assertEquals(Math.round(beat).toDouble(), beat, 0.05)
    }

    @Test
    fun `finds two tempo changes`() {
        val hits = hits(0.3, 90.0, 0.0 to 100.0, 30.0 to 125.0, 60.0 to 100.0)
        val d = TempoDetection.detect(waveform(hits, 90.0))!!
        assertEquals(100.0, d.timing.bpm)
        assertEquals(listOf(125.0, 100.0), d.timing.changes.map { it.bpm })
        for ((k, at) in listOf(hits.first { it >= 30.0 }, hits.first { it >= 60.0 }).withIndex()) {
            assertEquals(at, d.timing.secondsAt(d.timing.changes[k].beat), 0.02)
        }
    }

    @Test
    fun `half time is the same tempo`() {
        // Only every other beat is heard for a while.
        val all = hits(0.5, 60.0, 0.0 to 120.0)
        val hits = all.filterIndexed { i, t -> t < 20 || t > 40 || i % 2 == 0 }
        val d = TempoDetection.detect(waveform(hits, 60.0))!!
        assertEquals(120.0, d.timing.bpm)
        assertTrue(d.timing.changes.isEmpty())
    }

    @Test
    fun `a short wobble is not a tempo change`() {
        val hits = hits(0.5, 60.0, 0.0 to 100.0, 20.0 to 104.0, 23.0 to 100.0)
        val d = TempoDetection.detect(waveform(hits, 60.0))!!
        assertTrue(d.timing.changes.isEmpty())
    }

    @Test
    fun `no tempo in silence`() {
        assertNull(TempoDetection.detect(Waveform(FloatArray(5000) { 0.2f }, 50)))
    }
}
