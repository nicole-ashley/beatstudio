package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudio
import kiwi.ashley.nicole.beatstudio.export.chunkOf
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.PcmEncoding
import kiwi.ashley.nicole.beatstudio.testing.FakeAudioDecoder
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SongOutlineTest {
    private val song = DocRef("mem:/song.flac")
    private val rate = 8000

    /** Two seconds of a stereo tone, louder in the second, in chunks of 0.25 s. */
    private fun tone(encoding: PcmEncoding) = (0 until 8).map { chunk ->
        val samples = (0 until rate / 4).flatMap { i ->
            val t = (chunk * rate / 4 + i).toDouble() / rate
            val v = sin(2 * PI * 440 * t) * if (t < 1) 0.25 else 0.75
            listOf(v, v)
        }
        chunkOf(encoding, 2, rate, samples)
    }

    @Test
    fun everyEncodingGivesTheSameOutline() = runTest {
        val outlines = PcmEncoding.entries.map { encoding ->
            val decoder = FakeAudioDecoder().apply { songs[song] = tone(encoding) }
            decoder.readOutline(song)
        }
        val reference = outlines.first()
        for (outline in outlines) {
            assertEquals(2.0, outline.waveform.seconds, 0.05)
            assertEquals(2.0, outline.scrubAudio.seconds, 0.01)
            val quiet = outline.waveform.peakBetween(0.2, 0.8)
            val loud = outline.waveform.peakBetween(1.2, 1.8)
            assertTrue(loud > quiet * 2, "quiet $quiet, loud $loud")
            assertEquals(reference.waveform.peakBetween(1.2, 1.8), loud, 0.02f)
            for (t in listOf(0.1, 0.5, 1.3)) {
                assertTrue(abs(reference.scrubAudio.sampleAt(t) - outline.scrubAudio.sampleAt(t)) < 0.02f)
            }
        }
    }

    @Test
    fun givesScrubAudioOnceBeforeTheEnd() = runTest {
        val decoder = FakeAudioDecoder().apply { songs[song] = tone(PcmEncoding.Pcm16) }
        val early = mutableListOf<ScrubAudio>()
        var sizeWhenGiven = -1
        val outline = decoder.readOutline(song) {
            early += it
            sizeWhenGiven = it.size
        }
        assertSame(outline.scrubAudio, early.single())
        assertTrue(sizeWhenGiven in 1 until outline.scrubAudio.size)
    }
}
