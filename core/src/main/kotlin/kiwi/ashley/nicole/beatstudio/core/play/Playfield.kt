package kiwi.ashley.nicole.beatstudio.core.play

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint

/**
 * Pure layout math for drawing a chart: where each note is at a given song time.
 *
 * Positions are in "track units": 0.0 is the hit line, 1.0 is the top of the visible track.
 * The UI maps those to pixels. Scroll speed follows the chart's speed timeline: while a
 * multiplier `m` is active, the track moves `1 / (m × approachSecondsPerUnit)` units per
 * second, so a lower multiplier scrolls faster, as in the game. A note's position is that
 * speed integrated from now to the note, so notes after a speed change are already spaced
 * for the new speed while they approach.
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

    /** Speed steps in song seconds: (start time, multiplier), sorted, first one from -infinity. */
    private val speedSteps: List<Pair<Double, Double>> = run {
        val sorted = chart.speeds.map { (it.beat ?: 0.0) to it.multiplier }.sortedBy { it.first }
        if (sorted.isEmpty()) listOf(Double.NEGATIVE_INFINITY to 0.8)
        else sorted.mapIndexed { i, (beat, m) ->
            (if (i == 0) Double.NEGATIVE_INFINITY else timing.secondsAt(beat)) to m
        }
    }

    /** Song times where the scroll speed changes: between them (and the current time), [positionOf] is linear. */
    val speedChangeSeconds: List<Double> = speedSteps.drop(1).map { it.first }

    private fun stepIndexAt(seconds: Double): Int {
        var lo = 0
        var hi = speedSteps.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (speedSteps[mid].first <= seconds) lo = mid else hi = mid - 1
        }
        return lo
    }

    private fun unitsPerSecond(stepIndex: Int): Double = 1.0 / (speedSteps[stepIndex].second * approachSecondsPerUnit)

    private val notesByStart = chart.notes.sortedBy { it.startBeat }
    private val noteTimes = notesByStart.map { timing.secondsAt(it.startBeat) to timing.secondsAt(it.endBeat) }
    /** The longest note, in seconds: no note that starts earlier than this before a time reaches it. */
    private val longestNote = noteTimes.maxOfOrNull { (start, end) -> end - start } ?: 0.0

    /** Seconds a note takes from the top of the track to the hit line, if it arrives at this song time. */
    fun approachSeconds(songSeconds: Double): Double = songSeconds - horizonStart(songSeconds)

    /** Song time when the track position of [songSeconds] was 1 (the top). */
    private fun horizonStart(songSeconds: Double): Double {
        var remaining = 1.0
        var i = stepIndexAt(songSeconds)
        var t = songSeconds
        while (true) {
            val start = speedSteps[i].first
            val span = (t - start) * unitsPerSecond(i)
            if (span >= remaining || i == 0) return t - remaining / unitsPerSecond(i)
            remaining -= span
            t = start
            i--
        }
    }

    /**
     * Song time of whatever is at the top of the track (position 1) at [songSeconds], or at
     * position [units] (the screen may show more than one unit above the hit line).
     */
    fun horizonSeconds(songSeconds: Double, units: Double = 1.0): Double {
        var remaining = units
        var i = stepIndexAt(songSeconds)
        var t = songSeconds
        while (true) {
            val end = if (i + 1 < speedSteps.size) speedSteps[i + 1].first else Double.POSITIVE_INFINITY
            val span = (end - t) * unitsPerSecond(i)
            if (span >= remaining) return t + remaining / unitsPerSecond(i)
            remaining -= span
            t = end
            i++
        }
    }

    /**
     * Track position (0 = hit line, 1 = top) of an event at [eventSeconds]: the scroll speed
     * integrated from [songSeconds] to the event. Past events move at the current speed.
     */
    fun positionOf(eventSeconds: Double, songSeconds: Double): Double {
        var i = stepIndexAt(songSeconds)
        if (eventSeconds <= songSeconds) return (eventSeconds - songSeconds) * unitsPerSecond(i)
        var t = songSeconds
        var pos = 0.0
        while (true) {
            val end = if (i + 1 < speedSteps.size) speedSteps[i + 1].first else Double.POSITIVE_INFINITY
            if (eventSeconds <= end) return pos + (eventSeconds - t) * unitsPerSecond(i)
            pos += (end - t) * unitsPerSecond(i)
            t = end
            i++
        }
    }

    fun positionOfBeat(beat: Double, songSeconds: Double): Double = positionOf(timing.secondsAt(beat), songSeconds)

    /**
     * Notes that overlap the visible window at [songSeconds], from [behindSeconds] past
     * the hit line up to the top of the track ([aheadUnits] track units above the hit line).
     */
    fun visibleNotes(songSeconds: Double, behindSeconds: Double = 0.3, aheadUnits: Double = 1.0): List<Note> {
        val top = horizonSeconds(songSeconds, aheadUnits)
        val bottom = songSeconds - behindSeconds
        val result = ArrayList<Note>()
        // Bisect to the first note that can still reach the bottom, instead of scanning from the start.
        var lo = 0
        var hi = noteTimes.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (noteTimes[mid].first < bottom - longestNote) lo = mid + 1 else hi = mid
        }
        for (i in lo until notesByStart.size) {
            val (start, end) = noteTimes[i]
            if (start > top) break
            if (end >= bottom) result += notesByStart[i]
        }
        return result
    }

    /**
     * Inverse of [positionOf]: the song time whose event sits at track [position] at
     * [songSeconds]. Positions are monotonic in time, so this bisects.
     */
    fun secondsAtPosition(position: Double, songSeconds: Double): Double {
        var lo = songSeconds - 60.0
        var hi = songSeconds + 60.0
        repeat(60) {
            val mid = (lo + hi) / 2
            if (positionOf(mid, songSeconds) < position) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    /**
     * The note under a touch, for editing: a note in [lane] whose start is within
     * [tolerance] track units of [position], or whose hold span covers it. The closest start wins.
     */
    fun noteAt(lane: Int, position: Double, songSeconds: Double, tolerance: Double = 0.06): Note? {
        var best: Note? = null
        var bestDistance = Double.MAX_VALUE
        // Look far enough back for the reversed (record) view, where past notes stay on screen.
        for (note in visibleNotes(songSeconds, behindSeconds = approachSeconds(songSeconds) * 2 + 1)) {
            if (note.lane != lane) continue
            val start = positionOfBeat(note.startBeat, songSeconds)
            val end = positionOfBeat(note.endBeat, songSeconds)
            val distance = when {
                position in start..end -> 0.0
                else -> kotlin.math.abs(position - start)
            }
            if (distance <= tolerance && distance < bestDistance) {
                best = note
                bestDistance = distance
            }
        }
        return best
    }

    /**
     * The note under a touch at lane position [laneX] (lane n spans n - 0.5 .. n + 0.5) and
     * track [position], for the editor. Unlike [noteAt], rails are found anywhere along their
     * path, also in lanes they slide into. The note whose start is closest wins.
     */
    fun noteNear(
        laneX: Double,
        position: Double,
        songSeconds: Double,
        tolerance: Double = 0.05,
        laneTolerance: Double = 0.45,
    ): Note? {
        var best: Note? = null
        var bestDistance = Double.MAX_VALUE
        val beat = timing.beatAt(secondsAtPosition(position, songSeconds))
        for (note in visibleNotes(songSeconds, behindSeconds = approachSeconds(songSeconds) + 1)) {
            val start = positionOfBeat(note.startBeat, songSeconds)
            val end = positionOfBeat(note.endBeat, songSeconds)
            if (position < start - tolerance || position > end + tolerance) continue
            val laneThere = when (note) {
                is Note.Rail -> note.laneAt(beat.coerceIn(note.startBeat, note.endBeat))
                else -> note.lane.toDouble()
            }
            if (kotlin.math.abs(laneThere - laneX) > laneTolerance) continue
            val distance = if (position in start..end) 0.0 else kotlin.math.abs(position - start)
            // Among notes that both cover the touch, prefer the one that starts nearer to it.
            val score = distance * 10 + kotlin.math.abs(position - start)
            if (score < bestDistance) {
                best = note
                bestDistance = score
            }
        }
        return best
    }

    /** Index of the point in [points] nearest to a touch, within the tolerances, or null. */
    fun pointNear(
        points: List<NotePoint>,
        laneX: Double,
        position: Double,
        songSeconds: Double,
        tolerance: Double = 0.05,
        laneTolerance: Double = 0.45,
    ): Int? {
        var best: Int? = null
        var bestDistance = Double.MAX_VALUE
        for ((i, p) in points.withIndex()) {
            val dPos = kotlin.math.abs(positionOfBeat(p.beat, songSeconds) - position)
            val dLane = kotlin.math.abs(p.lane - laneX)
            if (dPos > tolerance || dLane > laneTolerance) continue
            val distance = dPos / tolerance + dLane / laneTolerance
            if (distance < bestDistance) {
                best = i
                bestDistance = distance
            }
        }
        return best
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
