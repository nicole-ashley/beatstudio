package app.beatcomposer.core.audio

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
}
