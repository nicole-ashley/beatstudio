package kiwi.ashley.nicole.beatstudio.core.audio

import java.io.ByteArrayOutputStream

/**
 * Turns a standard Ogg Vorbis stream into a Wwise Vorbis .wem, the format of the game's own songs.
 *
 * This is the reverse of [WwiseVorbis.toOgg], written from the format as that reader understands it:
 * - the setup header keeps only what Wwise stores: each codebook becomes its 10-bit number in the
 *   aoTuV codebook library (libvorbis's books are all in it), the time domain, floor and mapping
 *   types and the mode window/transform types are dropped, and residue types take 2 bits;
 * - audio packets lose the packet-type bit and, for long blocks, the previous/next window flags;
 * - each packet gets a 2-byte size header, and the data starts with a seek table.
 *
 * The layout of the fmt chunk, the seek table and the unknown header fields follow a .wem made by
 * Wwise for a 44.1 kHz stereo song encoded at libvorbis quality 4; see [write].
 */
object WwiseVorbisWriter {
    /** Samples per seek table entry, as in the reference file. */
    const val SEEK_GRANULARITY = 16384

    /** Codebook bits (as in an Ogg setup header) to their number in the aoTuV library. */
    private val libraryIds: Map<String, Int> by lazy {
        val lib = CodebookLibrary.aoTuV
        buildMap {
            var id = 0
            while (true) {
                val cb = lib.codebook(id) ?: break
                if (cb.isNotEmpty()) runCatching { expandCodebook(cb) }.getOrNull()?.let { putIfAbsent(it, id) }
                id++
            }
        }
    }

    /** Converts [ogg] (one Vorbis stream) to a .wem. */
    fun fromOgg(ogg: ByteArray): ByteArray {
        val stream = OggPackets.read(ogg)
        val packets = stream.packets
        if (packets.size < 3) throw WwiseFormatException("Not a Vorbis stream: fewer than 3 packets")
        val ident = BitReader(packets[0], 0)
        if (ident.read(8) != 1) throw WwiseFormatException("First packet is not a Vorbis identification header")
        repeat(6) { ident.read(8) } // "vorbis"
        ident.read(32) // version
        val channels = ident.read(8)
        val sampleRate = ident.read(32)
        ident.read(32) // maximum bitrate
        val nominalBitrate = ident.read(32)
        ident.read(32) // minimum bitrate
        val blocksize0 = ident.read(4)
        val blocksize1 = ident.read(4)

        val setupBits = BitSink()
        val modeBlockflags = convertSetup(packets[2], channels, setupBits)
        val setup = setupBits.toByteArray()
        val modeBits = ilog2(modeBlockflags.size - 1)

        // Audio packets in Wwise form, and the samples each one adds (as Ogg granules count them).
        val audio = ArrayList<ByteArray>(packets.size - 3)
        val granules = LongArray(packets.size - 3)
        var granule = 0L
        var previousBlock = -1
        for (i in 3 until packets.size) {
            val p = packets[i]
            if (p.isEmpty()) {
                audio += p
                granules[i - 3] = granule
                continue
            }
            val r = BitReader(p, 0)
            if (r.read(1) != 0) throw WwiseFormatException("Unexpected non-audio packet")
            val mode = r.read(modeBits)
            val long = modeBlockflags.getOrElse(mode) { throw WwiseFormatException("Invalid mode $mode") }
            if (long) r.read(2) // previous and next window flags: Wwise works them out again
            val out = BitSink()
            out.write(mode, modeBits)
            val left = p.size * 8L - r.totalBits
            for (b in 0 until left) out.bit(r.bit())
            audio += out.toByteArray(p.size)
            val block = 1 shl (if (long) blocksize1 else blocksize0)
            if (previousBlock >= 0) granule += previousBlock / 4 + block / 4
            previousBlock = block
            granules[i - 3] = granule
        }
        val totalBlocks = granule
        // The real length (the last page's granule) can be a little shorter than the blocks.
        val sampleCount = if (stream.lastGranule in 1..totalBlocks) stream.lastGranule else totalBlocks
        return write(channels, sampleRate, nominalBitrate, blocksize0, blocksize1, setup, audio, granules, sampleCount, totalBlocks)
    }

