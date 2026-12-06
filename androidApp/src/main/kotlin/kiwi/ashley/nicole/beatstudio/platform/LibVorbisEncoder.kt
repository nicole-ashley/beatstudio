package kiwi.ashley.nicole.beatstudio.platform

/** [VorbisEncoder] with libvorbis, built for Android in src/main/cpp. */
object LibVorbisEncoder : VorbisEncoder {
    override val available: Boolean by lazy { runCatching { System.loadLibrary("beatvorbis") }.isSuccess }

    override fun start(channels: Int, rate: Int, quality: Float): VorbisStream {
        check(available) { "The Vorbis encoder is not available" }
        val handle = nativeCreate(channels, rate, quality)
        check(handle != 0L) { "libvorbis cannot encode $channels channels at $rate Hz" }
        return object : VorbisStream {
            override fun headers() = nativeWrite(handle, ShortArray(0), 0) ?: error("Out of memory")

            override fun write(pcm: ShortArray, frames: Int) = nativeWrite(handle, pcm, frames) ?: error("Out of memory")

            override fun finish() = nativeFinish(handle) ?: error("Out of memory")

            override fun release() = nativeRelease(handle)
        }
    }

    @JvmStatic private external fun nativeCreate(channels: Int, rate: Int, quality: Float): Long
    @JvmStatic private external fun nativeWrite(handle: Long, pcm: ShortArray, frames: Int): ByteArray?
    @JvmStatic private external fun nativeFinish(handle: Long): ByteArray?
    @JvmStatic private external fun nativeRelease(handle: Long)
}
