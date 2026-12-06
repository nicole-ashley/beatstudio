package kiwi.ashley.nicole.beatstudio.testing.contract

import kiwi.ashley.nicole.beatstudio.platform.AudioDecoder
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** What every [AudioDecoder] must do, checked with generated WAV files. */
abstract class AudioDecoderContract {
    protected abstract val decoder: AudioDecoder

    /** Saves [bytes] as a file named [name] the decoder can open. */
    protected abstract fun file(name: String, bytes: ByteArray): DocRef

    protected suspend fun decode(ref: DocRef): Decoded = withContext(Dispatchers.Default) {
        val collector = DecodedCollector()
        decoder.decode(ref) { collector.add(it) }
        collector.result()
    }

    @Test
    fun stereoKeepsItsRateLengthAndLevel() = runTest {
        val decoded = decode(file("tone.wav", TestAudio.toneWav(1.0, 44_100, channels = 2, amplitude = 0.5)))
        assertEquals(44_100, decoded.sampleRate)
        assertEquals(2, decoded.channels)
        assertTrue(decoded.frames in 44_000L..44_200L, "${decoded.frames} frames")
        assertEquals(0.5, decoded.peak, 0.02)
    }

    @Test
    fun monoStaysMono() = runTest {
        val decoded = decode(file("mono.wav", TestAudio.toneWav(0.5, 48_000, channels = 1, amplitude = 0.25)))
        assertEquals(48_000, decoded.sampleRate)
        assertEquals(1, decoded.channels)
        assertTrue(decoded.frames in 23_900L..24_100L, "${decoded.frames} frames")
        assertEquals(0.25, decoded.peak, 0.02)
    }

    @Test
    fun aFileThatIsNotAudioFails() = runTest {
        val ref = file("notes.wav", "This is not audio at all, only some text in a file.".encodeToByteArray())
        assertFailsWith<Exception> { decode(ref) }
    }
}