    private fun write(
        channels: Int,
        sampleRate: Int,
        nominalBitrate: Int,
        blocksize0: Int,
        blocksize1: Int,
        setup: ByteArray,
        audio: List<ByteArray>,
        granules: LongArray,
        sampleCount: Long,
        totalBlocks: Long,
    ): ByteArray {
        if (setup.size > 0xFFFF || audio.any { it.size > 0xFFFF }) throw WwiseFormatException("Packet too big for a .wem")
        // Seek table: one (samples, bytes) entry each time the next packet's granule reaches
        // SEEK_GRANULARITY samples past the last entry. The first entry also counts the setup packet.
        val seek = ByteArrayOutputStream()
        var segmentBytes = 2 + setup.size
        var last = 0L
        for (i in audio.indices) {
            segmentBytes += 2 + audio[i].size
            if (i + 1 >= audio.size) break
            val next = granules[i + 1]
            if (next - last >= SEEK_GRANULARITY) {
                le16(seek, (next - last).toInt())
                le16(seek, segmentBytes)
                last = next
                segmentBytes = 0
            }
        }
        val seekTable = seek.toByteArray()

        val data = ByteArrayOutputStream()
        data.write(seekTable)
        le16(data, setup.size)
        data.write(setup)
        for (p in audio) { le16(data, p.size); data.write(p) }
        val dataBytes = data.toByteArray()

        val trim = (totalBlocks - sampleCount).toInt().coerceIn(0, 0xFFFF)
        val vorb = WemRiff.Writer()
            .u32(sampleCount.toInt())
            .u32(2 + setup.size) // the reference file has the setup packet's size here
            .u32(dataBytes.size - seekTable.size) // bytes from the setup packet to the end
            .u16(0).u16(trim)
            .u32(seekTable.size) // setup packet offset
            .u32(seekTable.size + 2 + setup.size) // first audio packet offset
            .u16(audio.maxOfOrNull { it.size } ?: 0).u16(trim)
            // Two values the reference file has for this setup; their meaning is unknown.
            .u32(70768).u32(72464)
            .u32(0x20CEF588) // setup id, as in the reference file
            .u8(blocksize0).u8(blocksize1)
            .bytes()
        val fmt = WemRiff.Writer()
            .u16(0xFFFF).u16(channels).u32(sampleRate).u32(nominalBitrate / 8).u16(0).u16(0)
            .u16(0x30).u16(0).u32(WemRiff.channelConfig(channels))
            .bytes() + vorb
        return WemRiff.write(listOf("fmt " to fmt, "hash" to ByteArray(16), "data" to dataBytes))
    }

