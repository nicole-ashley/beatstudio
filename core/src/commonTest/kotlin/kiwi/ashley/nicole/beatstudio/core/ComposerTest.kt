package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.compose.BeatSnap
import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.compose.TapRecorder
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.play.Playfield
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

class ComposerTest {
    // 120 BPM: one beat every 0.5 s.
    private val timing = SongTiming(120.0)

    @Test
    fun `snaps to the grid`() {
        assertEquals(1.25, BeatSnap.Quarter.snap(1.2))
        assertEquals(1.0, BeatSnap.Beat.snap(1.4))
        assertEquals(2.0 / 3, BeatSnap.Third.snap(0.7), 1e-9)
        assertEquals(1.5, BeatSnap.Half.snap(1.6))
    }

    @Test
    fun `a short press makes a snapped tap in the touched lane`() {
        val r = TapRecorder(timing, BeatSnap.Quarter)
        r.down(1, x = 2.2, t = 1.02) // beat 2.04
        assertEquals(setOf(2), r.pressedLanes)
        assertEquals(Note.Tap(2.0, 2), r.up(1, t = 1.1))
        assertTrue(r.pressedLanes.isEmpty())
    }

    @Test
    fun `lanes outside the field are clamped`() {
        val r = TapRecorder(timing)
        r.down(1, x = 0.1, t = 0.0)
        assertEquals(1, r.up(1, 0.05)!!.lane)
        r.down(2, x = 3.9, t = 0.0)
        assertEquals(3, r.up(2, 0.05)!!.lane)
    }

    @Test
    fun `a long press makes a hold that ends on the grid`() {
        val r = TapRecorder(timing, BeatSnap.Quarter)
        r.down(1, 1.0, t = 1.0) // beat 2
        val note = r.up(1, t = 1.9) // beat 3.8
        assertEquals(Note.Hold(NotePoint(2.0, 1), NotePoint(3.75, 1)), note)
    }

    @Test
    fun `fingers still down are previewed`() {
        val r = TapRecorder(timing, BeatSnap.Quarter)
        r.down(1, 1.0, t = 1.0) // beat 2
        assertEquals(listOf(Note.Tap(2.0, 1)), r.preview(1.1))
        assertEquals(listOf(Note.Hold(NotePoint(2.0, 1), NotePoint(3.2, 1))), r.preview(1.6))
        r.move(1, 1.5, t = 1.8) // leaves lane 1 at beat 3.6
        r.move(1, 2.0, t = 2.0) // reaches lane 2 at beat 4
        val rail = r.preview(2.25).single() as Note.Rail // beat 4.5
        assertEquals(listOf(NotePoint(2.0, 1), NotePoint(3.6, 1), NotePoint(4.0, 2), NotePoint(4.5, 2)), rail.points)
    }

    @Test
    fun `swipes make swipe taps or end swipes on holds`() {
        val r = TapRecorder(timing, BeatSnap.Half)
        r.down(1, 3.0, t = 0.5)
        r.flick(1, Swipe.Left, t = 0.6)
        assertEquals(Note.Tap(1.0, 3, Swipe.Left), r.up(1, t = 0.7))

        r.down(2, 1.0, t = 2.0) // beat 4
        r.flick(2, Swipe.UpRight, t = 2.9)
        val hold = r.up(2, t = 3.0) // beat 6
        assertEquals(Note.Hold(NotePoint(4.0, 1), NotePoint(6.0, 1), swipe = Swipe.UpRight), hold)
    }

    @Test
    fun `a slow slide follows the finger`() {
        val r = TapRecorder(timing, BeatSnap.Quarter)
        r.down(1, 1.0, t = 1.0) // beat 2, lane 1
        r.move(1, 1.1, t = 1.2) // still resting
        r.move(1, 1.3, t = 1.5) // leaves at beat 3
        r.move(1, 1.6, t = 1.75) // crossing, not at the centre yet
        assertEquals(setOf(1), r.pressedLanes)
        r.move(1, 1.95, t = 2.0) // reaches lane 2 at beat 4
        assertEquals(setOf(2), r.pressedLanes)
        r.move(1, 2.3, t = 2.25) // leaves lane 2 at beat 4.5
        r.move(1, 3.0, t = 3.0) // reaches lane 3 at beat 6
        val rail = r.up(1, t = 3.5) // beat 7
        assertEquals(
            Note.Rail(
                listOf(
                    NotePoint(2.0, 1), NotePoint(3.0, 1), NotePoint(4.0, 2),
                    NotePoint(4.5, 2), NotePoint(6.0, 3), NotePoint(7.0, 3),
                ),
            ),
            rail,
        )
    }

