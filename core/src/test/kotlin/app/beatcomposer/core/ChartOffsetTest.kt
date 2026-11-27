package app.beatcomposer.core

import app.beatcomposer.core.compose.ChartDraft
import app.beatcomposer.core.compose.ChartOffset
import app.beatcomposer.core.export.SongExport
import app.beatcomposer.core.model.Note
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ChartOffsetTest {
    private val chart = ChartDraft.empty().copy(
        notes = (0 until 40).map { i -> Note.Tap(4.0 + i * 0.5 + if (i % 5 == 0) 0.25 else 0.0, 1 + i % 3) },
        sections = listOf(30.0),
    )

    @Test
    fun `finds the offset an export baked into the notes`() {
        val baked = SongExport.alignToAudio(chart, 120.0, 0.134)
        // The music says about 0.125 s (its slices are 20 ms); the notes say exactly 0.134 s.
        assertEquals(0.134, ChartOffset.refine(baked, 120.0, 0.125)!!, 1e-9)
        assertEquals(0.0, ChartOffset.refine(chart, 120.0, 0.01)!!, 1e-9)
    }

    @Test
    fun `needs a few notes`() {
        assertNull(ChartOffset.refine(ChartDraft.empty(), 120.0, 0.1))
    }
}
