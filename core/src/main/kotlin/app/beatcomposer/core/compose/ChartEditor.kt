package app.beatcomposer.core.compose

import app.beatcomposer.core.model.Note
import app.beatcomposer.core.model.NotePoint
import app.beatcomposer.core.model.NoteSize
import app.beatcomposer.core.model.Swipe
import kotlin.math.abs
import kotlin.math.roundToInt

/** The tools of the manual editor. */
enum class EditTool { Select, Tap, Hold, Rail, Mark, Erase, Suggest }

/**
 * What the editor needs from the screen: where touches land at the current scroll.
 * Positions are track positions (0 = hit line, 1 = top); [laneX] is the lane position
 * (lane n spans n - 0.5 .. n + 0.5).
 */
interface EditView {
    /** The beat (not snapped) at track [position]. */
    fun beatAt(position: Double): Double

    /** The track position of [beat]. */
    fun positionOfBeat(beat: Double): Double

    /** The note under a touch, if any. */
    fun noteAt(laneX: Double, position: Double): Note?

    /** Index of the point in [points] under a touch, if any. */
    fun pointAt(points: List<NotePoint>, laneX: Double, position: Double): Int?
}

/**
 * Manual editing of a [ChartDraft] with one finger: the touch logic behind the editor's tools.
 * Every method that changes the chart returns true, so the caller can redraw.
 *
 * A touch is either a [tap] (the finger lifts without moving), a [longPress], or a drag. A
 * drag that starts on a note that can be selected (or on the selected marker with the mark
 * tool) moves it: [press] returns true, then [drag] and [release]. Any other drag scrolls the
 * track, which the caller handles.
 *
 * Selecting and moving go together: whatever a tool lets you select, it lets you drag (and
 * reshape, for a hold's end or a rail's points), and a tool that cannot move notes keeps
 * nothing selected. So the erase tool clears the selection, and the hold and rail tools clear
 * it once a new note is under way (they need those taps for the new note).
 *
 * - [EditTool.Select]: tap a note to select it, drag it to move it (on the grid and across
 *   lanes). On the selected note, drag the end of a hold to change its length, or a rail point
 *   to move it (touching a point also selects it, see [selectedPoint]). Tap an empty spot to
 *   clear the selection. A long press starts a multi-selection (see [multiSelect]).
 *   To take a whole section of the song (a chorus, say), [selectStage] selects the stage at
 *   the hit line, or [startRange] then [selectRange] select every note between two scroll
 *   positions. [copy] and [paste] then repeat it elsewhere, keeping its place on the grid.
 * - [EditTool.Tap]: tap an empty spot for a tap.
 * - [EditTool.Hold]: tap where the hold starts, then where it ends.
 * - [EditTool.Rail]: tap each point of the rail (tap a point again to remove it), then
 *   [finishRail]. Points in a single lane make a hold.
 * - [EditTool.Mark]: tap a marker line (stage end, speed, perfect size, effect) to select it,
 *   drag the selected one to move it; tap elsewhere to choose a beat for [createMarker].
 * - [EditTool.Erase]: tap a note to delete it.
 * - [EditTool.Suggest]: tap a ghost note of [suggestions] to add it, or add every one in the
 *   stage at the hit line with [acceptSuggestionsInStage].
 *
 * With the tap, hold and rail tools, a new note is selected, so its swipe and size can be set
 * right away, and it can be dragged into place. With the tap and hold tools, touching an
 * existing note selects it and a drag moves it; the rail tool moves only the selected note
 * (its taps on other notes place rail points).
 */