    /** Reads an Ogg setup header and writes Wwise's form of it; returns each mode's block flag. */
    private fun convertSetup(packet: ByteArray, channels: Int, out: BitSink): BooleanArray {
        val r = BitReader(packet, 0)
        if (r.read(8) != 5) throw WwiseFormatException("Third packet is not a Vorbis setup header")
        repeat(6) { r.read(8) }

        val codebooks = r.read(8) + 1
        out.write(codebooks - 1, 8)
        repeat(codebooks) {
            val bits = readCodebookBits(r)
            val id = libraryIds[bits] ?: throw WwiseFormatException("A codebook is not in the Wwise library")
            out.write(id, 10)
        }

        val times = r.read(6) + 1
        repeat(times) { if (r.read(16) != 0) throw WwiseFormatException("Unsupported time domain type") }

        val floors = r.read(6) + 1
        out.write(floors - 1, 6)
        repeat(floors) {
            if (r.read(16) != 1) throw WwiseFormatException("Only floor type 1 is supported")
            val partitions = r.copy(5, out)
            val classList = IntArray(partitions) { r.copy(4, out) }
            val maxClass = classList.maxOrNull() ?: -1
            val dims = IntArray(maxClass + 1)
            for (c in 0..maxClass) {
                dims[c] = r.copy(3, out) + 1
                val sub = r.copy(2, out)
                if (sub != 0) r.copy(8, out)
                repeat(1 shl sub) { r.copy(8, out) }
            }
            r.copy(2, out)
            val rangeBits = r.copy(4, out)
            for (p in 0 until partitions) repeat(dims[classList[p]]) { r.copy(rangeBits, out) }
        }

        val residues = r.read(6) + 1
        out.write(residues - 1, 6)
        repeat(residues) {
            val type = r.read(16)
            if (type > 2) throw WwiseFormatException("Invalid residue type")
            out.write(type, 2)
            r.copy(24, out); r.copy(24, out); r.copy(24, out)
            val classifications = r.copy(6, out) + 1
            r.copy(8, out)
            val cascade = IntArray(classifications) {
                val low = r.copy(3, out)
                val high = if (r.copy(1, out) != 0) r.copy(5, out) else 0
                high * 8 + low
            }
            for (c in cascade) for (k in 0 until 8) if (c and (1 shl k) != 0) r.copy(8, out)
        }

        val mappings = r.read(6) + 1
        out.write(mappings - 1, 6)
        repeat(mappings) {
            if (r.read(16) != 0) throw WwiseFormatException("Only mapping type 0 is supported")
            val submaps = if (r.copy(1, out) != 0) r.copy(4, out) + 1 else 1
            if (r.copy(1, out) != 0) {
                val steps = r.copy(8, out) + 1
                val bits = ilog2(channels - 1)
                repeat(steps) { r.copy(bits, out); r.copy(bits, out) }
            }
            r.copy(2, out)
            if (submaps > 1) repeat(channels) { r.copy(4, out) }
            repeat(submaps) { r.copy(8, out); r.copy(8, out); r.copy(8, out) }
        }

        val modes = r.read(6) + 1
        out.write(modes - 1, 6)
        return BooleanArray(modes) {
            val flag = r.copy(1, out)
            r.read(16); r.read(16) // window and transform types
            r.copy(8, out)
            flag != 0
        }
    }

    /** Reads one codebook from an Ogg setup header and returns its bits as a string of 0s and 1s. */
    private fun readCodebookBits(r: BitReader): String {
        val s = StringBuilder()
        fun take(n: Int): Int = r.read(n).also { v -> for (i in 0 until n) s.append(if ((v ushr i) and 1 != 0) '1' else '0') }
        if (take(24) != 0x564342) throw WwiseFormatException("Bad codebook sync")
        val dimensions = take(16)
        val entries = take(24)
        if (take(1) != 0) {
            take(5)
            var current = 0
            while (current < entries) current += take(ilog2(entries - current))
        } else {
            val sparse = take(1)
            repeat(entries) { if (sparse == 0 || take(1) != 0) take(5) }
        }
        val lookup = take(4)
        if (lookup == 1 || lookup == 2) {
            take(32); take(32)
            val valueBits = take(4) + 1
            take(1)
            val values = if (lookup == 1) lookup1Values(entries, dimensions) else entries * dimensions
            repeat(values) { take(valueBits) }
        } else if (lookup != 0) throw WwiseFormatException("Bad codebook lookup type")
        return s.toString()
    }

