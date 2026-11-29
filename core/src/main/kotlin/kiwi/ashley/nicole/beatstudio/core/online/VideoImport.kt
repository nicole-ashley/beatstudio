package kiwi.ashley.nicole.beatstudio.core.online

/**
 * The plain rules behind starting a chart from an online video: the song's title and artist from
 * the video's title, which audio stream to take, which thumbnail to take, and how to cut the
 * thumbnail into a square cover. No network and no Android here, so it is tested on its own.
 */

/** A song's title and artist, as guessed from a video. */
data class SongName(val title: String, val artist: String?)

object VideoTitles {
    /** Words that mark a bracket as video noise, like "(Official Music Video)" or "[Lyrics]". */
    private val noiseWords = Regex(
        "\\b(official|lyrics?|audio|video|visuali[sz]er|hd|hq|4k|mv|m/v|clip officiel|videoclip)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val bracket = Regex("\\s*[(\\[]([^()\\[\\]]*)[)\\]]")
    private val dashes = Regex("\\s+[-\u2013\u2014|]\\s+")
    private val spaces = Regex("\\s+")

    /**
     * Guesses the title and artist. "Artist - Title (Official Video)" gives both; otherwise the
     * title is the video's name and the artist is the channel (without " - Topic" or "VEVO").
     */
    fun parse(videoTitle: String, uploader: String?): SongName {
        var name = bracket.replace(videoTitle) { m -> if (noiseWords.containsMatchIn(m.groupValues[1])) "" else m.value }
        // "Title | Official Video" and the like: keep what is before the bar.
        name.indexOf(" | ").takeIf { it > 0 }?.let { name = name.substring(0, it) }
        name = name.replace(spaces, " ").trim()
        val artistFromChannel = uploader?.let(::cleanChannel)?.takeIf { it.isNotEmpty() }
        val split = dashes.find(name)
        if (split != null) {
            val left = name.substring(0, split.range.first).trim()
            val right = name.substring(split.range.last + 1).trim()
            if (left.isNotEmpty() && right.isNotEmpty()) return SongName(stripQuotes(right), left)
        }
        return SongName(stripQuotes(name).ifEmpty { videoTitle.trim() }, artistFromChannel)
    }

    private fun cleanChannel(channel: String): String =
        channel.trim()
            .removeSuffix(" - Topic")
            .replace(Regex("(?i)\\s*vevo$"), "")
            .replace(Regex("(?i)\\s*official$"), "")
            .trim()

    private fun stripQuotes(s: String): String {
        val t = s.trim()
        val quotes = listOf("\"" to "\"", "'" to "'", "\u201c" to "\u201d", "\u2018" to "\u2019")
        for ((open, close) in quotes) {
            if (t.length > 2 && t.startsWith(open) && t.endsWith(close)) return t.substring(open.length, t.length - close.length).trim()
        }
        return t
    }
}

/** An audio stream on offer for a video. */
data class AudioOption(
    /** "m4a", "webm"... */
    val format: String?,
    /** Average bitrate in kbit/s, or 0 or less when unknown. */
    val bitrate: Int,
    /** A single file that can be downloaded in ranges (not a DASH or HLS manifest). */
    val progressive: Boolean,
    /** The video's own audio, not a dubbed or described track (null when the service does not say). */
    val original: Boolean? = null,
)

object AudioChoice {
    /**
     * The stream to download: a plain file, the original language, AAC in MP4 if there is one
     * (it plays and decodes everywhere on Android), then the best bitrate. Null when none fits.
     */
    fun pick(options: List<AudioOption>): Int? =
        options.withIndex()
            .filter { it.value.progressive }
            .maxWithOrNull(
                compareBy<IndexedValue<AudioOption>> { it.value.original != false }
                    .thenBy { it.value.format.equals("m4a", ignoreCase = true) }
                    .thenBy { it.value.bitrate },
            )?.index
}

/** A thumbnail on offer, with its size in pixels (0 or less when unknown). */
data class ImageOption(val width: Int, val height: Int)

object ThumbnailChoice {
    /** The biggest thumbnail; one of unknown size counts after every known one. */
    fun pick(options: List<ImageOption>): Int? =
        options.withIndex().maxWithOrNull(
            compareBy<IndexedValue<ImageOption>> { it.value.width > 0 && it.value.height > 0 }
                .thenBy { it.value.width.toLong() * it.value.height },
        )?.index
}

/** A rectangle in a picture, in pixels: [left, top] included, [right, bottom] excluded. */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

object CoverCrop {
    /** A pixel this dark (0 to 255 luma) or darker counts as a black bar. */
    const val DARK = 28

    /** Share of a row or column that must be dark for it to be part of a bar. */
    private const val DARK_SHARE = 0.97

    /**
     * The picture without its black bars (a 4:3 thumbnail of a 16:9 video, or square album art
     * on a 16:9 video). [argb] is the picture's pixels, row by row. Bars that would leave less
     * than a third of a side are ignored (a dark picture, not bars).
     */
    fun withoutBars(argb: IntArray, width: Int, height: Int): PixelRect {
        require(argb.size >= width * height) { "Not enough pixels" }
        fun dark(x: Int, y: Int): Boolean {
            val p = argb[y * width + x]
            val r = (p shr 16) and 0xff
            val g = (p shr 8) and 0xff
            val b = p and 0xff
            return (r * 299 + g * 587 + b * 114) / 1000 <= DARK
        }
        fun darkRow(y: Int, x0: Int, x1: Int) = (x0 until x1).count { dark(it, y) } >= DARK_SHARE * (x1 - x0)
        fun darkColumn(x: Int, y0: Int, y1: Int) = (y0 until y1).count { dark(x, it) } >= DARK_SHARE * (y1 - y0)

        var top = 0
        var bottom = height
        while (top < bottom && darkRow(top, 0, width)) top++
        while (bottom > top && darkRow(bottom - 1, 0, width)) bottom--
        if (bottom - top < height / 3) {
            top = 0
            bottom = height
        }
        var left = 0
        var right = width
        while (left < right && darkColumn(left, top, bottom)) left++
        while (right > left && darkColumn(right - 1, top, bottom)) right--
        if (right - left < width / 3) {
            left = 0
            right = width
        }
        return PixelRect(left, top, right, bottom)
    }

    /** The biggest centred square inside [area]. */
    fun centredSquare(area: PixelRect): PixelRect {
        val side = minOf(area.width, area.height)
        val left = area.left + (area.width - side) / 2
        val top = area.top + (area.height - side) / 2
        return PixelRect(left, top, left + side, top + side)
    }
}
