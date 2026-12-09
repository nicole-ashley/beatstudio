package kiwi.ashley.nicole.beatstudio.core.compose

import kotlin.math.roundToLong
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.fixed
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kotlin.math.abs

/** The kinds of problems [ChartCheck] finds. */
enum class IssueKind {
    /** A note starts inside a hold or rail that covers its lane. */
    Overlap,

    /** Two notes in the same lane follow each other too quickly for the difficulty. */
    TooClose,

    /** A swipe comes right after a hold in the same lane (or a hold's end swipe right before a note). */
    SwipeAfterHold,

    /** More than two notes to play at once (two thumbs). */
    TooManyAtOnce,

    /** More notes per second than the difficulty usually has. */
    TooDense,

    /** A rail or a diagonal swipe in a chart that is not Deluxe. */
    DeluxeOnly,

    /** A note outside the three lanes. */
    OutsideLanes,

    /** A note after the last stage end. */
    AfterLastStage,
}

/**
 * One problem in a chart. [note] is the note to mark (null for a stretch of the song, such as
 * [IssueKind.TooDense]); the problem spans [beat] to [endBeat].
 */
data class ChartIssue(
    val kind: IssueKind,
    val beat: Double,
    val endBeat: Double = beat,
    val note: Note? = null,
    val message: String,
) {
    /** The lane to mark, or null for a stretch of the song. */
    val lane: Int? get() = note?.lane
}

/**
 * How strict the checks are for a difficulty. These are rough values, not numbers from the game:
 * they were set so that official charts of each difficulty (at 100 to 130 BPM) raise almost no
 * issues. Change them here if they flag too much or too little.
 *
 * @param minLaneGapSeconds shortest time from the end of one note to the next in the same lane.
 * @param minSwipeAfterHoldSeconds shortest time from the end of a hold to a swipe in its lane.
 * @param maxNotesPerSecond most notes per second over [densityWindowSeconds].
 */
data class CheckLimits(
    val minLaneGapSeconds: Double,
    val minSwipeAfterHoldSeconds: Double,
    val maxNotesPerSecond: Double,
    val densityWindowSeconds: Double = 4.0,
) {
    companion object {
        fun of(difficulty: Difficulty): CheckLimits = when (difficulty) {
            Difficulty.Normal -> CheckLimits(0.2, 0.3, 4.0)
            Difficulty.Hard -> CheckLimits(0.15, 0.25, 5.5)
            Difficulty.Extreme -> CheckLimits(0.1, 0.2, 7.5)
        }
    }
}

/** Finds problems in a chart that make it unplayable, or much harder than its difficulty. */
object ChartCheck {
    private const val SAME = 1e-6

