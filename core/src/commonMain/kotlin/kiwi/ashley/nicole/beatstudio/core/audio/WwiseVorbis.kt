/*
 * Wwise RIFF/Vorbis to Ogg Vorbis conversion.
 *
 * Kotlin port of part of ww2ogg (https://github.com/hcs64/ww2ogg):
 * Copyright (c) 2002, Xiph.org Foundation
 * Copyright (c) 2009-2016, Adam Gashlin
 * Distributed under the BSD-style licence in
 * core/codebooks/WW2OGG-LICENSE.txt.
 *
 * Only the "modern" layout is supported (no header triad, 2- or 6-byte packet headers,
 * external codebooks), which is what current Wwise versions write.
 */
package kiwi.ashley.nicole.beatstudio.core.audio

import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.io.encoding.Base64
import kiwi.ashley.nicole.beatstudio.core.hex
import kiwi.ashley.nicole.beatstudio.core.ByteArrayOutput

class WwiseFormatException(message: String) : RuntimeException(message)

/** Packed Vorbis codebooks used by Wwise, as stored by ww2ogg. */
class CodebookLibrary(private val data: ByteArray) {
    private val offsets: IntArray
    private val dataEnd: Int

    init {
        dataEnd = le32(data, data.size - 4)
        val count = (data.size - dataEnd) / 4
        offsets = IntArray(count) { le32(data, dataEnd + it * 4) }
    }

    fun codebook(id: Int): ByteArray? {
        if (id < 0 || id >= offsets.size - 1) return null
        return data.copyOfRange(offsets[id], offsets[id + 1])
    }

    companion object {
        @OptIn(ExperimentalEncodingApi::class)
        private fun load(chunks: List<String>) = CodebookLibrary(Base64.decode(chunks.joinToString("")))

        /** Codebooks for Wwise built with the aoTuV encoder (most recent games). */
        val aoTuV: CodebookLibrary by lazy { load(CodebookData.packedCodebooksAoTuV603) }

        /** Codebooks for older Wwise versions. */
        val standard: CodebookLibrary by lazy { load(CodebookData.packedCodebooks) }
    }
}

/** LSB-first bit reader over a byte range. */
internal class BitReader(private val data: ByteArray, private var pos: Int, private val end: Int = data.size) {
    private var buffer = 0
    private var bitsLeft = 0
    var totalBits = 0L
        private set

    fun bit(): Int {
        if (bitsLeft == 0) {
            if (pos >= end) throw WwiseFormatException("Out of bits")
            buffer = data[pos++].toInt() and 0xff
            bitsLeft = 8
        }
        totalBits++
        bitsLeft--
        return (buffer ushr (7 - bitsLeft)) and 1
    }

    fun read(bits: Int): Int {
        var v = 0
        for (i in 0 until bits) v = v or (bit() shl i)
        return v
    }
}

/** LSB-first bit writer producing Ogg pages. */
internal class OggWriter {
    private val out = ByteArrayOutput()
    private val payload = ByteArray(SEGMENT_SIZE * MAX_SEGMENTS)
    private var payloadBytes = 0
    private var bitBuffer = 0
    private var bitsStored = 0
    private var first = true
    private var continued = false
    private var seqNo = 0
    var granule = 0L

    fun bit(b: Int) {
        if (b != 0) bitBuffer = bitBuffer or (1 shl bitsStored)
        bitsStored++
        if (bitsStored == 8) flushBits()
    }

    fun write(value: Int, bits: Int) {
        for (i in 0 until bits) bit((value ushr i) and 1)
    }

    fun writeLong(value: Long, bits: Int) {
        for (i in 0 until bits) bit(((value ushr i) and 1L).toInt())
    }

    fun vorbisHeader(type: Int) {
        write(type, 8)
        for (c in "vorbis") write(c.code, 8)
    }

    private fun flushBits() {
        if (bitsStored == 0) return
        if (payloadBytes == payload.size) throw WwiseFormatException("Ran out of space in an Ogg packet")
        payload[payloadBytes++] = bitBuffer.toByte()
        bitsStored = 0
        bitBuffer = 0
    }

