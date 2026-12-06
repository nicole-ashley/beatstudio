package kiwi.ashley.nicole.beatstudio.platform

/** Ogg Vorbis encoding with libvorbis. */
interface VorbisEncoder {
    /** False when libvorbis cannot be used; the export then writes PCM. */
    val available: Boolean

    /** Starts an Ogg stream of [channels] at [rate] Hz; [quality] is libvorbis VBR quality, -0.1 to 1. */
    fun start(channels: Int, rate: Int, quality: Float): VorbisStream
}

/** One Ogg Vorbis stream being encoded. Each call returns the Ogg bytes it produced. */
interface VorbisStream {
    /** The stream's headers. */
    fun headers(): ByteArray

    /** Encodes [frames] frames of interleaved 16-bit samples from [pcm]. */
    fun write(pcm: ShortArray, frames: Int): ByteArray

    /** Ends the stream and frees it. */
    fun finish(): ByteArray

    /** Frees a stream that was not finished. */
    fun release()
}
