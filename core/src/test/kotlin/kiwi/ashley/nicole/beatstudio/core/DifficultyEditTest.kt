package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.compose.MarkerKind
import kiwi.ashley.nicole.beatstudio.core.compose.addMarker
import kiwi.ashley.nicole.beatstudio.core.compose.multiplierOf
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DifficultyEditTest {
    private val sections = listOf(16.0, 32.0, 48.0, 64.0, 80.0)
    private fun chart(d: Difficulty) = SongExport.withDefaultTimelines(ChartDraft.empty().copy(sections = sections), d)

    @Test
    fun aNewSpeedMarkerTakesTheDifficultyDefaultOfItsStage() {
        val draft = ChartDraft(chart(Difficulty.Hard), Difficulty.Hard)
        // Beat 40 is in stage 3 (32..48): Hard's third speed is 0.55, its third perfect size 0.7.
        val speed = draft.addMarker(MarkerKind.Speed, 40.0)!!
        val perfect = draft.addMarker(MarkerKind.Perfect, 40.0)!!
        assertEquals(0.55, draft.base.multiplierOf(speed))
        assertEquals(0.7, draft.base.multiplierOf(perfect))
    }

    @Test
    fun changingDifficultySwapsDefaultTablesInOneUndoStep() {
        val draft = ChartDraft(chart(Difficulty.Normal), Difficulty.Normal)
        assertTrue(draft.changeDifficulty(Difficulty.Extreme))
        assertEquals(Difficulty.Extreme, SongExport.defaultTimelinesOf(draft.base))
        draft.undo()
        assertEquals(Difficulty.Normal, SongExport.defaultTimelinesOf(draft.base))
    }

    @Test
    fun changingDifficultyKeepsHandMadeTables() {
        val custom = chart(Difficulty.Normal).let { c -> c.copy(speeds = c.speeds.map { it.copy(multiplier = 0.33) }) }
        val draft = ChartDraft(custom, Difficulty.Normal)
        assertFalse(draft.changeDifficulty(Difficulty.Hard))
        assertEquals(Difficulty.Hard, draft.difficulty)
        assertEquals(0.33, draft.base.speeds.first().multiplier)
    }
}
