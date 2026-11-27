package app.beatcomposer.core.play

import app.beatcomposer.core.model.BeatstarChart
import app.beatcomposer.core.model.Note

/**
 * Pure layout math for drawing a chart: where each note is at a given song time.
 *
 * Positions are in "track units": 0.0 is the hit line, 1.0 is the top of the visible track.
 * The UI maps those to pixels. Scroll speed follows the chart's speed timeline: a note is
 * visible for `speedMultiplier × approachSecondsPerUnit` seconds before it reaches the hit
 * line, so a lower multiplier scrolls faster, as in the game.
 */
class Playfield(
    val chart: BeatstarChart,
    val timing: SongTiming,
    /** Seconds on screen for a speed multiplier of 1.0. Tunable; the game's exact scale is unknown. */
    var approachSecondsPerUnit: Double = 2.4,
) {
    val laneCount: Int = maxOf(3, chart.highestLane)
    val speeds = MultiplierTimeline(chart.speeds, default = 0.8)
    val perfectSizes = MultiplierTimeline(chart.perfectSizes, default = 1.0)

    private val notesByStart = chart.notes.sortedBy { it.startBeat }
    private val noteTimes = notesByStart.map { timing.secondsAt(it.startBeat) to timing.secondsAt(it.endBeat) }

    /** Seconds a note is on screen at this song time. */
    fun approachSeconds(songSeconds: Double): Double =
        speeds.at(timing.beatAt(songSeconds)) * approachSecondsPerUnit

    /** Track position (0 = hit line, 1 = top) of an event at [eventSeconds]. */
    fun positionOf(eventSeconds: Double, songSeconds: Double): Double =
        (eventSeconds - songSeconds) / approachSeconds(songSeconds)

    fun positionOfBeat(beat: Double, songSeconds: Double): Double = positionOf(timing.secondsAt(beat), songSeconds)

    /**
     * Notes that overlap the visible window at [songSeconds], from [behindSeconds] past
     * the hit line up to the top of the track.
     */
    fun visibleNotes(songSeconds: Double, behindSeconds: Double = 0.3): List<Note> {
        val top = songSeconds + approachSeconds(songSeconds)
        val bottom = songSeconds - behindSeconds
        val result = ArrayList<Note>()
        for (i in notesByStart.indices) {
            val (start, end) = noteTimes[i]
            if (start > top) break
            if (end >= bottom) result += notesByStart[i]
        }
        return result
    }

    /** Index of the stage (0-based) at this song time. Sections are stage ends. */
    fun stageAt(songSeconds: Double): Int {
        val beat = timing.beatAt(songSeconds)
        val idx = chart.sections.indexOfFirst { beat < it }
        return if (idx < 0) chart.sections.size.coerceAtLeast(1) - 1 else idx
    }

    /** Song length in seconds, up to the last note or the last section, whichever is later. */
    val lengthSeconds: Double
        get() = timing.secondsAt(maxOf(chart.lastBeat, chart.sections.maxOrNull() ?: 0.0))
}
