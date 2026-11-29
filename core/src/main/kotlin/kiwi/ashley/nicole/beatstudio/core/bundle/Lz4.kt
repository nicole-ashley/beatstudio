package kiwi.ashley.nicole.beatstudio.core.bundle

/** Decoder for raw LZ4 blocks (no frame header), as used in Unity bundles. */
object Lz4 {
    fun decompress(src: ByteArray, uncompressedSize: Int): ByteArray {
        val dst = ByteArray(uncompressedSize)
        var s = 0
        var d = 0
        while (s < src.size) {
            val token = src[s++].toInt() and 0xff
            var literalLength = token ushr 4
            if (literalLength == 15) {
                while (true) {
                    val b = src[s++].toInt() and 0xff
                    literalLength += b
                    if (b != 255) break
                }
            }
            src.copyInto(dst, d, s, s + literalLength)
            s += literalLength
            d += literalLength
            if (s >= src.size) break // the last sequence has literals only

            val offset = (src[s].toInt() and 0xff) or ((src[s + 1].toInt() and 0xff) shl 8)
            s += 2
            if (offset == 0 || offset > d) throw BundleFormatException("Bad LZ4 match offset $offset")
            var matchLength = token and 0x0f
            if (matchLength == 15) {
                while (true) {
                    val b = src[s++].toInt() and 0xff
                    matchLength += b
                    if (b != 255) break
                }
            }
            matchLength += 4
            // Byte by byte: matches may overlap their own output.
            var m = d - offset
            repeat(matchLength) { dst[d++] = dst[m++] }
        }
        if (d != uncompressedSize) throw BundleFormatException("LZ4 size mismatch: got $d, expected $uncompressedSize")
        return dst
    }
}
