package kiwi.ashley.nicole.beatstudio.core.bundle

/** Decoder for raw LZ4 blocks (no frame header), as used in Unity bundles. */
object Lz4 {
    /** LZ4 cannot expand data by more than this (a 1-byte token can stand for 255 + 19 bytes at best). */
    const val MAX_RATIO = 255

    fun decompress(src: ByteArray, uncompressedSize: Int): ByteArray {
        // Checked before allocating: a damaged size must not ask for gigabytes.
        if (uncompressedSize < 0 || uncompressedSize.toLong() > src.size.toLong() * MAX_RATIO + 16) {
            throw BundleFormatException("Bad LZ4 size $uncompressedSize for ${src.size} bytes")
        }
        val dst = ByteArray(uncompressedSize)
        var s = 0
        var d = 0
        fun next(): Int {
            if (s >= src.size) throw BundleFormatException("Truncated LZ4 data")
            return src[s++].toInt() and 0xff
        }
        fun length(start: Int): Int {
            var n = start
            if (n == 15) {
                while (true) {
                    val b = next()
                    n += b
                    if (b != 255) break
                    if (n > uncompressedSize) throw BundleFormatException("LZ4 length runs past the end")
                }
            }
            return n
        }
        while (s < src.size) {
            val token = next()
            val literalLength = length(token ushr 4)
            if (literalLength > src.size - s || literalLength > uncompressedSize - d) throw BundleFormatException("LZ4 literals run past the end")
            src.copyInto(dst, d, s, s + literalLength)
            s += literalLength
            d += literalLength
            if (s >= src.size) break // the last sequence has literals only

            val offset = next() or (next() shl 8)
            if (offset == 0 || offset > d) throw BundleFormatException("Bad LZ4 match offset $offset")
            val matchLength = length(token and 0x0f) + 4
            if (matchLength > uncompressedSize - d) throw BundleFormatException("LZ4 match runs past the end")
            // Byte by byte: matches may overlap their own output.
            var m = d - offset
            repeat(matchLength) { dst[d++] = dst[m++] }
        }
        if (d != uncompressedSize) throw BundleFormatException("LZ4 size mismatch: got $d, expected $uncompressedSize")
        return dst
    }
}
