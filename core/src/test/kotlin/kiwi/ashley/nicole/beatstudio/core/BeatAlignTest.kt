package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.BeatAlign
import kiwi.ashley.nicole.beatstudio.core.audio.Waveform
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class BeatAlignTest {
    /** A song at [bpm] with a hit every beat from [firstBeat] seconds: loud, then fading. */
    private fun song(bpm: Double, firstBeat: Double, seconds: Double = 30.0, bps: Int = 50): Waveform {
        val peaks = FloatArray((seconds * bps).toInt()) { 0.1f }
        var t = firstBeat
        while (t < seconds) {
            val i = (t * bps).toInt()
            for (k in 0 until 8) if (i + k < peaks.size) peaks[i + k] = maxOf(peaks[i + k], 1f - k * 0.1f)
            t += 60.0 / bpm
        }
        return Waveform(peaks, bps)
    }

    @Test
    fun `finds the beat phase from the attacks`() {
        // Hits at 0.31 s + n × 0.5 s: phase 0.31 - 0.5 = -0.19 s.
        val p = BeatAlign.phase(song(120.0, 0.31), 120.0)!!
        assertEquals(-0.19, p, 0.015)
    }

    @Test
    fun `keeps the offset near the current one`() {
        val o = BeatAlign.offsetNear(song(120.0, 0.31), 120.0, currentOffset = 2.0)!!
        assertEquals(1.81, o, 0.015) // 2.31 is further away
    }

    @Test
    fun `no beat in silence`() {
        assertNull(BeatAlign.phase(Waveform(FloatArray(500) { 0.2f }, 50), 120.0))
    }

    @Test
    fun `detects the tempo and phase of a song`() {
        val d = BeatAlign.detectTempo(song(128.37, 0.21, seconds = 120.0))!!
        assertEquals(128.37, d.bpm, 0.03)
        assertEquals(0.21, d.offsetSeconds, 0.015) // within half a beat (0.234 s)
    }

    @Test
    fun `detects the tempo of part of a song`() {
        val d = BeatAlign.detectTempo(song(128.37, 0.21, seconds = 120.0), fromSeconds = 40.0, toSeconds = 60.0)!!
        assertEquals(128.37, d.bpm, 0.05)
    }

    @Test
    fun `no tempo in silence`() {
        assertNull(BeatAlign.detectTempo(Waveform(FloatArray(5000) { 0.2f }, 50)))
    }
}
