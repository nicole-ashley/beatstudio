package kiwi.ashley.nicole.beatstudio.export

import kiwi.ashley.nicole.beatstudio.platform.AudioDecoder
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.PcmChunk
import kiwi.ashley.nicole.beatstudio.platform.PcmEncoding

/** Decoded audio: interleaved signed 16-bit little-endian samples. */
class DecodedAudio(val pcm: ByteArray, val channels: Int, val sampleRate: Int) {
    val seconds: Double get() = pcm.size / (2.0 * channels * sampleRate)
}

/**
 * Decodes all of [ref] to 16-bit PCM, mono or stereo (the front left and right channels of a
 * multichannel stream). [onProgress] gets 0 to 1 when the length is known.
 */
suspend fun AudioDecoder.decodeAll(ref: DocRef, onProgress: (Float) -> Unit = {}): DecodedAudio {
    var buffer: Pcm16Buffer? = null
    var channels = 0
    var sampleRate = 0
    decode(ref) { chunk ->
        // Sized from the duration up front, so the song is not copied each time the buffer grows.
        val out = buffer ?: Pcm16Buffer((chunk.durationSeconds * chunk.sampleRate).toLong() * 2 * minOf(chunk.channels, 2)).also { buffer = it }
        out.append(chunk)
        channels = chunk.channels
        sampleRate = chunk.sampleRate
        if (chunk.durationSeconds > 0) onProgress((chunk.positionSeconds / chunk.durationSeconds).toFloat().coerceIn(0f, 1f))
    }
    val out = buffer ?: throw IllegalArgumentException("No audio in this file")
    return DecodedAudio(out.toByteArray(), minOf(channels, 2), sampleRate)
}

/** The sample at byte [at] of [bytes] in [encoding], as a signed 16-bit value. */
internal fun pcm16At(bytes: ByteArray, at: Int, encoding: PcmEncoding): Int = when (encoding) {
    PcmEncoding.Pcm8 -> ((bytes[at].toInt() and 0xFF) - 128) shl 8
    PcmEncoding.Pcm16 -> (bytes[at].toInt() and 0xFF) or (bytes[at + 1].toInt() shl 8)
    // 24-bit: keep the top 16 bits.
    PcmEncoding.Pcm24 -> (bytes[at + 1].toInt() and 0xFF) or (bytes[at + 2].toInt() shl 8)
    PcmEncoding.Pcm32 -> int32At(bytes, at) shr 16
    PcmEncoding.Float -> (Float.fromBits(int32At(bytes, at)).coerceIn(-1f, 1f) * 32767f).toInt()
}

internal fun int32At(bytes: ByteArray, at: Int): Int =
    (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8) or
        ((bytes[at + 2].toInt() and 0xFF) shl 16) or (bytes[at + 3].toInt() shl 24)

/** Collects decoded audio as 16-bit samples, keeping the front left and right channels. */
private class Pcm16Buffer(expectedBytes: Long) {
    private var data = ByteArray(expectedBytes.coerceIn(0L, Int.MAX_VALUE - 8L).toInt())
    private var size = 0

    fun append(chunk: PcmChunk) {
        val bytesPerSample = chunk.encoding.bytesPerSample
        val frames = chunk.size / (bytesPerSample * chunk.channels)
        val keep = minOf(chunk.channels, 2)
        ensure(frames * keep * 2)
        if (chunk.encoding == PcmEncoding.Pcm16 && chunk.channels == keep) {
            // The usual case: already what is kept.
            chunk.bytes.copyInto(data, size, 0, frames * keep * 2)
            size += frames * keep * 2
            return
        }
        for (f in 0 until frames) {
            val frame = f * bytesPerSample * chunk.channels
            for (c in 0 until keep) {
                val v = pcm16At(chunk.bytes, frame + c * bytesPerSample, chunk.encoding)
                data[size++] = v.toByte()
                data[size++] = (v shr 8).toByte()
            }
        }
    }

    private fun ensure(extra: Int) {
        if (size + extra <= data.size) return
        data = data.copyOf(maxOf(size + extra, data.size + data.size / 2, 1 shl 16))
    }

    fun toByteArray(): ByteArray = if (size == data.size) data else data.copyOf(size)
}