    @Test
    fun `a wobble that comes back is not a slide`() {
        val r = TapRecorder(timing, BeatSnap.Quarter)
        r.down(1, 2.0, t = 0.0)
        r.move(1, 2.3, t = 0.2)
        r.move(1, 2.05, t = 0.4)
        r.move(1, 2.4, t = 1.0) // leaves again at beat 2
        r.move(1, 3.0, t = 1.5) // reaches lane 3 at beat 3
        val rail = r.up(1, t = 2.0) as Note.Rail
        assertEquals(listOf(NotePoint(0.0, 2), NotePoint(2.0, 2), NotePoint(3.0, 3), NotePoint(4.0, 3)), rail.points)
    }

    @Test
    fun `a slide that snaps to one grid step keeps one step`() {
        val r = TapRecorder(timing, BeatSnap.Quarter)
        r.down(1, 3.0, t = 1.0) // beat 2, lane 3
        r.move(1, 2.8, t = 1.0) // leaves at once
        r.move(1, 2.0, t = 1.2) // reaches lane 2 0.2 s later, beat 2.4 snaps to 2.5
        val rail = r.up(1, t = 1.25)
        assertEquals(Note.Rail(listOf(NotePoint(2.0, 3), NotePoint(2.5, 2))), rail)
    }

    @Test
    fun `a sideways swipe that crosses a lane stays a swipe tap`() {
        val r = TapRecorder(timing, BeatSnap.Quarter)
        r.down(1, 1.4, t = 1.0)
        r.move(1, 1.6, t = 1.05) // crossed into lane 2 during the flick
        r.flick(1, Swipe.Right, t = 1.1)
        assertEquals(Note.Tap(2.0, 1, Swipe.Right), r.up(1, t = 1.15))
    }

    @Test
    fun `a sideways flick without lifting is a rail step`() {
        val r = TapRecorder(timing, BeatSnap.Quarter)
        r.down(1, 1.0, t = 1.0) // beat 2, lane 1
        r.move(1, 1.3, t = 1.44) // leaves lane 1
        r.move(1, 1.9, t = 1.48) // reaches lane 2 near beat 3, quickly
        r.flick(1, Swipe.Right, t = 1.5)
        val rail = r.up(1, t = 2.5) // still holding a second later: beat 5
        assertEquals(Note.Rail(listOf(NotePoint(2.0, 1), NotePoint(3.0, 1), NotePoint(3.0, 2), NotePoint(5.0, 2))), rail)
    }

    @Test
    fun `a rail can end with a swipe`() {
        val r = TapRecorder(timing, BeatSnap.Half)
        r.down(1, 1.0, t = 0.0)
        r.move(1, 1.5, t = 0.25) // leaves at beat 0.5
        r.move(1, 2.0, t = 0.5) // reaches lane 2 at beat 1
        r.flick(1, Swipe.Up, t = 1.4)
        val rail = r.up(1, t = 1.5) // beat 3
        assertEquals(
            Note.Rail(listOf(NotePoint(0.0, 1), NotePoint(0.5, 1), NotePoint(1.0, 2), NotePoint(3.0, 2)), swipe = Swipe.Up),
            rail,
        )
    }

    @Test
    fun `measures how late touches are against the beat`() {
        val r = TapRecorder(timing, BeatSnap.Quarter)
        // Taps 70 ms after each beat, plus one off-beat tap that is ignored.
        for (i in 0 until 8) {
            r.down(i.toLong(), 1.0, i * 0.5 + 0.07)
            r.up(i.toLong(), i * 0.5 + 0.1)
        }
        r.down(99, 1.0, 4.25)
        assertEquals(8, r.calibrationTapCount)
        assertEquals(0.07, r.measuredLateness!!, 1e-9)
        // A 70 ms late tap at 1/4 snap lands a whole step late without correction...
        r.down(100, 1.0, 5.07)
        assertEquals(10.25, r.up(100, 5.1)!!.startBeat)
        // ...and on the beat once the lateness is taken off the touch times (the tap delay).
        val delay = r.measuredLateness!!
        r.down(101, 1.0, 5.57 - delay)
        assertEquals(11.0, r.up(101, 5.6 - delay)!!.startBeat)
    }

