package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.platform.Pixels
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import androidx.compose.ui.test.hasText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SongPreviewTest {
    @Test
    fun theCardShowsTheSongAsTheGameWould() = screenTest {
        val cover = fake.files.put("Pictures/cover.png", byteArrayOf(1))
        fake.images.pictures[cover] = Pixels(2, 2, IntArray(4) { 0xFF2060C0.toInt() })
        var difficulty by mutableStateOf(Difficulty.Normal)
        var deluxe by mutableStateOf(false)
        var colours by mutableStateOf<SongColours?>(null)
        show {
            Column {
                SongPreviewCard("Song", "Band", difficulty, deluxe, cover, facts = "4 notes", colours = colours)
                SongPreviewCard("", "", difficulty, deluxe, null, facts = "", colours = colours, fullGradient = true)
            }
        }
        waitFor { showsIcon("Cover") }
        // Titles in capitals, as in the game; a card without one says so.
        assertTrue(shows("SONG"))
        assertTrue(shows("NO TITLE"))
        assertEquals(1, ui.onAllNodes(hasText("Band")).fetchSemanticsNodes().size)
        assertTrue(shows("4 notes"))
        assertFalse(shows("DELUXE"))
        for (d in listOf(Difficulty.Hard, Difficulty.Extreme)) {
            difficulty = d
            frame()
        }
        deluxe = true
        colours = SongColours.fromBase(0x2060C0)
        frame()
        assertTrue(shows("DELUXE"))
    }
}
