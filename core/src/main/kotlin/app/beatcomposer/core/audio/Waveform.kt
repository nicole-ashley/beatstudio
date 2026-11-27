package app.beatcomposer.core.audio

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * A song's loudness outline for the scrub bar: the peak level (0..1, scaled so the loudest
 * moment is 1) of each short slice of audio, [bucketsPerSecond] slices per second. [bands]
 * holds the energy per frequency band, to find hits (null when built from peaks alone).
 */
class Waveform(val peaks: FloatArray, val bucketsPerSecond: Int, val bands: BandEnvelope? = null) {
    val seconds: Double get() = peaks.size.toDouble() / bucketsPerSecond

    /** The highest peak between two times in seconds (0 when the range is outside the audio). */
    fun peakBetween(from: Double, to: Double): Float {
        val start = floor(from * bucketsPerSecond).toInt().coerceAtLeast(0)
        val end = ceil(to * bucketsPerSecond).toInt().coerceAtMost(peaks.size).coerceAtLeast(start + 1)
        var max = 0f
        for (i in start until minOf(end, peaks.size)) if (peaks[i] > max) max = peaks[i]
        return max
    }
}

/** Builds a [Waveform] from decoded audio streamed in chunks, without keeping the samples. */
class WaveformBuilder(private val bucketsPerSecond: Int = 50) {
    private var peaks = FloatArray(4096)
    private var size = 0
    private var frames = 0L
    private var bucketPeak = 0
    private var bucket = 0
    private val analyzer = BandAnalyzer()

    /**
     * Adds interleaved signed 16-bit little-endian samples. The sample rate may differ between
     * calls only if the decoder changes format, which keeps time going from where it was.
     */
    fun addPcm16(pcm: ByteArray, offset: Int, length: Int, channels: Int, sampleRate: Int) {
        val frameBytes = 2 * channels.coerceAtLeast(1)
        var p = offset
        val end = offset + length - length % frameBytes
        while (p < end) {
            var peak = 0
            var sum = 0
            for (c in 0 until channels) {
                val v = ((pcm[p].toInt() and 0xff) or (pcm[p + 1].toInt() shl 8)).toShort().toInt()
                val a = abs(v)
                if (a > peak) peak = a
                sum += v
                p += 2
            }
            analyzer.add(sum / (32768.0 * channels.coerceAtLeast(1)), sampleRate)
            add(peak, sampleRate)
        }
    }

    /** Adds interleaved float samples (-1..1). */
    fun addFloat(samples: FloatArray, count: Int, channels: Int, sampleRate: Int) {
        var i = 0
        val ch = channels.coerceAtLeast(1)
        while (i + ch <= count) {
            var peak = 0
            var sum = 0.0
            for (c in 0 until ch) {
                val v = samples[i++].coerceIn(-1f, 1f)
                val a = (abs(v) * 32767f).toInt()
                if (a > peak) peak = a
                sum += v
            }
            analyzer.add(sum / ch, sampleRate)
            add(peak, sampleRate)
        }
    }

    private fun add(peak: Int, sampleRate: Int) {
        val b = (frames * bucketsPerSecond / sampleRate.coerceAtLeast(1)).toInt()
        if (b != bucket) {
            flush()
            bucket = b
        }
        if (peak > bucketPeak) bucketPeak = peak
        frames++
    }

    private fun flush() {
        while (size <= bucket) {
            if (size == peaks.size) peaks = peaks.copyOf(peaks.size * 2)
            peaks[size++] = 0f
        }
        peaks[bucket] = maxOf(peaks[bucket], bucketPeak / 32767f)
        bucketPeak = 0
    }

    fun build(): Waveform {
        if (frames > 0) flush()
        val out = peaks.copyOf(size)
        val max = out.maxOrNull() ?: 0f
        if (max > 0f) for (i in out.indices) out[i] /= max
        return Waveform(out, bucketsPerSecond, analyzer.build())
    }
}
