package kiwi.ashley.nicole.beatstudio.export

import kiwi.ashley.nicole.beatstudio.platform.PcmChunk
import kiwi.ashley.nicole.beatstudio.platform.PcmEncoding

/** 16-bit chunks of [frames] interleaved samples each, [channels] wide; sample i of channel c is [value]. */
fun pcm16Chunks(
    frames: List<Int>,
    channels: Int,
    rate: Int = 1000,
    value: (frame: Int, channel: Int) -> Int,
): List<PcmChunk> {
    val total = frames.sum()
    var start = 0
    return frames.map { n ->
        val bytes = ByteArray(n * channels * 2)
        for (f in 0 until n) for (c in 0 until channels) {
            val v = value(start + f, c)
            val at = (f * channels + c) * 2
            bytes[at] = v.toByte()
            bytes[at + 1] = (v shr 8).toByte()
        }
        PcmChunk(bytes, bytes.size, PcmEncoding.Pcm16, channels, rate, start.toDouble() / rate, total.toDouble() / rate)
            .also { start += n }
    }
}

/** One chunk holding [samples] (already interleaved) in [encoding]. */
fun chunkOf(encoding: PcmEncoding, channels: Int, rate: Int, samples: List<Double>): PcmChunk {
    val size = encoding.bytesPerSample
    val bytes = ByteArray(samples.size * size)
    samples.forEachIndexed { i, s ->
        val bits: Long = when (encoding) {
            PcmEncoding.Pcm8 -> (s * 127).toLong() + 128
            PcmEncoding.Pcm16 -> (s * 32767).toLong()
            PcmEncoding.Pcm24 -> (s * 8388607).toLong()
            PcmEncoding.Pcm32 -> (s * 2147483647).toLong()
            PcmEncoding.Float -> s.toFloat().toRawBits().toLong()
        }
        for (b in 0 until size) bytes[i * size + b] = (bits shr (8 * b)).toByte()
    }
    return PcmChunk(bytes, bytes.size, encoding, channels, rate, 0.0, samples.size.toDouble() / channels / rate)
}

/** The 16-bit samples in [pcm]. */
fun shortsOf(pcm: ByteArray): List<Int> =
    (0 until pcm.size / 2).map { (pcm[it * 2].toInt() and 0xFF) or (pcm[it * 2 + 1].toInt() shl 8) }
