package app.beatcomposer.core.audio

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

    /** How aligned the votes must be (0: random, 1: all on one phase). */
    const val MIN_STRENGTH = 0.15
}
