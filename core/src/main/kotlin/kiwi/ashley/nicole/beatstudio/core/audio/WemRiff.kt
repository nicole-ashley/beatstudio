package kiwi.ashley.nicole.beatstudio.core.audio

/** Small helpers to write and read the RIFF chunks of a .wem. */
internal object WemRiff {
    /** Wwise channel configuration: count, standard layout type, speaker mask (stereo = L+R, mono = centre). */
    fun channelConfig(channels: Int): Int {
        val mask = if (channels == 2) 0x3 else 0x4
        return channels or (1 shl 8) or (mask shl 12)
    }

    /** A RIFF WAVE file holding [chunks] in order. */
    fun write(chunks: List<Pair<String, ByteArray>>): ByteArray {
        val bodySize = chunks.sumOf { (_, data) -> 8 + data.size + data.size % 2 }
        val out = leWriter().tag("RIFF").u32(4 + bodySize).tag("WAVE")
        for ((tag, data) in chunks) {
            out.tag(tag).u32(data.size).bytes(data)
            if (data.size % 2 == 1) out.u8(0)
        }
        return out.toByteArray()
    }

    /** A WAVE fmt chunk body for 16-bit PCM (format 1). */
    fun pcmFormat(channels: Int, sampleRate: Int): ByteArray {
        val blockAlign = channels * 2
        return leWriter().u16(1).u16(channels).u32(sampleRate).u32(sampleRate * blockAlign).u16(blockAlign).u16(16).toByteArray()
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

}
