package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.platform.Pixels
import kiwi.ashley.nicole.beatstudio.player.PlayerTestSongs
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.player.coverColour
import kiwi.ashley.nicole.beatstudio.testing.ScreenTest
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ColourEditorTest {
    private val songs = PlayerTestSongs()
    private val fake = songs.fake
    private val blue = SongColours.fromBase(0x2060C0)

    /** The colour editor for the test chart, with [colours] (none by default). */
    private fun ScreenTest.editor(colours: SongColours? = null, onBack: () -> Unit = {}): PlayerViewModel {
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.openChart(songs.chart)
        waitFor { vm.loaded != null && !vm.opening }
        vm.changeColours(colours)
        show { ColourEditorScreen(vm, onBack) }
        return vm
    }

    /** Types [hex] in the open colour picker and confirms it. */
    private fun ScreenTest.pick(hex: String) {
        ui.onNode(hasSetTextAction()).performTextReplacement(hex)
        frame()
        click("OK")
    }

    @Test
    fun everyColourIsMadeFromOne() = screenTest(fake) {
        var back = 0
        val vm = editor(onBack = { back++ })
        assertTrue(shows("The song has no colours of its own", substring = true))
        assertFalse(shows("No colours"))
        click("A colour")
        assertTrue(shows("This replaces all the song's colours."))
        click("Cancel")
        assertNull(vm.songColours)
        click("A colour")
        // Not a colour: the field says so and nothing changes yet.
        ui.onNode(hasSetTextAction()).performTextReplacement("zz")
        frame()
        pick("#2060C0")
        assertEquals(blue, vm.songColours)
        click("No colours")
        assertNull(vm.songColours)
        clickIcon("Back")
        assertEquals(1, back)
    }

    @Test
    fun coloursComeFromAConfigFile() = screenTest(fake) {
        val vm = editor()
        click("A config.json")
        assertNull(vm.songColours)
        fake.pickers.answers += fake.files.put("Songs/config.json", "{}".encodeToByteArray())
        click("A config.json")
        waitFor { vm.message == "No colours found in that file" }
        fake.pickers.answers += fake.files.put("Songs/good.json", blue.configJson("T", "A").encodeToByteArray())
        click("A config.json")
        waitFor { vm.songColours != null }
        assertEquals(blue.base, vm.songColours!!.base)
    }

    @Test
    fun coloursComeFromTheCover() = screenTest(fake) {
        val vm = editor(blue)
        assertFalse(shows("The cover"))
        val cover = fake.files.put("Pictures/cover.png", byteArrayOf(1))
        vm.changeCover(cover)
        frame()
        // Not a picture the phone can read.
        click("The cover")
        waitFor { vm.message == "Could not read the cover" }
        fake.images.pictures[cover] = Pixels(1, 1, intArrayOf(0xFFFF8000.toInt()))
        click("The cover")
        waitFor { vm.songColours != blue }
        assertEquals(SongColours.fromBase(coverColour(fake.images, cover)!!), vm.songColours)
    }

    @Test
    fun aColourIsPickedFromItsSwatch() = screenTest(fake) {
        val vm = editor(blue)
        click("Main")
        assertTrue(shows("Music lights: main"))
        pick("FF0000")
        assertEquals(0xFF0000, vm.songColours!!.base)
        click("Second")
        click("Cancel")
        assertEquals(blue.dark, vm.songColours!!.dark)
        click("Stage marker edge")
        pick("00FF00")
        assertEquals(0x00FF00, vm.songColours!!.checkpointOutline)
        // Optional colours can be none.
        click("Effects")
        pick("0000FF")
        assertEquals(0x0000FF, vm.songColours!!.vfx)
        click("Effects")
        click("None")
        assertNull(vm.songColours!!.vfx)
        click("Lane glow")
        pick("123456")
        click("Effects, second")
        pick("654321")
        assertEquals(0x123456, vm.songColours!!.trackIntensityGlow)
        assertEquals(0x654321, vm.songColours!!.vfxAlternative)
    }

    @Test
    fun gradientsGainAndLoseColours() = screenTest(fake) {
        val vm = editor(blue)
        val menu = blue.gradient.size
        val inGame = blue.gradientInGame.size
        // The menu background's buttons come first, then the top multiplier's.
        click("+", index = 0)
        assertEquals(menu + 1, vm.songColours!!.gradient.size)
        // Spread evenly, the new last one a copy of the old last one.
        assertEquals(listOf(0.0, 1.0), vm.songColours!!.gradient.let { listOf(it.first().time, it.last().time) })
        assertEquals(blue.gradient.maxBy { it.time }.colour, vm.songColours!!.gradient.last().colour)
        click("−", index = 0)
        click("−", index = 0)
        assertEquals(menu - 1, vm.songColours!!.gradient.size)
        click("+", index = 1)
        assertEquals(inGame + 1, vm.songColours!!.gradientInGame.size)
        // The radial menu gradient runs from the centre; the in-game one from the top.
        click("Centre")
        assertTrue(shows("Menu Background: centre"))
        pick("ABCDEF")
        assertEquals(0xABCDEF, vm.songColours!!.gradient[0].colour)
        click("Top")
        assertTrue(shows("Top multiplier Background at the top multiplier: top"))
        pick("FEDCBA")
        assertEquals(0xFEDCBA, vm.songColours!!.gradientInGame[0].colour)
    }

    @Test
    fun streakLevelsFollowTheDifficulty() = screenTest(fake) {
        val vm = editor(blue)
        assertTrue(shows("Normal has 3 multiplier levels."))
        assertFalse(shows("Level 4"))
        val before = vm.songColours!!.forLevels(3).streaks[0].invertPerfectBar
        ui.onAllNodes(isToggleable())[0].performClick()
        frame()
        assertEquals(!before, vm.songColours!!.streaks[0].invertPerfectBar)
        click("Note inside", index = 1)
        assertTrue(shows("Level 2: inside of notes"))
        pick("111111")
        assertEquals(0x111111, vm.songColours!!.streaks[1].glow)
        click("Perfect bar", index = 0)
        pick("222222")
        click("Side sparkles", index = 2)
        pick("333333")
        assertEquals(0x222222, vm.songColours!!.streaks[0].perfectBar)
        assertEquals(0x333333, vm.songColours!!.streaks[2].vfx)
        // The play area preview at another multiplier, then the top one.
        click("x2")
        click("x3")
        vm.changeSongDifficulty(Difficulty.Extreme)
        frame()
        assertTrue(shows("Extreme has 5 multiplier levels."))
        assertTrue(shows("Level 5"))
    }
}
