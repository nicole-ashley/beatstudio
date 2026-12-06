package kiwi.ashley.nicole.beatstudio.core.play

import kiwi.ashley.nicole.beatstudio.core.degrees
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class Judgement { PerfectPlus, Perfect, Great, Miss }

/**
 * Hit windows in seconds (each is ± around the note time). The Perfect+ window is scaled
 * by the chart's perfect-size multiplier. These are approximations for testing charts, not
 * the game's exact values.
 */
data class HitWindows(
    val perfectPlus: Double = 0.045,
    val perfect: Double = 0.090,
    val great: Double = 0.140,
    /** How early a hold may be released and still count as complete. */
    val releaseTolerance: Double = 0.120,
    /**
     * How far (in lanes) a finger may be from a rail's centre and still be on it (full beat points,
     * the glow not red): half the tile's width on the track (0.74 of a lane).
     */
    val railTolerance: Double = 0.37,
    /** How far from a note a touch that misses it still counts as meant for it (for timing only, see [StrayTouch]). */
    val stray: Double = 0.35,
    /**
     * How far (degrees) a swipe may point from a note's arrow and still count, either way. 45 is as
     * loose as it can be with no two straight directions overlapping; a swipe pointing elsewhere is
     * ignored (the finger can still swipe the right way before the note is missed).
     */
    val swipeAngle: Double = 45.0,
) {
    fun judge(errorSeconds: Double, perfectSize: Double): Judgement {
        val e = abs(errorSeconds)
        return when {
            e <= perfectPlus * perfectSize -> Judgement.PerfectPlus
            e <= perfect -> Judgement.Perfect
            e <= great -> Judgement.Great
            else -> Judgement.Miss
        }
    }
}

/**
 * A held hold or rail, in lanes: the note's [lane] at the hit line and the [finger]. [onNote]: the
 * finger is on it (always, for a hold); off a rail, the glow turns red and widens out to the finger.
 */
data class HeldTouch(val lane: Double, val finger: Double, val onNote: Boolean)

/** A judgement event for UI feedback. */
data class HitEvent(
    val noteIndex: Int,
    val judgement: Judgement,
    val songSeconds: Double,
    val lane: Int,
    /** Seconds late (negative: early) of a hit; 0 for a miss. */
    val error: Double = 0.0,
    /** The end swipe of a hold or rail (judged against the note's end, not its start). */
    val end: Boolean = false,
    /**
     * For a miss that had a touch (a swipe in the wrong direction or never made): seconds late
     * (negative: early) of the touch. Null for a hit, or a miss with no touch on the note.
     */
    val missedTouch: Double? = null,
) {
    /** The game shows a Great as EARLY or LATE. */
    val early: Boolean get() = judgement == Judgement.Great && error < 0
    val late: Boolean get() = judgement == Judgement.Great && error >= 0
}

/**
 * A touch that hit nothing, near note [noteIndex] in its lane: [error] seconds late (negative:
 * early), too far for the hit windows. Kept to tell how far off a missed note was.
 */
data class StrayTouch(val noteIndex: Int, val error: Double)

/** Classifies a drag into a swipe direction, or null if it is too short. */
fun classifySwipe(dx: Float, dy: Float, minDistance: Float, allowDiagonals: Boolean = true): Swipe? {
    if (hypot(dx, dy) < minDistance) return null
    // Screen y grows downwards; angle 0 = right, counter-clockwise positive with y flipped.
    val angle = degrees(atan2(-dy.toDouble(), dx.toDouble())).let { if (it < 0) it + 360 else it }
    return if (allowDiagonals) {
        when (((angle + 22.5) / 45).toInt() % 8) {
            0 -> Swipe.Right
            1 -> Swipe.UpRight
            2 -> Swipe.Up
            3 -> Swipe.UpLeft
            4 -> Swipe.Left
            5 -> Swipe.DownLeft
            6 -> Swipe.Down
            else -> Swipe.DownRight
        }
    } else {
        when (((angle + 45) / 90).toInt() % 4) {
            0 -> Swipe.Right
            1 -> Swipe.Up
            2 -> Swipe.Left
            else -> Swipe.Down
        }
    }
}

