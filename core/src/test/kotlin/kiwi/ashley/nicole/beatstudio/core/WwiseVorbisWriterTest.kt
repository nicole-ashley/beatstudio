package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.OggPacketsAccess
import kiwi.ashley.nicole.beatstudio.core.audio.WemRiff
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbis
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbisWriter
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WwiseVorbisWriterTest {
    /** 3 s of two tones, encoded by libvorbis at quality 4 (44.1 kHz stereo). */
    private val ogg = javaClass.getResourceAsStream("/fixtures/tones-q4.ogg")!!.use { it.readBytes() }

    @Test
    fun `an Ogg Vorbis stream becomes a Wwise Vorbis wem that converts back to the same audio`() {
        val wem = WwiseVorbisWriter.fromOgg(ogg)
        assertEquals(0xFFFF, WemRiff.formatTag(wem))
        val reader = WwiseVorbis(wem)
        assertEquals(2, reader.channels)
        assertEquals(44100, reader.sampleRate)
        assertEquals(3.0, reader.info.durationSeconds, 0.01)

        val original = OggPacketsAccess.packets(ogg)
        val back = OggPacketsAccess.packets(reader.toOgg())
        assertEquals(original.size, back.size)
        // The setup header is rebuilt from the codebook library: it must match bit for bit.
        assertArrayEquals(original[2], back[2])
        // The last packet's "next window" flag is not stored by Wwise, and the reader guesses it.
        for (i in 3 until original.size - 1) {
            val a = original[i]
            val b = back[i]
            // Going through Wwise may add one zero byte of padding at the end of a packet.
            assertArrayEquals(a, b.copyOf(a.size), "packet $i")
            assertTrue(b.drop(a.size).all { it.toInt() == 0 }, "packet $i padding")
        }
    }
}
