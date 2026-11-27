package app.beatcomposer.core.compose

import app.beatcomposer.core.model.BeatstarChart
import app.beatcomposer.core.model.Difficulty
import app.beatcomposer.core.model.Note
import app.beatcomposer.core.model.TimedMultiplier
import kotlin.math.abs
import kotlin.math.ceil

/**
 * A chart being composed: the notes can change, with undo and redo. Everything else
 * (sections, speeds, perfect sizes, effects, ids) comes from [base].
 *
 * When [base] has no sections (a new chart), [toChart] splits the song into
 * [STAGE_COUNT] equal stages and uses [difficulty]'s default speeds and perfect sizes.
 */
class ChartDraft(
    val base: BeatstarChart,
    var difficulty: Difficulty = Difficulty.Normal,
) {
    var notes: List<Note> = base.notes.sortedBy { it.startBeat }
        private set

    private val undoStack = ArrayDeque<List<Note>>()
    private val redoStack = ArrayDeque<List<Note>>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** True when the notes differ from the last [markSaved] (or from [base]). */
    var isDirty: Boolean = false
        private set

    private fun change(newNotes: List<Note>) {
        undoStack.addLast(notes)
        if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        notes = newNotes.sortedWith(compareBy({ it.startBeat }, { it.lane }))
        isDirty = true
    }

    /**
     * Adds a note. A note already starting on the same beat and lane is replaced, and so is
     * a note whose span the new note's start falls in (in the same lane), so the lane never
     * holds two overlapping notes.
     */
    fun add(note: Note) {
        val kept = notes.filterNot { it.lane == note.lane && overlaps(it, note) }
        change(kept + note)
    }

    fun remove(note: Note) {
        if (note !in notes) return
        change(notes - note)
    }

    fun clear() {
        if (notes.isNotEmpty()) change(emptyList())
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(notes)
        notes = previous
        isDirty = true
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(notes)
        notes = next
        isDirty = true
    }

    fun markSaved() {
        isDirty = false
    }

    /**
     * The chart with the current notes. [songBeats] is the song length in beats (from the
     * audio), used to place default stages for a new chart; the last note is used otherwise.
     */
    fun toChart(songBeats: Double? = null): BeatstarChart {
        if (base.sections.isNotEmpty()) return base.copy(notes = notes)
        val lastNote = notes.maxOfOrNull { it.endBeat } ?: 0.0
        val length = maxOf(lastNote, songBeats ?: 0.0)
        if (length <= 0.0) return base.copy(notes = notes)
        val sections = defaultSections(length)
        fun timeline(values: List<Double>) = sections.indices.map { i ->
            TimedMultiplier(if (i == 0) null else sections[i - 1], values[i.coerceAtMost(values.lastIndex)])
        }
        return base.copy(
            notes = notes,
            sections = sections,
            speeds = base.speeds.ifEmpty { timeline(difficulty.defaultSpeeds) },
            perfectSizes = base.perfectSizes.ifEmpty { timeline(difficulty.defaultPerfectSizes) },
        )
    }

    companion object {
        const val STAGE_COUNT = 5
        private const val MAX_UNDO = 200
        private const val SAME_BEAT = 1e-6

        /** An empty chart with the custom-chart ids, ready to compose. */
        fun empty(): BeatstarChart = BeatstarChart(
            id = BeatstarChart.CUSTOM_ID,
            interactionsId = BeatstarChart.CUSTOM_INTERACTIONS_ID,
            notes = emptyList(),
            sections = emptyList(),
            perfectSizes = emptyList(),
            speeds = emptyList(),
            effects = emptyList(),
        )

        /**
         * [STAGE_COUNT] stage ends spread over [lengthBeats], each on a whole bar of 4 beats.
         * The last one is at or after the end of the song.
         */
        fun defaultSections(lengthBeats: Double): List<Double> {
            val bars = ceil(lengthBeats / 4.0).toInt().coerceAtLeast(STAGE_COUNT)
            return (1..STAGE_COUNT).map { i -> ceil(bars * i / STAGE_COUNT.toDouble()) * 4.0 }
        }

        private fun overlaps(existing: Note, new: Note): Boolean {
            if (abs(existing.startBeat - new.startBeat) < SAME_BEAT) return true
            val (first, second) = if (existing.startBeat < new.startBeat) existing to new else new to existing
            // Only a hold or rail spans time; the later note must start inside it.
            return first.endBeat > first.startBeat && second.startBeat <= first.endBeat + SAME_BEAT
        }
    }
}