    /** A packed library codebook expanded to Ogg setup bits, as [WwiseVorbis] does when decoding. */
    private fun expandCodebook(cb: ByteArray): String {
        val r = BitReader(cb, 0)
        val s = StringBuilder()
        fun put(v: Int, n: Int) { for (i in 0 until n) s.append(if ((v ushr i) and 1 != 0) '1' else '0') }
        val dimensions = r.read(4)
        val entries = r.read(14)
        put(0x564342, 24); put(dimensions, 16); put(entries, 24)
        val ordered = r.read(1).also { put(it, 1) }
        if (ordered != 0) {
            put(r.read(5), 5)
            var current = 0
            while (current < entries) {
                val n = ilog2(entries - current)
                val number = r.read(n).also { put(it, n) }
                current += number
            }
        } else {
            val lengthBits = r.read(3)
            val sparse = r.read(1).also { put(it, 1) }
            if (lengthBits == 0 || lengthBits > 5) throw WwiseFormatException("Bad codeword length size")
            repeat(entries) {
                val present = sparse == 0 || r.read(1).also { put(it, 1) } != 0
                if (present) put(r.read(lengthBits), 5)
            }
        }
        val lookup = r.read(1)
        put(lookup, 4)
        if (lookup == 1) {
            put(r.read(32), 32); put(r.read(32), 32)
            val valueLength = r.read(4).also { put(it, 4) }
            put(r.read(1), 1)
            repeat(lookup1Values(entries, dimensions)) { put(r.read(valueLength + 1), valueLength + 1) }
        }
        return s.toString()
    }

    private fun BitReader.copy(bits: Int, out: BitSink): Int = read(bits).also { out.write(it, bits) }

    private fun lookup1Values(entries: Int, dimensions: Int): Int {
        var vals = 0
        while (true) {
            var acc = 1L
            repeat(dimensions) { acc *= (vals + 1) }
            if (acc > entries) return vals
            vals++
        }
    }

    private fun ilog2(v: Int): Int {
        var n = 0
        var x = v
        while (x > 0) { n++; x = x ushr 1 }
        return n
    }

    private fun le16(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    /** LSB-first bit writer to a byte array. */
    private class BitSink {
        private val out = ByteArrayOutputStream()
        private var buffer = 0
        private var count = 0
        var bits = 0L
            private set

        fun bit(b: Int) {
            if (b != 0) buffer = buffer or (1 shl count)
            count++
            bits++
            if (count == 8) { out.write(buffer); buffer = 0; count = 0 }
        }

        fun write(v: Int, n: Int) { for (i in 0 until n) bit((v ushr i) and 1) }

        /** The bytes written, padded with zero bits; at most [maxBytes] when given. */
        fun toByteArray(maxBytes: Int = Int.MAX_VALUE): ByteArray {
            val bytes = if (count > 0) out.toByteArray() + buffer.toByte() else out.toByteArray()
            return if (bytes.size > maxBytes) bytes.copyOf(maxBytes) else bytes
        }
    }
}

/** The packets of an Ogg stream (one logical stream), and the last page's granule position. */
internal class OggPackets(val packets: List<ByteArray>, val lastGranule: Long) {
    companion object {
        fun read(ogg: ByteArray): OggPackets {
            val packets = ArrayList<ByteArray>()
            val current = ByteArrayOutputStream()
            var p = 0
            var lastGranule = 0L
            while (p + 27 <= ogg.size) {
                if (String(ogg, p, 4, Charsets.US_ASCII) != "OggS") throw WwiseFormatException("Bad Ogg page")
                val granule = (le32(ogg, p + 6).toLong() and 0xFFFFFFFFL) or ((le32(ogg, p + 10).toLong() and 0xFFFFFFFFL) shl 32)
                if (granule != -1L) lastGranule = granule
                val segments = ogg[p + 26].toInt() and 0xFF
                var q = p + 27 + segments
                for (i in 0 until segments) {
                    val len = ogg[p + 27 + i].toInt() and 0xFF
                    if (q + len > ogg.size) throw WwiseFormatException("Truncated Ogg page")
                    current.write(ogg, q, len)
                    q += len
                    if (len < 255) {
                        packets += current.toByteArray()
                        current.reset()
                    }
                }
                p = q
            }
            return OggPackets(packets, lastGranule)
        }
    }
}

/** Test access to Ogg packet splitting. */
object OggPacketsAccess {
    fun packets(ogg: ByteArray): List<ByteArray> = OggPackets.read(ogg).packets
}