    /** Writes the page so far; an empty page is skipped unless [empty] asks for an empty packet. */
    fun flushPage(nextContinued: Boolean = false, last: Boolean = false, empty: Boolean = false) {
        if (payloadBytes != payload.size) flushBits()
        if (payloadBytes == 0 && !empty) return
        var segments = (payloadBytes + SEGMENT_SIZE) / SEGMENT_SIZE
        if (segments == MAX_SEGMENTS + 1) segments = MAX_SEGMENTS
        val lacing = ByteArray(segments)
        var left = payloadBytes
        for (i in 0 until segments) {
            lacing[i] = (if (left >= SEGMENT_SIZE) SEGMENT_SIZE.also { left -= SEGMENT_SIZE } else left).toByte()
        }
        val flags = (if (continued) 1 else 0) or (if (first) 2 else 0) or (if (last) 4 else 0)
        val page = OggPage.build(flags, if (granule == 0xFFFFFFFFL) -1L else granule, serial = 1, sequence = seqNo, lacing, payload, payloadBytes)
        out.write(page)
        seqNo++
        first = false
        continued = nextContinued
        payloadBytes = 0
    }

    fun toByteArray(): ByteArray {
        flushPage()
        return out.toByteArray()
    }

    companion object {
        const val MAX_SEGMENTS = 255
        const val SEGMENT_SIZE = 255
    }
}

/** One Ogg page: the 27-byte header, the lacing values and the body, with its checksum filled in. */
internal object OggPage {
    const val HEADER_BYTES = 27

    fun build(flags: Int, granule: Long, serial: Int, sequence: Int, lacing: ByteArray, body: ByteArray, bodySize: Int = body.size): ByteArray {
        require(lacing.size <= 255) { "Too many segments in one Ogg page" }
        val page = ByteArray(HEADER_BYTES + lacing.size + bodySize)
        "OggS".forEachIndexed { i, c -> page[i] = c.code.toByte() }
        page[4] = 0
        page[5] = flags.toByte()
        putLe32(page, 6, granule.toInt())
        putLe32(page, 10, (granule ushr 32).toInt())
        putLe32(page, 14, serial)
        putLe32(page, 18, sequence)
        page[26] = lacing.size.toByte()
        lacing.copyInto(page, HEADER_BYTES)
        body.copyInto(page, HEADER_BYTES + lacing.size, 0, bodySize)
        putLe32(page, 22, OggCrc.checksum(page))
        return page
    }
}

internal object OggCrc {
    private val table = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04c11db7 else r shl 1 }
        r
    }

    fun checksum(data: ByteArray): Int {
        var crc = 0
        for (b in data) crc = (crc shl 8) xor table[((crc ushr 24) and 0xff) xor (b.toInt() and 0xff)]
        return crc
    }
}

private fun ilog(v: Int): Int {
    var r = 0
    var x = v
    while (x != 0) { r++; x = x ushr 1 }
    return r
}

private fun quantVals(entries: Int, dimensions: Int): Int {
    val bits = ilog(entries)
    var vals = entries shr ((bits - 1) * (dimensions - 1) / dimensions)
    while (true) {
        var acc = 1L
        var acc1 = 1L
        repeat(dimensions) { acc *= vals; acc1 *= vals + 1 }
        if (acc <= entries && acc1 > entries) return vals
        if (acc > entries) vals-- else vals++
    }
}

/** Info read from a Wwise Vorbis .wem file. */
data class WemInfo(val channels: Int, val sampleRate: Int, val sampleCount: Long) {
    val durationSeconds: Double get() = sampleCount.toDouble() / sampleRate
}

/** Converts a Wwise RIFF/Vorbis (.wem) file to a standard Ogg Vorbis stream. */
class WwiseVorbis(private val wem: ByteArray) {
    private var fmtOffset = -1
    private var fmtSize = -1
    private var vorbOffset = -1
    private var vorbSize = -1
    private var dataOffset = -1
    private var dataSize = -1

