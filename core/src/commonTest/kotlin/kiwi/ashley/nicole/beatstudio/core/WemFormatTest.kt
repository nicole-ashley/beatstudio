package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.OpusWem
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
import kotlin.test.Test
import kotlin.test.assertEquals

class WemFormatTest {
    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

    private fun chunk(tag: String, body: ByteArray) = tag.encodeToByteArray() + le32(body.size) + body + if (body.size % 2 == 1) byteArrayOf(0) else byteArrayOf()

    /** A .wem whose fmt chunk names [format], after an odd-sized chunk (padded to an even size). */
    private fun wem(format: Int): ByteArray {
        val body = chunk("junk", byteArrayOf(1, 2, 3)) + chunk("fmt ", byteArrayOf(format.toByte(), (format shr 8).toByte(), 1, 0))
        return "RIFF".encodeToByteArray() + le32(body.size + 4) + "WAVE".encodeToByteArray() + body
    }

    @Test
    fun `the codec is named from the fmt chunk`() {
        val names = mapOf(
            0xFFFF to "Wwise Vorbis", 0x0001 to "PCM", 0xFFFE to "PCM", 0x0002 to "IMA ADPCM",
            0x8311 to "Platinum ADPCM", 0x3041 to "Opus", 0x3040 to "Opus", 0x0055 to "codec 0x0055",
        )
        for ((format, name) in names) assertEquals(name, WwiseBank.codecName(wem(format)), hex(format, 4))
    }

    @Test
    fun `a file that is not a wem or has no fmt chunk has an unknown codec`() {
        assertEquals("unknown", WwiseBank.codecName("OggS....".encodeToByteArray()))
        val noFmt = chunk("junk", byteArrayOf(1, 2))
        assertEquals("unknown", WwiseBank.codecName("RIFF".encodeToByteArray() + le32(noFmt.size + 4) + "WAVE".encodeToByteArray() + noFmt))
    }

    @Test
    fun `Opus packets count their samples from the table of contents`() {
        fun toc(config: Int, code: Int) = ((config shl 3) or code).toByte()
        assertEquals(0, OpusWem.packetSamples(byteArrayOf()))
        assertEquals(960, OpusWem.packetSamples(byteArrayOf(toc(1, 0))))
        assertEquals(2 * 2880, OpusWem.packetSamples(byteArrayOf(toc(3, 1))))
        assertEquals(2 * 960, OpusWem.packetSamples(byteArrayOf(toc(13, 2))))
        assertEquals(5 * 120, OpusWem.packetSamples(byteArrayOf(toc(16, 3), 5)))
        assertEquals(0, OpusWem.packetSamples(byteArrayOf(toc(16, 3))))
    }

    @Test
    fun `long values print in hexadecimal`() {
        assertEquals("00ff", hex(255L, 4))
        assertEquals("ffffffffffffffff", hex(-1L))
    }
}
