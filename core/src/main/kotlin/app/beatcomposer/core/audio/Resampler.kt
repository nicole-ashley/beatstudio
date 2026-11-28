package app.beatcomposer.core.audio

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

    /** [pcm]: interleaved signed 16-bit little-endian samples. Returns the same layout at [outRate]. */
    fun resample(pcm: ByteArray, channels: Int, inRate: Int, outRate: Int = GAME_RATE): ByteArray {
        require(channels >= 1 && inRate > 0 && outRate > 0)
        if (inRate == outRate) return pcm.copyOf()
        val frames = pcm.size / (2 * channels)
        val outFrames = (frames.toLong() * outRate / inRate).toInt()
        val cutoff = minOf(1.0, outRate.toDouble() / inRate) * 0.97
        val table = kernel(cutoff)
        val input = ShortArray(frames * channels) { i -> ((pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)).toShort() }
        val out = ByteArray(outFrames * channels * 2)
        for (n in 0 until outFrames) {
            val pos = n.toLong() * inRate
            val i = (pos / outRate).toInt()
            val frac = (pos % outRate).toDouble() / outRate
            for (c in 0 until channels) {
                var acc = 0.0
                for (k in i - HALF_WIDTH + 1..i + HALF_WIDTH) {
                    if (k < 0 || k >= frames) continue
                    val x = kotlin.math.abs(k - i - frac) * PHASES
                    val xi = x.toInt()
                    if (xi >= table.size - 1) continue
                    val t = x - xi
                    val h = table[xi] + (table[xi + 1] - table[xi]) * t
                    acc += input[k * channels + c] * h
                }
                val v = Math.round(acc).toInt().coerceIn(-32768, 32767)
                val o = (n * channels + c) * 2
                out[o] = v.toByte()
                out[o + 1] = (v shr 8).toByte()
            }
        }
        return out
    }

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
