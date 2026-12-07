package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ThemeColoursTest {
    private fun rgb(v: Int) = Color(0xFF000000.toInt() or v)

    @Test
    fun noSongColoursGiveTheAppsOwnLook() {
        assertSame(ThemeColours.DEFAULT, ThemeColours.fromSong(null))
    }

    @Test
    fun darkSongColoursAreBrightenedForTheAccents() {
        val dark = SongColours.fromBase(0x101010)
        val theme = ThemeColours.fromSong(dark)
        assertTrue(theme.accent.luminance() >= 0.45f, "accent ${theme.accent}")
        assertTrue(theme.accentAlt.luminance() >= 0.55f, "accentAlt ${theme.accentAlt}")
        assertTrue(theme.hold.luminance() >= 0.4f, "hold ${theme.hold}")
        assertTrue(theme.tileGlow.luminance() >= 0.5f, "tileGlow ${theme.tileGlow}")
        // The backdrop is darkened, so white text stays readable.
        assertTrue(theme.background.luminance() < 0.05f)
    }

    @Test
    fun brightColoursAreKeptAsTheyAre() {
        val bright = SongColours.fromBase(0xFFFFFF).let { it.copy(base = 0xFFFFFF, checkpointOutline = 0xFFFFFF) }
        val theme = ThemeColours.fromSong(bright)
        assertEquals(rgb(0xFFFFFF), theme.accent)
        assertEquals(rgb(0xFFFFFF), theme.accentAlt)
    }

    @Test
    fun withoutAGradientOrStreaksTheMainColoursStandIn() {
        val bare = SongColours.fromBase(0x2060C0).copy(gradient = emptyList(), streaks = emptyList())
        val theme = ThemeColours.fromSong(bare)
        assertEquals(theme.accent, theme.tileGlow)
        val withGradient = ThemeColours.fromSong(SongColours.fromBase(0x2060C0))
        // The backdrop then comes from the main and second colours instead of the menu gradient.
        assertTrue(theme.backgroundTop != withGradient.backgroundTop || theme.background != withGradient.background)
    }
}
