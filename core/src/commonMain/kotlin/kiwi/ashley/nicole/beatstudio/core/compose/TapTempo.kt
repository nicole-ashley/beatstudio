package kiwi.ashley.nicole.beatstudio.core.compose

import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.roundToLong

/** A tempo found from taps: the BPM and the song time of a beat (wrapped near zero). */
data class TempoEstimate(
    val bpm: Double,
    /** Song time of beat 0, in seconds, in (-beat / 2, beat / 2]. Use it as the audio offset. */
    val offsetSeconds: Double,
    val tapCount: Int,
    /** Standard error of [bpm]. A BPM error of e makes the grid drift e / bpm × song length. */
    val bpmError: Double = 0.0,
) {
    /** How far the grid drifts from the music over [seconds] at this BPM error. */
    fun driftSeconds(seconds: Double): Double = bpmError / bpm * seconds
}

/**
 * Tap tempo: tap along the music and get its BPM and beat phase.
 *
 * Every tap is numbered with the beat it falls on (so a skipped beat does not halve the
 * tempo), then a straight line is fitted through (beat number, tap time) by least squares.
 * The slope is the beat length and the intercept gives the offset. A pause longer than
 * [resetAfterSeconds] starts a new series.
 */
class TapTempo(
    private val resetAfterSeconds: Double = 2.5,
    private val maxTaps: Int = 512,
) {
    private val taps = ArrayList<Double>()

    val tapCount: Int get() = taps.size

    fun reset() = taps.clear()

    /** Adds a tap at song time [seconds] and returns the estimate so far (null below [MIN_TAPS] taps). */
    fun tap(seconds: Double): TempoEstimate? {
        val last = taps.lastOrNull()
        if (last != null && (seconds - last > resetAfterSeconds || seconds <= last)) taps.clear()
        taps += seconds
        if (taps.size > maxTaps) taps.removeAt(0)
        return estimate()
    }

    fun estimate(): TempoEstimate? {
        if (taps.size < MIN_TAPS) return null
        val intervals = (1 until taps.size).map { taps[it] - taps[it - 1] }.sorted()
        val median = intervals[intervals.size / 2]
        if (median <= 0) return null
        // Beat number of each tap, counting skipped beats.
        val beats = DoubleArray(taps.size)
        for (i in 1 until taps.size) {
            val steps = ((taps[i] - taps[i - 1]) / median).roundToLong().coerceAtLeast(1)
            beats[i] = beats[i - 1] + steps
        }
        // Least squares: time = intercept + slope × beat.
        val n = taps.size
        val meanB = beats.average()
        val meanT = taps.average()
        var cov = 0.0
        var varB = 0.0
        for (i in 0 until n) {
            cov += (beats[i] - meanB) * (taps[i] - meanT)
            varB += (beats[i] - meanB) * (beats[i] - meanB)
        }
        if (varB == 0.0) return null
        val slope = cov / varB
        val bpm = 60.0 / slope
        val intercept = meanT - slope * meanB
        var residuals = 0.0
        for (i in 0 until n) {
            val r = taps[i] - (intercept + slope * beats[i])
            residuals += r * r
        }
        val slopeError = if (n > 2) sqrt(residuals / (n - 2) / varB) else 0.0
        return TempoEstimate(bpm, offsetFor(bpm), n, bpmError = 60.0 / (slope * slope) * slopeError)
    }

    /**
     * The beat phase of the taps for a given [bpm], as an offset in (-beat / 2, beat / 2].
     * It is the circular mean of the tap times modulo the beat length, so it is anchored where
     * the taps are: rounding the BPM afterwards does not shift the grid near the taps.
     */
    fun offsetFor(bpm: Double): Double {
        val beat = 60.0 / bpm
        var x = 0.0
        var y = 0.0
        for (t in taps) {
            val angle = 2 * PI * (t / beat)
            x += cos(angle)
            y += sin(angle)
        }
        var offset = atan2(y, x) / (2 * PI) * beat // in (-beat / 2, beat / 2]
        if (abs(offset) < 1e-9) offset = 0.0
        return offset
    }

    companion object {
        const val MIN_TAPS = 4

        /** Rounds a BPM to 2 decimals, or to a whole number when it is within [tolerance] of one. */
        fun roundBpm(bpm: Double, tolerance: Double = 0.15): Double {
            val whole = bpm.roundToLong().toDouble()
            return if (abs(bpm - whole) <= tolerance) whole else (bpm * 100).roundToLong() / 100.0
        }
    }
}
