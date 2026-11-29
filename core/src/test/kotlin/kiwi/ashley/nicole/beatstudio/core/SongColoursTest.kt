package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.project.Json
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SongColoursTest {
    // Shaped like a file from the community config editor (our own values).
    private val sample = """
        {
          "SongTemplate": {
            "BaseColor": "336699",
            "DarkColor": "112233",
            "ColorGradient": [ { "color": "aabbcc", "time": 0 }, { "color": "778899", "time": 0.5 }, { "color": "445566", "time": 1 } ],
            "CheckpointOutlineColour": "ffeedd",
            "ColorGradientInGame": [ { "color": "010203", "time": 0 }, { "color": "040506", "time": 1 } ],
            "StreakConfig": [ { "glowColor": "a00000", "perfectBarColor": "00b000", "VFXColor": "0000c0", "invertPerfectBar": 1 } ],
            "TrackIntensityGlow": "",
            "VFXColor": "",
            "VFXAlternativeColor": "123abc",
            "SongTitle": "Title",
            "SongArtist": "Artist"
          }
        }
    """.trimIndent()

    @Test
    fun `a config json reads and writes back the same`() {
        val c = SongColours.parseConfig(sample)!!
        assertEquals(0x336699, c.base)
        assertEquals(3, c.gradient.size)
        assertEquals(0.5, c.gradient[1].time)
        assertEquals(true, c.streaks.single().invertPerfectBar)
        assertNull(c.vfx)
        assertEquals(0x123abc, c.vfxAlternative)
        assertEquals(Json.parse(sample), Json.parse(c.configJson("Title", "Artist")))
    }

    @Test
    fun `a config json without colours has only the title and artist`() {
        val text = SongColours.plainConfigJson("Title", "Artist")
        assertEquals(mapOf("SongTemplate" to mapOf("SongTitle" to "Title", "SongArtist" to "Artist")), Json.parse(text))
        assertNull(SongColours.parseConfig(text))
    }

    @Test
    fun `one base colour makes a whole set`() {
        val c = SongColours.fromBase(0x944f1f)
        assertEquals(5, c.streaks.size)
        assertEquals(3, c.gradient.size)
        // Written and read back, nothing changes.
        assertEquals(c, SongColours.parseConfig(c.configJson("A", "B")))
    }

    @Test
    fun `streak entries follow the difficulty's multiplier levels`() {
        val c = SongColours.fromBase(0x944f1f)
        assertEquals(3, c.forLevels(Difficulty.Normal.multiplierLevels).streaks.size)
        assertEquals(c.streaks.take(4), c.forLevels(Difficulty.Hard.multiplierLevels).streaks)
        val four = c.forLevels(4)
        val five = four.forLevels(Difficulty.Extreme.multiplierLevels).streaks
        assertEquals(5, five.size)
        assertEquals(five[3], five[4])
    }

    @Test
    fun `no base colour means no colours`() {
        assertNull(SongColours.parseConfig("""{ "SongTemplate": { "SongTitle": "x" } }"""))
    }
}
