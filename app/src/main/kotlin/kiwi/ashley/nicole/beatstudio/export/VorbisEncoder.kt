package kiwi.ashley.nicole.beatstudio.export

/**
 * Ogg Vorbis encoding with libvorbis (native, see src/main/cpp). The export turns the result into a
 * Wwise Vorbis `.wem` with [kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbisWriter].
 */
object VorbisEncoder {
    /** False when the native library could not be loaded; the export then writes PCM. */
    val available: Boolean by lazy { runCatching { System.loadLibrary("beatvorbis") }.isSuccess }

    /** [pcm]: interleaved signed 16-bit little-endian samples. [quality]: libvorbis VBR quality, -0.1 to 1. */
    fun encode(pcm: ByteArray, channels: Int, rate: Int, quality: Float, onProgress: (Float) -> Unit = {}): ByteArray {
        check(available) { "The Vorbis encoder is not available" }
        val handle = nativeCreate(channels, rate, quality)
        check(handle != 0L) { "libvorbis cannot encode $channels channels at $rate Hz" }
        val out = java.io.ByteArrayOutputStream(pcm.size / 10)
        var finished = false
        try {
            out.write(nativeWrite(handle, ShortArray(0), 0) ?: error("Out of memory"))
            val frameBytes = 2 * channels
            val frames = pcm.size / frameBytes
            val chunk = ShortArray(CHUNK_FRAMES * channels)
            var frame = 0
            while (frame < frames) {
                val n = minOf(CHUNK_FRAMES, frames - frame)
                var p = frame * frameBytes
                for (i in 0 until n * channels) {
                    chunk[i] = ((pcm[p].toInt() and 0xFF) or (pcm[p + 1].toInt() shl 8)).toShort()
                    p += 2
                }
                out.write(nativeWrite(handle, chunk, n) ?: error("Out of memory"))
                frame += n
                onProgress(frame.toFloat() / frames)
            }
            finished = true
            out.write(nativeFinish(handle) ?: error("Out of memory"))
        } finally {
            if (!finished) nativeRelease(handle)
        }
        return out.toByteArray()
    }

    private const val CHUNK_FRAMES = 16384

    @JvmStatic private external fun nativeCreate(channels: Int, rate: Int, quality: Float): Long
    @JvmStatic private external fun nativeWrite(handle: Long, pcm: ShortArray, frames: Int): ByteArray?
    @JvmStatic private external fun nativeFinish(handle: Long): ByteArray?
    @JvmStatic private external fun nativeRelease(handle: Long)
}
