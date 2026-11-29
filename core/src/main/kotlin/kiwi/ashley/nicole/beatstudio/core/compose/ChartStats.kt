package kiwi.ashley.nicole.beatstudio.core.compose

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kotlin.math.abs

/** How many notes of each kind a part of the chart has. Swipes are taps with a swipe; holds and rails count once. */
data class NoteCounts(
    val taps: Int = 0,
    val swipes: Int = 0,
    val holds: Int = 0,
    val rails: Int = 0,
) {
    val total: Int get() = taps + swipes + holds + rails

    operator fun plus(other: NoteCounts) =
        NoteCounts(taps + other.taps, swipes + other.swipes, holds + other.holds, rails + other.rails)

    companion object {
        fun of(notes: List<Note>): NoteCounts = NoteCounts(
            taps = notes.count { it is Note.Tap && it.swipe == null },
            swipes = notes.count { it is Note.Tap && it.swipe != null },
            holds = notes.count { it is Note.Hold },
            rails = notes.count { it is Note.Rail },
        )
    }
}

/**
 * One stage of the chart: from the previous stage end (or beat 0) to [endBeat].
 *
 * @param notesPerSecond the stage's notes divided by its length.
 * @param peakNotesPerSecond the most notes per second over [ChartStats.windowSeconds] that start in this stage.
 */
data class StageStats(
    val index: Int,
    val startBeat: Double,
    val endBeat: Double,
    val startSeconds: Double,
    val endSeconds: Double,
    val counts: NoteCounts,
    val notesPerSecond: Double,
    val peakNotesPerSecond: Double,
) {
    val lengthSeconds: Double get() = endSeconds - startSeconds
}

/**
 * Numbers about a chart: notes per stage, note kinds and how dense it gets. Notes count where
 * they start; a note on a stage end belongs to the stage it ends.
 *
 * Density is notes per second over a moving window of [windowSeconds] (the same measure as
 * [ChartCheck]'s "too dense" check, so the two agree).
 */
class ChartStats private constructor(
    val stages: List<StageStats>,
    /** Notes after the last stage end (the game never plays them). */
    val afterLastStage: NoteCounts,
    val counts: NoteCounts,
    /** Times two or more notes start together (each such moment counts once). */
    val chords: Int,
    /** Song time of the first note start, or null without notes. */
    val firstNoteSeconds: Double?,
    /** Song time of the last note end, or null without notes. */
    val lastNoteSeconds: Double?,
    /** Highest density in the chart, and the song time where that window starts. */
    val peakNotesPerSecond: Double,
    val peakSeconds: Double?,
    val windowSeconds: Double,
    /** Every note start in song seconds, sorted. */
    private val starts: DoubleArray,
) {
    /** Notes divided by the time from the first note to the last, or 0 below two notes. */
    val notesPerSecond: Double
        get() {
            val first = firstNoteSeconds ?: return 0.0
            val last = lastNoteSeconds ?: return 0.0
            return if (last - first <= 0.0) 0.0 else counts.total / (last - first)
        }

    /** Notes per second over a window of [window] seconds centred on song time [seconds]. */
    fun densityAt(seconds: Double, window: Double = windowSeconds): Double {
        if (window <= 0.0) return 0.0
        return countBetween(seconds - window / 2, seconds + window / 2) / window
    }

    /**
     * The density curve from [fromSeconds] to [toSeconds] in [points] samples, each the density
     * at the middle of its slice. For drawing the chart's density along the song.
     */
    fun densityCurve(fromSeconds: Double, toSeconds: Double, points: Int, window: Double = windowSeconds): DoubleArray {
        if (points <= 0 || toSeconds <= fromSeconds) return DoubleArray(0)
        val step = (toSeconds - fromSeconds) / points
        return DoubleArray(points) { densityAt(fromSeconds + (it + 0.5) * step, window) }
    }

    /** Note starts at or after [from] and before [to]. */
    private fun countBetween(from: Double, to: Double): Int = lowerBound(to) - lowerBound(from)

    /** Index of the first start at or after [t]. */
    private fun lowerBound(t: Double): Int {
        var lo = 0
        var hi = starts.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (starts[mid] < t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        private const val SAME = 1e-6
        const val DEFAULT_WINDOW_SECONDS = 4.0

        fun of(chart: BeatstarChart, timing: SongTiming, windowSeconds: Double = DEFAULT_WINDOW_SECONDS): ChartStats {
            require(windowSeconds > 0) { "The density window must be positive" }
            val notes = chart.notes.sortedWith(compareBy({ it.startBeat }, { it.lane }))
            val starts = DoubleArray(notes.size) { timing.secondsAt(notes[it].startBeat) }

            // Peak density: each window starts on a note, as in ChartCheck.
            val peakFrom = DoubleArray(notes.size)
            var j = 0
            for (i in notes.indices) {
                while (j < notes.size && starts[j] < starts[i] + windowSeconds) j++
                peakFrom[i] = (j - i) / windowSeconds
            }
            val peakIndex = peakFrom.indices.maxByOrNull { peakFrom[it] }

            // Stages. Without stage ends, the whole chart is one stage.
            val ends = chart.sections.sorted().ifEmpty { listOf(chart.lastBeat) }
            val stageOf = IntArray(notes.size) { i ->
                val beat = notes[i].startBeat
                ends.indexOfFirst { beat <= it + SAME }
            }
            val stages = ends.mapIndexed { s, end ->
                val start = if (s == 0) 0.0 else ends[s - 1]
                val inStage = notes.indices.filter { stageOf[it] == s }
                val startSec = timing.secondsAt(start)
                val endSec = timing.secondsAt(end)
                val counts = NoteCounts.of(inStage.map { notes[it] })
                StageStats(
                    index = s,
                    startBeat = start,
                    endBeat = end,
                    startSeconds = startSec,
                    endSeconds = endSec,
                    counts = counts,
                    notesPerSecond = if (endSec - startSec > 0.0) counts.total / (endSec - startSec) else 0.0,
                    peakNotesPerSecond = inStage.maxOfOrNull { peakFrom[it] } ?: 0.0,
                )
            }
            val after = NoteCounts.of(notes.indices.filter { stageOf[it] < 0 }.map { notes[it] })

            // Chords: moments where two or more notes start together.
            var chords = 0
            var k = 0
            while (k < notes.size) {
                var end = k + 1
                while (end < notes.size && abs(notes[end].startBeat - notes[k].startBeat) < SAME) end++
                if (end - k >= 2) chords++
                k = end
            }

            return ChartStats(
                stages = stages,
                afterLastStage = after,
                counts = NoteCounts.of(notes),
                chords = chords,
                firstNoteSeconds = starts.firstOrNull(),
                lastNoteSeconds = notes.maxOfOrNull { timing.secondsAt(it.endBeat) },
                peakNotesPerSecond = peakIndex?.let { peakFrom[it] } ?: 0.0,
                peakSeconds = peakIndex?.let { starts[it] },
                windowSeconds = windowSeconds,
                starts = starts,
            )
        }
    }
}
