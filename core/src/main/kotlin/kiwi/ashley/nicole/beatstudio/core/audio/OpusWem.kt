package kiwi.ashley.nicole.beatstudio.core.audio

import java.io.ByteArrayOutputStream

/**
 * Wwise Opus .wem files (format 0x3041, "OPUS_WEM", Wwise 2019.2.3 and later).
 *
 * The data chunk holds raw Opus packets back to back; a "seek" chunk lists each packet's size (u16).
 * The fmt chunk (0x24 bytes) is the usual header at 48 kHz with block size and bits 0, extra size 0x10,
 * then: samples per frame (u16), channel configuration (u32), sample count (s32), packet count (u32),
 * pre-skip (u16), version 1 (u8) and channel mapping 0 (u8). This layout follows the public description
 * in vgmstream; the writer is our own. The packets themselves come from any Opus encoder at 48 kHz.
 */
object OpusWem {
    const val FORMAT_TAG = 0x3041
    const val SAMPLE_RATE = 48000

    /**
     * @param packets raw Opus packets (no Ogg), in order
     * @param sampleCount the audio length in samples at 48 kHz, without the pre-skip
     */
    fun build(packets: List<ByteArray>, channels: Int, sampleCount: Long, preSkip: Int, frameSamples: Int = 960): ByteArray {
        require(channels == 1 || channels == 2) { "Only mono and stereo are supported" }
        require(packets.all { it.size in 1..0xffff }) { "An Opus packet is empty or too large" }
        val dataSize = packets.sumOf { it.size }
        val seconds = sampleCount.toDouble() / SAMPLE_RATE
        val fmt = WemRiff.Writer()
            .u16(FORMAT_TAG).u16(channels).u32(SAMPLE_RATE)
            .u32(if (seconds > 0) (dataSize / seconds).toInt() else 0)
            .u16(0).u16(0)
            .u16(0x10).u16(frameSamples).u32(WemRiff.channelConfig(channels))
            .u32(sampleCount.toInt()).u32(packets.size).u16(preSkip).u8(1).u8(0)
            .bytes()
        val seek = WemRiff.Writer().apply { packets.forEach { u16(it.size) } }.bytes()
        val data = ByteArrayOutputStream(dataSize).apply { packets.forEach { write(it) } }.toByteArray()
        return WemRiff.write(listOf("fmt " to fmt, "seek" to seek, "data" to data))
    }

    fun isOpus(wem: ByteArray) = WemRiff.formatTag(wem) == FORMAT_TAG

    /** Rewraps a Wwise Opus .wem as an Ogg Opus file (playable on Android). */
    fun toOgg(wem: ByteArray): ByteArray {
        val chunks = requireNotNull(WemRiff.chunks(wem)) { "Not a .wem" }
        val fmt = requireNotNull(chunks.firstOrNull { it.first == "fmt " && it.third >= 0x24 }) { "No Opus fmt chunk" }
        require(le16(wem, fmt.second) == FORMAT_TAG) { "Not a Wwise Opus .wem" }
        val seek = requireNotNull(chunks.firstOrNull { it.first == "seek" }) { "No packet table" }
        val data = requireNotNull(chunks.firstOrNull { it.first == "data" }) { "No data chunk" }
        val channels = le16(wem, fmt.second + 2)
        val sampleCount = le32(wem, fmt.second + 0x18).toLong()
        val packetCount = le32(wem, fmt.second + 0x1c)
        val preSkip = le16(wem, fmt.second + 0x20)

        val ogg = OggPages(serial = 0x4f505553)
        val head = WemRiff.Writer().apply {
            "OpusHead".forEach { u8(it.code) }
            u8(1); u8(channels); u16(preSkip); u32(SAMPLE_RATE); u16(0); u8(0)
        }.bytes()
        ogg.page(listOf(head), granule = 0, first = true)
        val tags = WemRiff.Writer().apply {
            "OpusTags".forEach { u8(it.code) }
            val vendor = "Beatstudio"
            u32(vendor.length); vendor.forEach { u8(it.code) }
            u32(0)
        }.bytes()
        ogg.page(listOf(tags), granule = 0)

        val end = preSkip + sampleCount
        var granule = 0L
        var p = data.second
        val pending = mutableListOf<ByteArray>()
        var pendingSize = 0
        val count = minOf(packetCount, seek.third / 2)
        for (i in 0 until count) {
            val size = le16(wem, seek.second + 2 * i)
            if (p + size > data.second + data.third) break
            val packet = wem.copyOfRange(p, p + size)
            p += size
            granule += packetSamples(packet)
            pending += packet
            pendingSize += size
            val last = i == count - 1
            if (last || pending.size >= 50 || pendingSize > 32_000) {
                ogg.page(pending.toList(), granule = if (last) minOf(granule, end) else granule, last = last)
                pending.clear()
                pendingSize = 0
            }
        }
        return ogg.toByteArray()
    }

    /** Samples (at 48 kHz) in one Opus packet, from its TOC byte. */
    fun packetSamples(packet: ByteArray): Int {
        if (packet.isEmpty()) return 0
        val toc = packet[0].toInt() and 0xff
        val config = toc shr 3
        val frame = when {
            config < 12 -> intArrayOf(480, 960, 1920, 2880)[config and 3]
            config < 16 -> intArrayOf(480, 960)[config and 1]
            else -> intArrayOf(120, 240, 480, 960)[config and 3]
        }
        val frames = when (toc and 3) {
            0 -> 1
            1, 2 -> 2
            else -> if (packet.size > 1) packet[1].toInt() and 0x3f else 0
        }
        return frame * frames
    }

    /** Minimal Ogg page writer: each call writes the given whole packets as one page. */
    private class OggPages(private val serial: Int) {
        private val out = ByteArrayOutputStream()
        private var sequence = 0

        fun page(packets: List<ByteArray>, granule: Long, first: Boolean = false, last: Boolean = false) {
            val lacing = ByteArrayOutputStream()
            for (p in packets) {
                var n = p.size
                while (n >= 255) { lacing.write(255); n -= 255 }
                lacing.write(n)
            }
            val segments = lacing.toByteArray()
            require(segments.size <= 255) { "Too many segments in one Ogg page" }
            val header = WemRiff.Writer().apply {
                "OggS".forEach { u8(it.code) }
                u8(0)
                u8((if (first) 2 else 0) or (if (last) 4 else 0))
                u32(granule.toInt()); u32((granule ushr 32).toInt())
                u32(serial); u32(sequence++); u32(0)
                u8(segments.size)
            }.bytes()
            val page = ByteArrayOutputStream().apply {
                write(header); write(segments); packets.forEach { write(it) }
            }.toByteArray()
            val crc = crc(page)
            page[22] = crc.toByte(); page[23] = (crc ushr 8).toByte(); page[24] = (crc ushr 16).toByte(); page[25] = (crc ushr 24).toByte()
            out.write(page)
        }

        fun toByteArray(): ByteArray = out.toByteArray()

        private fun crc(data: ByteArray): Int {
            var c = 0
            for (b in data) c = (c shl 8) xor TABLE[((c ushr 24) and 0xff) xor (b.toInt() and 0xff)]
            return c
        }

        companion object {
            private val TABLE = IntArray(256) { i ->
                var r = i shl 24
                repeat(8) { r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04c11db7 else r shl 1 }
                r
            }
        }
    }
}