    @Test
    fun `audio offset shifts the grid`() {
        val r = TapRecorder(SongTiming(120.0, offsetSeconds = 0.25), BeatSnap.Beat)
        r.down(1, 1.0, t = 1.25)
        assertEquals(2.0, r.up(1, 1.3)!!.startBeat)
    }

    @Test
    fun `chords keep one note per lane`() {
        val r = TapRecorder(timing)
        r.down(1, 1.0, 1.0)
        r.down(2, 3.0, 1.01)
        assertEquals(setOf(1, 3), r.pressedLanes)
        assertEquals(Note.Tap(2.0, 3), r.up(2, 1.05))
        assertEquals(Note.Tap(2.0, 1), r.up(1, 1.06))
    }

    @Test
    fun `draft adds replaces removes undoes and redoes`() {
        val d = ChartDraft(ChartDraft.empty())
        assertFalse(d.isDirty)
        d.add(Note.Tap(2.0, 1))
        d.add(Note.Tap(1.0, 2))
        assertEquals(listOf(Note.Tap(1.0, 2), Note.Tap(2.0, 1)), d.notes)
        d.add(Note.Tap(2.0, 1, Swipe.Up)) // same beat and lane: replaces
        assertEquals(listOf(Note.Tap(1.0, 2), Note.Tap(2.0, 1, Swipe.Up)), d.notes)
        d.remove(Note.Tap(1.0, 2))
        assertEquals(listOf(Note.Tap(2.0, 1, Swipe.Up)), d.notes)
        d.undo()
        d.undo()
        assertEquals(listOf(Note.Tap(1.0, 2), Note.Tap(2.0, 1)), d.notes)
        d.redo()
        assertEquals(listOf(Note.Tap(1.0, 2), Note.Tap(2.0, 1, Swipe.Up)), d.notes)
        assertTrue(d.isDirty)
        d.markSaved()
        assertFalse(d.isDirty)
    }

    @Test
    fun `a new hold replaces taps it covers in its lane only`() {
        val d = ChartDraft(ChartDraft.empty())
        d.add(Note.Tap(3.0, 1))
        d.add(Note.Tap(3.0, 2))
        d.add(Note.Hold(NotePoint(2.0, 1), NotePoint(4.0, 1)))
        assertEquals(listOf(Note.Hold(NotePoint(2.0, 1), NotePoint(4.0, 1)), Note.Tap(3.0, 2)), d.notes)
        // A tap inside an existing hold replaces the hold.
        d.add(Note.Tap(3.5, 1))
        assertEquals(listOf(Note.Tap(3.0, 2), Note.Tap(3.5, 1)), d.notes)
        // A tap after a hold's end keeps it.
        d.add(Note.Hold(NotePoint(5.0, 3), NotePoint(6.0, 3)))
        d.add(Note.Tap(6.5, 3))
        assertEquals(4, d.notes.size)
    }

    @Test
    fun `a rail only covers the lane it is in not the lane it started in`() {
        // Lane 1 until beat 3, slides to lane 2 by beat 4, stays there until beat 8.
        val rail = Note.Rail(listOf(NotePoint(2.0, 1), NotePoint(3.0, 1), NotePoint(4.0, 2), NotePoint(8.0, 2)))
        val d = ChartDraft(ChartDraft.empty())
        d.add(rail)
        // A tap in the start lane after the rail has left it keeps the rail.
        d.add(Note.Tap(6.0, 1))
        assertEquals(listOf(rail, Note.Tap(6.0, 1)), d.notes)
        // A tap in the start lane while the rail is still there replaces it.
        d.add(Note.Tap(2.5, 1))
        assertEquals(listOf(Note.Tap(2.5, 1), Note.Tap(6.0, 1)), d.notes)
        d.undo()
        // A tap in the lane the rail has moved to replaces it.
        d.add(Note.Tap(7.0, 2))
        assertEquals(listOf(Note.Tap(6.0, 1), Note.Tap(7.0, 2)), d.notes)
        d.undo()
        d.undo()
        // A new rail replaces a tap on its path, but not one in its start lane after it left.
        d.clear()
        d.add(Note.Tap(5.0, 2))
        d.add(Note.Tap(5.0, 1))
        d.add(rail)
        assertEquals(listOf(rail, Note.Tap(5.0, 1)), d.notes)
    }

