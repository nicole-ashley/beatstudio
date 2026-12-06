package kiwi.ashley.nicole.beatstudio.export

import kiwi.ashley.nicole.beatstudio.testing.FakeVorbisEncoder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class VorbisEncodingTest {
    private val encoder = FakeVorbisEncoder()

    private fun pcm(vararg samples: Int) = ByteArray(samples.size * 2).also { b ->
        samples.forEachIndexed { i, s ->
            b[i * 2] = s.toByte()
            b[i * 2 + 1] = (s shr 8).toByte()
        }
    }

    private fun log(vararg parts: Any): ByteArray = parts.fold(ByteArray(0)) { acc, p ->
        acc + when (p) {
            is String -> p.encodeToByteArray()
            is IntArray -> ByteArray(p.size) { p[it].toByte() }
            else -> error("Bad part")
        }
    }

    @Test
    fun writesHeadersSamplesAndEnd() {
        val out = encoder.encode(pcm(1, 2, 3, 4), channels = 2, rate = 44100, quality = 0.5f)
        assertContentEquals(log("H", "W2:", intArrayOf(1, 2, 3, 4), "F"), out)
        assertEquals(listOf(Triple(2, 44100, 0.5f)), encoder.started)
        assertEquals(0, encoder.released)
    }

    @Test
    fun turnsMonoIntoStereo() {
        val out = encoder.encode(pcm(5, -6), channels = 1, rate = 48000, quality = 0f, outChannels = 2)
        assertContentEquals(log("H", "W2:", intArrayOf(5, 5, -6, -6), "F"), out)
        assertEquals(2, encoder.started.single().first)
    }

    @Test
    fun startsWithSilence() {
        val out = encoder.encode(pcm(7), channels = 1, rate = 48000, quality = 0f, silenceFrames = 3)
        assertContentEquals(log("H", "W3:", intArrayOf(0, 0, 0), "W1:", intArrayOf(7), "F"), out)
    }

    @Test
    fun writesLongAudioInChunks() {
        val frames = 16384 * 2 + 5
        val progress = mutableListOf<Float>()
        val out = encoder.encode(ByteArray(frames * 2), channels = 1, rate = 48000, quality = 0f) { progress += it }
        val text = out.filter { it != 0.toByte() }.toByteArray().decodeToString()
        assertEquals("HW16384:W16384:W5:F", text)
        assertEquals(3, progress.size)
        assertEquals(1f, progress.last())
    }

    @Test
    fun releasesTheStreamWhenEncodingFails() {
        encoder.failOnWrite = 0
        assertFailsWith<IllegalStateException> { encoder.encode(pcm(1), channels = 1, rate = 48000, quality = 0f) }
        assertEquals(1, encoder.released)
    }

    @Test
    fun refusesOtherChannelChanges() {
        assertFailsWith<IllegalArgumentException> {
            encoder.encode(pcm(1, 2), channels = 2, rate = 48000, quality = 0f, outChannels = 1)
        }
    }

    @Test
    fun failsWhenTheEncoderIsMissing() {
        assertFailsWith<IllegalStateException> {
            FakeVorbisEncoder(available = false).encode(pcm(1), channels = 1, rate = 48000, quality = 0f)
        }
    }
}