    val channels: Int
    val sampleRate: Int
    private val avgBytesPerSecond: Int
    private val sampleCount: Long
    private val noGranule: Boolean
    private val modPackets: Boolean
    private val setupPacketOffset: Int
    private val firstAudioPacketOffset: Int
    private val blocksize0: Int
    private val blocksize1: Int

    val info: WemInfo get() = WemInfo(channels, sampleRate, sampleCount)

    init {
        if (wem.size < 12 || wem.decodeToString(0, 4) != "RIFF") throw WwiseFormatException("Not a little-endian RIFF file")
        if (wem.decodeToString(8, 8 + 4) != "WAVE") throw WwiseFormatException("Missing WAVE")
        val riffSize = minOf(le32(wem, 4) + 8, wem.size)
        var chunk = 12
        while (chunk + 8 <= riffSize) {
            val type = wem.decodeToString(chunk, chunk + 4)
            val size = le32(wem, chunk + 4)
            when (type) {
                "fmt " -> { fmtOffset = chunk + 8; fmtSize = size }
                "vorb" -> { vorbOffset = chunk + 8; vorbSize = size }
                "data" -> { dataOffset = chunk + 8; dataSize = size }
            }
            chunk += 8 + size
        }
        if (fmtOffset < 0 || dataOffset < 0) throw WwiseFormatException("Missing fmt or data chunk")
        if (vorbOffset < 0) {
            if (fmtSize != 0x42) throw WwiseFormatException("Expected a 0x42 fmt chunk when vorb is missing")
            vorbOffset = fmtOffset + 0x18
        }
        if (le16(wem, fmtOffset) != 0xFFFF) throw WwiseFormatException("Not Wwise Vorbis (codec 0x${hex(le16(wem, fmtOffset))})")
        channels = le16(wem, fmtOffset + 2)
        sampleRate = le32(wem, fmtOffset + 4)
        avgBytesPerSecond = le32(wem, fmtOffset + 8)

        when (vorbSize) {
            -1, 0x2A, 0x32, 0x34 -> Unit
            0x28, 0x2C -> throw WwiseFormatException("Old Wwise Vorbis layout (header triad) is not supported")
            else -> throw WwiseFormatException("Unexpected vorb size $vorbSize")
        }
        sampleCount = le32(wem, vorbOffset).toLong() and 0xffffffffL
        val setupAt: Int
        if (vorbSize == -1 || vorbSize == 0x2A) {
            noGranule = true
            val modSignal = le32(wem, vorbOffset + 4)
            modPackets = modSignal != 0x4A && modSignal != 0x4B && modSignal != 0x69 && modSignal != 0x70
            setupAt = vorbOffset + 0x10
        } else {
            noGranule = false
            modPackets = false
            setupAt = vorbOffset + 0x18
        }
        setupPacketOffset = le32(wem, setupAt)
        firstAudioPacketOffset = le32(wem, setupAt + 4)
        val uidAt = if (vorbSize == -1 || vorbSize == 0x2A) vorbOffset + 0x24 else vorbOffset + 0x2C
        blocksize0 = wem[uidAt + 4].toInt() and 0xff
        blocksize1 = wem[uidAt + 5].toInt() and 0xff
    }

    private inner class Packet(val start: Int) {
        val headerSize = if (noGranule) 2 else 6
        val size = le16(wem, start)
        val granule = if (noGranule) 0L else le32(wem, start + 2).toLong() and 0xffffffffL
        val payload get() = start + headerSize
        val next get() = start + headerSize + size
    }

    /** Converts to Ogg Vorbis, trying the codebook libraries in turn. */
    fun toOgg(): ByteArray {
        var last: Exception? = null
        for (books in listOf(CodebookLibrary.aoTuV, CodebookLibrary.standard)) {
            try {
                return toOgg(books)
            } catch (e: WwiseFormatException) {
                last = e
            }
        }
        throw last ?: WwiseFormatException("Conversion failed")
    }

