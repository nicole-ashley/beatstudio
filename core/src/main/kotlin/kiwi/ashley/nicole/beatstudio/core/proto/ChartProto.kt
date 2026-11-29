package kiwi.ashley.nicole.beatstudio.core.proto

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier

/**
 * Field layout differences seen in real charts. Both decode the same way;
 * they only matter when you want byte-identical output.
 */
enum class ProtoLayout {
    /** As in the game's own charts: fields in number order, lane omitted when it is 1, no empty lists. */
    Official,

    /** As written by the community converter: payload before lane, lane always written, empty effects kept. */
    Converter,
}

/**
 * Encoder and decoder for the ChartProto message (the bytes of the chart TextAsset).
 *
 * Field numbers:
 * - Chart: 1 id, 2 interactions id, 5 notes, 6 sections, 7 perfect sizes, 8 speeds, 9 effects.
 *   Lists 5 to 9 use the packed message list layout (one field holding length-prefixed items).
 * - Note: 1 type (1 tap, 2 hold, 5 rail), 3 single, 4 long, 14 rail, 6 lane, 13 size.
 * - Single / long / rail payload: 1 point (repeated for long and rail), 2 swipe.
 * - Point: 1 offset (float32 beats), 2 sizes (unused), 3 lane.
 * - Section: 1 offset. Speed / perfect size: 1 offset (absent = start), 2 multiplier. Effect: 1 offset, 4 ids.
 */
object ChartProto {
    private const val TYPE_TAP = 1
    private const val TYPE_HOLD = 2
    private const val TYPE_RAIL = 5

    fun decode(bytes: ByteArray): BeatstarChart {
        val r = ProtoReader(bytes)
        var id = 0
        var interactionsId = ""
        val notes = mutableListOf<Note>()
        val sections = mutableListOf<Double>()
        val perfectSizes = mutableListOf<TimedMultiplier>()
        val speeds = mutableListOf<TimedMultiplier>()
        val effects = mutableListOf<EffectEvent>()
        while (r.hasMore) {
            val (field, wire) = r.readTag()
            when (field) {
                1 -> id = r.readInt()
                2 -> interactionsId = r.readString()
                5 -> r.readPackedMessages().mapNotNullTo(notes, ::decodeNote)
                6 -> r.readPackedMessages().mapTo(sections) { decodeSection(it) }
                7 -> r.readPackedMessages().mapTo(perfectSizes, ::decodeMultiplier)
                8 -> r.readPackedMessages().mapTo(speeds, ::decodeMultiplier)
                9 -> r.readPackedMessages().mapTo(effects, ::decodeEffect)
                else -> r.skip(wire)
            }
        }
        return BeatstarChart(id, interactionsId, notes, sections, perfectSizes, speeds, effects)
    }

    fun encode(chart: BeatstarChart, layout: ProtoLayout = ProtoLayout.Official): ByteArray {
        val w = ProtoWriter()
        w.int(1, chart.id)
        w.string(2, chart.interactionsId)
        w.packedMessages(5, chart.notes) { encodeNote(it, layout) }
        w.packedMessages(6, chart.sections) { float(1, it.toFloat()) }
        w.packedMessages(7, chart.perfectSizes) { encodeMultiplier(it) }
        w.packedMessages(8, chart.speeds) { encodeMultiplier(it) }
        if (chart.effects.isNotEmpty() || layout == ProtoLayout.Converter) {
            w.packedMessages(9, chart.effects) { effect ->
                float(1, effect.beat.toFloat())
                effect.effectIds.forEach { int(4, it) }
            }
        }
        return w.toByteArray()
    }

    // --- decoding ---

    private class Payload(val points: MutableList<NotePoint> = mutableListOf(), var swipe: Swipe? = null)