class ChartEditor(
    private val draft: ChartDraft,
    private val laneCount: Int = 3,
) {
    var snap: BeatSnap = BeatSnap.Quarter

    /** Song length in beats, for the default stages of a new chart (see [ChartDraft.materializeTimelines]). */
    var songBeats: Double? = null

    var tool: EditTool = EditTool.Select
        set(value) {
            cancel()
            railPointsList.clear()
            holdStart = null
            pendingMarkerBeat = null
            rangeStart = null
            if (value != EditTool.Mark) selectedMarker = null
            // Notes cannot be moved with these tools, so none stay selected.
            if (value == EditTool.Mark || value == EditTool.Erase || value == EditTool.Suggest) clearSelection()
            if (value != EditTool.Suggest) suggestions = emptyList()
            field = value
        }

    private var selectionList: List<Note> = emptyList()

    /** The selected notes: one, or several in [multiSelect]. */
    val selection: List<Note> get() = selectionList

    /** True while several notes can be selected (started by a long press). */
    var multiSelect: Boolean = false
        private set

    /** The single selected note (not in [multiSelect]). */
    val selected: Note? get() = if (multiSelect) null else selectionList.singleOrNull()

    /** The selected point of the selected rail, if one was touched. */
    var selectedPoint: Int? = null
        private set

    private val railPointsList = ArrayList<NotePoint>()

    /** Points placed so far with the rail tool, sorted by beat. */
    val railPoints: List<NotePoint> get() = railPointsList

    /** With the hold tool: where the next hold starts, after the first tap. */
    var holdStart: NotePoint? = null
        private set

    /** Notes being dragged: draw them, and hide [hidden] while they are set. */
    var previews: List<Note> = emptyList()
        private set

    /** The notes being moved or reshaped, which [previews] replace when the finger lifts. */
    var hidden: Set<Note> = emptySet()
        private set

    /** With the mark tool: the selected marker. */
    var selectedMarker: Marker? = null
        private set

    /** With the mark tool: the beat tapped for a new marker, waiting for [createMarker]. */
    var pendingMarkerBeat: Double? = null
        private set

    /** Where the selected marker is being dragged to. */
    var markerDragBeat: Double? = null
        private set

    /**
     * With the suggest tool: ghost taps (see [NoteSuggest]) to accept. The caller fills them in
     * after choosing the tool and after each change of the chart.
     */
    var suggestions: List<Note.Tap> = emptyList()

    /** With the select tool: where the range started by [startRange] begins, waiting for [selectRange]. */
    var rangeStart: Double? = null
        private set

    /**
     * Where the selected section starts, when it was selected as a section ([selectStage],
     * [selectRange]) rather than note by note. A copy keeps the notes' places relative to it.
     */
    private var selectionAnchor: Double? = null

    private var clipboard: List<Note> = emptyList()

    /** The beat of the clipboard that [paste] puts at the hit line. */
    private var clipboardAnchor: Double = 0.0

    /** True when [paste] has notes to paste. */
    val canPaste: Boolean get() = clipboard.isNotEmpty()

    private sealed interface Gesture
    private class Moving(val originals: List<Note>, val beat: Double, val lane: Int) : Gesture
    private class Reshaping(val original: Note, val point: Int) : Gesture
    private object MovingMarker : Gesture

    private var gesture: Gesture? = null

    private fun lane(laneX: Double) = laneX.roundToInt().coerceIn(1, laneCount)
    private fun beat(view: EditView, position: Double) = maxOf(0.0, snap.snap(view.beatAt(position)))

    fun clearSelection() {
        selectionList = emptyList()
        multiSelect = false
        selectedPoint = null
        selectionAnchor = null
    }

    private fun select(note: Note) {
        if (note != selected) selectedPoint = null
        selectionList = listOf(note)
        multiSelect = false
        selectionAnchor = null
    }

    private fun selectAll(notes: List<Note>) {
        selectionList = notes
        selectedPoint = null
    }

    /** Drops what is no longer in the chart from the selection (after undo, for example). */
    fun sync() {
        val notes = draft.notes.toSet()
        selectionList = selectionList.filter { it in notes }
        if (selectionList.isEmpty()) clearSelection()
        val marker = selectedMarker
        if (marker != null && marker !in draft.toChart(songBeats).markers()) selectedMarker = null
    }

    /**
     * A finger came down. Returns true when the editor takes the drag that may follow;
     * otherwise a drag scrolls.
     */
    fun press(laneX: Double, position: Double, view: EditView): Boolean {
        cancel()
        when (tool) {
            EditTool.Select, EditTool.Tap -> Unit
            // Once a hold or rail is under way, its taps place it instead.
            EditTool.Hold -> if (holdStart != null) return false
            EditTool.Rail -> if (railPointsList.isNotEmpty()) return false
            EditTool.Mark -> {
                draft.materializeTimelines(songBeats)
                val marker = selectedMarker ?: return false
                if (marker.isStart || markerAt(position, view) != marker) return false
                gesture = MovingMarker
                return true
            }
            EditTool.Erase, EditTool.Suggest -> return false
        }
        if (multiSelect) {
            val hit = view.noteAt(laneX, position) ?: return false
            if (hit !in selectionList) return false
            gesture = Moving(selectionList, beat(view, position), lane(laneX))
            return true
        }
        when (val sel = selected) {
            is Note.Hold -> if (view.pointAt(listOf(sel.end), laneX, position) != null) {
                gesture = Reshaping(sel, 1)
                return true
            }
            is Note.Rail -> view.pointAt(sel.points, laneX, position)?.let { i ->
                selectedPoint = i
                gesture = Reshaping(sel, i)
                return true
            }
            else -> Unit
        }
        val hit = view.noteAt(laneX, position) ?: return false
        // The rail tool selects only the rails it makes; a tap on another note is a rail point.
        if (tool == EditTool.Rail && hit != selected) return false
        select(hit)
        gesture = Moving(listOf(hit), beat(view, position), lane(laneX))
        return true
    }

    /** The marker whose line is nearest to [position], within a small distance. */
    private fun markerAt(position: Double, view: EditView): Marker? =
        draft.toChart(songBeats).markers()
            .map { it to abs(view.positionOfBeat(it.beat) - position) }
            .filter { it.second <= MARKER_TOLERANCE }
            .minByOrNull { it.second }?.first

    /** The finger lifted without moving: the tool's action at that spot. */
    fun tap(laneX: Double, position: Double, view: EditView): Boolean {
        cancel()
        val hit = view.noteAt(laneX, position)
        val point = NotePoint(beat(view, position), lane(laneX))
        when (tool) {
            EditTool.Select -> when {
                hit == null -> clearSelection()
                multiSelect -> {
                    selectAll(if (hit in selectionList) selectionList - hit else selectionList + hit)
                    if (selectionList.isEmpty()) clearSelection()
                }
                else -> select(hit)
            }
            EditTool.Tap -> {
                if (hit != null) {
                    select(hit)
                    return false
                }
                return addAndSelect(Note.Tap(point.beat, point.lane))
            }
            EditTool.Hold -> {
                val start = holdStart
                if (start == null) {
                    if (hit != null) {
                        select(hit)
                    } else {
                        // The selection could not be moved while the hold is under way.
                        clearSelection()
                        holdStart = point
                    }
                    return false
                }
                holdStart = null
                val (from, to) = if (point.beat >= start.beat) start.beat to point.beat else point.beat to start.beat
                val end = maxOf(to, from + snap.stepBeats)
                return addAndSelect(Note.Hold(NotePoint(from, start.lane), NotePoint(end, start.lane)))
            }
            EditTool.Rail -> {
                // The selection could not be moved while the rail is under way.
                clearSelection()
                val existing = railPointsList.indexOfFirst { it == point }
                if (existing >= 0) {
                    railPointsList.removeAt(existing)
                } else {
                    // After any points on the same beat, so a step keeps the order it was placed in.
                    val at = railPointsList.indexOfFirst { it.beat > point.beat }
                    if (at < 0) railPointsList.add(point) else railPointsList.add(at, point)
                }
            }
            EditTool.Mark -> {
                // Markers are edited in the draft, so a new chart's default stages become real ones.
                draft.materializeTimelines(songBeats)
                val marker = markerAt(position, view)
                if (marker != null) {
                    selectedMarker = marker
                    pendingMarkerBeat = null
                } else {
                    selectedMarker = null
                    pendingMarkerBeat = point.beat
                }
            }
            EditTool.Erase -> if (hit != null) {
                draft.remove(hit)
                sync()
                return true
            }
            EditTool.Suggest -> {
                val ghost = suggestionAt(laneX, position, view) ?: return false
                draft.add(ghost)
                suggestions = suggestions - ghost
                return true
            }
        }
        return false
    }

    /** The suggestion under a touch: in the touched lane, nearest to it on the track. */
    private fun suggestionAt(laneX: Double, position: Double, view: EditView): Note.Tap? =
        suggestions
            .filter { abs(it.lane - laneX) <= 0.45 }
            .map { it to abs(view.positionOfBeat(it.beat) - position) }
            .filter { it.second <= SUGGESTION_TOLERANCE }
            .minByOrNull { it.second }?.first

    /** Start (included) and end (excluded) beats of the stage at the hit line. */
    fun stageAtHitLine(view: EditView): Pair<Double, Double> {
        val beat = view.beatAt(0.0)
        val ends = draft.toChart(songBeats).sections.sorted()
        val start = ends.lastOrNull { it <= beat } ?: 0.0
        val end = ends.firstOrNull { it > beat } ?: Double.MAX_VALUE
        return start to end
    }

    /** The suggestions in the stage at the hit line. */
    fun suggestionsInStage(view: EditView): List<Note.Tap> {
        val (from, to) = stageAtHitLine(view)
        return suggestions.filter { it.beat >= from && it.beat < to }
    }

    /** Adds every suggestion in the stage at the hit line, in one undo step. */
    fun acceptSuggestionsInStage(view: EditView): Boolean {
        val accepted = suggestionsInStage(view)
        if (accepted.isEmpty()) return false
        draft.addAll(accepted)
        suggestions = suggestions - accepted.toSet()
        return true
    }

    /** Adds every suggestion, in one undo step. */
    fun acceptAllSuggestions(): Boolean {
        val accepted = suggestions
        if (accepted.isEmpty()) return false
        draft.addAll(accepted)
        suggestions = emptyList()
        return true
    }

    /**
     * A long press: with the select tool, starts a multi-selection or adds the touched note to
     * it (or takes it out). Afterwards taps add and remove notes until the selection is cleared.
     */
    fun longPress(laneX: Double, position: Double, view: EditView): Boolean {
        cancel()
        if (tool != EditTool.Select) return false
        val hit = view.noteAt(laneX, position) ?: return false
        val current = selectionList
        multiSelect = true
        selectAll(if (hit in current) current - hit else current + hit)
        if (selectionList.isEmpty()) clearSelection()
        return false
    }

    private fun addAndSelect(note: Note): Boolean {
        draft.add(note)
        select(note)
        return true
    }

    /** The finger moved during a drag that [press] took. */
    fun drag(laneX: Double, position: Double, view: EditView) {
        when (val g = gesture) {
            is Moving -> {
                val moved = g.originals.shiftedGroup(beat(view, position) - g.beat, lane(laneX) - g.lane, laneCount)
                setPreviews(g.originals, moved)
            }
            is Reshaping -> {
                val reshaped = when (val n = g.original) {
                    is Note.Hold -> n.withEnd(beat(view, position), snap.stepBeats)
                    is Note.Rail -> n.withPointMoved(g.point, NotePoint(beat(view, position), lane(laneX)), laneCount)
                    is Note.Tap -> n
                }
                setPreviews(listOf(g.original), listOf(reshaped))
            }
            MovingMarker -> markerDragBeat = beat(view, position)
            null -> Unit
        }
    }

    private fun setPreviews(originals: List<Note>, changed: List<Note>) {
        if (changed == originals) {
            previews = emptyList()
            hidden = emptySet()
        } else {
            previews = changed
            hidden = originals.toSet()
        }
    }

    /** The finger lifted after a drag that [press] took. */
    fun release(): Boolean {
        val g = gesture
        val result = previews
        val markerBeat = markerDragBeat
        cancel()
        when (g) {
            MovingMarker -> {
                val marker = selectedMarker ?: return false
                if (markerBeat == null) return false
                val moved = draft.moveMarker(marker, markerBeat)
                selectedMarker = moved
                return moved != marker
            }
            is Moving, is Reshaping -> {
                val originals = if (g is Moving) g.originals else listOf((g as Reshaping).original)
                if (result.isEmpty() || result == originals) return false
                draft.replaceAll(originals, result)
                moveAnchor(originals, result)
                if (multiSelect) selectAll(result) else selectionList = result
                return true
            }
            null -> return false
        }
    }

    /** Drops the drag in progress without changing the chart (a second finger came down). */
    fun cancel() {
        gesture = null
        previews = emptyList()
        hidden = emptySet()
        markerDragBeat = null
    }

    /** Adds the rail placed with the rail tool. Returns false if it needs more points. */
    fun finishRail(): Boolean {
        val note = noteFromPoints(railPointsList) ?: return false
        railPointsList.clear()
        return addAndSelect(note)
    }

    fun cancelRail() = railPointsList.clear()

    // --- changes to the selected note ---

    private fun changeSelected(transform: (Note) -> Note?): Boolean {
        val sel = selected ?: return false
        val changed = transform(sel) ?: return false
        if (changed == sel) return false
        draft.replace(sel, changed)
        selectionList = listOf(changed)
        return true
    }

    /** Sets the swipe of the selected note (for holds and rails, the swipe at the end). */
    fun setSwipe(swipe: Swipe?) = changeSelected { it.withSwipe(swipe) }

    /** Sets the size of the selected notes (one or several). */
    fun setSize(size: NoteSize?): Boolean = changeSelection { notes -> notes.map { it.withSize(size) } }

    /** Deletes the selected notes. */
    fun deleteSelected(): Boolean {
        if (selectionList.isEmpty()) return false
        draft.removeAll(selectionList)
        clearSelection()
        return true
    }

    /** Deletes the selected point of the selected rail (a rail keeps at least two points). */
    fun deleteSelectedPoint(): Boolean {
        val i = selectedPoint ?: return false
        val changed = changeSelected { (it as? Note.Rail)?.withoutPoint(i) }
        if (changed) selectedPoint = (i - 1).coerceAtLeast(0)
        return changed
    }

    /** Adds a point after the selected point of the selected rail, and selects it. */
    fun addPointAfterSelected(): Boolean {
        val i = selectedPoint ?: return false
        val changed = changeSelected { (it as? Note.Rail)?.withPointAfter(i, snap) }
        if (changed) selectedPoint = i + 1
        return changed
    }

    // --- changes to several notes ---

    private fun changeSelection(transform: (List<Note>) -> List<Note>): Boolean {
        val old = selectionList
        if (old.isEmpty()) return false
        val new = transform(old)
        if (new == old) return false
        draft.replaceAll(old, new)
        moveAnchor(old, new)
        selectionList = new
        return true
    }

    /** A selected section that moved keeps its start the same distance before its notes. */
    private fun moveAnchor(old: List<Note>, new: List<Note>) {
        val anchor = selectionAnchor ?: return
        if (old.isEmpty() || new.isEmpty()) return
        selectionAnchor = anchor + new.minOf { it.startBeat } - old.minOf { it.startBeat }
    }

    /** Moves the selected notes by [steps] grid steps (later when positive) and [lanes] lanes. */
    fun nudge(steps: Int, lanes: Int): Boolean =
        changeSelection { it.shiftedGroup(steps * snap.stepBeats, lanes, laneCount) }

    /** Flips the selected notes left to right. */
    fun mirror(): Boolean = changeSelection { notes -> notes.map { it.mirrored(laneCount) } }

    // --- sections ---

    /** Selects the notes that start where [inSection] says, as a section starting at [from]. */
    private fun selectSection(from: Double, inSection: (Double) -> Boolean) {
        val notes = draft.notes.filter { inSection(it.startBeat) }
        if (notes.isEmpty()) return clearSelection()
        selectionList = notes.sortedWith(compareBy({ it.startBeat }, { it.lane }))
        selectedPoint = null
        multiSelect = true
        selectionAnchor = from
    }

    /**
     * Selects every note of the stage at the hit line, ready to [copy]. A stage ends on the note
     * at its end marker, so it takes the notes after the previous stage end (or from the start of
     * the song) up to and including its own end. The section starts at the previous stage end,
     * so a stage pasted on a stage end line fills the next stage the same way. The chart does not
     * change, so this returns false; the selection is empty if the stage has no notes.
     */
    fun selectStage(view: EditView): Boolean {
        cancel()
        rangeStart = null
        val at = view.beatAt(0.0)
        val ends = draft.toChart(songBeats).sections.sorted()
        val from = ends.lastOrNull { it < at - SAME_BEAT }
        val to = ends.firstOrNull { it >= at - SAME_BEAT } ?: Double.POSITIVE_INFINITY
        selectSection(from ?: 0.0) { b ->
            (if (from == null) b >= 0.0 else b > from + SAME_BEAT) && b <= to + SAME_BEAT
        }
        return false
    }

    /** Starts a range at the hit line (on the grid); scroll, then [selectRange] to select it. */
    fun startRange(view: EditView) {
        cancel()
        clearSelection()
        rangeStart = beat(view, 0.0)
    }

    fun cancelRange() {
        rangeStart = null
    }

    /**
     * Selects every note that starts between [rangeStart] and the hit line (on the grid). The
     * later beat is not included, so a range from one bar line to another takes whole bars.
     * The chart does not change, so this returns false; the selection is empty if the range is.
     */
    fun selectRange(view: EditView): Boolean {
        val start = rangeStart ?: return false
        rangeStart = null
        val end = beat(view, 0.0)
        val from = minOf(start, end)
        val to = maxOf(start, end)
        selectSection(from) { b -> b >= from - SAME_BEAT && b < to - SAME_BEAT }
        return false
    }

    /**
     * Copies the selected notes. A section ([selectStage], [selectRange]) is copied from its
     * start, so it keeps its place on the grid (a rest at its start, its position in the bar).
     */
    fun copy(): Boolean {
        val notes = selectionList.sortedWith(compareBy({ it.startBeat }, { it.lane }))
        if (notes.isEmpty()) return false
        clipboard = notes
        val first = notes.first().startBeat
        clipboardAnchor = selectionAnchor?.coerceAtMost(first) ?: first
        return false
    }

    /**
     * Pastes the copied notes at the hit line (on the grid), and selects them, in one undo
     * step. The first note goes to the hit line, or, for a copied section, the section's start.
     * Notes they overlap are replaced.
     */
    fun paste(view: EditView): Boolean {
        val notes = clipboard
        if (notes.isEmpty()) return false
        cancel()
        rangeStart = null
        val at = beat(view, 0.0)
        val pasted = notes.shiftedGroup(at - clipboardAnchor, 0, laneCount)
        draft.addAll(pasted)
        multiSelect = true
        selectAll(pasted)
        selectionAnchor = at
        return true
    }

    // --- markers ---

    /** Adds a marker of [kind] at the tapped beat, and selects it. */
    fun createMarker(kind: MarkerKind): Boolean {
        val beat = pendingMarkerBeat ?: return false
        draft.materializeTimelines(songBeats)
        val marker = draft.addMarker(kind, beat) ?: return false
        pendingMarkerBeat = null
        selectedMarker = marker
        return true
    }

    fun cancelMarker() {
        pendingMarkerBeat = null
    }

    /** Changes the selected speed or perfect-size marker's multiplier by [delta]. */
    fun changeMultiplier(delta: Double): Boolean {
        val marker = selectedMarker ?: return false
        draft.materializeTimelines(songBeats)
        val value = draft.base.multiplierOf(marker) ?: return false
        return draft.setMultiplier(marker, value + delta)
    }

    /** Adds [effectId] to the selected effect marker, or takes it out (one effect always stays). */
    fun toggleEffect(effectId: Int): Boolean {
        val marker = selectedMarker ?: return false
        val ids = draft.base.effectsOf(marker)
        val new = if (effectId in ids) ids - effectId else ids + effectId
        return draft.setEffects(marker, new)
    }

    fun deleteMarker(): Boolean {
        val marker = selectedMarker ?: return false
        draft.materializeTimelines(songBeats)
        if (!draft.removeMarker(marker)) return false
        selectedMarker = null
        return true
    }

    companion object {
        /** How close (in track units) a tap must be to a marker line to select it. */
        const val MARKER_TOLERANCE = 0.03

        /** How close (in track units) a tap must be to a suggestion to accept it. */
        const val SUGGESTION_TOLERANCE = 0.05

        private const val SAME_BEAT = 1e-6
    }
}
