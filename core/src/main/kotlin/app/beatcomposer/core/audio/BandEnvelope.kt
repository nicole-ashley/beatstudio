package app.beatcomposer.core.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * How much energy the music has in three bands, [framesPerSecond] frames per second: [low]
 * (kick, bass: below about 150 Hz), [mid] (snare body, voice: about 300 Hz to 2.5 kHz) and
 * [high] (snare crack, hi-hats, cymbals: above about 4 kHz). Each value is the mean square of
 * the filtered signal (full scale is 1) over the frame. Used to find hits ([NoteSuggest][app.beatcomposer.core.compose.NoteSuggest]):
 * the loudness outline of [Waveform] hides them when the music is loud and compressed.
 */
class BandEnvelope(val low: FloatArray, val mid: FloatArray, val high: FloatArray, val framesPerSecond: Int) {
    val size: Int get() = low.size

    /** The bands in order: low, mid, high. */
    val bands: List<FloatArray> get() = listOf(low, mid, high)
}

/** A second-order filter (direct form I), from the usual audio EQ formulas. */
private class Biquad(private val b0: Double, private val b1: Double, private val b2: Double, private val a1: Double, private val a2: Double) {
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x
        y2 = y1; y1 = y
        return y
    }

    companion object {
        private const val Q = 0.7071

        fun lowPass(cutoff: Double, sampleRate: Int): Biquad {
            val w = 2 * PI * cutoff / sampleRate
            val alpha = sin(w) / (2 * Q)
            val c = cos(w)
            val a0 = 1 + alpha
            return Biquad((1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
        }

        fun highPass(cutoff: Double, sampleRate: Int): Biquad {
            val w = 2 * PI * cutoff / sampleRate
            val alpha = sin(w) / (2 * Q)
            val c = cos(w)
            val a0 = 1 + alpha
            return Biquad((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
        }
    }
}

/** Builds a [BandEnvelope] from mono samples streamed in order. */
internal class BandAnalyzer(private val framesPerSecond: Int = 100) {
    private var rate = 0
    private lateinit var low: Array<Biquad>
    private lateinit var mid: Array<Biquad>
    private lateinit var high: Array<Biquad>
    private var out = Array(3) { FloatArray(4096) }
    private var size = 0
    private val sums = DoubleArray(3)
    private var count = 0
    private var frame = 0
    private var samples = 0L

    private fun setRate(sampleRate: Int) {
        rate = sampleRate
        // Two filters in a row for each edge: 24 dB per octave keeps the bands apart.
        low = arrayOf(Biquad.lowPass(150.0, sampleRate), Biquad.lowPass(150.0, sampleRate))
        mid = arrayOf(
            Biquad.highPass(300.0, sampleRate), Biquad.highPass(300.0, sampleRate),
            Biquad.lowPass(2500.0, sampleRate), Biquad.lowPass(2500.0, sampleRate),
        )
        val top = minOf(4000.0, sampleRate * 0.4)
        high = arrayOf(Biquad.highPass(top, sampleRate), Biquad.highPass(top, sampleRate))
    }

    /** Adds one mono sample (-1..1). */
    fun add(sample: Double, sampleRate: Int) {
        if (sampleRate != rate) setRate(sampleRate.coerceAtLeast(1))
        val f = (samples * framesPerSecond / rate).toInt()
        if (f != frame) {
            flush()
            frame = f
        }
        var l = sample
        for (b in low) l = b.process(l)
        var m = sample
        for (b in mid) m = b.process(m)
        var h = sample
        for (b in high) h = b.process(h)
        sums[0] += l * l
        sums[1] += m * m
        sums[2] += h * h
        count++
        samples++
    }

    private fun flush() {
        if (count == 0) return
        while (size <= frame) {
            if (size == out[0].size) out = Array(3) { out[it].copyOf(size * 2) }
            for (b in 0 until 3) out[b][size] = 0f
            size++
        }
        for (b in 0 until 3) out[b][frame] = (sums[b] / count).toFloat()
        sums.fill(0.0)
        count = 0
    }

    fun build(): BandEnvelope? {
        flush()
        if (size == 0) return null
        return BandEnvelope(out[0].copyOf(size), out[1].copyOf(size), out[2].copyOf(size), framesPerSecond)
    }
}
