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
        // Extensible PCM, as Wwise writes it: the plain fmt fields, then a 6-byte extension.
        val fmt = leWriter()
            .u16(0xFFFE).u16(channels).u32(sampleRate).u32(sampleRate * blockAlign).u16(blockAlign).u16(16)
            .u16(6).u16(0).u32(WemRiff.channelConfig(channels))
            .toByteArray()
        return WemRiff.write(listOf("fmt " to fmt, "data" to pcm.copyOf(pcm.size / blockAlign * blockAlign)))
    }

    /**
     * Turns a PCM .wem (format 1 or Wwise's extensible 0xFFFE, any extra chunks) into a plain 16-bit
     * WAV that Android can play, or returns null when the .wem is not 16-bit PCM (Vorbis, ADPCM...).
     */
    fun toWav(wem: ByteArray): ByteArray? {
        val chunks = WemRiff.chunks(wem) ?: return null
        val fmt = chunks.firstOrNull { it.first == "fmt " && it.third >= 16 } ?: return null
        val (_, start, size) = chunks.firstOrNull { it.first == "data" } ?: return null
        val format = le16(wem, fmt.second)
        val channels = le16(wem, fmt.second + 2)
        val sampleRate = le32(wem, fmt.second + 4)
        val bits = le16(wem, fmt.second + 14)
        if (format != 0x0001 && format != 0xFFFE) return null
        if (bits != 16 || channels !in 1..8 || sampleRate <= 0) return null
        val blockAlign = channels * 2
        return WemRiff.write(listOf("fmt " to WemRiff.pcmFormat(channels, sampleRate), "data" to wem.copyOfRange(start, start + size / blockAlign * blockAlign)))
    }
}
