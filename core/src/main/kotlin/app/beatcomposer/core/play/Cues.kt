package app.beatcomposer.core.play

import app.beatcomposer.core.model.BeatstarChart
import kotlin.math.floor

/**
 * Finds sound cues (beats and note starts) between two frames, so the player can click a
 * metronome or play a hit sound without the original music.
 */
class Cues(chart: BeatstarChart, private val timing: SongTiming) {
    private val noteStarts: DoubleArray = chart.notes.map { timing.secondsAt(it.startBeat) }.sorted().toDoubleArray()

    /** True if a whole beat falls in (from, to]. Backward jumps and seeks give no cue. */
    fun beatIn(from: Double, to: Double): Boolean {
        if (!isPlayStep(from, to)) return false
        return floor(timing.beatAt(to)) > floor(timing.beatAt(from)) && timing.beatAt(to) >= 0
    }

    /** True if the beat in (from, to] is the first of a bar of [beatsPerBar]. */
    fun barIn(from: Double, to: Double, beatsPerBar: Int = 4): Boolean {
        if (!beatIn(from, to)) return false
        val beat = floor(timing.beatAt(to)).toLong()
        return beat % beatsPerBar == 0L
    }

    /** Number of notes starting in (from, to]. Chords count once. */
    fun noteStartsIn(from: Double, to: Double): Int {
        if (!isPlayStep(from, to)) return 0
        var i = firstAfter(from)
        var count = 0
        var last = Double.NaN
        while (i < noteStarts.size && noteStarts[i] <= to) {
            if (noteStarts[i] != last) count++
            last = noteStarts[i]
            i++
        }
        return count
    }

    /**
     * Song times of the whole beats in (from, to] (none before beat 0), each with whether it
     * starts a bar of [beatsPerBar]. For scheduling metronome clicks ahead of time.
     */
    fun beatTimesIn(from: Double, to: Double, beatsPerBar: Int = 4): List<Pair<Double, Boolean>> {
        if (to <= from) return emptyList()
        val first = maxOf(0L, floor(timing.beatAt(from)).toLong() + 1)
        val last = floor(timing.beatAt(to)).toLong()
        if (last < first) return emptyList()
        return (first..last).map { b -> timing.secondsAt(b.toDouble()) to (b % beatsPerBar == 0L) }
            .filter { it.first > from && it.first <= to }
    }

    /** Song times of the note starts in (from, to], chords once. For scheduling hit sounds. */
    fun noteTimesIn(from: Double, to: Double): List<Double> {
        if (to <= from) return emptyList()
        val out = ArrayList<Double>()
        var i = firstAfter(from)
        while (i < noteStarts.size && noteStarts[i] <= to) {
            if (out.lastOrNull() != noteStarts[i]) out += noteStarts[i]
            i++
        }
        return out
    }

    private fun isPlayStep(from: Double, to: Double) = to > from && to - from < MAX_STEP_SECONDS

    private fun firstAfter(t: Double): Int {
        var lo = 0
        var hi = noteStarts.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (noteStarts[mid] <= t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        /** Larger steps are seeks, not playback. */
        const val MAX_STEP_SECONDS = 0.25
    }
}
