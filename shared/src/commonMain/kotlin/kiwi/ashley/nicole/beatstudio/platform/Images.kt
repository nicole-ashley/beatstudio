package kiwi.ashley.nicole.beatstudio.platform

import androidx.compose.ui.graphics.ImageBitmap

/** A picture as ARGB pixels (0xAARRGGBB), row by row. */
class Pixels(val width: Int, val height: Int, val argb: IntArray) {
    init {
        require(argb.size == width * height) { "$width x $height pixels need ${width * height} values" }
    }
}

/** Reads pictures and draws the text cover. Blocking: call off the main thread. */
interface Images {
    /**
     * The picture at [ref] (PNG, JPEG, WebP...), at a power-of-two fraction of its size that keeps
     * its short side at [minSide] pixels or more, so a large photo never needs its full size in
     * memory. Null when it cannot be read.
     */
    fun decode(ref: DocRef, minSide: Int): Pixels?

    /** A picture from its file's bytes, at full size; null when it cannot be read. */
    fun decode(bytes: ByteArray): Pixels?

    /**
     * A [size] x [size] cover for a song without a picture: [title] (and [artist] when not blank)
     * centred on a dark teal gradient, cut short with "…" when too wide.
     */
    fun titleCard(title: String, artist: String, size: Int): Pixels

    /** [pixels] as a picture Compose can draw. */
    fun bitmap(pixels: Pixels): ImageBitmap
}
