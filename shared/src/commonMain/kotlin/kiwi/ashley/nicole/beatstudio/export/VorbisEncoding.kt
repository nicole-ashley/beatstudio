package kiwi.ashley.nicole.beatstudio.export

import kiwi.ashley.nicole.beatstudio.core.ByteArrayOutput
import kiwi.ashley.nicole.beatstudio.platform.VorbisEncoder

private const val CHUNK_FRAMES = 16384

/**
 * Encodes [pcm] (interleaved signed 16-bit little-endian samples, [channels] of them) as Ogg
 * Vorbis. [quality]: libvorbis VBR quality, -0.1 to 1. The stream has [outChannels] (mono can
 * become stereo) and starts with [silenceFrames] of silence; both are made chunk by chunk, so no
 * second copy of [pcm] is needed. The export turns the result into a Wwise Vorbis `.wem`.
 */
fun VorbisEncoder.encode(
    pcm: ByteArray,
    channels: Int,
    rate: Int,
    quality: Float,
    outChannels: Int = channels,
    silenceFrames: Int = 0,
    onProgress: (Float) -> Unit = {},
): ByteArray {
    check(available) { "The Vorbis encoder is not available" }
    require(outChannels == channels || (channels == 1 && outChannels == 2)) { "Cannot turn $channels channels into $outChannels" }
    val stream = start(outChannels, rate, quality)
    val out = ByteArrayOutput(pcm.size / 10)
    var finished = false
    try {
        out.write(stream.headers())
        val chunk = ShortArray(CHUNK_FRAMES * outChannels)
        var silence = silenceFrames
        while (silence > 0) {
            val n = minOf(CHUNK_FRAMES, silence)
            out.write(stream.write(chunk, n))
            silence -= n
        }
        val frameBytes = 2 * channels
        val frames = pcm.size / frameBytes
        var frame = 0
        while (frame < frames) {
            val n = minOf(CHUNK_FRAMES, frames - frame)
            var p = frame * frameBytes
            var o = 0
            for (i in 0 until n * channels) {
                val v = ((pcm[p].toInt() and 0xFF) or (pcm[p + 1].toInt() shl 8)).toShort()
                repeat(outChannels / channels) { chunk[o++] = v }
                p += 2
            }
            out.write(stream.write(chunk, n))
            frame += n
            onProgress(frame.toFloat() / frames)
        }
        finished = true
        out.write(stream.finish())
    } finally {
        if (!finished) stream.release()
    }
    return out.toByteArray()
}
