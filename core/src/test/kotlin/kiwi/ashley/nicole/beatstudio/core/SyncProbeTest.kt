package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.ClockDrift
import kiwi.ashley.nicole.beatstudio.core.audio.reportedOutputDelayMs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SyncProbeTest {
    @Test
    fun `output delay is what the mixer took but is not heard yet`() {
        // 48000 frames heard at 1 s; 10 ms later the mixer has taken 200 ms more than that.
        val delay = reportedOutputDelayMs(
            headFrames = 48000 + 480 + 9600,
            presentedFrames = 48000,
            presentedNanos = 1_000_000_000,
            nowNanos = 1_010_000_000,
            sampleRate = 48000,
        )
        assertEquals(200.0, delay, 1e-9)
    }

    /** Samples a clock running [speed] times the system clock, every 16 ms for [ms], from [startSeconds]. */
    private fun run(drift: ClockDrift, speed: Double, ms: Int, startSeconds: Double = 0.0, startNanos: Long = 0) {
        for (i in 0..ms / 16) {
            val nanos = startNanos + i * 16_000_000L
            drift.update(startSeconds + (nanos - startNanos) / 1e9 * speed, nanos)
        }
    }

    @Test
    fun `a clock that keeps time shows no drift`() {
        val d = ClockDrift()
        run(d, 1.0, 60_000)
        assertEquals(0.0, d.driftMs, 1e-6)
        assertEquals(59.0, d.seconds, 0.02)
    }

    @Test
    fun `a slow clock shows a growing negative drift`() {
        val d = ClockDrift()
        run(d, 1 - 200e-6, 61_000)
        // 200 ppm over the 60 s after settling: 12 ms.
        assertEquals(-12.0, d.driftMs, 0.1)
    }

    @Test
    fun `nothing is measured before the audio has run a second`() {
        val d = ClockDrift()
        run(d, 1.0, 900)
        assertTrue(d.driftMs.isNaN())
        assertEquals(0.0, d.seconds)
    }

    @Test
    fun `a slow start does not count`() {
        val d = ClockDrift()
        // Stuck for half a second (Bluetooth starting), then running.
        repeat(30) { d.update(0.0, it * 16_000_000L) }
        run(d, 1.0, 5_000, startNanos = 30 * 16_000_000L)
        assertEquals(0.0, d.driftMs, 1e-6)
    }

    @Test
    fun `a seek starts again`() {
        val d = ClockDrift()
        run(d, 1 - 1000e-6, 10_000)
        assertTrue(d.driftMs < -5)
        run(d, 1.0, 5_000, startSeconds = 100.0, startNanos = 20_000_000_000)
        assertEquals(0.0, d.driftMs, 1e-6)
    }
}
