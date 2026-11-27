package app.beatcomposer.core

import app.beatcomposer.core.compose.BeatSnap
import app.beatcomposer.core.compose.ChartDraft
import app.beatcomposer.core.compose.ChartEditor
import app.beatcomposer.core.compose.EditTool
import app.beatcomposer.core.compose.EditView
import app.beatcomposer.core.compose.noteFromPoints
import app.beatcomposer.core.compose.shifted
import app.beatcomposer.core.compose.withPointAfter
import app.beatcomposer.core.compose.withPointMoved
import app.beatcomposer.core.compose.withoutPoint
import app.beatcomposer.core.model.Note
import app.beatcomposer.core.model.NotePoint
import app.beatcomposer.core.model.NoteSize
import app.beatcomposer.core.model.Swipe
import app.beatcomposer.core.model.TimedMultiplier
import app.beatcomposer.core.model.BeatstarChart
import app.beatcomposer.core.play.Playfield
import app.beatcomposer.core.play.SongTiming
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EditorTest {
    // 120 BPM with speed 1.0 and 2 s per unit: at song time 0, track position p is beat 4p.
    private val timing = SongTiming(120.0)

    private fun chart(notes: List<Note>): BeatstarChart =
        ChartDraft.empty().copy(notes = notes, speeds = listOf(TimedMultiplier(null, 1.0)))

    private fun playfield(notes: List<Note>) = Playfield(chart(notes), timing, approachSecondsPerUnit = 2.0)

    /** A view of the draft as it is now, scrolled to song time 0. */
    private fun view(draft: ChartDraft) = object : EditView {
        val pf get() = playfield(draft.notes)
        override fun beatAt(position: Double) = timing.beatAt(pf.secondsAtPosition(position, 0.0))
        override fun noteAt(laneX: Double, position: Double) = pf.noteNear(laneX, position, 0.0)
        override fun pointAt(points: List<NotePoint>, laneX: Double, position: Double) = pf.pointNear(points, laneX, position, 0.0)
    }

    private fun pos(beat: Double) = beat / 4

    private fun editor(vararg notes: Note): Pair<ChartDraft, ChartEditor> {
        val d = ChartDraft(chart(notes.toList()))
        return d to ChartEditor(d).apply { snap = BeatSnap.Quarter }
    }

    @Test
    fun `moving a note keeps its shape and stays on the field`() {
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 2)))
        assertEquals(Note.Rail(listOf(NotePoint(2.0, 2), NotePoint(3.0, 3))), rail.shifted(1.0, 1, 3))
        // Two lanes right would push the second point off the field: limited to one.
        assertEquals(rail.shifted(0.0, 1, 3), rail.shifted(0.0, 2, 3))
        assertEquals(Note.Tap(0.0, 1), Note.Tap(1.0, 1).shifted(-3.0, 0, 3))
        val hold = Note.Hold(NotePoint(1.0, 2), NotePoint(3.0, 2))
        assertEquals(Note.Hold(NotePoint(1.5, 1), NotePoint(3.5, 1)), hold.shifted(0.5, -1, 3))
    }

    @Test
    fun `rail points move between their neighbours`() {
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 2), NotePoint(3.0, 2)))
        assertEquals(NotePoint(3.0, 3), rail.withPointMoved(1, NotePoint(5.0, 3), 3).points[1])
        assertEquals(NotePoint(1.0, 1), rail.withPointMoved(1, NotePoint(0.5, 0), 3).points[1])
        // The first point moving changes the rail's lane.
        assertEquals(2, rail.withPointMoved(0, NotePoint(1.0, 2), 3).lane)
        assertEquals(listOf(NotePoint(1.0, 1), NotePoint(3.0, 2)), rail.withoutPoint(1)!!.points)
        assertNull(rail.withoutPoint(1)!!.withoutPoint(0))
        assertEquals(NotePoint(1.5, 1), rail.withPointAfter(0, BeatSnap.Quarter)!!.points[1])
        assertEquals(NotePoint(4.0, 2), rail.withPointAfter(2, BeatSnap.Quarter)!!.points[3])
    }

    @Test
    fun `rail tool points make a rail, or a hold in one lane`() {
        val points = listOf(NotePoint(2.0, 2), NotePoint(1.0, 1), NotePoint(3.0, 2))
        assertEquals(Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 2), NotePoint(3.0, 2))), noteFromPoints(points))
        assertEquals(Note.Hold(NotePoint(1.0, 3), NotePoint(2.0, 3)), noteFromPoints(listOf(NotePoint(1.0, 3), NotePoint(2.0, 3))))
        assertNull(noteFromPoints(listOf(NotePoint(1.0, 3))))
    }

    @Test
    fun `tap tool places a snapped tap and selects it`() {
        val (d, e) = editor()
        val v = view(d)
        e.tool = EditTool.Tap
        assertFalse(e.press(laneX = 2.1, position = pos(1.1), view = v)) // a drag would scroll
        assertTrue(e.tap(laneX = 2.1, position = pos(1.1), view = v))
        assertEquals(listOf(Note.Tap(1.0, 2)), d.notes)
        assertEquals(Note.Tap(1.0, 2), e.selected)
        assertTrue(e.setSwipe(Swipe.UpLeft))
        assertEquals(listOf(Note.Tap(1.0, 2, Swipe.UpLeft)), d.notes)
        // Tapping an existing note with the tap tool selects it.
        e.tap(1.0, pos(3.0), v)
        assertFalse(e.tap(2.0, pos(1.0), v))
        assertEquals(Note.Tap(1.0, 2, Swipe.UpLeft), e.selected)
        assertEquals(2, d.notes.size)
    }

    @Test
    fun `hold tool makes a hold from two taps`() {
        val (d, e) = editor()
        val v = view(d)
        e.tool = EditTool.Hold
        assertFalse(e.tap(3.0, pos(1.0), v))
        assertEquals(NotePoint(1.0, 3), e.holdStart)
        assertTrue(e.tap(2.0, pos(2.6), v)) // the end's lane does not matter
        assertEquals(listOf(Note.Hold(NotePoint(1.0, 3), NotePoint(2.5, 3))), d.notes)
        assertNull(e.holdStart)
        assertEquals(d.notes.single(), e.selected)
        // The end may be tapped before the start; the same spot twice gives one grid step.
        e.tap(1.0, pos(5.0), v)
        e.tap(1.0, pos(4.0), v)
        assertEquals(Note.Hold(NotePoint(4.0, 1), NotePoint(5.0, 1)), d.notes.last())
        e.tap(2.0, pos(7.0), v)
        e.tap(2.0, pos(7.0), v)
        assertEquals(Note.Hold(NotePoint(7.0, 2), NotePoint(7.25, 2)), d.notes.last())
    }

    @Test
    fun `select tool moves a note in one undo step`() {
        val tap = Note.Tap(1.0, 1)
        val (d, e) = editor(tap)
        val v = view(d)
        assertTrue(e.press(1.2, pos(1.05), v))
        assertEquals(tap, e.selected)
        e.drag(2.2, pos(1.5), v)
        assertEquals(tap, e.hidden)
        assertEquals(Note.Tap(1.5, 2), e.preview)
        assertTrue(e.release())
        assertEquals(listOf(Note.Tap(1.5, 2)), d.notes)
        assertEquals(Note.Tap(1.5, 2), e.selected)
        d.undo()
        assertEquals(listOf(tap), d.notes)
        e.sync()
        assertNull(e.selected)
    }

    @Test
    fun `select tool leaves drags on empty space to scrolling`() {
        val tap = Note.Tap(1.0, 1)
        val (d, e) = editor(tap)
        val v = view(d)
        assertFalse(e.press(3.0, pos(3.0), v))
        e.tap(1.0, pos(1.0), v)
        assertEquals(tap, e.selected)
        assertFalse(d.canUndo)
        e.tap(3.0, pos(3.0), v)
        assertNull(e.selected)
    }

    @Test
    fun `dragging the end of the selected hold changes its length`() {
        val hold = Note.Hold(NotePoint(1.0, 2), NotePoint(2.0, 2))
        val (d, e) = editor(hold)
        val v = view(d)
        e.tap(2.0, pos(1.0), v)
        assertTrue(e.press(2.0, pos(2.0), v)) // the end
        e.drag(2.0, pos(3.0), v)
        e.release()
        assertEquals(listOf(Note.Hold(NotePoint(1.0, 2), NotePoint(3.0, 2))), d.notes)
        // The end cannot go before the start.
        e.press(2.0, pos(3.0), v)
        e.drag(2.0, pos(0.0), v)
        e.release()
        assertEquals(Note.Hold(NotePoint(1.0, 2), NotePoint(1.25, 2)), d.notes.single())
    }

    @Test
    fun `rail points of the selected rail can be moved, added and deleted`() {
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 3)))
        val (d, e) = editor(rail)
        val v = view(d)
        // Tap the rail in the middle, where it is between lanes 1 and 3.
        e.tap(2.0, pos(1.5), v)
        assertEquals(rail, e.selected)
        assertTrue(e.press(3.0, pos(2.0), v)) // the last point
        assertEquals(1, e.selectedPoint)
        e.drag(2.0, pos(2.5), v)
        e.release()
        assertEquals(listOf(NotePoint(1.0, 1), NotePoint(2.5, 2)), (d.notes.single() as Note.Rail).points)
        assertTrue(e.addPointAfterSelected())
        assertEquals(NotePoint(3.5, 2), (d.notes.single() as Note.Rail).points[2])
        assertEquals(2, e.selectedPoint)
        assertTrue(e.deleteSelectedPoint())
        assertEquals(2, (d.notes.single() as Note.Rail).points.size)
        assertFalse(e.deleteSelectedPoint()) // two points left
    }

    @Test
    fun `rail tool collects points and builds the rail`() {
        val (d, e) = editor()
        val v = view(d)
        e.tool = EditTool.Rail
        e.tap(1.0, pos(1.0), v)
        e.tap(3.0, pos(2.0), v)
        e.tap(2.0, pos(1.5), v)
        e.tap(2.0, pos(1.5), v) // tapping a point again removes it
        assertEquals(listOf(NotePoint(1.0, 1), NotePoint(2.0, 3)), e.railPoints)
        assertTrue(e.finishRail())
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 3)))
        assertEquals(listOf(rail), d.notes)
        assertEquals(rail, e.selected)
        assertTrue(e.railPoints.isEmpty())
        assertFalse(e.finishRail())
    }

    @Test
    fun `erase tool deletes the tapped note`() {
        val (d, e) = editor(Note.Tap(1.0, 1), Note.Tap(1.0, 2))
        e.tool = EditTool.Erase
        assertTrue(e.tap(2.0, pos(1.0), view(d)))
        assertEquals(listOf(Note.Tap(1.0, 1)), d.notes)
    }

    @Test
    fun `swipe and size change the selected note`() {
        val hold = Note.Hold(NotePoint(1.0, 2), NotePoint(2.0, 2))
        val (d, e) = editor(hold)
        e.tap(2.0, pos(1.0), view(d))
        assertTrue(e.setSwipe(Swipe.DownRight))
        assertTrue(e.setSize(NoteSize.SameAsNext))
        assertEquals(hold.copy(swipe = Swipe.DownRight, size = NoteSize.SameAsNext), d.notes.single())
        assertTrue(e.deleteSelected())
        assertTrue(d.notes.isEmpty())
    }

    @Test
    fun `a second finger cancels the drag`() {
        val tap = Note.Tap(1.0, 1)
        val (d, e) = editor(tap)
        e.press(1.0, pos(1.0), view(d))
        e.drag(2.0, pos(2.0), view(d))
        e.cancel()
        assertFalse(e.release())
        assertEquals(listOf(tap), d.notes)
    }

    @Test
    fun `playfield finds rails in the lanes they slide into`() {
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(3.0, 3)))
        val pf = playfield(listOf(rail, Note.Tap(1.0, 3)))
        assertEquals(rail, pf.noteNear(laneX = 2.0, position = pos(2.0), songSeconds = 0.0))
        assertNull(pf.noteNear(laneX = 1.0, position = pos(2.5), songSeconds = 0.0))
        assertEquals(Note.Tap(1.0, 3), pf.noteNear(3.0, pos(1.0), 0.0))
        assertEquals(1, pf.pointNear(rail.points, 2.8, pos(3.05), 0.0))
    }
}
