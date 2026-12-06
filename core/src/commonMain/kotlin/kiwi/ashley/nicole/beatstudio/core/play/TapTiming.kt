package kiwi.ashley.nicole.beatstudio.core.play

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlin.math.sqrt

/** How likely notes are to be off the music, judged from the taps on them. */
enum class TimingLevel { Ok, Attention, Worst }

/**
 * Something [TapTimings] judged: a passage or a single note. [offset] is how late its taps were
 * in seconds (negative: early): taps late on a note mean the note is placed too early.
 * [focusBeat] is where to look.
 */
sealed interface TimingFinding {
    val level: TimingLevel
    val offset: Double
    val taps: Int
    val focusBeat: Double
}

/**
 * A stretch of the chart, from [startBeat] to [endBeat], and how its taps landed, after taking
 * out the player's offset over the whole song ([TimingReport.overall]).
 */
data class TimingPassage(
    val startBeat: Double,
    val endBeat: Double,
    override val level: TimingLevel,
    override val offset: Double,
    override val taps: Int,
) : TimingFinding {
    override val focusBeat: Double get() = startBeat
}

/**
 * A single note at [beat] in [lane] whose taps stand out from the notes around it: [offset] is
 * against them, so a note alone off the music shows even in a passage that is fine.
 */
data class TimingNote(
    val beat: Double,
    val lane: Int,
    override val level: TimingLevel,
    override val offset: Double,
    override val taps: Int,
) : TimingFinding {
    override val focusBeat: Double get() = beat
}

/**
 * The taps' timing over the chart. [overall] is the median lateness of every tap in seconds:
 * the same for the whole song, so it is the player or the delay settings, not the chart.
 * [spread] is how much single taps vary around it (the player's own accuracy).
 */
