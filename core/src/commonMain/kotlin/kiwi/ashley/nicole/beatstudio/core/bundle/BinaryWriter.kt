package kiwi.ashley.nicole.beatstudio.core.bundle

import kiwi.ashley.nicole.beatstudio.core.ByteArrayOutput

/** Growable byte writer with switchable byte order, the counterpart of [BinaryReader]. Calls chain. */
internal class BinaryWriter(var bigEndian: Boolean = true) {
    private val out = ByteArrayOutput()

    val size: Int get() = out.size()

    fun toByteArray(): ByteArray = out.toByteArray()

    fun u8(v: Int) = apply { out.write(v and 0xff) }

    fun bytes(b: ByteArray) = apply { out.write(b) }

    private fun number(v: Long, count: Int) {
        for (i in 0 until count) {
            val shift = if (bigEndian) 8 * (count - 1 - i) else 8 * i
            out.write(((v ushr shift) and 0xff).toInt())
        }
    }

    fun u16(v: Int) = apply { number(v.toLong(), 2) }
    fun i32(v: Int) = apply { number(v.toLong(), 4) }
    fun u32(v: Long) = apply { number(v, 4) }
    fun u32(v: Int) = apply { number(v.toLong() and 0xffffffffL, 4) }
    fun i64(v: Long) = apply { number(v, 8) }

    /** ASCII characters, no terminator (RIFF and Ogg tags). */
    fun tag(s: String) = apply { s.forEach { out.write(it.code) } }

    fun cString(s: String) {
        out.write(s.encodeToByteArray())
        out.write(0)
    }

    /** A Unity string: int32 length, UTF-8 bytes, then padding to 4 bytes. */
    fun alignedString(s: String) {
        val b = s.encodeToByteArray()
        i32(b.size)
        bytes(b)
        align(4)
    }

    /** Pads with zeros until [size] (plus [base]) is a multiple of [n]. */
    fun align(n: Int, base: Int = 0) {
        while ((base + size) % n != 0) out.write(0)
    }

    fun padTo(length: Int) {
        while (size < length) out.write(0)
    }
}
