package kiwi.ashley.nicole.beatstudio.export

import kiwi.ashley.nicole.beatstudio.core.export.ArtworkBundle
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.Images
import kiwi.ashley.nicole.beatstudio.platform.Pixels

/** Makes the cover picture for an artwork bundle: 512 x 512, ETC1. */
class ArtworkEncoder(private val images: Images) {
    /** Any picture the platform can read (PNG, JPEG, WebP...), scaled to fill the square (the long side is cropped). */
    fun fromPicture(ref: DocRef): ByteArray {
        val source = images.decode(ref, SIZE) ?: throw IllegalArgumentException("Cannot read this picture")
        return ArtworkBundle.encodeCover(fillSquare(source, SIZE).argb)
    }

    /** A plain cover with the title and artist, for songs without a picture. */
    fun placeholder(title: String, artist: String): ByteArray =
        ArtworkBundle.encodeCover(images.titleCard(title.ifBlank { "Custom song" }, artist, SIZE).argb)

    companion object {
        private const val SIZE = ArtworkBundle.SIZE

        /**
         * [source] scaled to fill a [size] x [size] square, centred (the long side is cropped), with
         * bilinear filtering, on black.
         */
        fun fillSquare(source: Pixels, size: Int): Pixels {
            val scale = maxOf(size.toDouble() / source.width, size.toDouble() / source.height)
            val left = (size - source.width * scale) / 2
            val top = (size - source.height * scale) / 2
            val out = IntArray(size * size)
            for (y in 0 until size) {
                // The source position of the pixel's centre.
                val sy = ((y + 0.5 - top) / scale - 0.5).coerceIn(0.0, source.height - 1.0)
                val y0 = sy.toInt()
                val y1 = minOf(y0 + 1, source.height - 1)
                val fy = sy - y0
                for (x in 0 until size) {
                    val sx = ((x + 0.5 - left) / scale - 0.5).coerceIn(0.0, source.width - 1.0)
                    val x0 = sx.toInt()
                    val x1 = minOf(x0 + 1, source.width - 1)
                    val fx = sx - x0
                    val a = source.argb[y0 * source.width + x0]
                    val b = source.argb[y0 * source.width + x1]
                    val c = source.argb[y1 * source.width + x0]
                    val d = source.argb[y1 * source.width + x1]
                    var pixel = 0xFF shl 24
                    for (shift in 0..16 step 8) {
                        // Over black: transparent parts of the picture are dark.
                        fun ch(p: Int) = ((p shr shift) and 0xFF) * ((p ushr 24) / 255.0)
                        val upper = ch(a) + (ch(b) - ch(a)) * fx
                        val lower = ch(c) + (ch(d) - ch(c)) * fx
                        val v = (upper + (lower - upper) * fy).toInt()
                        pixel = pixel or (v.coerceIn(0, 255) shl shift)
                    }
                    out[y * size + x] = pixel
                }
            }
            return Pixels(size, size, out)
        }
    }
}
