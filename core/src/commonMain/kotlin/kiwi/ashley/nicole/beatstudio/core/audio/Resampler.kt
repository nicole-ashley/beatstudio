package kiwi.ashley.nicole.beatstudio.core.audio

import kotlin.math.roundToInt
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Band-limited resampling of 16-bit PCM (windowed sinc, 16 zero crossings each side, Kaiser window).
 * The game's own songs are 48 kHz, so the export converts to that rate.
 */
object Resampler {
    const val GAME_RATE = 48000
    private const val HALF_WIDTH = 16
    private const val PHASES = 256

    /**
     * [pcm]: interleaved signed 16-bit little-endian samples. Returns the same layout at [outRate].
     * The ratio is reduced to L/M (147/160 for 44.1 to 48 kHz), so there are only L filter phases:
     * they are computed once, and each output sample is 32 multiply-adds.
     */
    fun resample(
        pcm: ByteArray,
        channels: Int,
        inRate: Int,
        outRate: Int = GAME_RATE,
        onProgress: (Float) -> Unit = {},
    ): ByteArray {
        require(channels >= 1 && inRate > 0 && outRate > 0)
        if (inRate == outRate) return pcm.copyOf()
        val g = gcd(inRate, outRate)
        val up = outRate / g // L: phases
        val down = inRate / g // M: input step per output sample, in phases
        require(up <= 8192) { "Unsupported sample rate ratio $inRate to $outRate" }
        val frames = pcm.size / (2 * channels)
        val outFrames = (frames.toLong() * outRate / inRate).toInt()
        val cutoff = minOf(1.0, outRate.toDouble() / inRate) * 0.97
        val table = kernel(cutoff)
        val taps = 2 * HALF_WIDTH
        // bank[phase * taps + j] weighs input sample i - HALF_WIDTH + 1 + j for output position i + phase / L.
        val bank = FloatArray(up * taps)
        for (phase in 0 until up) {
            val frac = phase.toDouble() / up
            for (j in 0 until taps) {
                val x = kotlin.math.abs(j - HALF_WIDTH + 1 - frac) * PHASES
                val xi = x.toInt()
                bank[phase * taps + j] = if (xi >= table.size - 1) 0f else (table[xi] + (table[xi + 1] - table[xi]) * (x - xi)).toFloat()
            }
        }
        val out = ByteArray(outFrames * channels * 2)
        val input = FloatArray(frames + taps)
        for (c in 0 until channels) {
            // Padded copy of one channel: input[k + HALF_WIDTH - 1] is sample k (zeros outside).
            input.fill(0f)
            for (f in 0 until frames) {
                val b = 2 * (f * channels + c)
                input[f + HALF_WIDTH - 1] = ((pcm[b].toInt() and 0xff) or (pcm[b + 1].toInt() shl 8)).toFloat()
            }
            var i = 0
            var phase = 0
            for (n in 0 until outFrames) {
                var acc = 0f
                val base = phase * taps
                for (j in 0 until taps) acc += input[i + j] * bank[base + j]
                val v = acc.roundToInt().coerceIn(-32768, 32767)
                val o = (n * channels + c) * 2
                out[o] = v.toByte()
                out[o + 1] = (v shr 8).toByte()
                phase += down
                while (phase >= up) { phase -= up; i++ }
                if (n and 0xffff == 0) onProgress((c + n.toFloat() / outFrames) / channels)
            }
        }
        onProgress(1f)
        return out
    }

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    /** h(x) for x = 0 .. HALF_WIDTH input samples, PHASES points per sample. */
    private fun kernel(cutoff: Double): DoubleArray {
        val beta = 8.0
        val i0beta = bessel0(beta)
        return DoubleArray(HALF_WIDTH * PHASES + 2) { j ->
            val x = j.toDouble() / PHASES
            if (x >= HALF_WIDTH) return@DoubleArray 0.0
            val sinc = if (x == 0.0) 1.0 else sin(PI * cutoff * x) / (PI * cutoff * x)
            val r = x / HALF_WIDTH
            cutoff * sinc * bessel0(beta * sqrt(1 - r * r)) / i0beta
        }
    }

    private fun bessel0(x: Double): Double {
        var sum = 1.0
        var term = 1.0
        var k = 1
        while (term > 1e-12 * sum) {
            term *= (x / (2 * k)) * (x / (2 * k))
            sum += term
            k++
        }
        return sum
    }
}
