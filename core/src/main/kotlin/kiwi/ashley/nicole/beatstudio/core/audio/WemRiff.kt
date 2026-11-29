package kiwi.ashley.nicole.beatstudio.core.audio

import java.io.ByteArrayOutputStream

/** Small helpers to write and read the RIFF chunks of a .wem. */
internal object WemRiff {
    /** Wwise channel configuration: count, standard layout type, speaker mask (stereo = L+R, mono = centre). */
    fun channelConfig(channels: Int): Int {
        val mask = if (channels == 2) 0x3 else 0x4
        return channels or (1 shl 8) or (mask shl 12)
    }

    /** A RIFF WAVE file holding [chunks] in order. */
    fun write(chunks: List<Pair<String, ByteArray>>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((tag, data) in chunks) {
            body.write(tag.toByteArray(Charsets.US_ASCII))
            body.write(le32Bytes(data.size))
            body.write(data)
            if (data.size % 2 == 1) body.write(0)
        }
        val b = body.toByteArray()
        val out = ByteArrayOutputStream(b.size + 12)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(le32Bytes(4 + b.size))
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write(b)
        return out.toByteArray()
    }

    /** The chunks of a RIFF WAVE file as (tag, start, length), or null if it is not one. */
    fun chunks(wem: ByteArray): List<Triple<String, Int, Int>>? {
        if (wem.size < 12 || String(wem, 0, 4, Charsets.US_ASCII) != "RIFF" || String(wem, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        val list = mutableListOf<Triple<String, Int, Int>>()
        var p = 12
        while (p + 8 <= wem.size) {
            val len = le32(wem, p + 4)
            if (len < 0) break
            val body = p + 8
            list += Triple(String(wem, p, 4, Charsets.US_ASCII), body, minOf(len, wem.size - body))
            p = body + len + (len and 1)
        }
        return list
    }

    /** The format tag of a .wem's fmt chunk, or -1. */
    fun formatTag(wem: ByteArray): Int {
        val fmt = chunks(wem)?.firstOrNull { it.first == "fmt " } ?: return -1
        return if (fmt.third >= 2) le16(wem, fmt.second) else -1
    }

    class Writer {
        private val out = ByteArrayOutputStream()
        fun u8(v: Int) = apply { out.write(v and 0xff) }
        fun u16(v: Int) = apply { u8(v); u8(v ushr 8) }
        fun u32(v: Int) = apply { u16(v and 0xffff); u16(v ushr 16) }
        fun bytes() = out.toByteArray()
    }

    private fun le32Bytes(v: Int) = byteArrayOf(v.toByte(), (v ushr 8).toByte(), (v ushr 16).toByte(), (v ushr 24).toByte())
}
