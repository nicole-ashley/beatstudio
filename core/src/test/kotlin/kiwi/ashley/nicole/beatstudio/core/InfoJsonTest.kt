package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.export.SongDetails
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.export.SongInfo
import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class InfoJsonTest {
    private val chart = BeatstarChart(
        id = BeatstarChart.CUSTOM_ID,
        interactionsId = BeatstarChart.CUSTOM_INTERACTIONS_ID,
        notes = listOf(Note.Tap(1.0, 1), Note.Tap(2.0, 3)),
        sections = listOf(4.0),
        perfectSizes = emptyList(),
        speeds = emptyList(),
        effects = emptyList(),
    )

    @Test
    fun `info json keeps the layout the mod reads`() {
        val details = SongDetails("A \"quoted\" song", "Artist", 4321, Difficulty.Hard, SongDetails.TYPE_DELUXE)
        val text = SongExport.infoJson(details, chart, 128.5, offsetSeconds = 0.1234567)
        val maxScore = SongExport.maxScore(chart, Difficulty.Hard)
        assertEquals(
            """
            {
              "title": "A \"quoted\" song",
              "artist": "Artist",
              "id": 4321,
              "difficulty": 3,
              "bpm": 128.5,
              "sections": 1,
              "maxScore": $maxScore,
              "numLanes": 3,
              "type": "Promode",
              "version": 2,
              "offset": 0.123457
            }
            """.trimIndent() + "\n",
            text,
        )
    }

    @Test
    fun `info json reads back`() {
        val details = SongDetails("Song", "Artist", 2000, Difficulty.Normal)
        val info = SongInfo.parse(SongExport.infoJson(details, chart, 120.0))
        assertEquals(SongInfo("Song", "Artist", 120.0, 4, null, SongExport.maxScore(chart, Difficulty.Normal), SongDetails.TYPE_REGULAR), info)
    }

    @Test
    fun `info json from other tools`() {
        val info = SongInfo.parse("""{"title": "", "artist": 42, "bpm": "99.5", "difficulty": 1, "maxScore": 0}""")
        assertEquals(SongInfo(null, "42", 99.5, 1, null, null, null), info)
    }

    @Test
    fun `info json gives the song settings, and known ones win over a fallback`() {
        val info = SongInfo.parse("""{"title": "Song", "difficulty": 3, "type": "Promode"}""")
        assertEquals(SongSettings(title = "Song", difficulty = Difficulty.Hard, deluxe = true), info.settings)
        val fallback = SongSettings(title = "Old", artist = "Artist", difficulty = Difficulty.Normal, deluxe = false, songId = 7)
        assertEquals(SongSettings("Song", "Artist", Difficulty.Hard, true, 7), info.settings.or(fallback))
    }

    @Test
    fun `plain numbers`() {
        assertEquals("120", plainNumber(120.0))
        assertEquals("120.5", plainNumber(120.5))
        assertEquals("0.333", plainNumber(1.0 / 3, maxDecimals = 3))
        assertEquals("2", plainNumber(1.9999, maxDecimals = 2))
    }
}
