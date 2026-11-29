package kiwi.ashley.nicole.beatstudio.core.moonscraper

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kotlin.math.abs

/** Why a note may not come back the same from a `.chart` file. */
enum class MoonscraperProblem {
    /**
     * The note starts on the lane a hold or rail started in, while that hold or rail is still going.
     * In a `.chart` the hold or rail is a sustain on that fret, and Moonscraper shortens a sustain
     * when another note is placed on its fret.
     */
    InStartLaneOfSustain,

    /** Writing the chart as a `.chart` and reading it back does not give this note back. */
    LostInRoundTrip,
}

data class MoonscraperIssue(val note: Note, val problem: MoonscraperProblem, val message: String) {
    val beat: Double get() = note.startBeat
}

/**
 * Finds the notes that a Moonscraper `.chart` export would not keep: notes that Moonscraper itself
 * would cut a sustain for, and notes that do not survive [MoonscraperWriter] then
 * [MoonscraperConverter] (with [RailMode.StartLane], as the writer uses).
 */
object MoonscraperCompatibility {
    /** One tick at the default resolution, plus float noise. */
    private const val BEAT_TOLERANCE = 1.0 / MoonscraperChart.DEFAULT_RESOLUTION + 1e-6

    fun check(chart: BeatstarChart, bpm: Double, tempoChanges: List<TempoChange> = emptyList()): List<MoonscraperIssue> {
        val issues = LinkedHashMap<Note, MoonscraperIssue>()
        val notes = chart.notes.sortedWith(compareBy({ it.startBeat }, { it.lane }))

        // A note on the fret of a sustain that is still going.
        for ((i, long) in notes.withIndex()) {
            if (long is Note.Tap) continue
            for (j in i + 1 until notes.size) {
                val other = notes[j]
                if (other.startBeat > long.endBeat + BEAT_TOLERANCE) break
                if (other.startBeat <= long.startBeat + BEAT_TOLERANCE || other.lane != long.lane) continue
                val what = if (long is Note.Rail) "rail" else "hold"
                issues.getOrPut(other) {
                    MoonscraperIssue(
                        other, MoonscraperProblem.InStartLaneOfSustain,
                        "This note is on the lane where a $what started, while the $what is still going; Moonscraper would shorten the $what",
                    )
                }
            }
        }

        // Notes the .chart conventions cannot bring back.
        val text = MoonscraperWriter.write(chart, bpm, tempoChanges = tempoChanges)
        val back = MoonscraperConverter.convert(
            text,
            ConversionOptions(railMode = RailMode.StartLane, defaultsFor = null, keepTempoChanges = tempoChanges.isNotEmpty()),
        ).chart.notes.toMutableList()
        for (note in notes) {
            val match = back.indexOfFirst { sameNote(it, note) }
            if (match >= 0) {
                back.removeAt(match)
            } else {
                issues.getOrPut(note) {
                    MoonscraperIssue(note, MoonscraperProblem.LostInRoundTrip, "This note would change when the .chart file is opened again")
                }
            }
        }
        return issues.values.sortedWith(compareBy({ it.beat }, { it.note.lane }))
    }

    private fun near(a: Double, b: Double) = abs(a - b) <= BEAT_TOLERANCE

    private fun sameNote(a: Note, b: Note): Boolean {
        if (a.lane != b.lane || a.swipe != b.swipe || a.size != b.size) return false
        return when (a) {
            is Note.Tap -> b is Note.Tap && near(a.beat, b.beat)
            is Note.Hold -> b is Note.Hold && near(a.start.beat, b.start.beat) && near(a.end.beat, b.end.beat)
            is Note.Rail -> b is Note.Rail && a.points.size == b.points.size &&
                a.points.zip(b.points).all { (p, q) -> p.lane == q.lane && near(p.beat, q.beat) }
        }
    }
}
