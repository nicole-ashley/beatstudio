package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.proto.ChartProto
import kiwi.ashley.nicole.beatstudio.core.proto.ProtoLayout
import kotlin.test.assertEquals
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Wire-level tests: the expected bytes are written out by hand from the documented format. */
class ChartProtoTest {
    private val chart = BeatstarChart(
        id = 1,
        interactionsId = "t",
        notes = listOf(
            Note.Tap(4.0, 1),
            Note.Tap(5.0, 3, Swipe.Up, NoteSize.SameAsNext),
            Note.Hold(NotePoint(6.0, 2), NotePoint(8.0, 2)),
            Note.Rail(listOf(NotePoint(8.0, 1), NotePoint(9.0, 2)), swipe = Swipe.Right),
        ),
        sections = listOf(10.0),
        perfectSizes = listOf(TimedMultiplier(null, 1.0)),
        speeds = listOf(TimedMultiplier(null, 0.5), TimedMultiplier(8.0, 0.4)),
        effects = listOf(EffectEvent(2.0, listOf(1, 14))),
    )

    private fun hex(s: String): ByteArray = s.split(Regex("\\s+")).filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()
    private fun ByteArray.toHex() = joinToString(" ") { hex(it.toInt() and 0xFF, 2) }

    private val tapLane1 = "08 01 1a 09 0a 07 0d 00 00 80 40 18 01"
    private val tapSwipe = "08 01 1a 0b 0a 07 0d 00 00 a0 40 18 03 10 01 30 03 68 02"
    private val hold = "08 02 22 12 0a 07 0d 00 00 c0 40 18 02 0a 07 0d 00 00 00 41 18 02 30 02"
    private val railPayload = "72 14 0a 07 0d 00 00 00 41 18 01 0a 07 0d 00 00 10 41 18 02 10 04"
    private val timelines =
        "32 06 05 0d 00 00 20 41 " + // sections: 10.0
            "3a 06 05 15 00 00 80 3f " + // perfect sizes: start 1.0
            "42 11 05 15 00 00 00 3f 0a 0d 00 00 00 41 15 cd cc cc 3e " + // speeds: start 0.5, beat 8 0.4
            "4a 0a 09 0d 00 00 00 40 20 01 20 0e" // effects: beat 2, ids 1 and 14

    @Test
    fun `official layout`() {
        val expected = hex(
            "08 01 12 01 74 " +
                "2a 54 " +
                "0d $tapLane1 " + // lane 1 is omitted
                "13 $tapSwipe " +
                "18 $hold " +
                "18 08 05 $railPayload " + // rail: fields in number order, lane 1 omitted
                timelines,
        )
        assertEquals(expected.toHex(), ChartProto.encode(chart, ProtoLayout.Official).toHex())
        assertEquals(chart, ChartProto.decode(expected))
    }

    @Test
    fun `converter layout`() {
        val expected = hex(
            "08 01 12 01 74 " +
                "2a 58 " +
                "0f $tapLane1 30 01 " + // lane always written
                "13 $tapSwipe " +
                "18 $hold " +
                "1a 08 05 $railPayload 30 01 " + // rail: payload before lane
                timelines,
        )
        assertEquals(expected.toHex(), ChartProto.encode(chart, ProtoLayout.Converter).toHex())
        assertEquals(chart, ChartProto.decode(expected))
    }

    @Test
    fun `converter layout keeps an empty effects list official drops it`() {
        val noEffects = chart.copy(effects = emptyList())
        assertTrue(ChartProto.encode(noEffects, ProtoLayout.Converter).toHex().endsWith("4a 00"))
        assertFalse(ChartProto.encode(noEffects, ProtoLayout.Official).toHex().contains(" 4a "))
        assertEquals(noEffects, ChartProto.decode(ChartProto.encode(noEffects, ProtoLayout.Official)))
    }

    @Test
    fun `float32 values decode to their short decimal form`() {
        val c = chart.copy(speeds = listOf(TimedMultiplier(null, 0.7), TimedMultiplier(27.263332, 0.33)))
        assertEquals(c.speeds, ChartProto.decode(ChartProto.encode(c)).speeds)
    }
}
