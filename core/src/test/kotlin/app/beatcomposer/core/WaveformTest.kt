package app.beatcomposer.core

import app.beatcomposer.core.audio.WaveformBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WaveformTest {
    /** One second of mono 16-bit audio at 1000 Hz: silent, then a quarter-level half, then full level. */
    private fun pcm(levels: List<Short>): ByteArray {
        val out = ByteArray(levels.size * 2)
        levels.forEachIndexed { i, v ->
            out[i * 2] = v.toByte()
            out[i * 2 + 1] = (v.toInt() shr 8).toByte()
        }
        return out
    }

    @Test
    fun peaksPerSliceAreScaledToTheLoudest() {
        val levels = List(1000) { i ->
            when {
                i < 500 -> 0
                i < 750 -> if (i % 2 == 0) 8000 else -8000
                else -> if (i % 2 == 0) 16000 else -16000
            }.toShort()
        }
        val b = WaveformBuilder(bucketsPerSecond = 4)
        val bytes = pcm(levels)
        // Feed in uneven chunks, as a decoder does.
        b.addPcm16(bytes, 0, 700, channels = 1, sampleRate = 1000)
        b.addPcm16(bytes, 700, bytes.size - 700, channels = 1, sampleRate = 1000)
        val w = b.build()
        assertEquals(4, w.peaks.size)
        assertEquals(1.0, w.seconds)
        assertEquals(0f, w.peaks[0])
        assertEquals(0f, w.peaks[1])
        assertEquals(0.5f, w.peaks[2], 0.001f)
        assertEquals(1f, w.peaks[3])
        assertEquals(0.5f, w.peakBetween(0.0, 0.6), 0.001f)
        assertEquals(0f, w.peakBetween(5.0, 6.0))
    }

    @Test
    fun stereoUsesTheLouderChannel() {
        val b = WaveformBuilder(bucketsPerSecond = 1)
        b.addPcm16(pcm(listOf(100, -2000, 300, 50)), 0, 8, channels = 2, sampleRate = 2)
        b.addFloat(floatArrayOf(0.1f, -0.2f), 2, channels = 2, sampleRate = 2)
        val w = b.build()
        assertEquals(2, w.peaks.size)
        // The float slice (0.2 of full level) is the loudest; the 16-bit slice peaks at 2000.
        assertEquals(2000f / (0.2f * 32767f), w.peaks[0], 0.001f)
        assertEquals(1f, w.peaks[1])
    }

    @Test
    fun buffersArePlacedAtTheirOwnTime() {
        val b = WaveformBuilder(bucketsPerSecond = 10)
        val loud = pcm(List(100) { 16000 })
        // Start-up samples timed before 0 are dropped; the loud buffer lands at 0.5 s.
        b.moveTo(-0.1, 1000)
        b.addPcm16(pcm(List(100) { 8000 }), 0, 200, channels = 1, sampleRate = 1000)
        b.moveTo(0.5, 1000)
        b.addPcm16(loud, 0, loud.size, channels = 1, sampleRate = 1000)
        val w = b.build()
        assertEquals(6, w.peaks.size)
        assertEquals(0f, w.peaks[4])
        assertEquals(1f, w.peaks[5])
    }
}