    fun toOgg(codebooks: CodebookLibrary): ByteArray {
        val os = OggWriter()
        val modeBlockflag = writeHeaders(os, codebooks)
        val modeBits = ilog(modeBlockflag.size - 1)
        var prevBlockflag = false
        // Granule positions are rebuilt from the block sizes (Wwise leaves them out), so
        // players can seek and know the duration: each packet after the first adds
        // prevBlock / 4 + curBlock / 4 samples.
        val shortBlock = 1 shl blocksize0
        val longBlock = 1 shl blocksize1
        var prevBlockSize = -1
        var samples = 0L
        val dataEnd = dataOffset + dataSize
        var offset = dataOffset + firstAudioPacketOffset
        while (offset < dataEnd) {
            val packet = Packet(offset)
            if (offset + packet.headerSize > dataEnd) throw WwiseFormatException("Packet header truncated")
            val p = packet.payload
            if (packet.next > dataEnd) throw WwiseFormatException("Packet truncated")
            if (packet.size > 0) {
                val mode = if (modPackets) BitReader(wem, p, packet.next).read(modeBits)
                else BitReader(wem, p, packet.next).let { it.read(1); it.read(modeBits) }
                val blockSize = if (modeBlockflag.getOrElse(mode) { false }) longBlock else shortBlock
                if (prevBlockSize >= 0) samples += prevBlockSize / 4 + blockSize / 4
                prevBlockSize = blockSize
            }
            os.granule = when {
                !noGranule && packet.granule == 0xFFFFFFFFL -> 1
                !noGranule -> packet.granule
                packet.next >= dataEnd && sampleCount > 0 -> sampleCount
                else -> minOf(samples, if (sampleCount > 0) sampleCount else Long.MAX_VALUE)
            }
            if (packet.size == 0) {
                // An empty packet stays empty (there is no mode to read or byte to copy).
            } else if (modPackets) {
                os.bit(0) // packet type: audio
                val ss = BitReader(wem, p, packet.next)
                val mode = ss.read(modeBits)
                os.write(mode, modeBits)
                val remainder = ss.read(8 - modeBits)
                if (modeBlockflag[mode]) {
                    var nextBlockflag = false
                    val nextStart = packet.next
                    if (nextStart + packet.headerSize <= dataEnd) {
                        val next = Packet(nextStart)
                        if (next.size > 0) {
                            nextBlockflag = modeBlockflag[BitReader(wem, next.payload, next.next).read(modeBits)]
                        }
                    }
                    os.bit(if (prevBlockflag) 1 else 0)
                    os.bit(if (nextBlockflag) 1 else 0)
                }
                prevBlockflag = modeBlockflag[mode]
                os.write(remainder, 8 - modeBits)
            } else {
                os.write(wem[p].toInt() and 0xff, 8)
            }
            for (i in 1 until packet.size) os.write(wem[p + i].toInt() and 0xff, 8)
            offset = packet.next
            os.flushPage(false, offset == dataEnd, empty = packet.size == 0)
        }
        if (offset > dataEnd) throw WwiseFormatException("Page truncated")
        return os.toByteArray()
    }

