package kiwi.ashley.nicole.beatstudio.platform

/** How the samples of a [PcmChunk] are stored, all little-endian. */
enum class PcmEncoding(val bytesPerSample: Int) { Pcm8(1), Pcm16(2), Pcm24(3), Pcm32(4), Float(4) }

/**
 * Decoded samples, interleaved: [bytes] from 0 to [size]. [durationSeconds] is the length of the
 * whole song (0 when unknown) and [positionSeconds] the time of this chunk.
 */
class PcmChunk(
    val bytes: ByteArray,
    val size: Int,
    val encoding: PcmEncoding,
    val channels: Int,
    val sampleRate: Int,
    val positionSeconds: Double,
    val durationSeconds: Double,
)

/** Decodes any audio file the platform can play (MP3, OGG, FLAC, WAV...). */
interface AudioDecoder {
    /**
     * Decodes the first audio track of [ref], passing each chunk to [onChunk] in order (its array
     * is reused: copy what is kept). Stops when the coroutine is cancelled. Blocking: call it off
     * the main thread.
     */
    suspend fun decode(ref: DocRef, onChunk: (PcmChunk) -> Unit)
}

/** A song file's title and artist tags and its embedded picture (a PNG or JPEG file's bytes). */
class AudioTags(val title: String?, val artist: String?, val picture: ByteArray?) {
    companion object {
        val NONE = AudioTags(null, null, null)
    }
}

/** Reads the tags of song files. Blocking: call off the main thread. */
fun interface AudioTagReader {
    /** The tags of [ref]; [AudioTags.NONE] when it has none or cannot be read. */
    fun readTags(ref: DocRef): AudioTags
}