    @Test
    fun `changing the tempo keeps notes at their song time`() {
        val d = ChartDraft(ChartDraft.empty().copy(sections = listOf(8.0)))
        d.add(Note.Tap(2.0, 1))
        d.add(Note.Hold(NotePoint(4.0, 2), NotePoint(6.0, 2)))
        val old = SongTiming(120.0)
        val new = SongTiming(100.0, offsetSeconds = 0.1)
        d.remapBeats { new.beatAt(old.secondsAt(it)) }
        assertEquals(old.secondsAt(2.0), new.secondsAt(d.notes[0].startBeat), 1e-9)
        assertEquals(old.secondsAt(6.0), new.secondsAt(d.notes[1].endBeat), 1e-9)
        assertEquals(old.secondsAt(8.0), new.secondsAt(d.toChart().sections.single()), 1e-9)
        // Undo history is remapped too.
        d.undo()
        assertEquals(old.secondsAt(2.0), new.secondsAt(d.notes.single().startBeat), 1e-9)
    }

    @Test
    fun `a new chart has no stage ends and the first stage's timelines`() {
        val d = ChartDraft(ChartDraft.empty(), Difficulty.Hard)
        d.add(Note.Tap(10.0, 1))
        val chart = d.toChart()
        assertTrue(chart.sections.isEmpty())
        assertEquals(listOf(TimedMultiplier(null, 0.7)), chart.speeds)
        assertEquals(1, chart.perfectSizes.size)
        assertEquals(null, chart.perfectSizes.single().beat)
        assertEquals(listOf(Note.Tap(10.0, 1)), chart.notes)
    }

    @Test
    fun `a loaded chart keeps its own stages and timelines`() {
        val base = ChartDraft.empty().copy(sections = listOf(8.0), speeds = listOf(TimedMultiplier(null, 0.9)))
        val d = ChartDraft(base)
        d.add(Note.Tap(1.0, 1))
        val chart = d.toChart()
        assertEquals(listOf(8.0), chart.sections)
        assertEquals(listOf(TimedMultiplier(null, 0.9)), chart.speeds)
    }

    @Test
    fun `an empty new chart stays empty`() {
        val chart = ChartDraft(ChartDraft.empty()).toChart()
        assertTrue(chart.sections.isEmpty())
        assertTrue(chart.notes.isEmpty())
    }

    @Test
    fun `playfield finds the note under a touch`() {
        val chart = ChartDraft.empty().copy(
            notes = listOf(Note.Tap(2.0, 1), Note.Tap(2.0, 2), Note.Hold(NotePoint(4.0, 3), NotePoint(8.0, 3))),
            speeds = listOf(TimedMultiplier(null, 1.0)),
        )
        val pf = Playfield(chart, timing, approachSecondsPerUnit = 2.0) // 0.5 units per second
        // At t = 0.5 s, beat 2 (1.0 s) is 0.25 units up the track.
        assertEquals(Note.Tap(2.0, 2), pf.noteAt(lane = 2, position = 0.27, songSeconds = 0.5))
        assertNull(pf.noteAt(lane = 2, position = 0.5, songSeconds = 0.5))
        // Inside the hold's span.
        assertEquals(chart.notes[2], pf.noteAt(lane = 3, position = 0.9, songSeconds = 0.5))
    }

    @Test
    fun `a finger lifted on its way into another lane ends the rail there`() {
        val r = TapRecorder(timing, BeatSnap.Quarter)
        r.down(1, 1.0, t = 1.0) // beat 2
        r.move(1, 1.7, t = 1.5) // into lane 2, short of its centre
        val note = r.up(1, t = 2.0)
        assertEquals(Note.Rail::class, note!!::class)
        assertEquals(2, (note as Note.Rail).points.last().lane)
    }

    @Test
    fun `calibration taps are counted and reset`() {
        val r = TapRecorder(timing)
        r.down(1, 1.0, t = 1.01)
        r.up(1, 1.05)
        assertEquals(1, r.calibrationTapCount)
        r.resetCalibration()
        assertEquals(0, r.calibrationTapCount)
        assertNull(r.measuredLateness)
    }

    @Test
    fun `diagonal flicks are ignored on charts that are not deluxe`() {
        val r = TapRecorder(timing).apply { deluxe = false }
        r.down(1, 2.0, t = 1.0)
        r.flick(1, Swipe.UpLeft, 1.05)
        assertNull(r.up(1, 1.1)!!.swipe)
        r.down(1, 2.0, t = 2.0)
        r.flick(1, Swipe.Up, 2.05)
        assertEquals(Swipe.Up, r.up(1, 2.1)!!.swipe)
    }
}
