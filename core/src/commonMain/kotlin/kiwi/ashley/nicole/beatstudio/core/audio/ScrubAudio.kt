package kiwi.ashley.nicole.beatstudio.core.audio

import kotlin.concurrent.Volatile
import kotlin.math.floor

/**
 * The song as mono 16-bit samples at a low sample rate, kept in memory so it can be played
 * from anywhere, at any speed and in either direction while the track is scrubbed.
 *
 * It can be used while the song is still being decoded ([ScrubAudioBuilder.audio]): only the
 * first [size] samples are there yet, and the rest is silent until they arrive. Readers on
 * other threads read [size] before [samples], so the array always holds at least that many.
 */
class ScrubAudio private constructor(samples: ShortArray, size: Int, val sampleRate: Int) {
    constructor(samples: ShortArray, sampleRate: Int) : this(samples, samples.size, sampleRate)

    @Volatile
    private var array = samples

    /** How many samples are decoded so far (all of them once the song is read). */
    @Volatile
    var size: Int = size
        private set

    /** The samples; only the first [size] are valid (the array may be longer). */
    val samples: ShortArray get() = array

    val seconds: Double get() = size.toDouble() / sampleRate

    /** The level (-1..1) at [seconds], between samples by straight lines; 0 outside what is decoded. */
    fun sampleAt(seconds: Double): Float {
        val n = size
        val a = array
        val x = seconds * sampleRate
        if (x.isNaN() || x < 0 || x >= n - 1) return 0f
        val i = floor(x).toInt()
        val f = (x - i).toFloat()
        return (a[i] * (1 - f) + a[i + 1] * f) / 32768f
    }

    /** More samples were decoded: [samples] holds the first [size] (the old ones unchanged). */
    internal fun publish(samples: ShortArray, size: Int) {
        array = samples
        this.size = size
    }

    internal companion object {
        fun growing(sampleRate: Int) = ScrubAudio(ShortArray(0), 0, sampleRate)
    }
}

/**
 * Builds a [ScrubAudio] from decoded audio streamed in chunks: channels are mixed to mono and
 * the rate is brought down to [targetRate] (or kept, if it is already lower) by averaging the
 * samples that fall in each output sample, which also keeps the high end from folding back.
 */
class ScrubAudioBuilder(private val targetRate: Int = 22050) {
    /**
     * The audio decoded so far, usable at once while the rest is added: null until the first
     * samples come (the sample rate is known then). [build] completes this same object.
     */
    var audio: ScrubAudio? = null
        private set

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
        audio?.publish(out, size)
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
        audio?.publish(out, size)
    }

    private fun add(value: Double, sampleRate: Int) {
        val rate = sampleRate.coerceAtLeast(1)
        if (outRate == 0) {
            outRate = minOf(targetRate, rate)
            audio = ScrubAudio.growing(outRate)
        }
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

    /** The whole song: [audio] with every sample (trimmed to size), or empty audio if none came. */
    fun build(): ScrubAudio {
        val a = audio ?: return ScrubAudio(ShortArray(0), targetRate)
        a.publish(out.copyOf(size), size)
        return a
    }
}
