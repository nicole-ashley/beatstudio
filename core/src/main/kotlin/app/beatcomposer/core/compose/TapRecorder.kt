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
    private class Press(val lane: Int, val rawStartBeat: Double)

    private val presses = HashMap<Long, Press>()

    /** Lanes with a finger down right now, for drawing feedback. */
    val pressedLanes: Set<Int> get() = presses.values.mapTo(HashSet()) { it.lane }

    private fun beatAt(t: Double) = timing.beatAt(t - latencySeconds)

    /** [x] is the horizontal lane position: lane `n` spans `n - 0.5 .. n + 0.5`. */
    fun down(pointer: Long, x: Double, t: Double) {
        val lane = x.roundToInt().coerceIn(1, laneCount)
        presses[pointer] = Press(lane, beatAt(t))
    }

    /** A swipe gesture ends the press: returns the finished note. */
    fun swipe(pointer: Long, direction: Swipe, t: Double): Note? {
        val press = presses.remove(pointer) ?: return null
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
        if (rawEndBeat - press.rawStartBeat < minHoldBeats) {
            return Note.Tap(start, press.lane, swipe)
        }
        val end = maxOf(snap.snap(rawEndBeat), start + snap.stepBeats)
        return Note.Hold(NotePoint(start, press.lane), NotePoint(end, press.lane), press.lane, swipe)
    }
}
