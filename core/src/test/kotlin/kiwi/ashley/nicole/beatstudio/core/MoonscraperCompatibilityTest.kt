package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperCompatibility
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperProblem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MoonscraperCompatibilityTest {
    private fun chart(vararg notes: Note) = ChartDraft.empty().copy(notes = notes.toList(), sections = listOf(16.0))

    // Lane 1 until beat 3, slides to lane 2 by beat 4, stays there until beat 8.
    private val rail = Note.Rail(listOf(NotePoint(2.0, 1), NotePoint(3.0, 1), NotePoint(4.0, 2), NotePoint(8.0, 2)))

    @Test
    fun `a chart the conventions can hold has no issues`() {
        val c = chart(
            Note.Tap(1.0, 1, Swipe.Up),
            rail,
            Note.Tap(6.0, 3),
            Note.Hold(NotePoint(9.0, 2), NotePoint(10.0, 2), swipe = Swipe.Left),
            Note.Tap(11.0 + 1.0 / 3, 1),
        )
        assertEquals(emptyList<Any>(), MoonscraperCompatibility.check(c, 120.0))
    }

    @Test
    fun `a note in the lane a rail started in, after it left, is flagged`() {
        val tap = Note.Tap(6.0, 1)
        val issues = MoonscraperCompatibility.check(chart(rail, tap), 120.0)
        assertEquals(listOf(tap to MoonscraperProblem.InStartLaneOfSustain), issues.map { it.note to it.problem })
    }

    @Test
    fun `a note right after a hold ends is not flagged`() {
        val c = chart(Note.Hold(NotePoint(2.0, 1), NotePoint(3.0, 1)), Note.Tap(3.5, 1))
        assertEquals(emptyList<Any>(), MoonscraperCompatibility.check(c, 120.0))
    }

    @Test
    fun `notes that would change when read back are flagged`() {
        // The rail's end swipe and the tap share a tick and lane, so the swipe lands on the tap.
        val swiped = rail.copy(swipe = Swipe.Up)
        val tap = Note.Tap(8.0, 2)
        val issues = MoonscraperCompatibility.check(chart(swiped, tap), 120.0)
        assertEquals(setOf(swiped, tap), issues.map { it.note }.toSet())
        assertEquals(setOf(MoonscraperProblem.LostInRoundTrip), issues.map { it.problem }.toSet())
    }
}
