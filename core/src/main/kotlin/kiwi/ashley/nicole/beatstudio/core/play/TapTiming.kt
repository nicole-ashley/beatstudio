package kiwi.ashley.nicole.beatstudio.core.play

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlin.math.sqrt

/** How likely a passage's notes are to be off the music, judged from the taps on them. */
enum class TimingLevel { Ok, Attention, Worst }

/**
 * A stretch of the chart, from [startBeat] to [endBeat], and how its taps landed.
 * [offset] is how late the taps here were in seconds (negative: early), after taking out the
 * player's offset over the whole song ([TimingReport.overall]): taps late on a note mean the
 * note is placed too early. [focusBeat] is where to look: the start of the passage, or the note
 * that stands out in it.
 */
data class TimingPassage(
    val startBeat: Double,
    val endBeat: Double,
    val level: TimingLevel,
    val offset: Double,
    val taps: Int,
    val focusBeat: Double,
)

/**
 * The taps' timing over the chart. [overall] is the median lateness of every tap in seconds:
 * the same for the whole song, so it is the player or the delay settings, not the chart.
 * [spread] is how much single taps vary around it (the player's own accuracy).
 */
data class TimingReport(
    val passages: List<TimingPassage>,
    val overall: Double,
    val spread: Double,
    val taps: Int,
) {
    fun count(level: TimingLevel): Int = passages.count { it.level == level }

    /** The passages that need a look, in song order. */
    val flagged: List<TimingPassage> get() = passages.filter { it.level != TimingLevel.Ok }
}

/**
 * Collects how late each tap was in Test, over as many runs as the player makes, and finds the
 * passages where the chart's notes are likely off the music.
 *
 * No player taps perfectly, so a single tap says little. What gives a chart error away is a
 * shared bias: several taps in a row (or the same note over several runs) landing late or early
 * by about the same amount. The analysis:
 *
 * 1. takes the presses of taps, holds and rails (not end swipes, whose timing is loose), also
 *    of missed notes when the player touched near them too early or too late ([StrayTouch]): a
 *    note far off the music is missed more than hit, and those touches show by how much. It
 *    removes the player's offset over the whole song ([TimingReport.overall]): audio and touch
 *    delays are already calibrated, and what is left of them is the same everywhere;
 * 2. measures the player's own scatter ([TimingReport.spread]) from all taps;
 * 3. groups taps by bar ([WINDOW_BEATS]) and by note, and flags a group when its median is both
 *    large ([ATTENTION_SECONDS], [WORST_SECONDS]) and well above what the scatter explains for
 *    that many taps ([BAR_CONFIDENCE], [NOTE_CONFIDENCE]);
 * 4. joins neighbouring bars with the same result into passages.
 *
 * Taps are kept by note lane and song time, so a note that is moved or retimed (tempo, offset)
 * drops its old taps, and fixing a passage clears its warning.
 */
class TapTimings {
    private class Sample(val lane: Int, val key: Long, val error: Double)

    private val samples = ArrayList<Sample>()
    private var source: PlaySession? = null
    private var read = 0
    private var strayRead = 0
    /** Stray touches of [source] waiting for their note to be over, by note: the closest one. */
    private val pendingStrays = HashMap<Int, Double>()
    /** Notes of [source] already counted from their own miss (a swipe never made or the wrong way). */
    private val touchedMisses = HashSet<Int>()

    /** Taps collected so far. */
    val size: Int get() = samples.size

    /**
     * Takes the presses judged by [session] since the last call, and the stray touches of notes it
     * has judged missed since. A new session (after a seek or a restart) is read from its start;
     * stray touches of the old one whose note was never judged are dropped. True if any tap was added.
     */
    fun collect(session: PlaySession): Boolean {
        if (session !== source) {
            source = session
            read = 0
            strayRead = 0
            pendingStrays.clear()
            touchedMisses.clear()
        }
        val before = samples.size
        val events = session.events
        while (read < events.size) {
            val ev = events[read++]
            if (ev.end) continue
            val error = if (ev.judgement == Judgement.Miss) ev.missedTouch ?: continue else ev.error
            if (ev.judgement == Judgement.Miss) touchedMisses += ev.noteIndex
            add(session, ev.noteIndex, error)
        }
        val strays = session.strays
        while (strayRead < strays.size) {
            val st = strays[strayRead++]
            val closest = pendingStrays[st.noteIndex]
            if (closest == null || abs(st.error) < abs(closest)) pendingStrays[st.noteIndex] = st.error
        }
        // A stray touch counts once its note is over and was missed; a note hit after all drops it.
        val over = pendingStrays.keys.filter { session.judgementOf(it) != null }
        for (i in over) {
            val error = pendingStrays.remove(i)!!
            if (session.judgementOf(i) == Judgement.Miss && i !in touchedMisses) add(session, i, error)
        }
        return samples.size > before
    }

    private fun add(session: PlaySession, noteIndex: Int, error: Double) {
        val note = session.note(noteIndex)
        samples += Sample(note.lane, keyOf(session.timing.secondsAt(note.startBeat)), error)
    }

    fun clear() {
        samples.clear()
        source = null
        read = 0
        strayRead = 0
        pendingStrays.clear()
        touchedMisses.clear()
    }

    /** The report for [chart] as it is now, or null with fewer than [MIN_TAPS] taps on its notes. */
    fun analyse(chart: BeatstarChart, timing: SongTiming): TimingReport? {
        // Taps on notes still where they were when tapped.
        val beats = HashMap<Pair<Int, Long>, Double>()
        for (n in chart.notes) beats[n.lane to keyOf(timing.secondsAt(n.startBeat))] = n.startBeat
        val taps = samples.mapNotNull { s -> beats[s.lane to s.key]?.let { Tap(it, s.lane, s.error) } }
        return analyseTaps(taps)
    }