    /** Writes the identification, comment and setup headers; returns each mode's block flag. */
    private fun writeHeaders(os: OggWriter, codebooks: CodebookLibrary): BooleanArray {
        // Identification
        os.vorbisHeader(1)
        os.write(0, 32)
        os.write(channels, 8)
        os.writeLong(sampleRate.toLong(), 32)
        os.write(0, 32)
        os.writeLong(avgBytesPerSecond.toLong() * 8, 32)
        os.write(0, 32)
        os.write(blocksize0, 4)
        os.write(blocksize1, 4)
        os.bit(1)
        os.flushPage()

        // Comment
        os.vorbisHeader(3)
        val vendor = "converted from Audiokinetic Wwise by Beatstudio (ww2ogg port)"
        os.write(vendor.length, 32)
        for (c in vendor) os.write(c.code, 8)
        os.write(0, 32) // no user comments
        os.bit(1)
        os.flushPage()

        // Setup
        os.vorbisHeader(5)
        val setup = Packet(dataOffset + setupPacketOffset)
        if (setup.granule != 0L) throw WwiseFormatException("Setup packet granule != 0")
        val ss = BitReader(wem, setup.payload, setup.next)

        val codebookCountLess1 = ss.read(8)
        val codebookCount = codebookCountLess1 + 1
        os.write(codebookCountLess1, 8)
        repeat(codebookCount) {
            val id = ss.read(10)
            val cb = codebooks.codebook(id) ?: throw WwiseFormatException("Invalid codebook id $id")
            rebuildCodebook(BitReader(cb, 0), cb.size, os)
        }

        // Time domain transforms (placeholder)
        os.write(0, 6)
        os.write(0, 16)

        // Floors
        val floorCountLess1 = ss.read(6)
        val floorCount = floorCountLess1 + 1
        os.write(floorCountLess1, 6)
        repeat(floorCount) {
            os.write(1, 16) // floor type 1
            val partitions = ss.read(5)
            os.write(partitions, 5)
            val classList = IntArray(partitions)
            var maxClass = 0
            for (j in 0 until partitions) {
                classList[j] = ss.read(4).also { os.write(it, 4) }
                maxClass = maxOf(maxClass, classList[j])
            }
            val classDimensions = IntArray(maxClass + 1)
            for (j in 0..maxClass) {
                classDimensions[j] = ss.read(3).also { os.write(it, 3) } + 1
                val subclasses = ss.read(2).also { os.write(it, 2) }
                if (subclasses != 0) {
                    val masterbook = ss.read(8).also { os.write(it, 8) }
                    if (masterbook >= codebookCount) throw WwiseFormatException("Invalid floor1 masterbook")
                }
                repeat(1 shl subclasses) {
                    val bookPlus1 = ss.read(8).also { os.write(it, 8) }
                    if (bookPlus1 - 1 >= codebookCount) throw WwiseFormatException("Invalid floor1 subclass book")
                }
            }
            os.write(ss.read(2), 2) // multiplier - 1
            val rangeBits = ss.read(4).also { os.write(it, 4) }
            for (j in 0 until partitions) {
                repeat(classDimensions[classList[j]]) { os.write(ss.read(rangeBits), rangeBits) }
            }
        }

        // Residues
        val residueCountLess1 = ss.read(6)
        val residueCount = residueCountLess1 + 1
        os.write(residueCountLess1, 6)
        repeat(residueCount) {
            val type = ss.read(2)
            os.write(type, 16)
            if (type > 2) throw WwiseFormatException("Invalid residue type")
            os.write(ss.read(24), 24) // begin
            os.write(ss.read(24), 24) // end
            os.write(ss.read(24), 24) // partition size - 1
            val classificationsLess1 = ss.read(6).also { os.write(it, 6) }
            val classbook = ss.read(8).also { os.write(it, 8) }
            if (classbook >= codebookCount) throw WwiseFormatException("Invalid residue classbook")
            val classifications = classificationsLess1 + 1
            val cascade = IntArray(classifications) {
                val low = ss.read(3).also { os.write(it, 3) }
                val flag = ss.read(1).also { os.write(it, 1) }
                val high = if (flag != 0) ss.read(5).also { os.write(it, 5) } else 0
                high * 8 + low
            }
            for (c in cascade) for (k in 0 until 8) {
                if (c and (1 shl k) != 0) {
                    val book = ss.read(8).also { os.write(it, 8) }
                    if (book >= codebookCount) throw WwiseFormatException("Invalid residue book")
                }
            }
        }

        // Mappings
        val mappingCountLess1 = ss.read(6)
        val mappingCount = mappingCountLess1 + 1
        os.write(mappingCountLess1, 6)
        repeat(mappingCount) {
            os.write(0, 16) // mapping type 0
            val submapsFlag = ss.read(1).also { os.write(it, 1) }
            var submaps = 1
            if (submapsFlag != 0) submaps = ss.read(4).also { os.write(it, 4) } + 1
            val squarePolar = ss.read(1).also { os.write(it, 1) }
            if (squarePolar != 0) {
                val steps = ss.read(8).also { os.write(it, 8) } + 1
                val bits = ilog(channels - 1)
                repeat(steps) {
                    val magnitude = ss.read(bits).also { os.write(it, bits) }
                    val angle = ss.read(bits).also { os.write(it, bits) }
                    if (angle == magnitude || magnitude >= channels || angle >= channels) throw WwiseFormatException("Invalid coupling")
                }
            }
            val reserved = ss.read(2).also { os.write(it, 2) }
            if (reserved != 0) throw WwiseFormatException("Mapping reserved field nonzero")
            if (submaps > 1) repeat(channels) {
                val mux = ss.read(4).also { os.write(it, 4) }
                if (mux >= submaps) throw WwiseFormatException("mapping_mux >= submaps")
            }
            repeat(submaps) {
                os.write(ss.read(8), 8) // time config
                val floor = ss.read(8).also { os.write(it, 8) }
                if (floor >= floorCount) throw WwiseFormatException("Invalid floor mapping")
                val residue = ss.read(8).also { os.write(it, 8) }
                if (residue >= residueCount) throw WwiseFormatException("Invalid residue mapping")
            }
        }

        // Modes
        val modeCountLess1 = ss.read(6)
        val modeCount = modeCountLess1 + 1
        os.write(modeCountLess1, 6)
        val blockflags = BooleanArray(modeCount)
        for (i in 0 until modeCount) {
            val flag = ss.read(1).also { os.write(it, 1) }
            blockflags[i] = flag != 0
            os.write(0, 16) // window type
            os.write(0, 16) // transform type
            val mapping = ss.read(8).also { os.write(it, 8) }
            if (mapping >= mappingCount) throw WwiseFormatException("Invalid mode mapping")
        }
        os.bit(1) // framing
        os.flushPage()

        if ((ss.totalBits + 7) / 8 != setup.size.toLong()) throw WwiseFormatException("Did not read exactly the setup packet")
        if (setup.next != dataOffset + firstAudioPacketOffset) throw WwiseFormatException("First audio packet does not follow the setup packet")
        return blockflags
    }

