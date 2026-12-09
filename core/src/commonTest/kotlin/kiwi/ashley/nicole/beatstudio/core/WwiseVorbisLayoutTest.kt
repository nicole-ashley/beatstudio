package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.OggPackets
import kiwi.ashley.nicole.beatstudio.core.audio.OggPacketsAccess
import kiwi.ashley.nicole.beatstudio.core.audio.WemRiff
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseFormatException
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbis
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbisWriter
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Wwise Vorbis files built by hand, for the layouts and setup headers that libvorbis and our own
 * writer do not make: packet headers with granules, two submaps and an ordered codebook.
 */
class WwiseVorbisLayoutTest {
    /** LSB-first bit writer, as Vorbis packs its headers. */
    private class Bits {
        private val bits = ArrayList<Int>()
        fun w(value: Int, n: Int) = apply { for (i in 0 until n) bits += (value ushr i) and 1 }
        fun bytes() = ByteArray((bits.size + 7) / 8) { b -> (0 until 8).sumOf { i -> (bits.getOrElse(b * 8 + i) { 0 }) shl i }.toByte() }
    }

    /** Codebook 21 of the aoTuV library has ordered code lengths. */
    private val orderedCodebook = 21

    /** A Wwise setup header for stereo: one codebook, floor, residue and mode, and a mapping with two submaps. */
    private fun setup(mux: Int = 1) = Bits()
        .w(0, 8).w(orderedCodebook, 10)
        // One floor: one partition of class 0, one dimension, no subclasses.
        .w(0, 6).w(1, 5).w(0, 4).w(0, 3).w(0, 2).w(0, 8).w(0, 2).w(0, 4)
        // One residue of type 0 with one classification.
        .w(0, 6).w(0, 2).w(0, 24).w(0, 24).w(0, 24).w(0, 6).w(0, 8).w(0, 3).w(0, 1)
        // One mapping: two submaps, no coupling; the right channel uses submap [mux].
        .w(0, 6).w(1, 1).w(1, 4).w(0, 1).w(0, 2).w(0, 4).w(mux, 4)
        .w(0, 8).w(0, 8).w(0, 8).w(0, 8).w(0, 8).w(0, 8)
        // One short-block mode.
        .w(0, 6).w(0, 1).w(0, 8)
        .bytes()

    private fun le(vararg fields: Pair<Long, Int>): ByteArray =
        fields.flatMap { (v, n) -> (0 until n).map { (v ushr (8 * it)).toByte() } }.toByteArray()

    /**
     * A stereo 44.1 kHz .wem with [setup] and [audio] packets. With [granules], packets have
     * 6-byte headers (size and granule) and a separate 0x34-byte vorb chunk; else 2-byte headers
     * and the vorb fields inside a 0x42-byte fmt chunk.
     */
    private fun wem(setup: ByteArray, audio: List<ByteArray>, granules: Boolean): ByteArray {
        val header = if (granules) 6 else 2
        var data = ByteArray(0)
        fun packet(p: ByteArray, granule: Long) {
            data += le(p.size.toLong() to 2) + (if (granules) le(granule to 4) else ByteArray(0)) + p
        }
        packet(setup, 0)
        audio.forEachIndexed { i, p -> packet(p, 256L * (i + 1)) }
        val firstAudio = (header + setup.size).toLong()
        val fmt = le(0xFFFFL to 2, 2L to 2, 44100L to 4, 16000L to 4, 0L to 2, 0L to 2, 0x30L to 2, 0L to 2, 3L to 4)
        val chunks = if (granules) {
            val vorb = le(256L * audio.size to 4) + ByteArray(0x14) + le(0L to 4, firstAudio to 4) + ByteArray(0x0C) + le(0L to 4, 8L to 1, 11L to 1, 0L to 2)
            listOf("fmt " to fmt, "vorb" to vorb, "data" to data)
        } else {
            val vorb = le(256L * audio.size to 4, 0L to 4) + ByteArray(8) + le(0L to 4, firstAudio to 4) + ByteArray(0x0C) + le(0L to 4, 8L to 1, 11L to 1)
            listOf("fmt " to fmt + vorb, "data" to data)
        }
        return WemRiff.write(chunks)
    }

