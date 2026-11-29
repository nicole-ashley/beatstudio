package kiwi.ashley.nicole.beatstudio.core.compose

import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kotlin.math.abs
import kotlin.math.ceil

/**
 * A chart being composed, with undo and redo. The notes and the timelines (stages, speeds,
 * perfect sizes, effects) can change; the ids come from [base].
 *
 * When [base] has no sections (a new chart), [toChart] splits the song into
 * [STAGE_COUNT] equal stages and uses [difficulty]'s default speeds and perfect sizes, until
 * [materializeTimelines] makes them part of the draft (before editing them).
 */
class ChartDraft(
    base: BeatstarChart,
    difficulty: Difficulty = Difficulty.Normal,
) {
    /** The song's difficulty: its default tables fill a new chart and new speed or perfect markers. */
    var difficulty: Difficulty = difficulty
        private set

    /**
     * Changes the difficulty. When the chart's speeds and perfect sizes are the old difficulty's
     * default tables, they become the new one's, in one undo step. Returns true if they changed.
     */
    fun changeDifficulty(d: Difficulty): Boolean {
        if (d == difficulty) return false
        val old = difficulty
        difficulty = d
        val chart = base
        if (chart.sections.isEmpty() || SongExport.defaultTimelinesOf(chart) != old) return false
        val next = SongExport.withDefaultTimelines(chart, d)
        setTimelines(speeds = next.speeds, perfectSizes = next.perfectSizes)
        return true
    }

    /** The chart without its notes: ids and timelines. */
    var base: BeatstarChart = base.copy(notes = emptyList())
        private set

    var notes: List<Note> = sortNotes(base.notes)
        private set

    private class Snapshot(val notes: List<Note>, val base: BeatstarChart)

    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** True when the chart differs from the last [markSaved] (or from the start). */
    var isDirty: Boolean = false
        private set

    private fun snapshot() = Snapshot(notes, base)

    private fun restore(s: Snapshot) {
        notes = s.notes
        base = s.base
    }

    private fun change(newNotes: List<Note> = notes, newBase: BeatstarChart = base) {
        undoStack.addLast(snapshot())
        if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        notes = sortNotes(newNotes)
        base = newBase
        isDirty = true
    }

    /**
     * Adds a note. A note already starting on the same beat and lane is replaced, and so is
     * a hold or rail that covers the new note's lane where it starts (or a note that starts
     * where the new hold or rail covers its lane), so the lane never holds two overlapping notes.
     * A rail only covers the lane it is in at that moment, not the lane it started in.
     */
    fun add(note: Note) {
        val kept = notes.filterNot { overlaps(it, note) }
        change(kept + note)
    }

    /** Adds several notes in one undo step; each one replaces notes it overlaps, like [add]. */
    fun addAll(added: List<Note>) = replaceAll(emptyList(), added)

    /**
     * Replaces [old] with [new] in one undo step (a move or a change of the note). Like [add],
     * other notes that [new] overlaps in its lane are removed.
     */
    fun replace(old: Note, new: Note) {
        if (old == new || old !in notes) return
        replaceAll(listOf(old), listOf(new))
    }

    /**
     * Replaces the notes [old] with [new] in one undo step (a group move, a mirror, a paste).
     * Other notes that a new note overlaps in its lane are removed.
     */
    fun replaceAll(old: List<Note>, new: List<Note>) {
        if (old == new && new.isNotEmpty()) return
        val oldSet = old.toSet()
        val kept = notes.filterNot { it in oldSet }
            .filterNot { existing -> new.any { n -> overlaps(existing, n) } }
        change(kept + new)
    }

    fun remove(note: Note) {
        if (note !in notes) return
        change(notes - note)
    }

    fun removeAll(removed: Collection<Note>) {
        val set = removed.toSet()
        if (notes.none { it in set }) return
        change(notes.filterNot { it in set })
    }

    fun clear() {
        if (notes.isNotEmpty()) change(emptyList())
    }

    /** Replaces the stages and timelines in one undo step. Lists are kept sorted by beat. */
    fun setTimelines(
        sections: List<Double> = base.sections,
        speeds: List<TimedMultiplier> = base.speeds,
        perfectSizes: List<TimedMultiplier> = base.perfectSizes,
        effects: List<EffectEvent> = base.effects,
    ) {
        val newBase = base.copy(
            sections = sections.sorted(),
            speeds = speeds.sortedBy { it.beat ?: Double.NEGATIVE_INFINITY },
            perfectSizes = perfectSizes.sortedBy { it.beat ?: Double.NEGATIVE_INFINITY },
            effects = effects.sortedBy { it.beat },
        )
        if (newBase != base) change(newBase = newBase)
    }

    /**
     * Makes the default stages and timelines of a new chart (see [toChart]) part of the draft,
     * without an undo step, so they can be edited. Does nothing if the draft has stages.
     */
    fun materializeTimelines(songBeats: Double?) {
        if (base.sections.isNotEmpty()) return
        val chart = toChart(songBeats)
        if (chart.sections.isEmpty()) return
        val newBase = base.copy(sections = chart.sections, speeds = chart.speeds, perfectSizes = chart.perfectSizes)
        base = newBase
        // Earlier states had no stages either; give them the same defaults so undo keeps them.
        fun fill(s: Snapshot) = if (s.base.sections.isEmpty()) {
            Snapshot(s.notes, s.base.copy(sections = newBase.sections, speeds = newBase.speeds, perfectSizes = newBase.perfectSizes))
        } else s
        val undo = undoStack.map(::fill)
        undoStack.clear(); undoStack.addAll(undo)
        val redo = redoStack.map(::fill)
        redoStack.clear(); redoStack.addAll(redo)
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(snapshot())
        restore(previous)
        isDirty = true
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(snapshot())
        restore(next)
        isDirty = true
    }

    /**
     * Moves every beat through [map]: notes, stages, speed and perfect-size changes, and
     * effects, also in the undo history. Used when the tempo changes, so that notes keep their
     * song time (they were placed against the music), not their beat number.
     */
    fun remapBeats(map: (Double) -> Double) {
        fun snap(s: Snapshot) = Snapshot(s.notes.map { it.mapBeats(map) }, s.base.mapBeats(map))
        restore(snap(snapshot()))
        val undo = undoStack.map(::snap)
        undoStack.clear(); undoStack.addAll(undo)
        val redo = redoStack.map(::snap)
        redoStack.clear(); redoStack.addAll(redo)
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

        private fun sortNotes(l: List<Note>) = l.sortedWith(compareBy({ it.startBeat }, { it.lane }))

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

        /**
         * True when the two notes start on the same beat and lane, or when the later one starts
         * inside the earlier hold or rail, in the lane that hold or rail is in at that beat.
         */
        private fun overlaps(existing: Note, new: Note): Boolean {
            if (abs(existing.startBeat - new.startBeat) < SAME_BEAT) return existing.lane == new.lane
            val (first, second) = if (existing.startBeat < new.startBeat) existing to new else new to existing
            // Only a hold or rail spans time; the later note must start inside it.
            if (first.endBeat <= first.startBeat || second.startBeat > first.endBeat + SAME_BEAT) return false
            val covered = if (first is Note.Rail) first.laneAt(second.startBeat) else first.lane.toDouble()
            return abs(covered - second.lane) < 0.5
        }
    }
}
