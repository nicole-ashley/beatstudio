package kiwi.ashley.nicole.beatstudio.testing.contract

import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbis
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbisWriter
import kiwi.ashley.nicole.beatstudio.export.encode
import kiwi.ashley.nicole.beatstudio.platform.AudioDecoder
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.VorbisEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What every [VorbisEncoder] must do: Ogg Vorbis that the platform's [decoder] plays back with the
 * same rate, length and level, also after the export turns it into Wwise Vorbis and back.
 */
abstract class VorbisEncoderContract {
    protected abstract val encoder: VorbisEncoder
    protected abstract val decoder: AudioDecoder

    /** Saves [bytes] as a file named [name] the decoder can open. */
    protected abstract fun file(name: String, bytes: ByteArray): DocRef

    private suspend fun decode(name: String, ogg: ByteArray): Decoded = withContext(Dispatchers.Default) {
        val collector = DecodedCollector()
        decoder.decode(file(name, ogg)) { collector.add(it) }
        collector.result()
    }

    private fun encodeTone(channels: Int): ByteArray =
        encoder.encode(TestAudio.tone(2.0, 48_000, channels, amplitude = 0.5), channels, 48_000, quality = 0.5f)

    private fun assertTone(decoded: Decoded, channels: Int) {
        assertEquals(48_000, decoded.sampleRate)
        assertEquals(channels, decoded.channels)
        assertTrue(decoded.frames in 95_000L..97_000L, "${decoded.frames} frames")
        assertEquals(0.5, decoded.peak, 0.08)
    }

    @Test
    fun isAvailable() {
        assertTrue(encoder.available)
    }

    @Test
    fun stereoPlaysBack() = runTest {
        val ogg = encodeTone(channels = 2)
        assertEquals("OggS", ogg.copyOf(4).decodeToString())
        assertTone(decode("stereo.ogg", ogg), channels = 2)
    }

    @Test
    fun monoPlaysBack() = runTest {
        assertTone(decode("mono.ogg", encodeTone(channels = 1)), channels = 1)
    }

    @Test
    fun theGameFormatPlaysBack() = runTest {
        val wem = WwiseVorbisWriter.fromOgg(encodeTone(channels = 2))
        assertTone(decode("game.ogg", WwiseVorbis(wem).toOgg()), channels = 2)
    }
}