    @Test
    fun `two submaps and an ordered codebook survive the trip to Ogg and back`() {
        val ogg = WwiseVorbis(wem(setup(), emptyList(), granules = false)).toOgg()
        val back = WwiseVorbis(WwiseVorbisWriter.fromOgg(ogg)).toOgg()
        assertContentEquals(OggPacketsAccess.packets(ogg)[2], OggPacketsAccess.packets(back)[2])
    }

    @Test
    fun `a channel mapped to a missing submap is refused by both codebook libraries`() {
        assertFailsWith<WwiseFormatException> { WwiseVorbis(wem(setup(mux = 2), emptyList(), granules = false)).toOgg() }
    }

    @Test
    fun `packets with granules keep them in the Ogg pages`() {
        val audio = listOf(byteArrayOf(0, 1), byteArrayOf(0, 2))
        val ogg = WwiseVorbis(wem(setup(), audio, granules = true)).toOgg()
        val packets = OggPacketsAccess.packets(ogg)
        // Without mod packets the audio packets are copied as they are.
        assertContentEquals(audio[0], packets[3])
        assertContentEquals(audio[1], packets[4])
        assertEquals(512L, OggPackets.read(ogg).lastGranule)
    }

    /** An Ogg stream with one page for each of [packets]; the last page has [lastGranule]. CRCs are left at 0. */
    private fun ogg(packets: List<ByteArray>, lastGranule: Long): ByteArray {
        var out = ByteArray(0)
        packets.forEachIndexed { i, p ->
            val lacing = List(p.size / 255) { 255 } + (p.size % 255)
            val granule = if (i == packets.lastIndex) lastGranule else 0L
            out += "OggS".encodeToByteArray() + le(0L to 1, (if (i == 0) 2L else 0L) to 1, granule to 8, 1L to 4, i.toLong() to 4, 0L to 4, lacing.size.toLong() to 1) +
                lacing.map { it.toByte() }.toByteArray() + p
        }
        return out
    }

    @Test
    fun `empty Ogg packets are kept as empty Wwise packets`() {
        val fixture = TestResources.bytes("fixtures/tones-q4.ogg")
        val packets = OggPacketsAccess.packets(fixture)
        val lastGranule = OggPackets.read(fixture).lastGranule
        val plain = WwiseVorbisWriter.fromOgg(ogg(packets, lastGranule))
        val withEmpty = WwiseVorbisWriter.fromOgg(ogg(packets.take(4) + listOf(ByteArray(0)) + packets.drop(4), lastGranule))
        // One more 2-byte packet header, and the same length.
        assertEquals(plain.size + 2, withEmpty.size)
        assertEquals(WwiseVorbis(plain).info, WwiseVorbis(withEmpty).info)
        // And back to Ogg, the empty packet is still there.
        val back = OggPacketsAccess.packets(WwiseVorbis(withEmpty).toOgg())
        assertEquals(packets.size + 1, back.size)
        assertEquals(0, back[4].size)
    }

    @Test
    fun `empty Wwise packets become empty Ogg packets in both packet layouts`() {
        val audio = listOf(byteArrayOf(0, 1), ByteArray(0), byteArrayOf(0, 2), ByteArray(0))
        for (granules in listOf(true, false)) {
            val ogg = WwiseVorbis(wem(setup(), audio, granules)).toOgg()
            val sizes = OggPacketsAccess.packets(ogg).drop(3).map { it.size }
            assertEquals(4, sizes.size, "granules $granules")
            assertEquals(listOf(0, 0), listOf(sizes[1], sizes[3]), "granules $granules")
            assertEquals(true, sizes[0] > 0 && sizes[2] > 0, "granules $granules")
        }
    }
}
