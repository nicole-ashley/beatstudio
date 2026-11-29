package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.online.AudioChoice
import kiwi.ashley.nicole.beatstudio.core.online.AudioOption
import kiwi.ashley.nicole.beatstudio.core.online.CoverCrop
import kiwi.ashley.nicole.beatstudio.core.online.ImageOption
import kiwi.ashley.nicole.beatstudio.core.online.PixelRect
import kiwi.ashley.nicole.beatstudio.core.online.SongName
import kiwi.ashley.nicole.beatstudio.core.online.ThumbnailChoice
import kiwi.ashley.nicole.beatstudio.core.online.VideoTitles
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class VideoImportTest {
    @ParameterizedTest
    @CsvSource(
        delimiter = ';',
        value = [
            "Some Band - Great Song (Official Music Video); Some Band VEVO; Great Song; Some Band",
            "Some Band – Great Song [Lyrics]; Whatever; Great Song; Some Band",
            "Some Band - Great Song (feat. Other) [Official Audio]; X; Great Song (feat. Other); Some Band",
            "Great Song; Some Band - Topic; Great Song; Some Band",
            "Great Song (Visualizer); SomeBandVEVO; Great Song; SomeBand",
            "Great Song | Official Video; Some Band; Great Song; Some Band",
            "Some Band - \"Great Song\" (HD); X; Great Song; Some Band",
            "Great Song (Remix); Some Band Official; Great Song (Remix); Some Band",
        ],
    )
    fun `guesses the song name from the video`(video: String, channel: String, title: String, artist: String) {
        assertEquals(SongName(title, artist), VideoTitles.parse(video, channel))
    }

    @Test
    fun `a title that is only noise stays as it was`() {
        assertEquals(SongName("(Official Video)", null), VideoTitles.parse("(Official Video)", null))
    }

    @Test
    fun `prefers a plain original m4a stream, then the best bitrate`() {
        val options = listOf(
            AudioOption("webm", 160, progressive = true),
            AudioOption("m4a", 128, progressive = true),
            AudioOption("m4a", 256, progressive = false),
            AudioOption("m4a", 192, progressive = true, original = false),
            AudioOption("m4a", 48, progressive = true),
        )
        assertEquals(1, AudioChoice.pick(options))
        assertEquals(0, AudioChoice.pick(options.filter { it.format == "webm" }))
        assertNull(AudioChoice.pick(listOf(AudioOption("m4a", 128, progressive = false))))
    }

    @Test
    fun `picks the biggest known thumbnail`() {
        assertEquals(1, ThumbnailChoice.pick(listOf(ImageOption(480, 360), ImageOption(1280, 720), ImageOption(-1, -1))))
        assertEquals(0, ThumbnailChoice.pick(listOf(ImageOption(-1, -1))))
        assertNull(ThumbnailChoice.pick(emptyList()))
    }

    private fun picture(width: Int, height: Int, inside: PixelRect): IntArray =
        IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            if (x >= inside.left && x < inside.right && y >= inside.top && y < inside.bottom) 0xff806040.toInt() else 0xff000000.toInt()
        }

    @Test
    fun `cuts the black bars off a thumbnail`() {
        // A 4:3 thumbnail of a 16:9 video: bars above and below.
        val letterbox = PixelRect(0, 45, 480, 315)
        assertEquals(letterbox, CoverCrop.withoutBars(picture(480, 360, letterbox), 480, 360))
        // Square album art on a 16:9 video: bars left and right.
        val pillarbox = PixelRect(280, 0, 1000, 720)
        assertEquals(pillarbox, CoverCrop.withoutBars(picture(1280, 720, pillarbox), 1280, 720))
    }

    @Test
    fun `a dark picture is not taken for bars`() {
        val dark = PixelRect(0, 0, 0, 0)
        assertEquals(PixelRect(0, 0, 64, 36), CoverCrop.withoutBars(picture(64, 36, dark), 64, 36))
    }

    @Test
    fun `a little noise in a bar still counts as a bar`() {
        val inside = PixelRect(0, 10, 100, 90)
        val pixels = picture(100, 100, inside)
        pixels[5 * 100 + 50] = 0xffffffff.toInt() // one bright pixel in the top bar
        assertEquals(inside, CoverCrop.withoutBars(pixels, 100, 100))
    }

    @Test
    fun `takes the centred square`() {
        assertEquals(PixelRect(280, 0, 1000, 720), CoverCrop.centredSquare(PixelRect(0, 0, 1280, 720)))
        assertEquals(PixelRect(10, 60, 110, 160), CoverCrop.centredSquare(PixelRect(10, 10, 110, 210)))
        assertEquals(PixelRect(60, 0, 420, 360), CoverCrop.centredSquare(PixelRect(0, 0, 480, 360)))
    }
}
