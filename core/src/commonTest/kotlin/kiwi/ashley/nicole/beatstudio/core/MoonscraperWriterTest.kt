package kiwi.ashley.nicole.beatstudio.core

import kotlin.test.assertTrue
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.moonscraper.ConversionOptions
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperChart
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperWriter
import kiwi.ashley.nicole.beatstudio.core.moonscraper.SongMeta
import kotlin.test.assertEquals
import kotlin.test.Test

class MoonscraperWriterTest {
    private val chart = ChartDraft.empty().copy(
        notes = listOf(
            Note.Tap(1.0, 1),
            Note.Tap(1.5, 2, Swipe.Up),
            Note.Tap(2.0, 3, Swipe.DownLeft, NoteSize.SameAsNext),
            Note.Hold(NotePoint(3.0, 2), NotePoint(4.75, 2)),
            Note.Hold(NotePoint(5.0, 1), NotePoint(6.0, 1), swipe = Swipe.Right),
            Note.Rail(listOf(NotePoint(8.0, 1), NotePoint(9.0, 3), NotePoint(10.0, 3), NotePoint(11.0, 2)), swipe = Swipe.Up),
            Note.Tap(12.0, 1),
            Note.Tap(12.0, 3),
            Note.Tap(12.0 + 1.0 / 3, 2),
        ),
        sections = listOf(4.0, 8.0, 12.0, 16.0),
        speeds = listOf(TimedMultiplier(null, 0.7), TimedMultiplier(8.0, 0.55)),
        perfectSizes = listOf(TimedMultiplier(null, 1.0), TimedMultiplier(12.0, 0.6)),
        effects = listOf(EffectEvent(2.0, listOf(1, 14)), EffectEvent(9.0, listOf(28))),
    )

    @Test
    fun `round trips through the converter`() {
        val text = MoonscraperWriter.write(chart, bpm = 128.5, meta = SongMeta("My \"Song\"", "Me", 0.12))
        val result = MoonscraperConverter.convert(text, ConversionOptions(defaultsFor = null))
        assertEquals(emptyList<Any>(), result.issues)
        assertEquals(128.5, result.bpm)
        val back = result.chart
        assertEquals(chart.sections, back.sections)
        assertEquals(chart.speeds, back.speeds)
        assertEquals(chart.perfectSizes, back.perfectSizes)
        assertEquals(chart.effects, back.effects)
        assertEquals(chart.notes.size, back.notes.size)
        // The triplet is rounded to a tick (1/192 beat).
        for ((a, b) in chart.notes.zip(back.notes)) {
            assertEquals(a.lane, b.lane)
            assertEquals(a.startBeat, b.startBeat, 1.0 / 192)
            assertEquals(a.swipe, b.swipe)
            assertEquals(a.size, b.size)
            assertEquals(a::class, b::class)
        }
        assertEquals(chart.notes.dropLast(1), back.notes.dropLast(1))

        val song = MoonscraperChart.parse(text).song
        assertEquals("My 'Song'", song["Name"])
        assertEquals("Me", song["Artist"])
        assertEquals("0.120", song["Offset"])
    }

    @Test
    fun `notes outside lanes 1 to 5 are written as lane events`() {
        val gimmick = chart.copy(notes = listOf(Note.Tap(1.0, 6), Note.Hold(NotePoint(2.0, 7), NotePoint(3.0, 7))))
        val text = MoonscraperWriter.write(gimmick, bpm = 120.0, meta = SongMeta("S", "A", 0.0))
        assertTrue("E n6" in text)
        assertTrue("E n7+192" in text)
        assertEquals(listOf(6, 7), MoonscraperConverter.convert(text, ConversionOptions(defaultsFor = null)).chart.notes.map { it.lane })
    }
}
