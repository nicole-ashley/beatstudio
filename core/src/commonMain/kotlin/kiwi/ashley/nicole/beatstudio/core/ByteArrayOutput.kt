package kiwi.ashley.nicole.beatstudio.core

/** A growable byte buffer: the common-code replacement for `java.io.ByteArrayOutputStream`. */
class ByteArrayOutput(initialCapacity: Int = 32) {
    private var buf = ByteArray(maxOf(initialCapacity, 1))
    private var count = 0

    private fun ensure(extra: Int) {
        val needed = count + extra
        if (needed > buf.size) buf = buf.copyOf(maxOf(needed, buf.size * 2))
    }

    /** Writes the low 8 bits of [b]. */
    fun write(b: Int) {
        ensure(1)
        buf[count++] = b.toByte()
    }

    fun write(bytes: ByteArray) = write(bytes, 0, bytes.size)

    fun write(bytes: ByteArray, offset: Int, length: Int) {
        require(offset >= 0 && length >= 0 && offset + length <= bytes.size) { "Range $offset+$length outside ${bytes.size}" }
        ensure(length)
        bytes.copyInto(buf, count, offset, offset + length)
        count += length
    }

    fun size(): Int = count

    fun reset() {
        count = 0
    }

    fun toByteArray(): ByteArray = buf.copyOf(count)
}
