package app.beatcomposer.core.compose

import app.beatcomposer.core.model.Note
import app.beatcomposer.core.model.NotePoint
import app.beatcomposer.core.model.Swipe
import app.beatcomposer.core.play.SongTiming
import kotlin.math.roundToInt

/**
 * Turns live touches into notes while the song plays.
 *
 * - A short press makes a tap.
 * - A press held for at least [minHoldBeats] makes a hold that ends where the finger lifts.
 * - A swipe during a short press makes a swipe tap; a swipe at the end of a hold makes a
 *   hold with an end swipe.
 * - Sliding the finger into another lane during a press makes a rail. Each lane change
 *   becomes a slide that takes one grid step, starting on the grid step where the finger
 *   crossed into the new lane.
 *
 * Times are song seconds (the same clock the player uses). [latencySeconds] is subtracted
 * from every touch, to make up for the delay between hearing a beat and the touch arriving.
 * Start and end beats are snapped to [snap].
 */
class TapRecorder(
    /** Can change (for example when the audio offset changes) without losing open presses. */
    var timing: SongTiming,
    var snap: BeatSnap = BeatSnap.Quarter,
    var latencySeconds: Double = 0.0,
    private val laneCount: Int = 3,
    private val minHoldBeats: Double = 0.5,
) {
    private class Press(val lane: Int, val rawStartBeat: Double) {
        /** Lane changes: (raw beat, new lane). */
        val moves = ArrayList<Pair<Double, Int>>()
        var currentLane = lane
    }

    private val presses = HashMap<Long, Press>()

    /** Lanes with a finger down right now, for drawing feedback. */
    val pressedLanes: Set<Int> get() = presses.values.mapTo(HashSet()) { it.currentLane }

    private fun beatAt(t: Double) = timing.beatAt(t - latencySeconds)

    /** [x] is the horizontal lane position: lane `n` spans `n - 0.5 .. n + 0.5`. */
    fun down(pointer: Long, x: Double, t: Double) {
        val lane = x.roundToInt().coerceIn(1, laneCount)
        presses[pointer] = Press(lane, beatAt(t))
    }

    /** The finger moved to lane position [x]. Entering another lane adds a rail point. */
    fun move(pointer: Long, x: Double, t: Double) {
        val press = presses[pointer] ?: return
        val lane = x.roundToInt().coerceIn(1, laneCount)
        if (lane == press.currentLane) return
        press.moves += beatAt(t) to lane
        press.currentLane = lane
    }

    /**
     * A swipe gesture ends the press: returns the finished note. Lane changes in the last
     * [FLICK_SECONDS] were part of the swipe gesture, not a rail, so they are dropped.
     */
    fun swipe(pointer: Long, direction: Swipe, t: Double): Note? {
        val press = presses.remove(pointer) ?: return null
        val flickStart = beatAt(t - FLICK_SECONDS)
        press.moves.removeAll { it.first >= flickStart }
        return build(press, beatAt(t), direction)
    }

    /** The finger lifted: returns the finished note, or null if this pointer was not pressing. */
    fun up(pointer: Long, t: Double): Note? {
        val press = presses.remove(pointer) ?: return null
        return build(press, beatAt(t), null)
    }

    /** Drops every open press (for pause or seek). */
    fun cancelAll() = presses.clear()

    private fun build(press: Press, rawEndBeat: Double, swipe: Swipe?): Note {
        val start = snap.snap(press.rawStartBeat)
        if (press.moves.isNotEmpty()) return buildRail(press, start, rawEndBeat, swipe)
        if (rawEndBeat - press.rawStartBeat < minHoldBeats) {
            return Note.Tap(start, press.lane, swipe)
        }
        val end = maxOf(snap.snap(rawEndBeat), start + snap.stepBeats)
        return Note.Hold(NotePoint(start, press.lane), NotePoint(end, press.lane), press.lane, swipe)
    }

    companion object {
        /** How long a swipe gesture lasts at most, for telling it apart from a rail slide. */
        const val FLICK_SECONDS = 0.15
    }

    private fun buildRail(press: Press, start: Double, rawEndBeat: Double, swipe: Swipe?): Note {
        val step = snap.stepBeats
        val points = arrayListOf(NotePoint(start, press.lane))
        for ((rawBeat, lane) in press.moves) {
            val last = points.last()
            if (lane == last.lane) continue
            val at = maxOf(snap.snap(rawBeat), last.beat)
            // Stay in the old lane until the crossing, then slide over one grid step.
            if (at > last.beat) points += NotePoint(at, last.lane)
            points += NotePoint(at + step, lane)
        }
        val last = points.last()
        val end = snap.snap(rawEndBeat)
        if (end > last.beat) points += NotePoint(end, last.lane)
        if (points.size < 2) points += NotePoint(start + step, press.lane)
        return Note.Rail(points, press.lane, swipe)
    }
}
