package kiwi.ashley.nicole.beatstudio.core.audio

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Finds where the beats are in the music from its [Waveform]: the beat phase that puts the
 * grid on the attacks (where the sound gets suddenly louder), for a known BPM.
 *
 * Unlike tap tempo it does not depend on the touch or audio output delay of the phone.
 */
object BeatAlign {
    /**
     * The audio offset in (-beat / 2, beat / 2] (song time of a beat) that best matches the attacks
     * between [fromSeconds] and [toSeconds], or null when the music has no clear beat there.
     *
     * Each rise in loudness is a vote at its time, weighted by the square of the rise (so the
     * strong hits count most); the result is their circular mean modulo the beat length.
     */
    fun phase(waveform: Waveform, bpm: Double, fromSeconds: Double = 0.0, toSeconds: Double = waveform.seconds): Double? {
        val beat = 60.0 / bpm
        val bps = waveform.bucketsPerSecond
        val peaks = waveform.peaks
        val first = maxOf(1, (fromSeconds * bps).toInt())
        val last = minOf(peaks.size - 1, (toSeconds * bps).toInt())
        var x = 0.0
        var y = 0.0
        var total = 0.0
        for (i in first..last) {
            val rise = (peaks[i] - peaks[i - 1]).toDouble()
            if (rise <= 0) continue
            val w = rise * rise
            // The attack is somewhere in slice i: count it at the slice's middle.
            val t = (i + 0.5) / bps
            val angle = 2 * PI * t / beat
            x += w * cos(angle)
            y += w * sin(angle)
            total += w
        }
        if (total <= 0.0) return null
        // Without a steady beat the votes cancel out.
        if (hypot(x, y) / total < MIN_STRENGTH) return null
        return atan2(y, x) / (2 * PI) * beat
    }

    /**
     * The offset closest to [currentOffset] with the [phase] of the music, so beat numbers (and
     * notes on them) move by less than half a beat. Null without a clear beat.
     */
    fun offsetNear(waveform: Waveform, bpm: Double, currentOffset: Double, fromSeconds: Double = 0.0, toSeconds: Double = waveform.seconds): Double? {
        val p = phase(waveform, bpm, fromSeconds, toSeconds) ?: return null
        val beat = 60.0 / bpm
        var d = (p - currentOffset) % beat
        if (d > beat / 2) d -= beat
        if (d <= -beat / 2) d += beat
        return currentOffset + d
    }

    /** A tempo found in the music: BPM, the beat phase (offset in (-beat / 2, beat / 2]) and how clear it is (0..1). */
    data class Detected(val bpm: Double, val offsetSeconds: Double, val strength: Double)

    /**
     * Finds the tempo of the music from its attacks, between [minBpm] and [maxBpm].
     *
     * First the rise of loudness is autocorrelated to find the beat length roughly; then BPMs
     * around it are tried in steps of 0.005 BPM, keeping the one whose beat grid lines up best
     * with all the attacks of the song (over a whole song a BPM a little off drifts away, so the
     * best one is sharp). Null when the music has no steady beat.
     */
    fun detectTempo(waveform: Waveform, minBpm: Double = 70.0, maxBpm: Double = 180.0): Detected? {
        val bps = waveform.bucketsPerSecond
        val p = waveform.peaks
        if (p.size < bps * 8) return null
        val rise = DoubleArray(p.size)
        for (i in 1 until p.size) rise[i] = maxOf(0.0, (p[i] - p[i - 1]).toDouble())
        // Rough beat length by autocorrelation (in slices).
        val minLag = (60.0 * bps / maxBpm).toInt().coerceAtLeast(1)
        val maxLag = (60.0 * bps / minBpm).toInt() + 1
        val corr = DoubleArray(maxLag + 2)
        for (lag in minLag - 1..maxLag + 1) {
            var sum = 0.0
            for (i in 0 until p.size - lag) sum += rise[i] * rise[i + lag]
            corr[lag] = sum
        }
        var best = minLag
        for (lag in minLag..maxLag) if (corr[lag] > corr[best]) best = lag
        // Parabolic interpolation between slices.
        val a = corr[best - 1]
        val b = corr[best]
        val c = corr[best + 1]
        val shift = if (a - 2 * b + c != 0.0) 0.5 * (a - c) / (a - 2 * b + c) else 0.0
        val roughBpm = 60.0 * bps / (best + shift.coerceIn(-0.5, 0.5))
        // Fine search: the BPM whose grid fits all the attacks best.
        val times = ArrayList<Double>()
        val weights = ArrayList<Double>()
        for (i in rise.indices) if (rise[i] > 0) {
            times += (i + 0.5) / bps
            weights += rise[i] * rise[i]
        }
        val total = weights.sum()
        if (total <= 0) return null
        var bestBpm = roughBpm
        var bestStrength = -1.0
        var bestPhase = 0.0
        var bpm = roughBpm * 0.96
        while (bpm <= roughBpm * 1.04) {
            val beat = 60.0 / bpm
            var x = 0.0
            var y = 0.0
            for (k in times.indices) {
                val angle = 2 * PI * times[k] / beat
                x += weights[k] * cos(angle)
                y += weights[k] * sin(angle)
            }
            val strength = hypot(x, y) / total
            if (strength > bestStrength) {
                bestStrength = strength
                bestBpm = bpm
                bestPhase = atan2(y, x) / (2 * PI) * beat
            }
            bpm += 0.005
        }
        if (bestStrength < MIN_STRENGTH) return null
        return Detected(bestBpm, bestPhase, bestStrength)
    }

    /** How aligned the votes must be (0: random, 1: all on one phase). */
    const val MIN_STRENGTH = 0.15
}
