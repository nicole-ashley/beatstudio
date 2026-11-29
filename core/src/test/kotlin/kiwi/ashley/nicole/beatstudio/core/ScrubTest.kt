package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudio
import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudioBuilder
import kiwi.ashley.nicole.beatstudio.core.audio.ScrubHead
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ScrubTest {
    private val rate = 1000

    /** Ten seconds whose level rises steadily from 0 to almost 1: the level tells where the head is. */
    private val ramp = ScrubAudio(ShortArray(10 * rate) { i -> (i * 32767L / (10 * rate)).toShort() }, rate)

    private fun secondsOf(level: Float) = level * 10.0

    @Test
    fun builderMixesToMonoAndHalvesTheRate() {
        val b = ScrubAudioBuilder(targetRate = 500)
        // Stereo at 1000 Hz: left 1000, right 3000, so mono is 2000.
        val frames = 1000
        val pcm = ByteArray(frames * 4)
        for (i in 0 until frames) {
            pcm[i * 4] = (1000 and 0xff).toByte(); pcm[i * 4 + 1] = (1000 shr 8).toByte()
            pcm[i * 4 + 2] = (3000 and 0xff).toByte(); pcm[i * 4 + 3] = (3000 shr 8).toByte()
        }
        // In uneven chunks (whole frames), as a decoder gives them.
        b.addPcm16(pcm, 0, 1204, channels = 2, sampleRate = 1000)
        b.addPcm16(pcm, 1204, pcm.size - 1204, channels = 2, sampleRate = 1000)
        val a = b.build()
        assertEquals(500, a.sampleRate)
        assertEquals(500, a.size)
        assertTrue(a.samples.take(a.size).all { it.toInt() == 2000 })
        assertEquals(1.0, a.seconds, 1e-9)
    }

    @Test
    fun builderKeepsALowerRate() {
        val b = ScrubAudioBuilder(targetRate = 22050)
        b.addFloat(FloatArray(800) { 0.5f }, 800, channels = 1, sampleRate = 8000)
        val a = b.build()
        assertEquals(8000, a.sampleRate)
        assertEquals(800, a.size)
        assertEquals(0.5f, a.sampleAt(0.05), 0.001f)
    }

    @Test
    fun audioCanBeUsedWhileItIsStillDecoded() {
        val b = ScrubAudioBuilder(targetRate = 1000)
        assertEquals(null, b.audio)
        b.addFloat(FloatArray(1000) { 0.5f }, 1000, channels = 1, sampleRate = 1000)
        val live = b.audio!!
        // The first second is there; later is silent until it is decoded.
        assertEquals(0.5f, live.sampleAt(0.5), 0.001f)
        assertEquals(0f, live.sampleAt(1.5))
        // More than the first allocation, so the samples move to a bigger array.
        b.addFloat(FloatArray(100_000) { 0.25f }, 100_000, channels = 1, sampleRate = 1000)
        assertEquals(0.25f, live.sampleAt(1.5), 0.001f)
        assertEquals(0.5f, live.sampleAt(0.5), 0.001f)
        // The finished audio is the same object, now complete.
        val done = b.build()
        assertTrue(done === live)
        assertEquals(101_000, done.size)
        assertEquals(101_000, done.samples.size)
    }

    @Test
    fun samplesBetweenSamplesAreInterpolated() {
        val a = ScrubAudio(shortArrayOf(0, 16384, 0), 10)
        assertEquals(0.25f, a.sampleAt(0.05), 1e-4f)
        assertEquals(0f, a.sampleAt(-1.0))
        assertEquals(0f, a.sampleAt(5.0))
    }

    /** Drags the track from [from] at [speed] song seconds per second for [seconds], one call per 5 ms chunk. */
    private fun ScrubHead.dragAtSpeed(from: Double, speed: Double, seconds: Double, rate: Int = this@ScrubTest.rate): List<Float> {
        val chunk = rate / 200
        val buf = FloatArray(chunk)
        val out = ArrayList<Float>()
        var t = from
        repeat((seconds * 200).toInt()) {
            drag(t)
            render(buf, chunk)
            out += buf.toList()
            t += speed / 200
        }
        return out
    }

    @Test
    fun theTapeFollowsTheFingersSpeedForwards() {
        val head = ScrubHead(ramp, rate)
        val out = head.dragAtSpeed(from = 2.0, speed = 2.0, seconds = 1.0)
        // Settled: the head moves 2 song seconds per second, just behind the finger.
        val a = secondsOf(out[300])
        val b = secondsOf(out[900])
        assertEquals(2.0, (b - a) / 0.6, 0.1)
        assertTrue(abs(b - (2.0 + 2.0 * 0.9)) < 0.2, "head at $b")
    }

    @Test
    fun theTapeRunsBackwardsAndSlowly() {
        val head = ScrubHead(ramp, rate)
        val back = head.dragAtSpeed(from = 6.0, speed = -0.5, seconds = 1.0)
        val a = secondsOf(back[300])
        val b = secondsOf(back[900])
        assertEquals(-0.5, (b - a) / 0.6, 0.05)
    }

    /** How often [samples] cross zero upwards, per second. */
    private fun frequency(samples: List<Float>, rate: Int): Double {
        var ups = 0
        for (i in 1 until samples.size) if (samples[i - 1] < 0f && samples[i] >= 0f) ups++
        return ups * rate.toDouble() / samples.size
    }

    @Test
    fun thePitchStaysTheSameAtEverySpeed() {
        val audioRate = 8000
        val tone = ScrubAudio(ShortArray(20 * audioRate) { i -> (sin(2 * PI * 200.0 * i / audioRate) * 20000).toInt().toShort() }, audioRate)
        for (speed in listOf(0.3, 1.0, 3.0, -1.0)) {
            val head = ScrubHead(tone, audioRate)
            val out = head.dragAtSpeed(from = 10.0, speed = speed, seconds = 1.0, rate = audioRate)
            val settled = out.subList(audioRate / 4, audioRate)
            assertEquals(200.0, frequency(settled, audioRate), 12.0, "at speed $speed")
            // And it is not quiet.
            assertTrue(settled.maxOf { abs(it) } > 0.4f, "level at speed $speed")
        }
    }

    @Test
    fun theTapeWindsDownWhenTheFingerStops() {
        val head = ScrubHead(ramp, rate)
        head.dragAtSpeed(from = 2.0, speed = 1.0, seconds = 0.5)
        // The finger stays where it is: no more drag calls.
        val buf = FloatArray(rate)
        head.render(buf, rate)
        assertTrue(head.isIdle)
        assertEquals(0f, buf[rate - 1])
    }

    @Test
    fun stopFadesOutAtOnce() {
        val head = ScrubHead(ramp, rate)
        head.dragAtSpeed(from = 2.0, speed = 1.0, seconds = 0.5)
        head.stop()
        val buf = FloatArray(rate / 20)
        head.render(buf, buf.size)
        assertTrue(head.isIdle)
        assertEquals(0f, buf.last())
    }

    @Test
    fun theScrubBarPlaysShortBitsAndOnlyTheLatestWaitingOne() {
        val head = ScrubHead(ramp, rate)
        val length = (ScrubHead.SNIPPET_SECONDS * rate).toInt()
        head.snippet(3.0)
        val buf = FloatArray(length)
        head.render(buf, length / 2)
        // The middle of the bit plays at normal speed from 3 s.
        assertEquals(3.0 + 0.001 * (length / 2 - 1), secondsOf(buf[length / 2 - 1]), 0.01)
        // While it plays, the bar moves on twice: only the last is played next.
        head.snippet(5.0)
        head.snippet(7.0)
        head.render(buf, length - length / 2)
        head.render(buf, length)
        assertEquals(7.0 + 0.001 * (length / 2), secondsOf(buf[length / 2]), 0.01)
        head.render(buf, length)
        assertTrue(head.isIdle)
        assertTrue(buf.all { it == 0f })
    }
}
