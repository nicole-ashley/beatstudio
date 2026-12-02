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
        val channels = le16(wav, 22)
        val rate = le32(wav, 24)
        if (rate != Resampler.GAME_RATE) return null
        return PcmWem.build(wav.copyOfRange(44, wav.size), channels, rate)
    }

    /** A plain 16-bit PCM WAV file. */
    fun wav(pcm: ByteArray, channels: Int, sampleRate: Int): ByteArray {
        val blockAlign = channels * 2
        return WemRiff.write(listOf("fmt " to WemRiff.pcmFormat(channels, sampleRate), "data" to pcm.copyOf(pcm.size / blockAlign * blockAlign)))
    }
}

/** What an audio file is, from its first bytes: a Unity bundle (Beatstar audio), a RIFF file (.wem or WAV), or anything else. */
enum class AudioFileKind {
    UnityBundle, Riff, Other;

    companion object {
        /** Bytes [of] needs. */
        const val HEAD_BYTES = 8

        fun of(head: ByteArray): AudioFileKind = when {
            head.startsWith("UnityFS") -> UnityBundle
            head.startsWith("RIFF") -> Riff
            else -> Other
        }

        private fun ByteArray.startsWith(tag: String) = size >= tag.length && tag.indices.all { this[it] == tag[it].code.toByte() }
    }
}
