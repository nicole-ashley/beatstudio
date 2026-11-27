package app.beatcomposer.core.compose

import app.beatcomposer.core.model.Note
import app.beatcomposer.core.model.NotePoint
import app.beatcomposer.core.model.NoteSize
import app.beatcomposer.core.model.Swipe
import kotlin.math.roundToInt

/** The tools of the manual editor. */
enum class EditTool { Select, Tap, Hold, Rail, Erase }

/**
 * What the editor needs from the screen: where touches land at the current scroll.
 * Positions are track positions (0 = hit line, 1 = top); [laneX] is the lane position
 * (lane n spans n - 0.5 .. n + 0.5).
 */
interface EditView {
    /** The beat (not snapped) at track [position]. */
    fun beatAt(position: Double): Double

    /** The note under a touch, if any. */
    fun noteAt(laneX: Double, position: Double): Note?

    /** Index of the point in [points] under a touch, if any. */
    fun pointAt(points: List<NotePoint>, laneX: Double, position: Double): Int?
}

/**
 * Manual editing of a [ChartDraft] with one finger: the touch state machine behind the
 * editor's tools. Every method that changes the chart returns true, so the caller can redraw.
 *
 * - [EditTool.Select]: touch a note to select it, drag it to move it (on the grid and across
 *   lanes). On the selected note, drag the end of a hold to change its length, or a rail point
 *   to move it (touching a point also selects it, see [selectedPoint]).
 * - [EditTool.Tap]: touch an empty spot for a tap; flick to make it a swipe.
 * - [EditTool.Hold]: press an empty spot and drag up to where the hold ends.
 * - [EditTool.Rail]: touch each point of the rail (touch a point again to remove it), then
 *   [finishRail]. Points in a single lane make a hold.
 * - [EditTool.Erase]: touch a note to delete it.
 */
