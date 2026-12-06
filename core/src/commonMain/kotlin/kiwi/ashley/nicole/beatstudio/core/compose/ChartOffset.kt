package kiwi.ashley.nicole.beatstudio.core.compose

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Recovers the audio offset that an export baked into a chart's beats.
 *
 * A song folder's chart.bundle has no offset: exports move every note by it instead, so the
 * notes match the music but the beat grid (and the metronome) are off by the offset. The notes
 * were placed on a grid, so the right offset is the one that puts them back on it.
 */
object ChartOffset {
    /** Grids notes are usually on: sixteenths and triplet eighths / sixteenths. */
    private val GRIDS = listOf(1.0 / 4, 1.0 / 3, 1.0 / 6)

    /**
     * The offset within [windowSeconds] of [nearSeconds] (found in the music) that puts the most
     * note starts back on the grid, in steps of 1 ms. Null without enough notes.
     */
    fun refine(chart: BeatstarChart, bpm: Double, nearSeconds: Double, windowSeconds: Double = 0.03): Double? {
        val starts = chart.notes.map { it.startBeat }.distinct()
        if (starts.size < MIN_NOTES) return null
        val steps = (windowSeconds * 1000).roundToInt()
        var best = nearSeconds
        var bestScore = Double.MAX_VALUE
        for (i in -steps..steps) {
            val offset = nearSeconds + i / 1000.0
            val shift = offset * bpm / 60.0
            var score = 0.0
            for (b in starts) score += GRIDS.minOf { g -> distance(b - shift, g) }
            // On a tie the candidate nearest the music's estimate wins.
            if (score < bestScore - 1e-9) {
                bestScore = score
                best = offset
            }
        }
        return best
    }

    private fun distance(beat: Double, grid: Double): Double {
        val r = beat / grid
        return abs(r - floor(r + 0.5)) * grid
    }

    private const val MIN_NOTES = 8
}
