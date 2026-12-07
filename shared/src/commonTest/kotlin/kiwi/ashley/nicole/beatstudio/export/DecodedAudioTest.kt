package kiwi.ashley.nicole.beatstudio.export

import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.PcmChunk
import kiwi.ashley.nicole.beatstudio.platform.PcmEncoding
import kiwi.ashley.nicole.beatstudio.testing.FakeAudioDecoder
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DecodedAudioTest {
    private val song = DocRef("mem:/song.mp3")
    private val decoder = FakeAudioDecoder()

    @Test
    fun joinsChunksInOrder() = runTest {
        decoder.songs[song] = pcm16Chunks(listOf(3, 5, 2), channels = 2) { f, c -> f * 10 + c }
        val audio = decoder.decodeAll(song)
        assertEquals(2, audio.channels)
        assertEquals(1000, audio.sampleRate)
        assertEquals((0 until 10).flatMap { listOf(it * 10, it * 10 + 1) }, shortsOf(audio.pcm))
        assertEquals(0.01, audio.seconds)
    }

    @Test
    fun keepsFrontLeftAndRightOfMultichannel() = runTest {
        decoder.songs[song] = pcm16Chunks(listOf(4), channels = 6) { f, c -> f * 100 + c }
        val audio = decoder.decodeAll(song)
        assertEquals(2, audio.channels)
        assertEquals(listOf(0, 1, 100, 101, 200, 201, 300, 301), shortsOf(audio.pcm))
    }

    @Test
    fun keepsMonoAsMono() = runTest {
        decoder.songs[song] = pcm16Chunks(listOf(3), channels = 1) { f, _ -> -f }
        val audio = decoder.decodeAll(song)
        assertEquals(1, audio.channels)
        assertEquals(listOf(0, -1, -2), shortsOf(audio.pcm))
    }

    @Test
    fun convertsEveryEncodingToPcm16() = runTest {
        val levels = listOf(0.0, 0.5, -0.5, 0.999)
        for (encoding in PcmEncoding.entries) {
            decoder.songs[song] = listOf(chunkOf(encoding, 1, 1000, levels))
            val got = shortsOf(decoder.decodeAll(song).pcm)
            // 8-bit samples are 256 apart in 16 bits.
            val tolerance = if (encoding == PcmEncoding.Pcm8) 512 else 4
            levels.zip(got).forEach { (level, sample) ->
                assertTrue(abs(sample - level * 32767) <= tolerance, "$encoding: $level became $sample")
            }
        }
    }

    @Test
    fun clipsFloatsOutsideTheRange() = runTest {
        decoder.songs[song] = listOf(chunkOf(PcmEncoding.Float, 1, 1000, listOf(2.0, -3.0)))
        assertEquals(listOf(32767, -32767), shortsOf(decoder.decodeAll(song).pcm))
    }

    @Test
    fun reportsProgress() = runTest {
        decoder.songs[song] = pcm16Chunks(listOf(250, 250, 250, 250), channels = 1) { _, _ -> 0 }
        val progress = mutableListOf<Float>()
        decoder.decodeAll(song) { progress += it }
        assertEquals(listOf(0f, 0.25f, 0.5f, 0.75f), progress)
    }

    @Test
    fun failsWithoutAudio() = runTest {
        decoder.songs[song] = emptyList()
        assertFailsWith<IllegalArgumentException> { decoder.decodeAll(song) }
    }

    @Test
    fun growsWhenTheLengthIsUnknown() = runTest {
        // No duration: the buffer starts empty and grows as chunks come.
        decoder.songs[song] = pcm16Chunks(listOf(20000, 20000, 20000), channels = 2) { f, c -> f % 1000 + c }
            .map { PcmChunk(it.bytes, it.size, it.encoding, it.channels, it.sampleRate, it.positionSeconds, 0.0) }
        val audio = decoder.decodeAll(song)
        val samples = shortsOf(audio.pcm)
        assertEquals(120000, samples.size)
        assertEquals((0 until 60000).flatMap { listOf(it % 1000, it % 1000 + 1) }, samples)
    }
}
