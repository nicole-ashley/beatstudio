package kiwi.ashley.nicole.beatstudio.core.audio

/**
 * Writes uncompressed PCM audio as a Wwise .wem (a RIFF WAVE file with Wwise's extended fmt chunk).
 *
 * Experimental for Beatstar: the game's banks describe the song sound as Wwise Vorbis, so it may
 * refuse PCM media. This is what we test on a device.
 */
object PcmWem {
    /**
     * @param pcm interleaved signed 16-bit little-endian samples
     * @param channels 1 or 2
     */
    fun build(pcm: ByteArray, channels: Int, sampleRate: Int): ByteArray {
        require(channels == 1 || channels == 2) { "Only mono and stereo are supported" }
        require(sampleRate in 8000..192000) { "Unsupported sample rate $sampleRate" }
        val blockAlign = channels * 2
        val dataSize = pcm.size / blockAlign * blockAlign
        val fmtSize = 24
        val riffSize = 4 + (8 + fmtSize) + (8 + dataSize)
        val out = ByteArray(8 + riffSize)
        var p = 0
        fun tag(s: String) { s.forEach { out[p++] = it.code.toByte() } }
        fun u16(v: Int) { out[p++] = v.toByte(); out[p++] = (v ushr 8).toByte() }
        fun u32(v: Int) { u16(v and 0xffff); u16(v ushr 16) }
        tag("RIFF"); u32(riffSize); tag("WAVE")
        tag("fmt "); u32(fmtSize)
        u16(0xFFFE) // extensible PCM, as Wwise writes it
        u16(channels)
        u32(sampleRate)
        u32(sampleRate * blockAlign)
        u16(blockAlign)
        u16(16)
        u16(6) // extension size
        u16(0)
        u32(channelConfig(channels))
        tag("data"); u32(dataSize)
        pcm.copyInto(out, p, 0, dataSize)
        return out
    }

    /** Wwise channel configuration: count, standard layout type, speaker mask (stereo = L+R, mono = centre). */
    private fun channelConfig(channels: Int): Int {
        val mask = if (channels == 2) 0x3 else 0x4
        return channels or (1 shl 8) or (mask shl 12)
    }

    /**
     * Turns a PCM .wem (format 1 or Wwise's extensible 0xFFFE, any extra chunks) into a plain 16-bit
     * WAV that Android can play, or returns null when the .wem is not 16-bit PCM (Vorbis, ADPCM...).
     */
    fun toWav(wem: ByteArray): ByteArray? {
        if (wem.size < 12 || String(wem, 0, 4, Charsets.US_ASCII) != "RIFF" || String(wem, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        var channels = 0
        var sampleRate = 0
        var bits = 0
        var format = -1
        var data: Pair<Int, Int>? = null
        var p = 12
        while (p + 8 <= wem.size) {
            val tag = String(wem, p, 4, Charsets.US_ASCII)
            val len = le32(wem, p + 4)
            val body = p + 8
            if (len < 0) break
            when (tag) {
                "fmt " -> if (len >= 16 && body + 16 <= wem.size) {
                    format = le16(wem, body)
                    channels = le16(wem, body + 2)
                    sampleRate = le32(wem, body + 4)
                    bits = le16(wem, body + 14)
                }
                "data" -> data = body to minOf(len, wem.size - body)
            }
            p = body + len + (len and 1)
        }
        val (start, size) = data ?: return null
        if (format != 0x0001 && format != 0xFFFE) return null
        if (bits != 16 || channels !in 1..8 || sampleRate <= 0) return null
        val blockAlign = channels * 2
        val dataSize = size / blockAlign * blockAlign
        val out = java.io.ByteArrayOutputStream(44 + dataSize)
        fun tag(t: String) = out.write(t.toByteArray(Charsets.US_ASCII))
        fun u16(v: Int) { out.write(v and 0xff); out.write((v ushr 8) and 0xff) }
        fun u32(v: Int) { u16(v and 0xffff); u16(v ushr 16) }
        tag("RIFF"); u32(36 + dataSize); tag("WAVE")
        tag("fmt "); u32(16); u16(1); u16(channels); u32(sampleRate); u32(sampleRate * blockAlign); u16(blockAlign); u16(16)
        tag("data"); u32(dataSize)
        out.write(wem, start, dataSize)
        return out.toByteArray()
    }

    private fun le16(b: ByteArray, p: Int) = (b[p].toInt() and 0xff) or ((b[p + 1].toInt() and 0xff) shl 8)
    private fun le32(b: ByteArray, p: Int) = le16(b, p) or (le16(b, p + 2) shl 16)
}
