package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.compose.ChartCheck
import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.compose.IssueKind
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class ChartCheckTest {
    // 120 BPM: one beat is 0.5 s.
    private val timing = SongTiming(120.0)

    private fun chart(vararg notes: Note, sections: List<Double> = emptyList()): BeatstarChart =
        ChartDraft.empty().copy(notes = notes.toList(), sections = sections)

    private fun kinds(chart: BeatstarChart, difficulty: Difficulty = Difficulty.Normal, deluxe: Boolean = false) =
        ChartCheck.check(chart, timing, difficulty, deluxe).map { it.kind }

    private fun hold(from: Double, to: Double, lane: Int, swipe: Swipe? = null) =
        Note.Hold(NotePoint(from, lane), NotePoint(to, lane), swipe = swipe)

    @Test
    fun `a clean chart has no issues`() {
        val c = chart(
            Note.Tap(0.0, 1), Note.Tap(1.0, 2), Note.Tap(2.0, 3),
            hold(3.0, 5.0, 1), Note.Tap(4.0, 3), Note.Tap(6.0, 1, Swipe.Up),
        )
        assertEquals(emptyList<IssueKind>(), kinds(c))
    }

    @Test
    fun `notes too close in one lane depend on the difficulty`() {
        // A quarter beat apart: 125 ms.
        val c = chart(Note.Tap(0.0, 2), Note.Tap(0.25, 2))
        assertEquals(listOf(IssueKind.TooClose), kinds(c, Difficulty.Normal))
        assertEquals(listOf(IssueKind.TooClose), kinds(c, Difficulty.Hard))
        assertEquals(emptyList<IssueKind>(), kinds(c, Difficulty.Extreme))
        // In different lanes they are fine.
        assertEquals(emptyList<IssueKind>(), kinds(chart(Note.Tap(0.0, 1), Note.Tap(0.25, 2))))
        val issue = ChartCheck.check(c, timing, Difficulty.Normal, false).single()
        assertEquals(Note.Tap(0.25, 2), issue.note)
        assertEquals(2, issue.lane)
    }

    @Test
    fun `a note inside a hold overlaps it`() {
        val c = chart(hold(0.0, 2.0, 2), Note.Tap(1.0, 2))
        val issues = ChartCheck.check(c, timing, Difficulty.Normal, false)
        assertEquals(listOf(IssueKind.Overlap), issues.map { it.kind })
        assertEquals(Note.Tap(1.0, 2), issues.single().note)
        assertEquals(listOf(IssueKind.Overlap), kinds(chart(Note.Tap(1.0, 2), Note.Tap(1.0, 2))))
    }

    @Test
    fun `a rail overlaps notes in the lane it passes through`() {
        val rail = Note.Rail(listOf(NotePoint(0.0, 1), NotePoint(2.0, 3)))
        assertEquals(listOf(IssueKind.Overlap), kinds(chart(rail, Note.Tap(1.0, 2)), deluxe = true))
        assertEquals(emptyList<IssueKind>(), kinds(chart(rail, Note.Tap(1.0, 3)), deluxe = true))
    }

    @Test
    fun `a swipe right after a hold in its lane is flagged`() {
        // 0.25 beat = 125 ms, and 0.5 beat = 250 ms: both under Normal's 350 ms.
        assertEquals(listOf(IssueKind.SwipeAfterHold), kinds(chart(hold(0.0, 1.0, 2), Note.Tap(1.5, 2, Swipe.Up))))
        assertEquals(listOf(IssueKind.SwipeAfterHold), kinds(chart(hold(0.0, 1.0, 2, Swipe.Left), Note.Tap(1.5, 2))))
        // A plain tap there is fine (250 ms is the lane gap), and so is a swipe a beat later.
        assertEquals(emptyList<IssueKind>(), kinds(chart(hold(0.0, 1.0, 2), Note.Tap(1.5, 2))))
        assertEquals(emptyList<IssueKind>(), kinds(chart(hold(0.0, 1.0, 2), Note.Tap(2.0, 2, Swipe.Up))))
    }

    @Test
    fun `three notes at once need three thumbs`() {
        assertEquals(listOf(IssueKind.TooManyAtOnce), kinds(chart(Note.Tap(1.0, 1), Note.Tap(1.0, 2), Note.Tap(1.0, 3))))
        assertEquals(listOf(IssueKind.TooManyAtOnce), kinds(chart(hold(0.0, 2.0, 1), Note.Tap(1.0, 2), Note.Tap(1.0, 3))))
        assertEquals(emptyList<IssueKind>(), kinds(chart(hold(0.0, 2.0, 1), Note.Tap(1.0, 2))))
    }

    @Test
    fun `too many notes per second is one issue per stretch`() {
        // Triplets (6 per second) across the lanes for 8 seconds, then a calm part.
        val fast = (0 until 48).map { Note.Tap(it / 3.0, it % 3 + 1) }
        val calm = (0 until 8).map { Note.Tap(20.0 + it * 2, 2) }
        val c = chart(*(fast + calm).toTypedArray())
        val dense = ChartCheck.check(c, timing, Difficulty.Normal, false).filter { it.kind == IssueKind.TooDense }
        assertEquals(1, dense.size)
        assertEquals(0.0, dense.single().beat)
        assertTrue(dense.single().endBeat >= 15.0)
        // Fine on Extreme.
        assertEquals(emptyList<IssueKind>(), kinds(c, Difficulty.Extreme))
    }

    @Test
    fun `Deluxe features lanes and the last stage`() {
        val rail = Note.Rail(listOf(NotePoint(0.0, 1), NotePoint(1.0, 2)))
        val diagonal = Note.Tap(3.0, 2, Swipe.UpLeft)
        assertEquals(listOf(IssueKind.DeluxeOnly, IssueKind.DeluxeOnly), kinds(chart(rail, diagonal)))
        assertEquals(emptyList<IssueKind>(), kinds(chart(rail, diagonal), deluxe = true))
        assertEquals(listOf(IssueKind.OutsideLanes), kinds(chart(Note.Tap(0.0, 4))))
        // With fewer than 5 stages the export ends the song on the last note, so nothing is after it.
        assertEquals(emptyList<IssueKind>(), kinds(chart(Note.Tap(0.0, 1), Note.Tap(9.0, 1), sections = listOf(8.0))))
        val five = listOf(2.0, 4.0, 6.0, 7.0, 8.0)
        assertEquals(listOf(IssueKind.AfterLastStage), kinds(chart(Note.Tap(0.0, 1), Note.Tap(9.0, 1), sections = five)))
    }

    @Test
    fun `gaps are measured in time so they follow tempo changes`() {
        // Half a beat apart: 250 ms at 120 BPM is fine on Normal, 125 ms at 240 BPM is not.
        val c = chart(Note.Tap(8.0, 2), Note.Tap(8.5, 2))
        assertEquals(emptyList<IssueKind>(), ChartCheck.check(c, timing, Difficulty.Normal, false).map { it.kind })
        val faster = SongTiming(120.0, changes = listOf(kiwi.ashley.nicole.beatstudio.core.play.TempoChange(4.0, 240.0)))
        assertEquals(listOf(IssueKind.TooClose), ChartCheck.check(c, faster, Difficulty.Normal, false).map { it.kind })
    }
}
