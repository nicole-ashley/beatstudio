package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kotlin.test.Test
import kotlin.test.assertEquals

class ChartModelTest {
    private val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 3)))

    @Test
    fun `mapping beats moves every rail point`() {
        val chart = ChartDraft.empty().copy(notes = listOf(rail))
        assertEquals(listOf(NotePoint(2.0, 1), NotePoint(4.0, 3)), (chart.mapBeats { it * 2 }.notes.single() as Note.Rail).points)
    }

    @Test
    fun `a rail stays in its last lane after its end`() {
        assertEquals(3.0, rail.laneAt(5.0))
        assertEquals(1.0, rail.laneAt(0.0))
        assertEquals(2.0, rail.laneAt(1.5))
    }

    @Test
    fun `the highest lane counts every rail point`() {
        assertEquals(3, ChartDraft.empty().copy(notes = listOf(rail, Note.Tap(1.0, 2))).highestLane)
    }
}
