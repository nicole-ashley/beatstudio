package kiwi.ashley.nicole.beatstudio.core.audio

/** Turns any .wem we know into a file Android can play. */
object WemAudio {
    /** (file extension, bytes) for [wem], or null if its codec is not supported. */
    fun toPlayable(wem: ByteArray): Pair<String, ByteArray>? = when {
        WemRiff.formatTag(wem) == 0xFFFF -> "ogg" to WwiseVorbis(wem).toOgg()
        OpusWem.isOpus(wem) -> "ogg" to OpusWem.toOgg(wem)
        AdpcmWem.codecOf(wem) != null -> AdpcmWem.decode(wem).let { (pcm, channels, rate) -> "wav" to wav(pcm, channels, rate) }
        else -> PcmWem.toWav(wem)?.let { "wav" to it }
    }

    /**
     * The .wem to put in a song folder when [file] is already Wwise audio, or null when it has to be
     * converted. Compressed Wwise codecs are kept as they are. 16-bit PCM at the game's rate is kept
     * too, written with Wwise's fmt chunk; other PCM (a plain WAV at 44.1 kHz, 24-bit...) returns null.
     */
    fun forGame(file: ByteArray): ByteArray? {
        if (!WwiseBank.isWem(file)) return null
        val tag = WemRiff.formatTag(file)
        if (tag != 0x0001 && tag != 0xFFFE) {
            return file.takeIf { tag == 0xFFFF || OpusWem.isOpus(it) || AdpcmWem.codecOf(it) != null }
        }
        val wav = PcmWem.toWav(file) ?: return null
        val channels = (wav[22].toInt() and 0xff) or ((wav[23].toInt() and 0xff) shl 8)
        val rate = (wav[24].toInt() and 0xff) or ((wav[25].toInt() and 0xff) shl 8) or
            ((wav[26].toInt() and 0xff) shl 16) or ((wav[27].toInt() and 0xff) shl 24)
        if (rate != Resampler.GAME_RATE) return null
        return PcmWem.build(wav.copyOfRange(44, wav.size), channels, rate)
    }

    /** A plain 16-bit PCM WAV file. */
    fun wav(pcm: ByteArray, channels: Int, sampleRate: Int): ByteArray {
        val blockAlign = channels * 2
        val fmt = WemRiff.Writer().u16(1).u16(channels).u32(sampleRate).u32(sampleRate * blockAlign).u16(blockAlign).u16(16).bytes()
        return WemRiff.write(listOf("fmt " to fmt, "data" to pcm.copyOf(pcm.size / blockAlign * blockAlign)))
    }
}
