package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.proto.ChartProto
import kiwi.ashley.nicole.beatstudio.core.proto.ProtoFormatException
import kiwi.ashley.nicole.beatstudio.core.proto.ProtoWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Fields a chart reader does not know are skipped at every level, whatever their wire type. */
class ProtoUnknownFieldsTest {
    /** One unknown field of each wire type the reader can skip. */
    private fun ProtoWriter.unknown() {
        int(90, 7)
        float(91, 1f)
        bytes(92, byteArrayOf(1, 2, 3))
        varint(((93 shl 3) or 1).toLong()) // fixed64
        repeat(8) { varint(0) }
    }

    private fun chartBytes(noteType: Int = 1, extra: ProtoWriter.() -> Unit = { unknown() }) = ProtoWriter().apply {
        int(1, 508)
        string(2, "77-1")
        extra()
        packedMessages(5, listOf(Unit)) {
            int(1, noteType)
            extra()
            message(3) {
                message(1) {
                    float(1, 2f)
                    int(3, 2)
                    extra()
                }
                int(2, Swipe.Up.protoValue)
                extra()
            }
        }
        packedMessages(6, listOf(Unit)) { float(1, 8f); extra() }
        packedMessages(7, listOf(Unit)) { float(2, 1f); extra() }
        packedMessages(8, listOf(Unit)) { float(1, 4f); float(2, 0.5f); extra() }
        packedMessages(9, listOf(Unit)) { float(1, 4f); int(4, 3); extra() }
    }.toByteArray()

    @Test
    fun `unknown fields are skipped in every message`() {
        assertEquals(
            BeatstarChart(
                id = 508, interactionsId = "77-1", notes = listOf(Note.Tap(2.0, 2, Swipe.Up)), sections = listOf(8.0),
                perfectSizes = listOf(TimedMultiplier(null, 1.0)), speeds = listOf(TimedMultiplier(4.0, 0.5)),
                effects = listOf(EffectEvent(4.0, listOf(3))),
            ),
            ChartProto.decode(chartBytes()),
        )
    }

    @Test
    fun `a note of an unknown type is dropped`() {
        assertEquals(emptyList(), ChartProto.decode(chartBytes(noteType = 9)).notes)
    }

    @Test
    fun `an unsupported wire type is refused`() {
        assertFailsWith<ProtoFormatException> {
            ChartProto.decode(chartBytes { varint(((94 shl 3) or 3).toLong()) })
        }
    }

    @Test
    fun `a fixed field past the end of its message is refused`() {
        assertFailsWith<ProtoFormatException> {
            ChartProto.decode(ProtoWriter().apply { varint(((93 shl 3) or 1).toLong()); varint(0) }.toByteArray())
        }
    }
}
