package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.compose.ChartCheck
import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.compose.ChartStats
import kiwi.ashley.nicole.beatstudio.core.compose.CheckLimits
import kiwi.ashley.nicole.beatstudio.core.compose.IssueKind
import kiwi.ashley.nicole.beatstudio.core.compose.NoteCounts
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

class ChartStatsTest {
    // 120 BPM: one beat is 0.5 s.
    private val timing = SongTiming(120.0)

    private fun chart(notes: List<Note>, sections: List<Double> = emptyList()): BeatstarChart =
        ChartDraft.empty().copy(notes = notes, sections = sections)

    private fun hold(from: Double, to: Double, lane: Int, swipe: Swipe? = null) =
        Note.Hold(NotePoint(from, lane), NotePoint(to, lane), swipe = swipe)

    @Test
    fun `notes are counted by kind and by stage`() {
        val c = chart(
            listOf(
                Note.Tap(0.0, 1), Note.Tap(1.0, 2, Swipe.Up), hold(2.0, 3.0, 3),
                // Exactly on the first stage end: it belongs to stage 1.
                Note.Tap(4.0, 1),
                Note.Rail(listOf(NotePoint(5.0, 1), NotePoint(6.0, 3))), Note.Tap(7.0, 2),
                // After the last stage end.
                Note.Tap(9.0, 2),
            ),
            sections = listOf(4.0, 8.0),
        )
        val stats = ChartStats.of(c, timing)
        assertEquals(NoteCounts(taps = 4, swipes = 1, holds = 1, rails = 1), stats.counts)
        assertEquals(7, stats.counts.total)
        assertEquals(2, stats.stages.size)

        val (first, second) = stats.stages
        assertEquals(NoteCounts(taps = 2, swipes = 1, holds = 1), first.counts)
        assertEquals(0.0, first.startSeconds, 1e-9)
        assertEquals(2.0, first.endSeconds, 1e-9)
        assertEquals(2.0, first.notesPerSecond, 1e-9) // 4 notes in 2 s
        assertEquals(NoteCounts(taps = 1, rails = 1), second.counts)
        assertEquals(4.0, second.startBeat, 1e-9)
        assertEquals(1.0, second.notesPerSecond, 1e-9) // 2 notes in 2 s
        assertEquals(NoteCounts(taps = 1), stats.afterLastStage)
    }

    @Test
    fun `a chart without stage ends is one stage`() {
        val stats = ChartStats.of(chart(listOf(Note.Tap(0.0, 1), Note.Tap(2.0, 2))), timing)
        assertEquals(1, stats.stages.size)
        assertEquals(2, stats.stages.single().counts.total)
        assertEquals(NoteCounts(), stats.afterLastStage)
    }

    @Test
    fun `an empty chart has no density`() {
        val stats = ChartStats.of(chart(emptyList()), timing)
        assertEquals(0, stats.counts.total)
        assertEquals(0.0, stats.peakNotesPerSecond)
        assertNull(stats.peakSeconds)
        assertEquals(0.0, stats.notesPerSecond)
        assertEquals(0.0, stats.densityAt(1.0))
        assertTrue(stats.densityCurve(0.0, 10.0, 5).all { it == 0.0 })
    }

    @Test
    fun `chords count each moment once`() {
        val c = chart(listOf(Note.Tap(0.0, 1), Note.Tap(0.0, 3), Note.Tap(1.0, 2), Note.Tap(2.0, 1), Note.Tap(2.0, 2)))
        assertEquals(2, ChartStats.of(c, timing).chords)
    }

    @Test
    fun `density peaks where the notes are closest`() {
        // A note per beat (2 per second) for 8 beats, then a note per quarter beat (8 per second) for 4 beats.
        val slow = (0 until 8).map { Note.Tap(it.toDouble(), 1 + it % 3) }
        val fast = (0 until 16).map { Note.Tap(8.0 + it * 0.25, 1 + it % 3) }
        val stats = ChartStats.of(chart(slow + fast, sections = listOf(7.5, 12.0)), timing, windowSeconds = 2.0)
        assertEquals(8.0, stats.peakNotesPerSecond, 1e-9)
        assertEquals(4.0, stats.peakSeconds!!, 1e-9)
        assertEquals(8.0, stats.stages[1].peakNotesPerSecond, 1e-9)
        // Around the middle of the slow part, and of the fast part.
        assertEquals(2.0, stats.densityAt(2.0), 1e-9)
        assertEquals(8.0, stats.densityAt(5.0), 1e-9)
        val curve = stats.densityCurve(0.0, 6.0, 3) // samples at 1, 3 and 5 s
        assertEquals(3, curve.size)
        assertEquals(2.0, curve[0], 1e-9)
        assertEquals(8.0, curve[2], 1e-9)
    }

    @Test
    fun `the peak matches the too dense check`() {
        // 6 notes per second for 16 seconds: over Normal's limit.
        val notes = (0 until 96).map { Note.Tap(it / 3.0, 1 + it % 3) }
        val c = chart(notes)
        val stats = ChartStats.of(c, timing, CheckLimits.of(Difficulty.Normal).densityWindowSeconds)
        assertTrue(stats.peakNotesPerSecond > CheckLimits.of(Difficulty.Normal).maxNotesPerSecond)
        assertTrue(ChartCheck.check(c, timing, Difficulty.Normal, false).any { it.kind == IssueKind.TooDense })
    }

    @Test
    fun `times follow tempo changes`() {
        // 120 BPM, then 60 BPM from beat 4: beat 8 is at 2 + 4 = 6 s.
        val t = SongTiming(120.0, changes = listOf(TempoChange(4.0, 60.0)))
        val stats = ChartStats.of(chart(listOf(Note.Tap(0.0, 1), Note.Tap(8.0, 1)), sections = listOf(8.0)), t)
        assertEquals(6.0, stats.stages.single().endSeconds, 1e-9)
        assertEquals(6.0, stats.lastNoteSeconds!!, 1e-9)
    }

    @Test
    fun `notes per second span the first note to the last`() {
        val stats = ChartStats.of(chart(listOf(Note.Tap(0.0, 1), Note.Tap(2.0, 2), Note.Tap(4.0, 3))), timing)
        assertEquals(3 / (stats.lastNoteSeconds!! - stats.firstNoteSeconds!!), stats.notesPerSecond, 1e-9)
        assertEquals(0.0, ChartStats.of(chart(listOf(Note.Tap(1.0, 1))), timing).notesPerSecond)
        val stage = stats.stages.single()
        assertEquals(stage.endSeconds - stage.startSeconds, stage.lengthSeconds, 1e-9)
    }

    @Test
    fun `note counts add up kind by kind`() {
        assertEquals(NoteCounts(3, 5, 7, 9), NoteCounts(1, 2, 3, 4) + NoteCounts(2, 3, 4, 5))
    }
}