/**
 * Plays a chart against touch input and judges each note.
 *
 * As in the game, a hold or rail is judged when it is pressed. Lifting the finger early only
 * stops it scoring (it leaves the track), and misses its end swipe if it has one; drifting off
 * it does not break it. While it is held, each beat line it crosses scores its points (see
 * [GameScore.heldBeat]) for the time since the last line: the press's share of them (see
 * [GameScore.share]) while the finger was on it, at most [GameScore.OFF_NOTE_SHARE] while it was
 * off a rail. A hold is never left that way: its finger may drift anywhere.
 *
 * Input uses song time in seconds and a horizontal lane position `x` where lane `n`
 * spans `n - 0.5 .. n + 0.5` (so lane 1 is centred on 1.0). Call [update] every frame.
 */
class PlaySession(
    chart: BeatstarChart,
    /** The tempo map the notes are timed by. */
    val timing: SongTiming,
    private val windows: HitWindows = HitWindows(),
    /** The game's score, kept as notes are judged and stages end. */
    val score: GameScore? = null,
) {
    private val notes: List<Note> = chart.notes.sortedBy { it.startBeat }
    private val starts = DoubleArray(notes.size) { timing.secondsAt(notes[it].startBeat) }
    private val ends = DoubleArray(notes.size) { timing.secondsAt(notes[it].endBeat) }
    private val perfectSizes = MultiplierTimeline(chart.perfectSizes, default = 1.0)
    private val stageEnds = chart.sections.sorted().map { timing.secondsAt(it) }
    private var stagesEnded = 0

    private sealed interface State {
        data object Pending : State
        /** A swipe tap touched down; waiting for the swipe gesture. */
        data class AwaitingSwipe(val pointer: Long, val downError: Double) : State
        data class Holding(val pointer: Long, val startJudgement: Judgement) : State
        data class Done(val judgement: Judgement) : State
    }

    private val states = Array<State>(notes.size) { State.Pending }
    private val pointerNotes = HashMap<Long, Int>()
    /** Taps that were hit, by the finger that hit them, until it lets go. */
    private val tapFingers = HashMap<Long, Int>()
    /** Where each finger is, in lanes (see the class comment). */
    private val pointerX = HashMap<Long, Double>()
    /** The lane each finger came down in. */
    private val pointerLane = HashMap<Long, Int>()
    /** Beat lines of each hold or rail already passed and scored; see [holdBeats]. */
    private val beatsPassed = IntArray(notes.size)
    /** Up to which beat each hold or rail has been followed (NaN: not yet). */
    private val followedTo = DoubleArray(notes.size) { Double.NaN }
    /** Share of the next beat line's points earned so far (see [scoreBeats]). */
    private val earned = DoubleArray(notes.size)
    private val holdBeats = IntArray(notes.size) { SongExport.holdBeats(notes[it]) }
    private var firstOpen = 0

    private val _events = ArrayList<HitEvent>()
    val events: List<HitEvent> get() = _events

    private val _strays = ArrayList<StrayTouch>()
    /** Touches that hit no note but came near one in their lane (see [StrayTouch]), in order. */
    val strays: List<StrayTouch> get() = _strays

    var combo = 0; private set
    var maxCombo = 0; private set
    /** Judgements given so far (a hold or rail's press and its end swipe are judged apart). */
    val counts: Map<Judgement, Int> get() = Judgement.entries.associateWith { j -> _events.count { it.judgement == j } }
    /** Notes over (judged, or let go). */
    val judgedCount: Int get() = states.count { it is State.Done }
    val noteCount: Int get() = notes.size

    /** 0..1 weighted accuracy over judged notes (Perfect+ 1, Perfect 0.9, Great 0.6, Miss 0). */
    val accuracy: Double
        get() {
            val c = counts
            val judged = _events.size.takeIf { it > 0 } ?: return 1.0
            return (c.getValue(Judgement.PerfectPlus) + 0.9 * c.getValue(Judgement.Perfect) + 0.6 * c.getValue(Judgement.Great)) / judged
        }

    fun isDone(index: Int) = states[index] is State.Done
    /** How note [index] was judged once it is over (a hold or rail: its press), else null. */
    fun judgementOf(index: Int): Judgement? = (states[index] as? State.Done)?.judgement
    /** The note at [index] of [events] and [noteIndex]. */
    fun note(index: Int): Note = notes[index]
    fun isHeld(index: Int) = states[index] is State.Holding
    /** Whether a finger is on note [index] now: a tap hit and not let go yet, or a swipe or hold in progress. */
    fun isPressed(index: Int): Boolean = when (states[index]) {
        is State.AwaitingSwipe, is State.Holding -> true
        else -> index in tapFingers.values
    }
    /** How the press of a hold or rail that is being held was judged, or null when it is not held. */
    fun heldJudgement(index: Int): Judgement? = (states[index] as? State.Holding)?.startJudgement
    // Equal notes can appear twice, so the lookup is by equality, then by identity among the matches.
    private val indexByNote: Map<Note, List<Int>> = notes.withIndex().groupBy({ it.value }, { it.index })

    /** Index of a note from the chart this session plays (by identity), or -1. */
    fun noteIndex(note: Note): Int = indexByNote[note]?.firstOrNull { notes[it] === note } ?: -1

    private fun perfectSizeAt(seconds: Double) = perfectSizes.at(timing.beatAt(seconds))

    /** Judges a tap, or a whole hold or rail missed at its start (with its end swipe, if any), and closes it. */
    private fun finish(index: Int, judgement: Judgement, at: Double, error: Double = 0.0, touched: Boolean = judgement != Judgement.Miss) {
        report(index, judgement, at, error, touched = touched)
        score?.judged(notes[index], judgement)
        close(index, judgement)
    }

    /**
     * Judges one part of a hold or rail: its press, or its end swipe. The press is shown as the
     * note starts; letting go early afterwards only stops its beat points.
     */
    private fun judgePart(index: Int, judgement: Judgement, at: Double, error: Double = 0.0) {
        report(index, judgement, at, error, end = true)
        score?.judgedPart(judgement)
    }

    /**
     * How a hold or rail's press scores: an EARLY or LATE press scores like a PERFECT and keeps the
     * multiplier (seen in play: a LATE hold at x2 gave a Perfect's 0.8 of a note at x2, and its end
     * swipe was still scored at x2).
     */
    private fun pressScoring(j: Judgement) = if (j == Judgement.Great) Judgement.Perfect else j

    private fun report(index: Int, judgement: Judgement, at: Double, error: Double, end: Boolean = false, touched: Boolean = false) {
        val miss = judgement == Judgement.Miss
        if (miss) combo = 0 else combo++
        maxCombo = maxOf(maxCombo, combo)
        _events += HitEvent(index, judgement, at, notes[index].lane, if (miss) 0.0 else error, end, if (miss && touched) error else null)
    }

    /** The note is over and leaves the track. */
    private fun close(index: Int, judgement: Judgement) {
        states[index] = State.Done(judgement)
        pointerNotes.entries.removeAll { it.value == index }
    }

    fun pointerDown(pointer: Long, x: Double, t: Double) {
        pointerX[pointer] = x
        val lane = x.roundToInt()
        pointerLane[pointer] = lane
        var best = -1
        var bestError = Double.MAX_VALUE
        for (i in firstOpen until notes.size) {
            if (starts[i] - t > windows.great) break
            if (states[i] != State.Pending || notes[i].lane != lane) continue
            val err = t - starts[i]
            if (abs(err) <= windows.great && abs(err) < abs(bestError)) {
                best = i
                bestError = err
            }
        }
        if (best < 0) {
            strayTouch(lane, t)
            return
        }
        val note = notes[best]
        pointerNotes[pointer] = best
        when {
            note is Note.Tap && note.swipe != null -> states[best] = State.AwaitingSwipe(pointer, bestError)
            note is Note.Tap -> {
                val j = windows.judge(bestError, perfectSizeAt(t))
                finish(best, j, t, bestError)
                if (j != Judgement.Miss) tapFingers[pointer] = best
            }
            else -> {
                val j = windows.judge(bestError, perfectSizeAt(t))
                if (j == Judgement.Miss) {
                    finish(best, j, t)
                } else {
                    report(best, j, t, bestError)
                    score?.judgedPart(pressScoring(j))
                    states[best] = State.Holding(pointer, j)
                }
            }
        }
    }

    fun pointerMove(pointer: Long, x: Double, t: Double) {
        // Up to now, the finger was where it last was.
        pointerNotes[pointer]?.let { i -> if (states[i] is State.Holding) scoreBeats(i, pointer, t) }
        pointerX[pointer] = x
    }

    fun pointerUp(pointer: Long, t: Double) {
        tapFingers.remove(pointer)
        val i = pointerNotes.remove(pointer)
        if (i == null) {
            pointerX.remove(pointer)
            pointerLane.remove(pointer)
            return
        }
        when (val s = states[i]) {
            is State.AwaitingSwipe -> finish(i, Judgement.Miss, t, s.downError, touched = true)
            is State.Holding -> {
                // Let go just before the end: the last beat lines still count. Earlier, the note
                // just stops scoring and leaves; only an end swipe it still needed is missed.
                scoreBeats(i, pointer, if (t >= ends[i] - windows.releaseTolerance) ends[i] else t)
                if (notes[i].swipe != null) judgePart(i, Judgement.Miss, t)
                close(i, s.startJudgement)
            }
            else -> Unit
        }
        pointerX.remove(pointer)
        pointerLane.remove(pointer)
    }

    /**
     * A touch at song time [t] in [lane] that hit nothing: kept as a [StrayTouch] of the closest
     * note in the lane within [HitWindows.stray], if that note is not hit (yet).
     */
    private fun strayTouch(lane: Int, t: Double) {
        var i = starts.asList().binarySearch(t - windows.stray).let { if (it < 0) -it - 1 else it }
        var best = -1
        while (i < notes.size && starts[i] <= t + windows.stray) {
            if (notes[i].lane == lane && (best < 0 || abs(t - starts[i]) < abs(t - starts[best]))) best = i
            i++
        }
        if (best < 0) return
        val s = states[best]
        if (s == State.Pending || (s is State.Done && s.judgement == Judgement.Miss)) _strays += StrayTouch(best, t - starts[best])
    }

    /** The lane of hold or rail [i] at song time [t] (between lanes while a rail moves). */
    private fun laneAt(i: Int, t: Double): Double = when (val note = notes[i]) {
        is Note.Rail -> note.laneAt(timing.beatAt(t.coerceIn(starts[i], ends[i])))
        else -> note.lane.toDouble()
    }

    /** The held hold or rail [index] at song time [t], else null. */
    fun heldTouch(index: Int, t: Double): HeldTouch? {
        val s = states.getOrNull(index) as? State.Holding ?: return null
        val x = pointerX[s.pointer] ?: return null
        return HeldTouch(laneAt(index, t), x, onNote(index, s.pointer, t))
    }

    /** True if the finger is on hold or rail [i] at song time [t]: anywhere for a hold. */
    private fun onNote(i: Int, pointer: Long, t: Double): Boolean {
        if (notes[i] !is Note.Rail) return true
        val x = pointerX[pointer] ?: return false
        return abs(x - laneAt(i, t)) <= windows.railTolerance
    }

    /**
     * Follows hold or rail [i] up to song time [t], with the finger where it is now, and scores
     * each beat line reached for the share of the time since the previous line that the finger
     * was on the note (seen in play: 12 points a beat on a rail, 4.8 off it, and a mix for a
     * beat partly on it).
     */
    private fun scoreBeats(i: Int, pointer: Long, t: Double) {
        if (beatsPassed[i] >= holdBeats[i]) return
        val start = notes[i].startBeat
        val to = minOf(timing.beatAt(minOf(t, ends[i])), notes[i].endBeat)
        var from = followedTo[i].takeUnless { it.isNaN() } ?: start
        if (to <= from) return
        // On the note, the press's share (as for a note); off a rail, no more than 0.4.
        val press = GameScore.share(pressScoring((states[i] as? State.Holding)?.startJudgement ?: Judgement.PerfectPlus))
        val share = if (onNote(i, pointer, t)) press else minOf(press, GameScore.OFF_NOTE_SHARE)
        while (beatsPassed[i] < holdBeats[i]) {
            val line = floor(start + BEAT_EPS) + beatsPassed[i] + 1
            if (line > to + BEAT_EPS) break
            // The beat before this line (or the part of it the note covers).
            val span = line - maxOf(start, line - 1)
            earned[i] += (line - from) * share / span
            score?.heldBeat(earned[i].coerceIn(0.0, 1.0))
            earned[i] = 0.0
            beatsPassed[i]++
            from = line
        }
        if (to > from) {
            val line = floor(start + BEAT_EPS) + beatsPassed[i] + 1
            earned[i] += (to - from) * share / (line - maxOf(start, line - 1))
        }
        followedTo[i] = to
    }

    /** A swipe exactly in [direction] (see the other [swipe]). */
    fun swipe(pointer: Long, direction: Swipe, t: Double) = swipe(pointer, direction.dx.toFloat(), direction.dy.toFloat(), t)

    /**
     * A finger flicked by [dx], [dy] (screen axes, any unit) at song time [t]. It counts for a swipe
     * pointing within [HitWindows.swipeAngle] of the drag; other swipes are ignored, so a wobble or
     * a wrong flick can still be followed by the right one before the note is missed.
     * A finger that came down too early for the swipe tap in its lane (or with no note) can still
     * swipe it, judged by the time of the swipe.
     */
    fun swipe(pointer: Long, dx: Float, dy: Float, t: Double) {
        fun matches(i: Int) = notes[i].swipe?.let { it.angleTo(dx, dy) <= windows.swipeAngle + 1e-6 } == true
        val i = pointerNotes[pointer] ?: return swipeUnclaimed(pointer, t, ::matches)
        if (!matches(i)) return
        when (val s = states[i]) {
            is State.AwaitingSwipe -> finish(i, windows.judge(s.downError, perfectSizeAt(t)), t, s.downError)
            is State.Holding -> if (t >= ends[i] - windows.great) {
                scoreBeats(i, s.pointer, t)
                judgePart(i, windows.judge(t - ends[i], perfectSizeAt(t)), t, t - ends[i])
                close(i, s.startJudgement)
            }
            else -> Unit
        }
    }

    /** A swipe by a finger with no note: hits the closest pending swipe tap in its lane that it [matches], timed by the swipe. */
    private fun swipeUnclaimed(pointer: Long, t: Double, matches: (Int) -> Boolean) {
        val lane = pointerLane[pointer] ?: return
        var best = -1
        for (i in firstOpen until notes.size) {
            if (starts[i] - t > windows.great) break
            if (states[i] != State.Pending || notes[i] !is Note.Tap || notes[i].lane != lane || !matches(i)) continue
            if (abs(t - starts[i]) <= windows.great && (best < 0 || abs(t - starts[i]) < abs(t - starts[best]))) best = i
        }
        if (best < 0) return
        val err = t - starts[best]
        finish(best, windows.judge(err, perfectSizeAt(t)), t, err)
    }

    /** Marks missed notes and completes holds still held at their end. */
    fun update(t: Double) {
        for (i in firstOpen until notes.size) {
            if (starts[i] - t > windows.great) break
            when (val s = states[i]) {
                State.Pending -> if (t - starts[i] > windows.great) finish(i, Judgement.Miss, t)
                is State.AwaitingSwipe -> if (t - starts[i] > windows.great * 2) finish(i, Judgement.Miss, t, s.downError, touched = true)
                is State.Holding -> {
                    scoreBeats(i, s.pointer, t)
                    when {
                        notes[i].swipe == null && t >= ends[i] -> close(i, s.startJudgement)
                        notes[i].swipe != null && t - ends[i] > windows.great -> {
                            judgePart(i, Judgement.Miss, t)
                            close(i, s.startJudgement)
                        }
                    }
                }
                is State.Done -> Unit
            }
        }
        while (firstOpen < notes.size && states[firstOpen] is State.Done) firstOpen++
        // A session started mid-song (after a seek) only gets the bonus of stages it plays to the end.
        if (startedAt == null) startedAt = t
        while (stagesEnded < stageEnds.size && t >= stageEnds[stagesEnded]) {
            if ((startedAt ?: t) < stageEnds[stagesEnded]) score?.stageEnded()
            stagesEnded++
        }
    }

    private var startedAt: Double? = null

    private companion object {
        /** A beat line a note starts or ends on counts as reached (as in [SongExport.holdBeats]). */
        const val BEAT_EPS = 1e-6
    }
}
