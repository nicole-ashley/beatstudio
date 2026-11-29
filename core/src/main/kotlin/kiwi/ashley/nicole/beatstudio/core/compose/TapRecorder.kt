package kiwi.ashley.nicole.beatstudio.core.compose

import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kotlin.math.roundToInt

/**
 * Turns live touches into notes while the song plays.
 *
 * - A short press makes a tap.
 * - A press held for at least [minHoldBeats] makes a hold that ends where the finger lifts.
 * - A flick followed by lifting the finger makes a swipe: a swipe tap after a short press,
 *   or an end swipe on a hold or rail.
 * - Moving the finger into another lane during a press makes a rail that follows the finger:
 *   the slide starts when the finger leaves where it rested and ends when it reaches the
 *   centre of the new lane (both snapped). A quick flick sideways without lifting the
 *   finger is a step: an instant lane change.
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
    /** Deluxe charts only: rails (a finger that slides into another lane) and diagonal swipes. */
    var deluxe: Boolean = true

    /** A lane change: the finger left the old lane's centre at [departBeat], reached [lane] at [arriveBeat]. */
    private class Move(val departBeat: Double, val arriveBeat: Double, val lane: Int)

    private class Press(val lane: Int, val rawStartBeat: Double) {
        val moves = ArrayList<Move>()
        var currentLane = lane
        /** When the finger left the centre of [currentLane], or null while it is on it. */
        var departBeat: Double? = null
        var lastX = lane.toDouble()
        /** Where the finger rests in [currentLane]: where it touched down, then where it arrived. */
        var restX = lane.toDouble()
        var lastBeat = rawStartBeat
        /** The last flick: direction and song time. It is a swipe only if the finger lifts soon after. */
        var flick: Pair<Swipe, Double>? = null
    }

    private val presses = HashMap<Long, Press>()

    /** Recent touch-down errors against the nearest whole beat, in seconds (after [latencySeconds]). */
    private val beatErrors = ArrayDeque<Double>()

    /**
     * How late recent touches were against the beat, in seconds: the median error of the last
     * touches that landed near a whole beat (within [CALIBRATION_WINDOW_BEATS]). Positive means
     * late; add it to [latencySeconds] to fix it. Null until [CALIBRATION_MIN_TAPS] touches.
     * This assumes the player taps on the beat, so it is only a suggestion.
     */
    val measuredLateness: Double?
        get() {
            if (beatErrors.size < CALIBRATION_MIN_TAPS) return null
            val sorted = beatErrors.sorted()
            return sorted[sorted.size / 2]
        }

    val calibrationTapCount: Int get() = beatErrors.size

    fun resetCalibration() = beatErrors.clear()

    /** Lanes with a finger down right now, for drawing feedback. */
    val pressedLanes: Set<Int> get() = presses.values.mapTo(HashSet()) { it.currentLane }

    private fun beatAt(t: Double) = timing.beatAt(t - latencySeconds)

    /** [x] is the horizontal lane position: lane `n` spans `n - 0.5 .. n + 0.5`. */
    fun down(pointer: Long, x: Double, t: Double) {
        val lane = x.roundToInt().coerceIn(1, laneCount)
        val beat = beatAt(t)
        presses[pointer] = Press(lane, beat).apply {
            restX = x.coerceIn(1.0, laneCount.toDouble())
            lastX = restX
        }
        val error = beat - Math.round(beat)
        if (kotlin.math.abs(error) <= CALIBRATION_WINDOW_BEATS) {
            beatErrors.addLast(error * 60.0 / timing.bpmAt(beat))
            if (beatErrors.size > CALIBRATION_MAX_TAPS) beatErrors.removeFirst()
        }
    }

    /** The finger moved to lane position [x]. Reaching the centre of another lane adds a rail slide. */
    fun move(pointer: Long, x: Double, t: Double) {
        val press = presses[pointer] ?: return
        val pos = x.coerceIn(1.0, laneCount.toDouble())
        val beat = beatAt(t)
        press.lastX = pos
        press.lastBeat = beat
        val lane = pos.roundToInt()
        val fromRest = kotlin.math.abs(pos - press.restX)
        when {
            lane != press.currentLane && kotlin.math.abs(pos - lane) <= ARRIVE_LANES -> {
                press.moves += Move(press.departBeat ?: beat, beat, lane)
                press.currentLane = lane
                press.restX = pos
                press.departBeat = null
            }
            press.departBeat == null && fromRest > LEAVE_LANES -> press.departBeat = beat
            press.departBeat != null && fromRest <= LEAVE_LANES -> press.departBeat = null // came back
        }
    }

    /**
     * A quick flick in [direction]. It becomes a swipe if the finger lifts within
     * [LIFT_SECONDS]; otherwise the finger's moves stay part of the rail (a quick one is a step).
     */
    fun flick(pointer: Long, direction: Swipe, t: Double) {
        val press = presses[pointer] ?: return
        if (!deluxe && direction.isDiagonal) return
        press.flick = direction to t
    }

    /** A lane the finger crossed into without reaching its centre yet counts as reached. */
    private fun finishPendingMove(press: Press) {
        val lane = press.lastX.roundToInt()
        if (lane != press.currentLane) {
            press.moves += Move(press.departBeat ?: press.lastBeat, press.lastBeat, lane)
            press.currentLane = lane
            press.departBeat = null
        }
    }

    /** The finger lifted: returns the finished note, or null if this pointer was not pressing. */
    fun up(pointer: Long, t: Double): Note? {
        val press = presses.remove(pointer) ?: return null
        val flick = press.flick
        var swipe: Swipe? = null
        if (flick != null && t - flick.second <= LIFT_SECONDS) {
            swipe = flick.first
            // Lane changes during the swipe gesture were part of it, not of a rail.
            val flickStart = beatAt(flick.second - FLICK_SECONDS)
            press.moves.removeAll { it.arriveBeat >= flickStart }
        } else {
            finishPendingMove(press)
        }
        return build(press, beatAt(t), swipe)
    }

    /**
     * The notes being drawn by fingers still down, as they would be if lifted at [t] (the end
     * follows the finger, not the grid). For live feedback; nothing is recorded.
     */
    fun preview(t: Double): List<Note> = presses.values.map { press ->
        val start = snap.snap(press.rawStartBeat)
        val end = beatAt(t)
        when {
            press.moves.isNotEmpty() && deluxe -> buildRail(press, start, end, null, snapped = false)
            end - press.rawStartBeat < minHoldBeats -> Note.Tap(start, press.lane)
            else -> Note.Hold(NotePoint(start, press.lane), NotePoint(maxOf(end, start), press.lane), press.lane)
        }
    }

    /** Drops every open press (for pause or seek). */
    fun cancelAll() = presses.clear()

    private fun build(press: Press, rawEndBeat: Double, swipe: Swipe?): Note {
        val start = snap.snap(press.rawStartBeat)
        if (press.moves.isNotEmpty() && deluxe) return buildRail(press, start, rawEndBeat, swipe)
        if (rawEndBeat - press.rawStartBeat < minHoldBeats) {
            return Note.Tap(start, press.lane, swipe)
        }
        val end = maxOf(snap.snap(rawEndBeat), start + snap.stepBeats)
        return Note.Hold(NotePoint(start, press.lane), NotePoint(end, press.lane), press.lane, swipe)
    }

    companion object {
        /** How long a swipe gesture lasts at most, for telling it apart from a rail slide. */
        const val FLICK_SECONDS = 0.15

        /** The finger has left its resting place once it is this far from it (in lanes). */
        const val LEAVE_LANES = 0.15

        /** The finger has reached a new lane once it is this close to its centre (in lanes). */
        const val ARRIVE_LANES = 0.2

        /** A flick is a swipe only if the finger lifts within this time after it. */
        const val LIFT_SECONDS = 0.25

        const val CALIBRATION_WINDOW_BEATS = 0.3
        const val CALIBRATION_MIN_TAPS = 6
        const val CALIBRATION_MAX_TAPS = 32
    }

    /** [snapped] false keeps the raw beats, so a preview follows the finger exactly. */
    private fun buildRail(press: Press, start: Double, rawEndBeat: Double, swipe: Swipe?, snapped: Boolean = true): Note {
        val step = snap.stepBeats
        fun grid(beat: Double) = if (snapped) snap.snap(beat) else beat
        val points = arrayListOf(NotePoint(start, press.lane))
        for (move in press.moves) {
            val last = points.last()
            if (move.lane == last.lane) continue
            val depart = maxOf(grid(move.departBeat), last.beat)
            var arrive = maxOf(grid(move.arriveBeat), depart)
            // A slide that took longer than a flick keeps at least one grid step, so it never becomes a step.
            val slideSeconds = timing.secondsAt(move.arriveBeat) - timing.secondsAt(move.departBeat)
            if (snapped && arrive == depart && slideSeconds > FLICK_SECONDS) arrive = depart + step
            // Stay in the old lane until the finger leaves it, then slide to the new lane.
            if (depart > last.beat) points += NotePoint(depart, last.lane)
            points += NotePoint(arrive, move.lane)
        }
        val last = points.last()
        val end = grid(rawEndBeat)
        if (end > last.beat) points += NotePoint(end, last.lane)
        if (points.size < 2) points += NotePoint(start + step, press.lane)
        return Note.Rail(points, press.lane, swipe)
    }
}
