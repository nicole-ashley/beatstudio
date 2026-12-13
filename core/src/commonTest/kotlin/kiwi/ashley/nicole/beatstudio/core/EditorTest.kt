package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.compose.BeatSnap
import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.compose.ChartEditor
import kiwi.ashley.nicole.beatstudio.core.compose.EditTool
import kiwi.ashley.nicole.beatstudio.core.compose.EditView
import kiwi.ashley.nicole.beatstudio.core.compose.Marker
import kiwi.ashley.nicole.beatstudio.core.compose.StageRefusal
import kiwi.ashley.nicole.beatstudio.core.compose.MarkerKind
import kiwi.ashley.nicole.beatstudio.core.compose.addMarker
import kiwi.ashley.nicole.beatstudio.core.compose.effectsOf
import kiwi.ashley.nicole.beatstudio.core.compose.moveMarker
import kiwi.ashley.nicole.beatstudio.core.compose.multiplierOf
import kiwi.ashley.nicole.beatstudio.core.compose.removeMarker
import kiwi.ashley.nicole.beatstudio.core.compose.setEffects
import kiwi.ashley.nicole.beatstudio.core.compose.setMultiplier
import kiwi.ashley.nicole.beatstudio.core.compose.noteFromPoints
import kiwi.ashley.nicole.beatstudio.core.compose.shifted
import kiwi.ashley.nicole.beatstudio.core.compose.withPointAfter
import kiwi.ashley.nicole.beatstudio.core.compose.withPointMoved
import kiwi.ashley.nicole.beatstudio.core.compose.withoutPoint
import kiwi.ashley.nicole.beatstudio.core.compose.mirrored
import kiwi.ashley.nicole.beatstudio.core.compose.stageNumberOf
import kiwi.ashley.nicole.beatstudio.core.compose.withSize
import kiwi.ashley.nicole.beatstudio.core.compose.withSwipe
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.play.Playfield
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kotlin.test.assertNotNull
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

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
        override fun positionOfBeat(beat: Double) = pf.positionOfBeat(beat, 0.0)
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
    fun `rail tool points make a rail or a hold in one lane`() {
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
        e.tap(1.2, pos(1.05), v)
        assertTrue(e.press(1.2, pos(1.05), v))
        assertEquals(tap, e.selected)
        e.drag(2.2, pos(1.5), v)
        assertEquals(setOf(tap), e.hidden)
        assertEquals(listOf(Note.Tap(1.5, 2)), e.previews)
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
    fun `a drag from a note that is not selected scrolls`() {
        val a = Note.Tap(1.0, 1)
        val b = Note.Tap(2.0, 2)
        val (d, e) = editor(a, b)
        val v = view(d)
        assertFalse(e.press(1.0, pos(1.0), v))
        assertNull(e.selected)
        e.tap(1.0, pos(1.0), v)
        assertFalse(e.press(2.0, pos(2.0), v)) // another note
        assertEquals(a, e.selected)
        e.tool = EditTool.Tap
        assertFalse(e.press(2.0, pos(2.0), v))
        assertTrue(e.press(1.0, pos(1.0), v))
        e.longPress(1.0, pos(1.0), v) // with the tap tool, a long press does nothing
        e.tool = EditTool.Select
        e.longPress(1.0, pos(1.0), v)
        assertFalse(e.press(2.0, pos(2.0), v)) // not in the multi-selection
        assertFalse(d.canUndo)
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
    fun `rail points of the selected rail can be moved added and deleted`() {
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
    fun `tap and hold tools move the notes they select`() {
        val tap = Note.Tap(1.0, 1)
        val (d, e) = editor(tap)
        val v = view(d)
        e.tool = EditTool.Tap
        assertFalse(e.press(1.0, pos(1.0), v)) // not selected yet: a drag would scroll
        e.tap(1.0, pos(1.0), v)
        assertTrue(e.press(1.0, pos(1.0), v))
        assertEquals(tap, e.selected)
        e.drag(2.0, pos(2.0), v)
        assertTrue(e.release())
        assertEquals(listOf(Note.Tap(2.0, 2)), d.notes)
        assertEquals(Note.Tap(2.0, 2), e.selected)

        e.tool = EditTool.Hold
        assertTrue(e.press(2.0, pos(2.0), v))
        e.drag(3.0, pos(3.0), v)
        assertTrue(e.release())
        assertEquals(listOf(Note.Tap(3.0, 3)), d.notes)
        // Once a hold is under way, nothing is selected and its taps place it.
        assertFalse(e.tap(1.0, pos(1.0), v))
        assertNull(e.selected)
        assertFalse(e.press(3.0, pos(3.0), v))
    }

    @Test
    fun `rail tool moves only the rail it made`() {
        val tap = Note.Tap(4.0, 1)
        val (d, e) = editor(tap)
        val v = view(d)
        e.tool = EditTool.Rail
        assertFalse(e.press(1.0, pos(4.0), v)) // another note: its spot is a rail point
        e.tap(1.0, pos(1.0), v)
        e.tap(3.0, pos(2.0), v)
        assertTrue(e.finishRail())
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 3)))
        assertEquals(rail, e.selected)
        assertTrue(e.press(3.0, pos(2.0), v)) // its last point
        e.drag(2.0, pos(2.0), v)
        assertTrue(e.release())
        assertEquals(Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 2))), e.selected)
        // A new rail clears the selection, since its taps place points.
        e.tap(3.0, pos(6.0), v)
        assertNull(e.selected)
        assertFalse(e.press(1.0, pos(1.0), v))
    }

    @Test
    fun `erase and mark tools keep nothing selected`() {
        val tap = Note.Tap(1.0, 1)
        val (d, e) = editor(tap)
        e.tap(1.0, pos(1.0), view(d))
        assertEquals(tap, e.selected)
        e.tool = EditTool.Erase
        assertNull(e.selected)
        assertFalse(e.press(1.0, pos(1.0), view(d)))
        e.tool = EditTool.Select
        e.tap(1.0, pos(1.0), view(d))
        e.tool = EditTool.Mark
        assertNull(e.selected)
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
        e.tap(1.0, pos(1.0), view(d))
        assertTrue(e.press(1.0, pos(1.0), view(d)))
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

    @Test
    fun `undo covers timeline changes too`() {
        val d = ChartDraft(chart(emptyList()).copy(sections = listOf(8.0)))
        d.setTimelines(sections = listOf(8.0, 4.0))
        assertEquals(listOf(4.0, 8.0), d.toChart().sections)
        d.add(Note.Tap(1.0, 1))
        d.undo()
        d.undo()
        assertEquals(listOf(8.0), d.toChart().sections)
        d.redo()
        assertEquals(listOf(4.0, 8.0), d.toChart().sections)
    }

    @Test
    fun `a new chart's default timelines become editable`() {
        val d = ChartDraft(ChartDraft.empty())
        d.add(Note.Tap(1.0, 1))
        d.materializeTimelines()
        assertTrue(d.base.sections.isEmpty())
        assertEquals(1, d.base.speeds.size)
        assertEquals(1, d.base.perfectSizes.size)
        // Undoing the tap keeps them.
        d.undo()
        assertEquals(1, d.base.speeds.size)
    }

    @Test
    fun `markers are added moved changed and deleted`() {
        val d = ChartDraft(
            chart(emptyList()).copy(
                sections = listOf(8.0, 16.0),
                speeds = listOf(TimedMultiplier(null, 0.8), TimedMultiplier(8.0, 0.6)),
                perfectSizes = listOf(TimedMultiplier(null, 1.0)),
            ),
        )
        val speed = d.addMarker(MarkerKind.Speed, 4.0)!!
        assertEquals(0.8, d.base.multiplierOf(speed))
        assertNull(d.addMarker(MarkerKind.Speed, 4.0)) // one per beat
        assertTrue(d.setMultiplier(speed, 0.537))
        assertEquals(0.54, d.base.multiplierOf(speed))
        // Moving a stage end takes the speed change on the same beat along.
        val stage = Marker(MarkerKind.Stage, 8.0)
        assertEquals(Marker(MarkerKind.Stage, 10.0), d.moveMarker(stage, 10.0))
        assertEquals(listOf(10.0, 16.0), d.base.sections)
        assertEquals(listOf(null, 4.0, 10.0), d.base.speeds.map { it.beat })
        // The start entry stays, and the last stage stays.
        val start = Marker(MarkerKind.Speed, 0.0, isStart = true)
        assertEquals(start, d.moveMarker(start, 2.0))
        assertFalse(d.removeMarker(start))
        assertTrue(d.removeMarker(Marker(MarkerKind.Stage, 10.0)))
        // The last stage end can go too: the chart is then one stage.
        assertTrue(d.removeMarker(Marker(MarkerKind.Stage, 16.0)))
        assertTrue(d.base.sections.isEmpty())
        d.undo()
        assertEquals(listOf(16.0), d.base.sections)
        // Effects.
        val fx = d.addMarker(MarkerKind.Effect, 2.0)!!
        assertTrue(d.setEffects(fx, listOf(1, 13)))
        assertEquals(listOf(1, 13), d.base.effectsOf(fx))
        assertFalse(d.setEffects(fx, emptyList()))
        // Six stages are refused.
        listOf(1.0, 2.0, 3.0, 4.0).forEach { d.addMarker(MarkerKind.Stage, it) }
        assertNull(d.addMarker(MarkerKind.Stage, 5.0))
        assertEquals(5, d.base.sections.size)
    }

    @Test
    fun `a new chart has no stage ends so stages can be added up to five`() {
        val d = ChartDraft(ChartDraft.empty())
        val e = ChartEditor(d)
        val v = view(d)
        e.tool = EditTool.Mark
        e.tap(1.0, pos(2.0), v)
        assertEquals(2.0, e.pendingMarkerBeat)
        assertNull(e.pendingStageRefusal)
        assertTrue(e.createMarker(MarkerKind.Stage))
        assertEquals(listOf(2.0), d.base.sections)
        // The first stage's speed and perfect size stay from the start.
        assertEquals(listOf(null), d.base.speeds.map { it.beat })
        listOf(1.0, 3.0, 2.5, 1.5).forEach { e.tap(1.0, pos(it), v); assertTrue(e.createMarker(MarkerKind.Stage)) }
        assertEquals(5, d.base.sections.size)
        // A sixth is refused, and the editor says why.
        e.tap(1.0, pos(0.5), v)
        assertEquals(StageRefusal.Full, e.pendingStageRefusal)
        assertFalse(e.createMarker(MarkerKind.Stage))
        // Other markers can still be added there.
        assertTrue(e.createMarker(MarkerKind.Effect))
    }

    @Test
    fun `mark tool selects a marker line or adds a marker where tapped`() {
        val d = ChartDraft(chart(emptyList()).copy(sections = listOf(2.0, 8.0)))
        val e = ChartEditor(d)
        val v = view(d)
        e.tool = EditTool.Mark
        e.tap(1.0, pos(2.02), v)
        assertEquals(Marker(MarkerKind.Stage, 2.0), e.selectedMarker)
        assertTrue(e.press(3.0, pos(2.0), v))
        e.drag(3.0, pos(3.0), v)
        assertTrue(e.release())
        assertEquals(listOf(3.0, 8.0), d.base.sections)
        e.tap(2.0, pos(1.0), v) // empty spot
        assertNull(e.selectedMarker)
        assertEquals(1.0, e.pendingMarkerBeat)
        assertTrue(e.createMarker(MarkerKind.Perfect))
        assertEquals(Marker(MarkerKind.Perfect, 1.0), e.selectedMarker)
        assertTrue(e.changeMultiplier(-0.1))
        assertEquals(listOf(TimedMultiplier(1.0, 0.9)), d.base.perfectSizes.filter { it.beat != null })
        assertTrue(e.deleteMarker())
        d.undo()
        e.sync()
        assertEquals(2, d.base.perfectSizes.size)
    }

    @Test
    fun `long press builds a multi-selection that moves together`() {
        val a = Note.Tap(1.0, 1)
        val b = Note.Tap(2.0, 2)
        val (d, e) = editor(a, b)
        val v = view(d)
        e.longPress(1.0, pos(1.0), v)
        assertTrue(e.multiSelect)
        e.tap(2.0, pos(2.0), v) // a tap adds in multi-select
        assertEquals(listOf(a, b), e.selection)
        assertNull(e.selected)
        assertTrue(e.press(2.0, pos(2.0), v))
        e.drag(3.0, pos(3.0), v)
        assertTrue(e.release())
        assertEquals(listOf(Note.Tap(2.0, 2), Note.Tap(3.0, 3)), d.notes)
        d.undo()
        assertEquals(listOf(a, b), d.notes)
    }

    @Test
    fun `a long press on a note starts a multi-selection with it`() {
        val a = Note.Tap(1.0, 1)
        val b = Note.Tap(2.0, 2)
        val (d, e) = editor(a, b)
        val v = view(d)
        // As on the screen: the finger comes down (press), then the long press fires.
        e.press(1.0, pos(1.0), v)
        e.longPress(1.0, pos(1.0), v)
        assertTrue(e.multiSelect)
        assertEquals(listOf(a), e.selection)
        // A long press on the note that was already selected keeps it.
        e.clearSelection()
        e.tap(1.0, pos(1.0), v)
        e.press(1.0, pos(1.0), v)
        e.longPress(1.0, pos(1.0), v)
        assertEquals(listOf(a), e.selection)
        // Another note joins the one selected before.
        e.clearSelection()
        e.tap(1.0, pos(1.0), v)
        e.press(2.0, pos(2.0), v)
        e.longPress(2.0, pos(2.0), v)
        assertEquals(listOf(a, b), e.selection)
        // In a multi-selection, a long press takes a note out again.
        e.press(2.0, pos(2.0), v)
        e.longPress(2.0, pos(2.0), v)
        assertEquals(listOf(a), e.selection)
        assertTrue(e.multiSelect)
    }

    @Test
    fun `group nudge mirror size copy and paste`() {
        val a = Note.Tap(1.0, 1, Swipe.Left)
        val b = Note.Hold(NotePoint(2.0, 2), NotePoint(3.0, 2))
        val (d, e) = editor(a, b)
        val v = view(d)
        e.longPress(1.0, pos(1.0), v)
        e.longPress(2.0, pos(2.0), v)
        assertTrue(e.nudge(steps = 2, lanes = 0))
        assertEquals(listOf(1.5, 2.5), d.notes.map { it.startBeat })
        assertFalse(e.nudge(steps = 0, lanes = -1)) // lane 1 cannot go further left
        assertTrue(e.mirror())
        assertEquals(Note.Tap(1.5, 3, Swipe.Right), d.notes[0])
        assertTrue(e.setSize(NoteSize.SameAsPrevious))
        assertTrue(d.notes.all { it.size == NoteSize.SameAsPrevious })
        e.copy()
        // Paste at the hit line of a view scrolled to beat 8.
        val scrolled = object : EditView by v {
            override fun beatAt(position: Double) = 8.0 + v.beatAt(position)
        }
        assertTrue(e.paste(scrolled))
        assertEquals(listOf(8.0, 9.0), d.notes.drop(2).map { it.startBeat })
        assertEquals(2, e.selection.size)
        assertTrue(e.deleteSelected())
        assertEquals(2, d.notes.size)
    }

    /** [v] scrolled so the hit line is at [beat]. */
    private fun scrolledTo(v: EditView, beat: Double) = object : EditView by v {
        override fun beatAt(position: Double) = beat + v.beatAt(position)
    }

    @Test
    fun `a range copies a section and pastes it on the grid keeping its rests`() {
        // A two-bar "chorus" from beat 4 to 12 that starts with a rest, then a note after it.
        val a = Note.Tap(5.0, 1)
        val b = Note.Hold(NotePoint(6.5, 2), NotePoint(8.0, 2))
        val c = Note.Rail(listOf(NotePoint(10.0, 1), NotePoint(11.0, 3)))
        val after = Note.Tap(12.0, 2)
        val (d, e) = editor(a, b, c, after)
        val v = view(d)
        e.startRange(scrolledTo(v, 4.1)) // on the grid: beat 4
        assertEquals(4.0, e.rangeStart!!, 1e-9)
        assertFalse(e.selectRange(scrolledTo(v, 12.0))) // selects without changing the chart
        assertNull(e.rangeStart)
        assertTrue(e.multiSelect)
        assertEquals(listOf(a, b, c), e.selection) // the end beat is not included
        e.copy()
        // Paste at beat 20: the section starts there, so the first note lands on 21.
        assertTrue(e.paste(scrolledTo(v, 20.0)))
        assertEquals(listOf(21.0, 22.5, 26.0), e.selection.map { it.startBeat })
        assertEquals(Note.Hold(NotePoint(22.5, 2), NotePoint(24.0, 2)), e.selection[1])
        assertEquals(7, d.notes.size)
        // One undo step takes the whole paste away.
        d.undo()
        e.sync()
        assertEquals(listOf(a, b, c, after), d.notes)
        assertTrue(e.selection.isEmpty())
    }

    @Test
    fun `a range can be marked backwards and replaces what it is pasted over`() {
        val a = Note.Tap(1.0, 1)
        val b = Note.Tap(2.0, 2)
        val old = Note.Tap(9.0, 1)
        val (d, e) = editor(a, b, old)
        val v = view(d)
        e.startRange(scrolledTo(v, 4.0))
        e.selectRange(scrolledTo(v, 0.0))
        assertEquals(listOf(a, b), e.selection)
        e.copy()
        e.paste(scrolledTo(v, 8.0))
        assertEquals(listOf(Note.Tap(9.0, 1), Note.Tap(10.0, 2)), e.selection)
        assertEquals(listOf(a, b, Note.Tap(9.0, 1), Note.Tap(10.0, 2)), d.notes)
        // An empty range selects nothing.
        e.startRange(scrolledTo(v, 4.0))
        e.selectRange(scrolledTo(v, 4.0))
        assertTrue(e.selection.isEmpty())
    }

    @Test
    fun `select stage takes the stage at the hit line`() {
        val a = Note.Tap(1.0, 1)
        val b = Note.Tap(4.0, 2) // the note stage 1 ends on
        val c = Note.Tap(5.0, 2)
        val f = Note.Tap(8.0, 3) // the note stage 2 ends on
        val d = ChartDraft(chart(listOf(a, b, c, f)).copy(sections = listOf(4.0, 8.0)))
        val e = ChartEditor(d)
        val v = view(d)
        e.selectStage(scrolledTo(v, 6.0))
        assertEquals(listOf(c, f), e.selection)
        e.copy()
        // Pasted on the stage 2 end line: the stage starts there, so its notes keep their places.
        e.paste(scrolledTo(v, 8.0))
        assertEquals(listOf(Note.Tap(9.0, 2), Note.Tap(12.0, 3)), e.selection)
        e.selectStage(scrolledTo(v, 0.5))
        assertEquals(listOf(a, b), e.selection)
        // On a stage end line, the stage that ends there.
        e.selectStage(scrolledTo(v, 4.0))
        assertEquals(listOf(a, b), e.selection)
        // After the last stage end.
        e.selectStage(scrolledTo(v, 10.0))
        assertEquals(listOf(Note.Tap(9.0, 2), Note.Tap(12.0, 3)), e.selection)
        // A stage with no notes selects nothing.
        val empty = ChartDraft(chart(listOf(a)).copy(sections = listOf(4.0, 8.0)))
        val e2 = ChartEditor(empty)
        e2.selectStage(scrolledTo(view(empty), 6.0))
        assertTrue(e2.selection.isEmpty())
        assertFalse(e2.multiSelect)
    }

    @Test
    fun `a moved section keeps its start before its notes`() {
        val a = Note.Tap(1.0, 1)
        val (d, e) = editor(a)
        val v = view(d)
        e.startRange(v)
        e.selectRange(scrolledTo(v, 4.0))
        assertTrue(e.nudge(steps = 4, lanes = 0)) // one beat later
        e.copy()
        e.paste(scrolledTo(v, 8.0))
        assertEquals(listOf(Note.Tap(9.0, 1)), e.selection)
        // Notes selected one by one paste with the first note at the hit line, as before.
        e.clearSelection()
        e.longPress(1.0, pos(2.0), view(d))
        e.copy()
        e.paste(scrolledTo(v, 16.0))
        assertEquals(listOf(Note.Tap(16.0, 1)), e.selection)
    }

    @Test
    fun `speed perfect and effect markers move unless the beat is taken`() {
        val d = ChartDraft(
            chart(emptyList()).copy(
                speeds = listOf(TimedMultiplier(null, 0.8), TimedMultiplier(4.0, 0.6), TimedMultiplier(6.0, 0.7)),
                perfectSizes = listOf(TimedMultiplier(null, 1.0), TimedMultiplier(4.0, 1.2), TimedMultiplier(6.0, 1.1)),
                effects = listOf(EffectEvent(4.0, listOf(1)), EffectEvent(6.0, listOf(2))),
            ),
        )
        for (kind in listOf(MarkerKind.Speed, MarkerKind.Perfect, MarkerKind.Effect)) {
            val m = Marker(kind, 4.0)
            assertEquals(m, d.moveMarker(m, 6.0), "$kind onto a taken beat")
            assertEquals(m, d.moveMarker(m, -1.0), "$kind before the start")
            assertEquals(Marker(kind, 5.0), d.moveMarker(m, 5.0), "$kind")
        }
        assertEquals(listOf(null, 5.0, 6.0), d.base.speeds.map { it.beat })
        assertEquals(listOf(null, 5.0, 6.0), d.base.perfectSizes.map { it.beat })
        assertEquals(listOf(5.0, 6.0), d.base.effects.map { it.beat })
    }

    @Test
    fun `a stage end keeps changes on its new beat and refuses a taken or start beat`() {
        val d = ChartDraft(
            chart(emptyList()).copy(
                sections = listOf(4.0, 8.0),
                speeds = listOf(TimedMultiplier(null, 0.8), TimedMultiplier(4.0, 0.6), TimedMultiplier(6.0, 0.7)),
                perfectSizes = listOf(TimedMultiplier(null, 1.0), TimedMultiplier(4.0, 1.2)),
            ),
        )
        val stage = Marker(MarkerKind.Stage, 4.0)
        assertEquals(stage, d.moveMarker(stage, 8.0))
        assertEquals(stage, d.moveMarker(stage, 0.0))
        assertEquals(Marker(MarkerKind.Stage, 6.0), d.moveMarker(stage, 6.0))
        // A speed change already on beat 6 stays as it is; the perfect size moves with the stage end.
        assertEquals(listOf(null, 4.0, 6.0), d.base.speeds.map { it.beat })
        assertEquals(listOf(null, 6.0), d.base.perfectSizes.map { it.beat })
        assertEquals(2, d.base.stageNumberOf(Marker(MarkerKind.Stage, 8.0)))
    }

    @Test
    fun `new markers follow the difficulty tables and the start entry`() {
        val d = ChartDraft(ChartDraft.empty().copy(sections = listOf(4.0)))
        assertNull(d.addMarker(MarkerKind.Speed, -1.0))
        // On an empty list a marker at the start is the start entry.
        assertEquals(Marker(MarkerKind.Perfect, 0.0, isStart = true), d.addMarker(MarkerKind.Perfect, 0.0))
        assertEquals(listOf(TimedMultiplier(null, d.difficulty.defaultPerfectSizes.first())), d.base.perfectSizes)
        // Later in an empty list: a start entry and the stage's default.
        assertEquals(Marker(MarkerKind.Speed, 5.0), d.addMarker(MarkerKind.Speed, 5.0))
        assertEquals(
            listOf(TimedMultiplier(null, d.difficulty.defaultSpeeds[0]), TimedMultiplier(5.0, d.difficulty.defaultSpeeds[1])),
            d.base.speeds,
        )
        assertNotNull(d.addMarker(MarkerKind.Effect, 2.0))
        assertNull(d.addMarker(MarkerKind.Effect, 2.0))
        assertNull(d.addMarker(MarkerKind.Stage, 4.0))
    }

    @Test
    fun `multipliers apply only to speed and perfect markers`() {
        val d = ChartDraft(chart(emptyList()).copy(sections = listOf(4.0), perfectSizes = listOf(TimedMultiplier(null, 1.0))))
        val stage = Marker(MarkerKind.Stage, 4.0)
        assertNull(d.base.multiplierOf(stage))
        assertFalse(d.setMultiplier(stage, 1.0))
        val start = Marker(MarkerKind.Perfect, 0.0, isStart = true)
        assertTrue(d.setMultiplier(start, 9.0))
        assertEquals(3.0, d.base.multiplierOf(start))
        assertFalse(d.setMultiplier(start, 3.0))
        assertEquals(emptyList(), d.base.effectsOf(stage))
        assertFalse(d.setEffects(stage, listOf(1)))
    }

    @Test
    fun `speed perfect and effect markers are removed`() {
        val d = ChartDraft(
            chart(emptyList()).copy(
                speeds = listOf(TimedMultiplier(null, 0.8), TimedMultiplier(4.0, 0.6)),
                perfectSizes = listOf(TimedMultiplier(null, 1.0), TimedMultiplier(4.0, 1.2)),
                effects = listOf(EffectEvent(4.0, listOf(1))),
            ),
        )
        assertTrue(d.removeMarker(Marker(MarkerKind.Speed, 4.0)))
        assertTrue(d.removeMarker(Marker(MarkerKind.Perfect, 4.0)))
        assertTrue(d.removeMarker(Marker(MarkerKind.Effect, 4.0)))
        assertFalse(d.removeMarker(Marker(MarkerKind.Effect, 4.0)))
        assertEquals(listOf(null), d.base.speeds.map { it.beat })
        assertEquals(listOf(null), d.base.perfectSizes.map { it.beat })
        assertTrue(d.base.effects.isEmpty())
    }

    @Test
    fun `mirroring flips lanes and sideways swipes of every note kind`() {
        val swipes = mapOf(
            Swipe.Left to Swipe.Right, Swipe.Right to Swipe.Left, Swipe.UpLeft to Swipe.UpRight, Swipe.UpRight to Swipe.UpLeft,
            Swipe.DownLeft to Swipe.DownRight, Swipe.DownRight to Swipe.DownLeft, Swipe.Up to Swipe.Up, Swipe.Down to Swipe.Down,
        )
        for ((from, to) in swipes) assertEquals(Note.Tap(1.0, 3, to), Note.Tap(1.0, 1, from).mirrored(3))
        assertEquals(Note.Tap(1.0, 2), Note.Tap(1.0, 2).mirrored(3))
        assertEquals(
            Note.Hold(NotePoint(1.0, 3), NotePoint(2.0, 3), swipe = Swipe.Right),
            Note.Hold(NotePoint(1.0, 1), NotePoint(2.0, 1), swipe = Swipe.Left).mirrored(3),
        )
        assertEquals(
            Note.Rail(listOf(NotePoint(1.0, 3), NotePoint(2.0, 2)), swipe = Swipe.UpLeft),
            Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 2)), swipe = Swipe.UpRight).mirrored(3),
        )
    }

    @Test
    fun `a rail takes a swipe and a size`() {
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 2)))
        assertEquals(Swipe.Up, rail.withSwipe(Swipe.Up).swipe)
        assertEquals(NoteSize.SameAsNext, rail.withSize(NoteSize.SameAsNext).size)
    }

    @Test
    fun `a rail point is added halfway when the grid has no room and refused when there is none`() {
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(1.1, 2), NotePoint(1.1, 3)))
        assertEquals(NotePoint(1.05, 1), rail.withPointAfter(0, BeatSnap.Quarter)!!.points[1])
        assertNull(rail.withPointAfter(1, BeatSnap.Quarter))
        assertNull(rail.withPointAfter(5, BeatSnap.Quarter))
        assertNull(rail.withoutPoint(5))
    }

    @Test
    fun `toggling an effect adds it or takes it out but keeps one`() {
        val d = ChartDraft(chart(emptyList()).copy(effects = listOf(EffectEvent(2.0, listOf(1)))))
        val e = ChartEditor(d)
        assertFalse(e.toggleEffect(3))
        e.tool = EditTool.Mark
        e.tap(1.0, pos(2.0), view(d))
        assertTrue(e.toggleEffect(3))
        assertEquals(listOf(1, 3), d.base.effects.single().effectIds)
        assertTrue(e.toggleEffect(1))
        assertEquals(listOf(3), d.base.effects.single().effectIds)
        assertFalse(e.toggleEffect(3))
    }

    @Test
    fun `dragging a marker shows where it goes`() {
        val d = ChartDraft(chart(emptyList()).copy(sections = listOf(2.0, 8.0)))
        val e = ChartEditor(d)
        val v = view(d)
        e.tool = EditTool.Mark
        e.tap(1.0, pos(2.0), v)
        assertTrue(e.press(1.0, pos(2.0), v))
        e.drag(1.0, pos(3.0), v)
        assertEquals(3.0, e.markerDragBeat)
    }

    @Test
    fun `a marker undone away is no longer selected`() {
        val d = ChartDraft(chart(emptyList()))
        val e = ChartEditor(d)
        e.tool = EditTool.Mark
        e.tap(1.0, pos(2.0), view(d))
        assertTrue(e.createMarker(MarkerKind.Effect))
        assertEquals(Marker(MarkerKind.Effect, 2.0), e.selectedMarker)
        d.undo()
        e.sync()
        assertNull(e.selectedMarker)
    }

    @Test
    fun `pending marker range and rail points are cancelled`() {
        val (d, e) = editor()
        val v = view(d)
        e.tool = EditTool.Mark
        e.tap(1.0, pos(2.0), v)
        e.cancelMarker()
        assertNull(e.pendingMarkerBeat)
        e.startRange(v)
        e.cancelRange()
        assertNull(e.rangeStart)
        e.tool = EditTool.Rail
        e.tap(1.0, pos(1.0), v)
        e.cancelRail()
        assertTrue(e.railPoints.isEmpty())
    }

    @Test
    fun `the hold tool selects a note it lands on`() {
        val tap = Note.Tap(1.0, 1)
        val (d, e) = editor(tap)
        e.tool = EditTool.Hold
        assertFalse(e.tap(1.0, pos(1.0), view(d)))
        assertEquals(tap, e.selected)
        assertNull(e.holdStart)
    }

    @Test
    fun `dragging a note back to where it was shows no preview`() {
        val tap = Note.Tap(1.0, 1)
        val (d, e) = editor(tap)
        val v = view(d)
        e.tap(1.0, pos(1.0), v)
        assertTrue(e.press(1.0, pos(1.0), v))
        e.drag(2.0, pos(2.0), v)
        assertTrue(e.previews.isNotEmpty())
        e.drag(1.0, pos(1.0), v)
        assertTrue(e.previews.isEmpty())
        assertTrue(e.hidden.isEmpty())
    }
}
