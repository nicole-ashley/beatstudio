package kiwi.ashley.nicole.beatstudio.core.bundle

class BundleFormatException(message: String) : RuntimeException(message)

/** Random-access reader with switchable byte order. */
internal class BinaryReader(val data: ByteArray, var pos: Int = 0, var bigEndian: Boolean = true) {
    private fun need(n: Int) {
        if (pos < 0 || pos + n > data.size) throw BundleFormatException("Unexpected end of data at $pos")
    }

    fun u8(): Int {
        need(1)
        return data[pos++].toInt() and 0xff
    }

    fun u16(): Int {
        need(2)
        val a = data[pos].toInt() and 0xff
        val b = data[pos + 1].toInt() and 0xff
        pos += 2
        return if (bigEndian) (a shl 8) or b else (b shl 8) or a
    }

    fun i16(): Int = u16().toShort().toInt()

    fun i32(): Int {
        need(4)
        var v = 0
        for (i in 0 until 4) {
            val b = data[pos + i].toInt() and 0xff
            v = if (bigEndian) (v shl 8) or b else v or (b shl (8 * i))
        }
        pos += 4
        return v
    }

    fun u32(): Long = i32().toLong() and 0xffffffffL

    fun i64(): Long {
        need(8)
        var v = 0L
        for (i in 0 until 8) {
            val b = (data[pos + i].toLong() and 0xff)
            v = if (bigEndian) (v shl 8) or b else v or (b shl (8 * i))
        }
        pos += 8
        return v
    }

    fun bytes(n: Int): ByteArray {
        need(n)
        return data.copyOfRange(pos, pos + n).also { pos += n }
    }

    fun cString(): String {
        val start = pos
        while (pos < data.size && data[pos] != 0.toByte()) pos++
        if (pos >= data.size) throw BundleFormatException("Unterminated string at $start")
        return data.decodeToString(start, pos).also { pos++ }
    }

    fun align(n: Int) {
        val r = pos % n
        if (r != 0) pos += n - r
    }

    /**
     * Reads an int32 count of records that are each at least [minRecordSize] bytes, and checks
     * that that many could fit in the bytes left, so a damaged header cannot make us allocate
     * gigabytes before the reads fail.
     */
    fun count(minRecordSize: Int): Int {
        val n = i32()
        if (n < 0 || n.toLong() * minRecordSize > data.size - pos) throw BundleFormatException("Bad count $n at ${pos - 4}")
        return n
    }

    /** Moves the cursor forward by [n] records of [size] bytes, staying inside the data. */
    fun skip(n: Int, size: Int = 1) {
        val bytes = n.toLong() * size
        if (n < 0 || bytes > data.size - pos) throw BundleFormatException("Bad skip of $bytes bytes at $pos")
        pos += bytes.toInt()
    }
}

/** Public view of [BinaryReader] for other core packages. */
class BinaryReaderAccess(data: ByteArray, littleEndian: Boolean) {
    private val r = BinaryReader(data, 0, bigEndian = !littleEndian)
    fun u8(): Int = r.u8()
    fun i32(): Int = r.i32()
    fun align(n: Int) = r.align(n)
    fun alignedString(): String = r.bytes(r.count(1)).decodeToString().also { r.align(4) }
}