data class TimingReport(
    val passages: List<TimingPassage>,
    /** The notes that stand out (never OK ones). */
    val notes: List<TimingNote>,
    val overall: Double,
    val spread: Double,
    val taps: Int,
) {
    /** Passages at [level]. */
    fun count(level: TimingLevel): Int = passages.count { it.level == level }

    /** Single notes at [level]. */
    fun noteCount(level: TimingLevel): Int = notes.count { it.level == level }

    /**
     * What is at [beat]: a note that stands out within [NOTE_REACH] beats (the closest), else the
     * passage around it, else null.
     */
    fun at(beat: Double): TimingFinding? =
        notes.filter { abs(it.beat - beat) <= NOTE_REACH }.minByOrNull { abs(it.beat - beat) }
            ?: passages.firstOrNull { beat >= it.startBeat && beat < it.endBeat }

    /** The passages and notes that need a look, in song order. */
    val flagged: List<TimingFinding>
        get() = (passages.filter { it.level != TimingLevel.Ok } + notes).sortedBy { it.focusBeat }

    private companion object {
        /** How close to a note [at] must be to name it rather than its passage, in beats. */
        const val NOTE_REACH = 0.25
    }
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
 * 3. groups taps by bar ([WINDOW_BEATS]) and flags a bar when its median is both large
 *    ([ATTENTION_SECONDS], [WORST_SECONDS]) and well above what the scatter explains for that
 *    many taps ([BAR_CONFIDENCE]);
 * 4. joins neighbouring bars with the same result into passages;
 * 5. judges each note against the notes around it in its passage ([CONTEXT_BEATS]), the same
 *    way but stricter ([NOTE_CONFIDENCE], [NOTE_ATTENTION_SECONDS]): one misplaced note stands
 *    out from its neighbours even when its passage is fine, and a note in a passage that is off
 *    as a whole only when it is off from the rest of it. One tap can only make a note need
 *    attention ([MIN_WORST_NOTE_TAPS]): a single slip looks the same, so play it again.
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

        /** Taps a single note needs to be the worst: one tap can only make it need attention. */
        const val MIN_WORST_NOTE_TAPS = 2

        /** Taps on the notes around a note needed to judge it against them (else against the whole song). */
        const val MIN_CONTEXT_TAPS = 3

        /** A note is judged against the notes up to this many beats either side (two bars). */
        const val CONTEXT_BEATS = 8.0

        /**
         * A single note needs attention from this far off its neighbours: less is too close to a
         * player's slip to tell apart from one tap. A misplaced note is usually a grid step off.
         */
        const val NOTE_ATTENTION_SECONDS = 0.030

        /** A single note is the worst from this far off its neighbours. */
        const val NOTE_WORST_SECONDS = 0.050

        /**
         * How many times what chance explains a bar's offset must be to need attention (one more
         * for the worst). About one bar in 80 of a well-timed chart passes 2.5 by chance.
         */
        const val BAR_CONFIDENCE = 2.5

        /**
         * As [BAR_CONFIDENCE], for a single note: stricter, as a chart has many more notes than
         * bars. With one tap and a typical 25 ms scatter, a note needs attention from 75 ms off.
         */
        const val NOTE_CONFIDENCE = 3.0

        /** Offsets from this much need attention: players feel a note this far off. */
        const val ATTENTION_SECONDS = 0.015

        /** Offsets from this much are the worst: they turn Perfect+ hits into Perfects. */
        const val WORST_SECONDS = 0.030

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

            val windows = taps.groupBy { floor(it.beat / WINDOW_BEATS).toInt() }.entries.sortedBy { it.key }
            val bars = windows.mapNotNull { (index, inWindow) ->
                val start = index * WINDOW_BEATS
                val (level, offset) = judge(inWindow.map { it.error - overall }, spread, MIN_WINDOW_TAPS, BAR_CONFIDENCE)
                    ?: return@mapNotNull null
                index to TimingPassage(start, start + WINDOW_BEATS, level, offset, inWindow.size)
            }
            val passages = join(bars)
            return TimingReport(passages, judgeNotes(taps, passages, overall, spread), overall, spread, taps.size)
        }

        /**
         * Each note against the taps on the notes around it, within its own passage (so the edge
         * of a passage that is off as a whole does not make its neighbours stand out); the ones
         * that stand out, in song order.
         */
        private fun judgeNotes(taps: List<Tap>, passages: List<TimingPassage>, overall: Double, spread: Double): List<TimingNote> {
            val sorted = taps.sortedBy { it.beat }
            val beats = DoubleArray(sorted.size) { sorted[it].beat }
            return sorted.groupBy { it.beat to it.lane }.mapNotNull { (key, onNote) ->
                val (beat, lane) = key
                val passage = passages.firstOrNull { beat >= it.startBeat && beat < it.endBeat }
                val lo = maxOf(beat - CONTEXT_BEATS, passage?.startBeat ?: Double.NEGATIVE_INFINITY)
                val hi = minOf(beat + CONTEXT_BEATS, passage?.endBeat ?: Double.POSITIVE_INFINITY)
                val around = (lowerBound(beats, lo) until lowerBound(beats, hi)).map { sorted[it] }
                    .filter { it.beat != beat || it.lane != lane }
                val context = if (around.size >= MIN_CONTEXT_TAPS) median(around.map { it.error }) else overall
                val (level, offset) = judge(
                    onNote.map { it.error - context }, spread, 1, NOTE_CONFIDENCE, NOTE_ATTENTION_SECONDS, NOTE_WORST_SECONDS,
                ) ?: return@mapNotNull null
                val capped = if (level == TimingLevel.Worst && onNote.size < MIN_WORST_NOTE_TAPS) TimingLevel.Attention else level
                if (capped == TimingLevel.Ok) null else TimingNote(beat, lane, capped, offset, onNote.size)
            }.sortedBy { it.beat }
        }

        /** The first index of [sorted] at or after [value]. */
        private fun lowerBound(sorted: DoubleArray, value: Double): Int {
            var lo = 0
            var hi = sorted.size
            while (lo < hi) {
                val mid = (lo + hi) / 2
                if (sorted[mid] < value) lo = mid + 1 else hi = mid
            }
            return lo
        }

        /**
         * The level and median offset of a group of offsets, or null with fewer than [minTaps].
         * The offset must be [confidence] times what chance explains to need attention, one more
         * for the worst.
         */
        private fun judge(
            offsets: List<Double>,
            spread: Double,
            minTaps: Int,
            confidence: Double,
            attention: Double = ATTENTION_SECONDS,
            worst: Double = WORST_SECONDS,
        ): Pair<TimingLevel, Double>? {
            if (offsets.size < minTaps) return null
            val m = median(offsets)
            // The median of n taps scatters about 1.25 spread / sqrt(n) by chance alone (from 3
            // taps; the median of one or two is their mean, spread / sqrt(n)).
            val n = offsets.size
            val chance = (if (n >= 3) 1.25 else 1.0) * spread / sqrt(n.toDouble())
            val level = when {
                abs(m) >= worst && abs(m) >= (confidence + 1) * chance -> TimingLevel.Worst
                abs(m) >= attention && abs(m) >= confidence * chance -> TimingLevel.Attention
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
