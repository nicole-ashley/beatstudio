package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.compose.TempoEdits
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.moonscraper.ConversionOptions
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperWriter
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TempoChangesTest {
    private val eps = 1e-9

    // 120 BPM for 8 beats (4 s), then 60 BPM.
    private val timing = SongTiming(120.0, offsetSeconds = 0.5, changes = listOf(TempoChange(8.0, 60.0)))

    @Test
    fun `maps beats across a tempo change`() {
        assertEquals(0.5, timing.secondsAt(0.0), eps)
        assertEquals(4.5, timing.secondsAt(8.0), eps)
        assertEquals(6.5, timing.secondsAt(10.0), eps)
        assertEquals(10.0, timing.beatAt(6.5), eps)
        assertEquals(-1.0, timing.beatAt(0.0), eps) // before beat 0 the first BPM applies
        assertEquals(60.0, timing.bpmAt(9.0), eps)
        assertEquals(120.0, timing.bpmAt(7.99), eps)
        assertEquals(1, timing.segmentIndexAt(5.0))
        assertEquals(4.5, timing.segmentStartSeconds(1), eps)
    }

    @Test
    fun `drops changes at beat 0 and duplicates`() {
        val t = SongTiming(100.0, changes = listOf(TempoChange(0.0, 90.0), TempoChange(4.0, 80.0), TempoChange(4.0, 70.0)))
        assertEquals(listOf(TempoChange(0.0, 100.0), TempoChange(4.0, 80.0)), t.segments)
    }

    @Test
    fun `flattening keeps every note at its song time`() {
        val chart = ChartDraft.empty().copy(
            notes = listOf(Note.Tap(4.0, 1), Note.Hold(NotePoint(8.0, 2), NotePoint(10.0, 2))),
            sections = listOf(12.0),
        )
        val flat = timing.flatten(chart)
        val single = timing.flat()
        for ((before, after) in chart.notes.zip(flat.notes)) {
            assertEquals(timing.secondsAt(before.startBeat), single.secondsAt(after.startBeat), eps)
            assertEquals(timing.secondsAt(before.endBeat), single.secondsAt(after.endBeat), eps)
        }
        assertEquals(timing.secondsAt(12.0), single.secondsAt(flat.sections[0]), eps)
        assertSame(chart, SongTiming(120.0).flatten(chart))
    }

    @Test
    fun `editing an earlier tempo keeps later changes at their song time`() {
        // The first part is really 4 beats at 60 BPM: the change at 4.5 s is now 4 beats in.
        val edited = TempoEdits.setBpm(timing, 0, 60.0)
        assertEquals(listOf(TempoChange(0.0, 60.0), TempoChange(4.0, 60.0)), edited.segments)
        assertEquals(4.5, edited.segmentStartSeconds(1), eps)
        // A small change keeps the number of beats in the segment.
        val tuned = TempoEdits.setBpm(timing, 0, 121.0)
        assertEquals(8.0, tuned.segments[1].beat, eps)
    }

    @Test
    fun `adds, moves and removes changes on whole beats`() {
        val start = SongTiming(120.0)
        val added = TempoEdits.addChange(start, 2.1) // beat 4.2
        assertEquals(listOf(TempoChange(4.0, 120.0)), added.changes)
        assertSame(added, TempoEdits.addChange(added, 1.95))
        val slower = TempoEdits.setBpm(added, 1, 90.0)
        assertEquals(90.0, slower.bpmAt(5.0), eps)
        val moved = TempoEdits.moveChange(slower, 1, 2)
        assertEquals(6.0, moved.segments[1].beat, eps)
        assertSame(moved, TempoEdits.moveChange(moved, 1, -6)) // cannot reach beat 0
        val removed = TempoEdits.removeChange(moved, 1)
        assertFalse(removed.hasChanges)
    }

    @Test
    fun `a move cannot pass the next change`() {
        val t = SongTiming(120.0, changes = listOf(TempoChange(4.0, 120.0), TempoChange(6.0, 100.0)))
        assertSame(t, TempoEdits.moveChange(t, 1, 2))
        assertEquals(5.0, TempoEdits.moveChange(t, 1, 1).segments[1].beat, eps)
    }

    @Test
    fun `chart files keep their tempo changes when asked`() {
        val chart = ChartDraft.empty().copy(notes = listOf(Note.Tap(2.0, 1), Note.Tap(10.0, 2)), sections = listOf(12.0))
        val changes = listOf(TempoChange(8.0, 60.0))
        val text = MoonscraperWriter.write(chart, 120.0, tempoChanges = changes)
        assertTrue(text.contains("1536 = B 60000"), text)

        val kept = MoonscraperConverter.convert(text, ConversionOptions(defaultsFor = null, keepTempoChanges = true))
        assertEquals(changes, kept.tempoChanges)
        assertEquals(listOf(2.0, 10.0), kept.chart.notes.map { it.startBeat })
        assertTrue(kept.hasTempo)

        // Without the option the beats are flattened to the first BPM, as before.
        val flat = MoonscraperConverter.convert(text, ConversionOptions(defaultsFor = null))
        assertEquals(listOf(2.0, 12.0), flat.chart.notes.map { it.startBeat })
        assertTrue(flat.tempoChanges.isEmpty())
    }
}
