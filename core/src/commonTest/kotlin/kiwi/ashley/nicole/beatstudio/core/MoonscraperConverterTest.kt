package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.moonscraper.ChartParseException
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.moonscraper.ConversionOptions
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperChart
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.moonscraper.RailMode
import kiwi.ashley.nicole.beatstudio.core.proto.ChartProto
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class MoonscraperConverterTest {
    private fun convert(name: String, options: ConversionOptions = ConversionOptions()) =
        MoonscraperConverter.convert(TestResources.text("charts/$name.chart"), options)

    @Test
    fun `parses song metadata and tempo`() {
        val chart = MoonscraperChart.parse(TestResources.text("charts/basic.chart"))
        assertEquals(192, chart.resolution)
        assertEquals("Test Song", chart.song["Name"])
        assertEquals(120.0, chart.tempos.single().bpm)
    }

    @Test
    fun `converts taps swipes sizes holds and timelines`() {
        val result = convert("basic")
        assertEquals(emptyList<Any>(), result.errors)
        assertEquals(120.0, result.bpm)
        val c = result.chart
        assertEquals(
            listOf(
                Note.Tap(1.0, 1),
                Note.Tap(2.0, 2, Swipe.Up),
                Note.Tap(3.0, 3, size = NoteSize.SameAsNext),
                Note.Hold(NotePoint(4.0, 1), NotePoint(6.0, 1), 1, Swipe.Down),
                Note.Tap(7.0, 2),
                Note.Tap(8.0, 3, Swipe.UpLeft),
                Note.Tap(9.0, 1, size = NoteSize.SameAsPrevious),
                Note.Tap(10.0, 2, size = NoteSize.SameAsPrevious),
                Note.Tap(11.0, 3, size = NoteSize.SameAsPrevious),
            ),
            c.notes,
        )
        assertEquals(listOf(4.0, 8.0, 12.0), c.sections)
        assertEquals(listOf(TimedMultiplier(null, 0.7), TimedMultiplier(8.0, 0.55)), c.speeds)
        assertEquals(listOf(TimedMultiplier(null, 0.9)), c.perfectSizes)
        assertEquals(listOf(EffectEvent(2.0, listOf(1, 14)), EffectEvent(6.0, listOf(28))), c.effects)
        assertEquals(508, c.id)
        assertEquals("77-1", c.interactionsId)
    }

    @Test
    fun `builds rails with the start-lane system and adds the end point`() {
        val result = convert("rails")
        assertEquals(emptyList<Any>(), result.errors)
        val rails = result.chart.notes.filterIsInstance<Note.Rail>()
        assertEquals(2, rails.size)
        assertEquals(
            listOf(0.0 to 1, 2.0 to 1, 3.0 to 2, 4.0 to 2, 5.0 to 3, 6.0 to 3, 7.0 to 2, 8.0 to 2),
            rails[0].points.map { it.beat to it.lane },
        )
        assertEquals(Swipe.Right, rails[0].swipe)
        assertEquals(listOf(10.0 to 3, 11.0 to 2, 14.0 to 2), rails[1].points.map { it.beat to it.lane })
        assertEquals(3, rails[1].lane)
        // n1 adds a tap in lane 1 while the second rail is active.
        assertTrue(result.chart.notes.contains(Note.Tap(11.0, 1)))
        assertEquals(1.5, rails[0].laneAt(2.5), 1e-9)
    }

    @Test
    fun `legacy rails follow the current lane`() {
        val legacy = convert("legacy-rails", ConversionOptions(railMode = RailMode.Legacy))
        assertEquals(emptyList<Any>(), legacy.errors)
        val rail = legacy.chart.notes.single() as Note.Rail
        assertEquals(listOf(0.0 to 1, 1.0 to 1, 2.0 to 2, 3.0 to 3, 4.0 to 3), rail.points.map { it.beat to it.lane })

        val modern = convert("legacy-rails")
        assertEquals(1, modern.errors.size, "h2>3 has no hold that started in lane 2")
    }

    @Test
    fun `flattens tempo changes to the first BPM`() {
        val result = convert("tempo-change")
        assertEquals(listOf(2.0, 4.0, 5.0, 6.0), result.chart.notes.map { it.startBeat })
        assertEquals(listOf(6.0), result.chart.sections)
        assertTrue(result.warnings.any { "flattened" in it.message })
    }

    @Test
    fun `adds default speeds and perfect sizes when the chart has none`() {
        val result = convert("tempo-change", ConversionOptions(defaultsFor = Difficulty.Hard))
        assertEquals(listOf(TimedMultiplier(null, 0.7)), result.chart.speeds)
        assertEquals(listOf(TimedMultiplier(null, 0.9)), result.chart.perfectSizes)
    }

    @Test
    fun `reports unknown effects and stray swipes`() {
        val text = TestResources.text("charts/basic.chart")
            .replace("\"MegaDrop\"", "\"NotAnEffect\"")
            .replace("1536 = E ul3", "1536 = E ul1")
        val result = MoonscraperConverter.convert(text)
        assertEquals(2, result.errors.size)
    }

    @Test
    fun `converted charts survive a protobuf round trip`() {
        for (name in listOf("basic", "rails", "tempo-change")) {
            val chart = convert(name).chart
            val decoded = ChartProto.decode(ChartProto.encode(chart))
            assertEquals(chart.notes.size, decoded.notes.size)
            // Offsets are stored as float32; integral beats survive exactly.
            assertEquals(chart, decoded)
        }
    }

    @Test
    fun `an unknown event is a warning`() {
        val text = TestResources.text("charts/basic.chart").replace("  0 = E s070,p090", "  0 = E s070,p090\n  192 = E frobnicate")
        val issue = MoonscraperConverter.convert(text, ConversionOptions()).issues.single { "frobnicate" in it.message }
        assertEquals(192L, issue.tick)
        assertFalse(issue.isError)
    }

    @Test
    fun `a chart without a resolution is refused`() {
        val text = TestResources.text("charts/basic.chart").replace("Resolution = 192", "Resolution = 0")
        assertFailsWith<ChartParseException> { MoonscraperChart.parse(text) }
    }
}
