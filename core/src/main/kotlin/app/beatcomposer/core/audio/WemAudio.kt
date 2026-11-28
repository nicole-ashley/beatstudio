package app.beatcomposer.core.audio

/** Turns any .wem we know into a file Android can play. */
object WemAudio {
    /** (file extension, bytes) for [wem], or null if its codec is not supported. */
    fun toPlayable(wem: ByteArray): Pair<String, ByteArray>? = when {
        WemRiff.formatTag(wem) == 0xFFFF -> "ogg" to WwiseVorbis(wem).toOgg()
        OpusWem.isOpus(wem) -> "ogg" to OpusWem.toOgg(wem)
        AdpcmWem.codecOf(wem) != null -> AdpcmWem.decode(wem).let { (pcm, channels, rate) -> "wav" to wav(pcm, channels, rate) }
        else -> PcmWem.toWav(wem)?.let { "wav" to it }
    }

    /** A plain 16-bit PCM WAV file. */
    fun wav(pcm: ByteArray, channels: Int, sampleRate: Int): ByteArray {
        val blockAlign = channels * 2
        val fmt = WemRiff.Writer().u16(1).u16(channels).u32(sampleRate).u32(sampleRate * blockAlign).u16(blockAlign).u16(16).bytes()
        return WemRiff.write(listOf("fmt " to fmt, "data" to pcm.copyOf(pcm.size / blockAlign * blockAlign)))
    }
}