    private fun decodeNote(r: ProtoReader): Note? {
        var type = 0
        var lane = 1 // proto default: omitted when 1
        var size: NoteSize? = null
        var payload: Payload? = null
        while (r.hasMore) {
            val (field, wire) = r.readTag()
            when (field) {
                1 -> type = r.readInt()
                3, 4, 14 -> payload = decodePayload(r.readMessage())
                6 -> lane = r.readInt()
                13 -> size = NoteSize.fromProto(r.readInt())
                else -> r.skip(wire)
            }
        }
        val p = payload ?: return null
        if (p.points.isEmpty()) return null
        return when (type) {
            TYPE_TAP -> Note.Tap(p.points[0].beat, p.points[0].lane, p.swipe, size)
            TYPE_HOLD -> if (p.points.size >= 2) Note.Hold(p.points[0], p.points[1], lane, p.swipe, size) else null
            TYPE_RAIL -> if (p.points.size >= 2) Note.Rail(p.points.toList(), lane, p.swipe, size) else null
            else -> null
        }
    }

    private fun decodePayload(r: ProtoReader): Payload {
        val p = Payload()
        while (r.hasMore) {
            val (field, wire) = r.readTag()
            when (field) {
                1 -> p.points += decodePoint(r.readMessage())
                2 -> p.swipe = Swipe.fromProto(r.readInt())
                else -> r.skip(wire)
            }
        }
        return p
    }

    private fun decodePoint(r: ProtoReader): NotePoint {
        var beat = 0.0
        var lane = 1
        while (r.hasMore) {
            val (field, wire) = r.readTag()
            when (field) {
                1 -> beat = r.readFloatAsDouble()
                3 -> lane = r.readInt()
                else -> r.skip(wire)
            }
        }
        return NotePoint(beat, lane)
    }

    private fun decodeSection(r: ProtoReader): Double {
        var beat = 0.0
        while (r.hasMore) {
            val (field, wire) = r.readTag()
            if (field == 1) beat = r.readFloatAsDouble() else r.skip(wire)
        }
        return beat
    }

    private fun decodeMultiplier(r: ProtoReader): TimedMultiplier {
        var beat: Double? = null
        var multiplier = 1.0
        while (r.hasMore) {
            val (field, wire) = r.readTag()
            when (field) {
                1 -> beat = r.readFloatAsDouble()
                2 -> multiplier = r.readFloatAsDouble()
                else -> r.skip(wire)
            }
        }
        return TimedMultiplier(beat, multiplier)
    }

    private fun decodeEffect(r: ProtoReader): EffectEvent {
        var beat = 0.0
        val ids = mutableListOf<Int>()
        while (r.hasMore) {
            val (field, wire) = r.readTag()
            when (field) {
                1 -> beat = r.readFloatAsDouble()
                4 -> ids += r.readInt()
                else -> r.skip(wire)
            }
        }
        return EffectEvent(beat, ids)
    }

    // --- encoding ---

    private fun ProtoWriter.encodeNote(note: Note, layout: ProtoLayout) {
        val (type, payloadField, points) = when (note) {
            is Note.Tap -> Triple(TYPE_TAP, 3, listOf(NotePoint(note.beat, note.lane)))
            is Note.Hold -> Triple(TYPE_HOLD, 4, listOf(note.start, note.end))
            is Note.Rail -> Triple(TYPE_RAIL, 14, note.points)
        }
        int(1, type)
        val writePayload = {
            message(payloadField) {
                points.forEach { point ->
                    message(1) {
                        float(1, point.beat.toFloat())
                        int(3, point.lane)
                    }
                }
                note.swipe?.let { int(2, it.protoValue) }
            }
        }
        when (layout) {
            ProtoLayout.Official -> {
                if (payloadField < 6) writePayload()
                if (note.lane != 1) int(6, note.lane)
                note.size?.let { int(13, it.protoValue) }
                if (payloadField > 13) writePayload()
            }
            ProtoLayout.Converter -> {
                writePayload()
                int(6, note.lane)
                note.size?.let { int(13, it.protoValue) }
            }
        }
    }

    private fun ProtoWriter.encodeMultiplier(m: TimedMultiplier) {
        m.beat?.let { float(1, it.toFloat()) }
        float(2, m.multiplier.toFloat())
    }
}
