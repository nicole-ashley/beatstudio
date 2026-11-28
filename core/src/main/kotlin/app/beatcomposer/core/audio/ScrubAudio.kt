package app.beatcomposer.core.audio

import kotlin.math.floor

/**
 * The song as mono 16-bit samples at a low sample rate, kept in memory so it can be played
 * from anywhere, at any speed and in either direction while the track is scrubbed.
 */
class ScrubAudio(val samples: ShortArray, val sampleRate: Int) {
    val seconds: Double get() = samples.size.toDouble() / sampleRate

    /** The level (-1..1) at [seconds], between samples by straight lines; 0 outside the song. */
    fun sampleAt(seconds: Double): Float {
        val x = seconds * sampleRate
        if (x.isNaN() || x < 0 || x >= samples.size - 1) return 0f
        val i = floor(x).toInt()
        val f = (x - i).toFloat()
        return (samples[i] * (1 - f) + samples[i + 1] * f) / 32768f
    }
}

/**
 * Builds a [ScrubAudio] from decoded audio streamed in chunks: channels are mixed to mono and
 * the rate is brought down to [targetRate] (or kept, if it is already lower) by averaging the
 * samples that fall in each output sample, which also keeps the high end from folding back.
 */
class ScrubAudioBuilder(private val targetRate: Int = 22050) {
    private var out = ShortArray(1 shl 16)
    private var size = 0
    private var outRate = 0
    /** Progress towards the next output sample, in output samples. */
    private var phase = 0.0
    private var sum = 0.0
    private var count = 0

    /** Adds interleaved signed 16-bit little-endian samples. */
    fun addPcm16(pcm: ByteArray, offset: Int, length: Int, channels: Int, sampleRate: Int) {
        val ch = channels.coerceAtLeast(1)
        val frameBytes = 2 * ch
        var p = offset
        val end = offset + length - length % frameBytes
        while (p < end) {
            var mix = 0
            for (c in 0 until ch) {
                mix += ((pcm[p].toInt() and 0xff) or (pcm[p + 1].toInt() shl 8)).toShort().toInt()
                p += 2
            }
            add(mix.toDouble() / ch, sampleRate)
        }
    }

    /** Adds interleaved float samples (-1..1). */
    fun addFloat(samples: FloatArray, count: Int, channels: Int, sampleRate: Int) {
        val ch = channels.coerceAtLeast(1)
        var i = 0
        while (i + ch <= count) {
            var mix = 0.0
            for (c in 0 until ch) mix += samples[i++].coerceIn(-1f, 1f) * 32767.0
            add(mix / ch, sampleRate)
        }
    }

    private fun add(value: Double, sampleRate: Int) {
        val rate = sampleRate.coerceAtLeast(1)
        if (outRate == 0) outRate = minOf(targetRate, rate)
        sum += value
        count++
        phase += outRate.toDouble() / rate
        if (phase < 1.0) return
        // Below the target rate, one input sample can make several output samples.
        val average = (sum / count).toInt()
        while (phase >= 1.0) {
            emit(average)
            phase -= 1.0
        }
        sum = 0.0
        count = 0
    }

    private fun emit(v: Int) {
        if (size == out.size) out = out.copyOf(out.size * 2)
        out[size++] = v.coerceIn(-32768, 32767).toShort()
    }

    fun build(): ScrubAudio = ScrubAudio(out.copyOf(size), if (outRate == 0) targetRate else outRate)
}