    /** Expands one packed codebook to the standard Vorbis codebook layout. */
    private fun rebuildCodebook(bis: BitReader, cbSize: Int, os: OggWriter) {
        val dimensions = bis.read(4)
        val entries = bis.read(14)
        os.write(0x564342, 24)
        os.write(dimensions, 16)
        os.write(entries, 24)

        val ordered = bis.read(1).also { os.write(it, 1) }
        if (ordered != 0) {
            os.write(bis.read(5), 5) // initial length
            var current = 0
            while (current < entries) {
                val bits = ilog(entries - current)
                val number = bis.read(bits).also { os.write(it, bits) }
                current += number
            }
            if (current > entries) throw WwiseFormatException("Codebook entry count out of range")
        } else {
            val lengthLength = bis.read(3)
            val sparse = bis.read(1)
            if (lengthLength == 0 || lengthLength > 5) throw WwiseFormatException("Nonsense codeword length")
            os.write(sparse, 1)
            for (i in 0 until entries) {
                var present = true
                if (sparse != 0) present = bis.read(1).also { os.write(it, 1) } != 0
                if (present) os.write(bis.read(lengthLength), 5)
            }
        }

        val lookupType = bis.read(1)
        os.write(lookupType, 4)
        if (lookupType == 1) {
            os.writeLong(bis.read(32).toLong() and 0xffffffffL, 32) // min
            os.writeLong(bis.read(32).toLong() and 0xffffffffL, 32) // max
            val valueLength = bis.read(4).also { os.write(it, 4) }
            os.write(bis.read(1), 1) // sequence flag
            repeat(quantVals(entries, dimensions)) { os.write(bis.read(valueLength + 1), valueLength + 1) }
        }
        if (bis.totalBits / 8 + 1 != cbSize.toLong()) throw WwiseFormatException("Codebook size mismatch")
    }
}

/** Test access to the Ogg page checksum. */
object OggCrcAccess {
    fun checksum(data: ByteArray): Int = OggCrc.checksum(data)
}