class ChartEditor(
    private val draft: ChartDraft,
    private val laneCount: Int = 3,
) {
    var snap: BeatSnap = BeatSnap.Quarter

    var tool: EditTool = EditTool.Select
        set(value) {
            cancel()
            railPointsList.clear()
            if (value != EditTool.Select) clearSelection()
            field = value
        }

    var selected: Note? = null
        private set

    /** The selected point of the selected rail, if one was touched. */
    var selectedPoint: Int? = null
        private set

    private val railPointsList = ArrayList<NotePoint>()

    /** Points placed so far with the rail tool, sorted by beat. */
    val railPoints: List<NotePoint> get() = railPointsList

    /** A note being drawn or dragged: draw it, and hide [hidden] while it is set. */
    var preview: Note? = null
        private set

    /** The note being moved or reshaped, which [preview] replaces when the finger lifts. */
    var hidden: Note? = null
        private set

    private sealed interface Gesture
    private class Moving(val original: Note, val beat: Double, val lane: Int) : Gesture
    private class Reshaping(val original: Note, val point: Int) : Gesture
    private class Drawing(val start: NotePoint) : Gesture
    private object Tapping : Gesture

    private var gesture: Gesture? = null

    private fun lane(laneX: Double) = laneX.roundToInt().coerceIn(1, laneCount)
    private fun beat(view: EditView, position: Double) = maxOf(0.0, snap.snap(view.beatAt(position)))

    fun clearSelection() {
        selected = null
        selectedPoint = null
    }

    /** Drops the selection if the note is no longer in the chart (after undo, for example). */
    fun sync() {
        if (selected != null && selected !in draft.notes) clearSelection()
    }

    fun down(laneX: Double, position: Double, view: EditView): Boolean {
        cancel()
        when (tool) {
            EditTool.Select -> {
                when (val sel = selected) {
                    is Note.Hold -> if (view.pointAt(listOf(sel.end), laneX, position) != null) {
                        gesture = Reshaping(sel, 1)
                        return false
                    }
                    is Note.Rail -> view.pointAt(sel.points, laneX, position)?.let { i ->
                        selectedPoint = i
                        gesture = Reshaping(sel, i)
                        return false
                    }
                    else -> Unit
                }
                val hit = view.noteAt(laneX, position)
                if (hit == null) {
                    clearSelection()
                } else {
                    if (hit != selected) selectedPoint = null
                    selected = hit
                    gesture = Moving(hit, beat(view, position), lane(laneX))
                }
            }
            EditTool.Tap -> if (view.noteAt(laneX, position) == null) {
                gesture = Tapping
                preview = Note.Tap(beat(view, position), lane(laneX))
            }
            EditTool.Hold -> if (view.noteAt(laneX, position) == null) {
                val start = NotePoint(beat(view, position), lane(laneX))
                gesture = Drawing(start)
                preview = Note.Hold(start, NotePoint(start.beat + snap.stepBeats, start.lane))
            }
            EditTool.Rail -> {
                val point = NotePoint(beat(view, position), lane(laneX))
                val existing = railPointsList.indexOfFirst { it == point }
                if (existing >= 0) {
                    railPointsList.removeAt(existing)
                } else {
                    // After any points on the same beat, so a step keeps the order it was placed in.
                    val at = railPointsList.indexOfFirst { it.beat > point.beat }
                    if (at < 0) railPointsList.add(point) else railPointsList.add(at, point)
                }
            }
            EditTool.Erase -> view.noteAt(laneX, position)?.let { hit ->
                draft.remove(hit)
                return true
            }
        }
        return false
    }

    fun drag(laneX: Double, position: Double, view: EditView) {
        when (val g = gesture) {
            is Moving -> {
                val moved = g.original.shifted(beat(view, position) - g.beat, lane(laneX) - g.lane, laneCount)
                setPreview(g.original, moved)
            }
            is Reshaping -> {
                val reshaped = when (val n = g.original) {
                    is Note.Hold -> n.withEnd(beat(view, position), snap.stepBeats)
                    is Note.Rail -> n.withPointMoved(g.point, NotePoint(beat(view, position), lane(laneX)), laneCount)
                    is Note.Tap -> n
                }
                setPreview(g.original, reshaped)
            }
            is Drawing -> {
                val end = maxOf(beat(view, position), g.start.beat + snap.stepBeats)
                preview = Note.Hold(g.start, NotePoint(end, g.start.lane))
            }
            Tapping, null -> Unit
        }
    }

    private fun setPreview(original: Note, changed: Note) {
        if (changed == original) {
            preview = null
            hidden = null
        } else {
            preview = changed
            hidden = original
        }
    }

    /** A quick flick: with the tap tool, the new tap becomes a swipe. */
    fun flick(direction: Swipe) {
        if (gesture == Tapping) preview = (preview as? Note.Tap)?.copy(swipe = direction)
    }

    fun up(): Boolean {
        val g = gesture
        val result = preview
        gesture = null
        preview = null
        hidden = null
        when (g) {
            is Moving, is Reshaping -> {
                val original = if (g is Moving) g.original else (g as Reshaping).original
                if (result == null || result == original) return false
                draft.replace(original, result)
                selected = result
                return true
            }
            is Drawing, Tapping -> {
                draft.add(result ?: return false)
                return true
            }
            null -> return false
        }
    }

    /** Drops the gesture in progress without changing the chart (a second finger came down). */
    fun cancel() {
        gesture = null
        preview = null
        hidden = null
    }

    /** Adds the rail placed with the rail tool. Returns false if it needs more points. */
    fun finishRail(): Boolean {
        val note = noteFromPoints(railPointsList) ?: return false
        railPointsList.clear()
        draft.add(note)
        return true
    }

    fun cancelRail() = railPointsList.clear()

    // --- changes to the selected note ---

    private fun changeSelected(transform: (Note) -> Note?): Boolean {
        val sel = selected ?: return false
        val changed = transform(sel) ?: return false
        if (changed == sel) return false
        draft.replace(sel, changed)
        selected = changed
        return true
    }

    /** Sets the swipe of the selected note (for holds and rails, the swipe at the end). */
    fun setSwipe(swipe: Swipe?) = changeSelected { it.withSwipe(swipe) }

    fun setSize(size: NoteSize?) = changeSelected { it.withSize(size) }

    fun deleteSelected(): Boolean {
        val sel = selected ?: return false
        draft.remove(sel)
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
}
