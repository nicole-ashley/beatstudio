package app.beatcomposer.core.play

import app.beatcomposer.core.model.TimedMultiplier

/**
 * Maps chart beats to song time. Beatstar charts have one BPM, so this is linear.
 *
 * @param offsetSeconds audio time of beat 0. Positive when the music starts with a gap
 *   before the chart's first beat; use it to fix sync for a given audio file.
 */
data class SongTiming(val bpm: Double, val offsetSeconds: Double = 0.0) {
    init {
        require(bpm > 0) { "BPM must be positive" }
    }

    fun secondsAt(beat: Double): Double = offsetSeconds + beat * 60.0 / bpm
    fun beatAt(seconds: Double): Double = (seconds - offsetSeconds) * bpm / 60.0
}

/** A step function over beats built from a speed or perfect-size list. */
class MultiplierTimeline(entries: List<TimedMultiplier>, private val default: Double) {
    private val steps: List<Pair<Double, Double>> =
        entries.map { (it.beat ?: 0.0) to it.multiplier }.sortedBy { it.first }

    fun at(beat: Double): Double = steps.lastOrNull { it.first <= beat }?.second ?: steps.firstOrNull()?.second ?: default
}
