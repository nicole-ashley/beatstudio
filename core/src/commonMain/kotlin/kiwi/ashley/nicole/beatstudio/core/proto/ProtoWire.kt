package kiwi.ashley.nicole.beatstudio.core.proto

import kiwi.ashley.nicole.beatstudio.core.ByteArrayOutput

/** Protobuf wire types used by ChartProto. */
internal object WireType {
    const val VARINT = 0
    const val FIXED64 = 1
    const val LENGTH_DELIMITED = 2
    const val FIXED32 = 5
}

class ProtoFormatException(message: String) : RuntimeException(message)

/** A minimal forward-only protobuf reader over a byte range. */
internal class ProtoReader(
    private val data: ByteArray,
    private var pos: Int = 0,
    private val end: Int = data.size,
) {
    val hasMore: Boolean get() = pos < end

    /** Reads a field tag and returns it as (fieldNumber, wireType). */
    fun readTag(): Pair<Int, Int> {
        val tag = readVarint()
        return (tag ushr 3).toInt() to (tag and 7).toInt()
    }

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (pos >= end) throw ProtoFormatException("Truncated varint at $pos")
            val b = data[pos++].toInt() and 0xff
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
            if (shift >= 64) throw ProtoFormatException("Varint too long at $pos")
        }
    }

    fun readInt(): Int = readVarint().toInt()

    /**
     * Reads a float32 as the Double with the same shortest decimal form (0.9f reads as 0.9,
     * not 0.8999999761581421). Converting back with toFloat() gives the original bits.
     */
    fun readFloatAsDouble(): Double = readFloat().toString().toDouble()

    fun readFloat(): Float {
        if (pos + 4 > end) throw ProtoFormatException("Truncated float at $pos")
        val bits = (data[pos].toInt() and 0xff) or
            ((data[pos + 1].toInt() and 0xff) shl 8) or
            ((data[pos + 2].toInt() and 0xff) shl 16) or
            ((data[pos + 3].toInt() and 0xff) shl 24)
        pos += 4
        return Float.fromBits(bits)
    }

    /**
     * Reads the length of a length-delimited field and checks that it fits in what is left: a
     * negative or too large length (from a damaged or crafted file) must never move the cursor back.
     */
    private fun readLength(): Int {
        val length = readVarint()
        if (length < 0 || length > end - pos) throw ProtoFormatException("Bad length $length at $pos")
        return length.toInt()
    }

    /** Skips [n] bytes, which must be inside the message. */
    private fun advance(n: Int) {
        if (n > end - pos) throw ProtoFormatException("Field runs past the end of its message")
        pos += n
    }

    /** Reads a length-delimited field and returns a reader over its bytes. */
    fun readMessage(): ProtoReader {
        val length = readLength()
        val sub = ProtoReader(data, pos, pos + length)
        pos += length
        return sub
    }

    fun readBytes(): ByteArray {
        val length = readLength()
        val out = data.copyOfRange(pos, pos + length)
        pos += length
        return out
    }

    fun readString(): String = readBytes().decodeToString()

    fun skip(wireType: Int) {
        when (wireType) {
            WireType.VARINT -> readVarint()
            WireType.FIXED64 -> advance(8)
            WireType.LENGTH_DELIMITED -> advance(readLength())
            WireType.FIXED32 -> advance(4)
            else -> throw ProtoFormatException("Unsupported wire type $wireType at $pos")
        }
    }

    /**
     * Reads Beatstar's "packed message list": one length-delimited field that holds
     * a sequence of length-prefixed sub-messages (instead of one tag per item).
     */
    fun readPackedMessages(): List<ProtoReader> {
        val outer = readMessage()
        val items = mutableListOf<ProtoReader>()
        while (outer.hasMore) items += outer.readMessage()
        return items
    }
}

/** A minimal protobuf writer. */
internal class ProtoWriter {
    private val out = ByteArrayOutput()

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun tag(field: Int, wireType: Int) = varint(((field shl 3) or wireType).toLong())

    fun varint(value: Long) {
        var v = value
        while (true) {
            if (v and 0x7fL.inv() == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v and 0x7f) or 0x80).toInt())
            v = v ushr 7
        }
    }

    fun int(field: Int, value: Int) {
        tag(field, WireType.VARINT)
        varint(value.toLong())
    }

    fun float(field: Int, value: Float) {
        tag(field, WireType.FIXED32)
        val bits = value.toRawBits()
        out.write(bits and 0xff)
        out.write((bits ushr 8) and 0xff)
        out.write((bits ushr 16) and 0xff)
        out.write((bits ushr 24) and 0xff)
    }

    fun bytes(field: Int, value: ByteArray) {
        tag(field, WireType.LENGTH_DELIMITED)
        varint(value.size.toLong())
        out.write(value)
    }

    fun string(field: Int, value: String) = bytes(field, value.encodeToByteArray())

    fun message(field: Int, build: ProtoWriter.() -> Unit) = bytes(field, ProtoWriter().apply(build).toByteArray())

    /** Writes a list in Beatstar's packed message list layout (see [ProtoReader.readPackedMessages]). */
    fun <T> packedMessages(field: Int, items: List<T>, build: ProtoWriter.(T) -> Unit) {
        val outer = ProtoWriter()
        for (item in items) {
            val body = ProtoWriter().apply { build(item) }.toByteArray()
            outer.varint(body.size.toLong())
            outer.out.write(body)
        }
        bytes(field, outer.toByteArray())
    }
}