    /** One tap: the [beat] and [lane] of its note, and how late it was in seconds. */
    data class Tap(val beat: Double, val lane: Int, val error: Double)

    companion object {
        /** Fewer taps than this over the song say nothing yet. */
        const val MIN_TAPS = 8

        /** A passage is judged a bar (four beats) at a time. */
        const val WINDOW_BEATS = 4.0

        /** Taps a bar needs to be judged on its own. */
        const val MIN_WINDOW_TAPS = 3

        /** Taps (over several runs) a single note needs to be judged on its own. */
        const val MIN_NOTE_TAPS = 3

        /**
         * How many times what chance explains a bar's offset must be to need attention (one more
         * for the worst). About one bar in 400 of a well-timed chart passes 3 by chance.
         */
        const val BAR_CONFIDENCE = 3.0

        /** As [BAR_CONFIDENCE], for a single note: stricter, as a chart has many more notes than bars. */
        const val NOTE_CONFIDENCE = 4.0

        /** Offsets from this much need attention: players feel a note this far off. */
        const val ATTENTION_SECONDS = 0.020

        /** Offsets from this much are the worst: they turn Perfect+ hits into Perfects. */
        const val WORST_SECONDS = 0.040

        /** The scatter is never taken as less than this, so a few lucky taps do not flag everything. */
        const val MIN_SPREAD_SECONDS = 0.010

        /** Taps are matched to notes by song time to this precision (0.1 ms). */
        private fun keyOf(seconds: Double): Long = (seconds * 10_000).roundToLong()

        /** The analysis itself, on taps already matched to notes (see [TapTimings]). */
        fun analyseTaps(taps: List<Tap>): TimingReport? {
            if (taps.size < MIN_TAPS) return null
            val overall = median(taps.map { it.error })
            val residuals = taps.map { it.error - overall }
            // The median absolute deviation, scaled to a standard deviation; robust to a few bad taps.
            val spread = maxOf(1.4826 * median(residuals.map { abs(it) }), MIN_SPREAD_SECONDS)

            val windows = taps.groupBy { floor(it.beat / WINDOW_BEATS).toInt() }.toSortedMap()
            val judged = windows.mapNotNull { (index, inWindow) ->
                val start = index * WINDOW_BEATS
                val bar = judge(inWindow.map { it.error - overall }, spread, MIN_WINDOW_TAPS, BAR_CONFIDENCE)
                    ?.let { Candidate(it.first, it.second, inWindow.size, start) }
                // A single note can stand out over several runs even when its bar looks fine.
                val notes = inWindow.groupBy { it.beat to it.lane }.mapNotNull { (key, onNote) ->
                    judge(onNote.map { it.error - overall }, spread, MIN_NOTE_TAPS, NOTE_CONFIDENCE)
                        ?.takeIf { it.first != TimingLevel.Ok }
                        ?.let { Candidate(it.first, it.second, onNote.size, key.first) }
                }
                val worst = (listOfNotNull(bar) + notes)
                    .maxWithOrNull(compareBy<Candidate> { it.level }.thenBy { abs(it.offset) }) ?: return@mapNotNull null
                index to TimingPassage(start, start + WINDOW_BEATS, worst.level, worst.offset, inWindow.size, worst.focusBeat)
            }
            return TimingReport(join(judged), overall, spread, taps.size)
        }

        private class Candidate(val level: TimingLevel, val offset: Double, val taps: Int, val focusBeat: Double)

        /**
         * The level and median offset of a group of offsets, or null with fewer than [minTaps].
         * The offset must be [confidence] times what chance explains to need attention, one more
         * for the worst.
         */
        private fun judge(offsets: List<Double>, spread: Double, minTaps: Int, confidence: Double): Pair<TimingLevel, Double>? {
            if (offsets.size < minTaps) return null
            val m = median(offsets)
            // The median of n taps scatters about 1.25 spread / sqrt(n) by chance alone.
            val chance = 1.25 * spread / sqrt(offsets.size.toDouble())
            val level = when {
                abs(m) >= WORST_SECONDS && abs(m) >= (confidence + 1) * chance -> TimingLevel.Worst
                abs(m) >= ATTENTION_SECONDS && abs(m) >= confidence * chance -> TimingLevel.Attention
                else -> TimingLevel.Ok
            }
            return level to m
        }

        /**
         * Joins neighbouring bars into passages: OK bars with each other, flagged bars with the
         * same level and direction (late or early).
         */
        private fun join(bars: List<Pair<Int, TimingPassage>>): List<TimingPassage> {
            val out = ArrayList<TimingPassage>()
            var lastIndex = Int.MIN_VALUE
            for ((index, p) in bars) {
                val prev = out.lastOrNull()
                val joins = prev != null && index == lastIndex + 1 && prev.level == p.level &&
                    (p.level == TimingLevel.Ok || sign(prev.offset) == sign(p.offset))
                if (joins) {
                    val taps = prev!!.taps + p.taps
                    out[out.size - 1] = prev.copy(
                        endBeat = p.endBeat,
                        offset = (prev.offset * prev.taps + p.offset * p.taps) / taps,
                        taps = taps,
                        focusBeat = if (abs(p.offset) > abs(prev.offset)) p.focusBeat else prev.focusBeat,
                    )
                } else {
                    out += p
                }
                lastIndex = index
            }
            return out
        }

        private fun median(values: List<Double>): Double {
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
        }
    }
}
