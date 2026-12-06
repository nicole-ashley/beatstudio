package kiwi.ashley.nicole.beatstudio.export

import kiwi.ashley.nicole.beatstudio.core.export.ArtworkBundle
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.Pixels
import kiwi.ashley.nicole.beatstudio.player.coverColour
import kiwi.ashley.nicole.beatstudio.testing.FakeImages
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ArtworkTest {
    private val images = FakeImages()
    private val cover = DocRef("mem:/cover.png")

    @Test
    fun fillsTheSquareAndCropsTheLongSide() {
        // 4 x 2: left half red, right half blue.
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val source = Pixels(4, 2, intArrayOf(red, red, blue, blue, red, red, blue, blue))
        val out = ArtworkEncoder.fillSquare(source, 2)
        assertEquals(2, out.width)
        assertContentEquals(intArrayOf(red, blue, red, blue), out.argb)
    }

    @Test
    fun putsTransparentPartsOnBlack() {
        val out = ArtworkEncoder.fillSquare(Pixels(1, 1, intArrayOf(0x00FFFFFF)), 2)
        assertContentEquals(IntArray(4) { 0xFF000000.toInt() }, out.argb)
    }

    @Test
    fun scalesUpSmoothly() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val source = Pixels(2, 2, intArrayOf(black, white, black, white))
        val row = ArtworkEncoder.fillSquare(source, 4).argb.take(4).map { it and 0xFF }
        assertEquals(row.sorted(), row)
        assertEquals(4, row.toSet().size)
        assertEquals(0, row.first())
        assertEquals(255, row.last())
    }

    @Test
    fun encodesAPictureOrATitleCard() {
        val encoder = ArtworkEncoder(images)
        images.pictures[cover] = Pixels(1, 1, intArrayOf(0xFF336699.toInt()))
        val size = ArtworkBundle.SIZE
        assertContentEquals(ArtworkBundle.encodeCover(IntArray(size * size) { 0xFF336699.toInt() }), encoder.fromPicture(cover))
        assertContentEquals(ArtworkBundle.encodeCover(IntArray(size * size) { FakeImages.TITLE_CARD }), encoder.placeholder(" ", "Artist"))
        assertEquals(listOf("Custom song" to "Artist"), images.titleCards)
        assertFailsWith<IllegalArgumentException> { encoder.fromPicture(DocRef("mem:/missing.png")) }
    }

    @Test
    fun coverColourFavoursColourfulPixels() {
        val orange = 0xFFFF8000.toInt()
        val grey = 0xFF808080.toInt()
        images.pictures[cover] = Pixels(4, 1, intArrayOf(orange, grey, grey, grey))
        val colour = coverColour(images, cover)!!
        val r = colour shr 16 and 0xFF
        val g = colour shr 8 and 0xFF
        val b = colour and 0xFF
        assertEquals(true, r > 240 && g in 120..140 && b < 10, "colour ${colour.toString(16)}")
        assertNull(coverColour(images, DocRef("mem:/missing.png")))
    }
}
