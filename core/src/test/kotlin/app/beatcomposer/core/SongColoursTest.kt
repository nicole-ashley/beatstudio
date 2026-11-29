package app.beatcomposer.core

import app.beatcomposer.core.export.SongColours
import app.beatcomposer.core.project.Json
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
    fun `one base colour makes a whole set`() {
        val c = SongColours.fromBase(0x944f1f)
        assertEquals(4, c.streaks.size)
        assertEquals(3, c.gradient.size)
        // Written and read back, nothing changes.
        assertEquals(c, SongColours.parseConfig(c.configJson("A", "B")))
    }

    @Test
    fun `no base colour means no colours`() {
        assertNull(SongColours.parseConfig("""{ "SongTemplate": { "SongTitle": "x" } }"""))
    }
}
