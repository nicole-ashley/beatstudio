package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.OggCrcAccess
import kiwi.ashley.nicole.beatstudio.core.audio.SoundBank
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseFormatException
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbis
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.Test
import kotlin.test.assertFailsWith

/** Sound bank and audio bundle plumbing, on synthetic data. Real conversion: SampleAudioTest. */
class SoundBankTest {
    private fun chunk(tag: String, body: ByteArray) = ByteArrayOutput().apply {
        write(tag.encodeToByteArray())
        val n = body.size
        write(byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte()))
        write(body)
    }.toByteArray()

    private fun le(vararg v: Int) = ByteArrayOutput().apply {
        for (x in v) write(byteArrayOf(x.toByte(), (x shr 8).toByte(), (x shr 16).toByte(), (x shr 24).toByte()))
    }.toByteArray()

    private val wemA = "RIFF-small".encodeToByteArray()
    private val wemB = "RIFF-the-bigger-one".encodeToByteArray()
    private val bank = chunk("BKHD", le(145, 1, 0)) +
        chunk("DIDX", le(11, 0, wemA.size) + le(22, 16, wemB.size)) +
        chunk("DATA", wemA + ByteArray(16 - wemA.size) + wemB)

    @Test
    fun `lists the media in a bank`() {
        val media = SoundBank.media(bank)
        assertEquals(listOf(11L, 22L), media.map { it.id })
        assertContentEquals(wemB, media[1].data)
    }

    @Test
    fun `finds the largest media file in an audio bundle`() {
        val bundle = TestBundles.lz4Bundle(TestBundles.serializedFile(22, "TST00001", bank).bytes)
        assertContentEquals(wemB, SoundBank.extractWem(bundle))
    }

    @Test
    fun `rejects files that are not Wwise Vorbis`() {
        assertFailsWith<WwiseFormatException> { WwiseVorbis("RIFX0000WAVE".encodeToByteArray()) }
        val pcmWav = "RIFF".encodeToByteArray() + le(28) + "WAVE".encodeToByteArray() +
            chunk("fmt ", byteArrayOf(1, 0, 2, 0) + le(48000, 192000) + byteArrayOf(4, 0, 16, 0)) + chunk("data", ByteArray(0))
        assertFailsWith<WwiseFormatException> { WwiseVorbis(pcmWav) }
    }

    @Test
    fun `Ogg CRC matches the reference`() {
        // CRC-32 with polynomial 0x04c11db7, no reflection, initial value 0, as Ogg uses.
        assertEquals(0x89A1897F.toInt(), OggCrcAccess.checksum("123456789".encodeToByteArray()))
    }

    @Test
    fun `a bundle holding a bare wem gives that wem`() {
        val bundle = TestBundles.lz4Bundle(TestBundles.serializedFile(22, "TST00001", wemB).bytes)
        assertContentEquals(wemB, SoundBank.extractWem(bundle))
    }
}
