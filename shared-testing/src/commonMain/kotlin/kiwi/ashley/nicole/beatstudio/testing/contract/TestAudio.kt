package kiwi.ashley.nicole.beatstudio.testing.contract

import kiwi.ashley.nicole.beatstudio.core.audio.WemAudio
import kiwi.ashley.nicole.beatstudio.platform.PcmChunk
import kiwi.ashley.nicole.beatstudio.platform.PcmEncoding
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** Generated test sounds: sine tones, as 16-bit PCM. */
object TestAudio {
    /** [seconds] of a [hz] tone at [amplitude] (0 to 1), interleaved 16-bit little-endian, the same in each channel. */
    fun tone(seconds: Double, rate: Int, channels: Int, amplitude: Double = 0.5, hz: Double = 440.0): ByteArray {
        val frames = (seconds * rate).roundToInt()
        val out = ByteArray(frames * channels * 2)
        for (f in 0 until frames) {
            val v = (sin(2 * PI * hz * f / rate) * amplitude * 32767).roundToInt()
            for (c in 0 until channels) {
                val i = (f * channels + c) * 2
                out[i] = v.toByte()
                out[i + 1] = (v shr 8).toByte()
            }
        }
        return out
    }

    /** [tone] as a WAV file. */
    fun toneWav(seconds: Double, rate: Int, channels: Int, amplitude: Double = 0.5): ByteArray =
        WemAudio.wav(tone(seconds, rate, channels, amplitude), channels, rate)
}

/** What a decoder gave: the format of its chunks, the frames, and the loudest sample (0 to 1). */
class Decoded(val sampleRate: Int, val channels: Int, val frames: Long, val peak: Double)

/** Collects [chunks] into a [Decoded] (they must all have the same format). */
class DecodedCollector {
    private var rate = 0
    private var channels = 0
    private var frames = 0L
    private var peak = 0.0

    fun add(chunk: PcmChunk) {
        if (rate == 0) {
            rate = chunk.sampleRate
            channels = chunk.channels
        }
        check(chunk.sampleRate == rate && chunk.channels == channels) { "The format changed between chunks" }
        val sampleBytes = chunk.encoding.bytesPerSample
        val samples = chunk.size / sampleBytes
        frames += samples / chunk.channels
        for (s in 0 until samples) peak = maxOf(peak, abs(sample(chunk, s * sampleBytes)))
    }

    private fun sample(chunk: PcmChunk, at: Int): Double {
        val b = chunk.bytes
        fun u(i: Int) = b[at + i].toInt() and 0xFF
        return when (chunk.encoding) {
            PcmEncoding.Pcm8 -> (u(0) - 128) / 128.0
            PcmEncoding.Pcm16 -> ((u(1) shl 8) or u(0)).toShort() / 32768.0
            PcmEncoding.Pcm24 -> (((u(2) shl 24) or (u(1) shl 16) or (u(0) shl 8)) shr 8) / 8388608.0
            PcmEncoding.Pcm32 -> ((u(3) shl 24) or (u(2) shl 16) or (u(1) shl 8) or u(0)) / 2147483648.0
            PcmEncoding.Float -> Float.fromBits((u(3) shl 24) or (u(2) shl 16) or (u(1) shl 8) or u(0)).toDouble()
        }
    }

    fun result() = Decoded(rate, channels, frames, peak)
}