    /**
     * Every problem in [chart], sorted by beat. Times come from [timing] (beats follow tempo
     * changes); [deluxe] allows rails and diagonal swipes.
     */
    fun check(
        chart: BeatstarChart,
        timing: SongTiming,
        difficulty: Difficulty,
        deluxe: Boolean,
        laneCount: Int = 3,
        limits: CheckLimits = CheckLimits.of(difficulty),
    ): List<ChartIssue> {
        val notes = chart.notes.sortedWith(compareBy({ it.startBeat }, { it.lane }))
        val issues = ArrayList<ChartIssue>()
        fun sec(beat: Double) = timing.secondsAt(beat)
        fun ms(seconds: Double) = (seconds * 1000).roundToLong()

        // Lanes, Deluxe features and the last stage.
        // The stage end the export writes (it adds one on the last note when there is room).
        val lastStage = SongExport.withSongEnd(chart).sections.maxOrNull()
        for (n in notes) {
            val lanes = if (n is Note.Rail) n.points.map { it.lane } else listOf(n.lane)
            if (lanes.any { it !in 1..laneCount }) {
                issues += ChartIssue(IssueKind.OutsideLanes, n.startBeat, n.endBeat, n, "This note is outside the $laneCount lanes")
            }
            if (!deluxe && n is Note.Rail) {
                issues += ChartIssue(IssueKind.DeluxeOnly, n.startBeat, n.endBeat, n, "Rails only work in Deluxe charts")
            }
            if (!deluxe && n.swipe?.isDiagonal == true) {
                issues += ChartIssue(IssueKind.DeluxeOnly, n.endBeat, n.endBeat, n, "Diagonal swipes only work in Deluxe charts")
            }
            if (lastStage != null && n.endBeat > lastStage + SAME) {
                issues += ChartIssue(IssueKind.AfterLastStage, n.startBeat, n.endBeat, n, "This note is after the last stage end")
            }
        }

        // Overlaps: two notes on the same spot, or a note that starts inside a hold or rail covering its lane.
        for ((i, first) in notes.withIndex()) {
            for (j in i + 1 until notes.size) {
                val other = notes[j]
                if (other.startBeat > first.endBeat + SAME) break
                if (abs(other.startBeat - first.startBeat) < SAME) {
                    if (other.lane == first.lane) {
                        issues += ChartIssue(IssueKind.Overlap, other.startBeat, other.startBeat, other, "Two notes on the same spot")
                    }
                    continue
                }
                val at = laneOf(first, other.startBeat) ?: continue
                if (abs(at - other.lane) < 0.5) {
                    issues += ChartIssue(IssueKind.Overlap, other.startBeat, other.startBeat, other, "This note overlaps a hold in its lane")
                }
            }
        }

        // Same lane: notes too close, and swipes right after holds.
        val byLane = notes.groupBy { it.lane }
        for (n in notes) {
            val endLane = endLane(n)
            // The next note in the lane where this one ends.
            val next = (byLane[endLane] ?: continue).firstOrNull { it !== n && it.startBeat > n.endBeat + SAME } ?: continue
            if (next.startBeat <= n.startBeat + SAME) continue
            val gap = sec(next.startBeat) - sec(n.endBeat)
            val isLong = n.endBeat > n.startBeat
            if (isLong && (next.swipe != null || n.swipe != null) && gap < limits.minSwipeAfterHoldSeconds) {
                val what = if (n.swipe != null) "a swipe at the end of a hold" else "a hold"
                issues += ChartIssue(
                    IssueKind.SwipeAfterHold, n.endBeat, next.startBeat, next,
                    "Only ${ms(gap)} ms after $what in this lane (at least ${ms(limits.minSwipeAfterHoldSeconds)} ms)",
                )
            } else if (gap < limits.minLaneGapSeconds) {
                issues += ChartIssue(
                    IssueKind.TooClose, n.endBeat, next.startBeat, next,
                    "Only ${ms(gap)} ms after the last note in this lane (at least ${ms(limits.minLaneGapSeconds)} ms)",
                )
            }
        }

        // More than two notes at once: notes starting together, plus holds still held.
        var k = 0
        while (k < notes.size) {
            val beat = notes[k].startBeat
            var end = k
            while (end < notes.size && abs(notes[end].startBeat - beat) < SAME) end++
            val starting = notes.subList(k, end)
            val held = notes.subList(0, k).count { it.endBeat > beat + SAME }
            if (starting.size + held > 2) {
                issues += ChartIssue(
                    IssueKind.TooManyAtOnce, beat, beat, starting.last(),
                    "${starting.size + held} notes at once: players only have two thumbs",
                )
            }
            k = end
        }

        // Density: notes per second over a moving window, one issue per dense stretch.
        val window = limits.densityWindowSeconds
        val starts = notes.map { sec(it.startBeat) }
        var stretchEnd = Double.NEGATIVE_INFINITY
        var j = 0
        for (i in notes.indices) {
            while (j < notes.size && starts[j] < starts[i] + window) j++
            val rate = (j - i) / window
            if (rate <= limits.maxNotesPerSecond) continue
            val from = notes[i].startBeat
            val to = notes[j - 1].startBeat
            val last = issues.lastOrNull()
            if (starts[i] <= stretchEnd && last != null && last.kind == IssueKind.TooDense) {
                issues[issues.lastIndex] = last.copy(endBeat = maxOf(last.endBeat, to))
            } else {
                issues += ChartIssue(
                    IssueKind.TooDense, from, to, null,
                    "${fixed(rate, 1)} notes per second here; ${difficulty.name} charts usually stay under ${fixed(limits.maxNotesPerSecond, 1)}",
                )
            }
            stretchEnd = starts[j - 1]
        }

        return issues.sortedWith(compareBy({ it.beat }, { it.kind }))
    }

    /** The lane position a hold or rail covers at [beat], or null outside its span (its start excluded). */
    private fun laneOf(note: Note, beat: Double): Double? {
        if (beat <= note.startBeat + SAME || beat > note.endBeat + SAME) return null
        return when (note) {
            is Note.Rail -> note.laneAt(beat)
            else -> note.lane.toDouble()
        }
    }

    private fun endLane(n: Note): Int = if (n is Note.Rail) n.points.last().lane else n.lane
}
