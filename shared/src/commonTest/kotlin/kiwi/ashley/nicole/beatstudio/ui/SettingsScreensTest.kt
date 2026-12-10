package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import kiwi.ashley.nicole.beatstudio.core.compose.BeatSnap
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.player.PlayerTestSongs
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.testing.ScreenTest
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Project settings and Editor settings. */
@OptIn(ExperimentalTestApi::class)
class SettingsScreensTest {
    private val songs = PlayerTestSongs()
    private val fake = songs.fake

    private class Calls {
        var back = 0
        var tempo = 0
        var history = 0
        var colours = 0
        var calibrate = 0
    }

    private fun ScreenTest.openChart(): PlayerViewModel {
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.openChart(songs.chart)
        waitFor { vm.loaded != null && !vm.opening }
        return vm
    }

    private fun ScreenTest.projectScreen(vm: PlayerViewModel, calls: Calls) = show {
        ProjectScreen(vm, onBack = { calls.back++ }, onOpenTempo = { calls.tempo++ }, onOpenHistory = { calls.history++ }, onOpenColours = { calls.colours++ })
    }

    /** The test chart made a project in a new projects folder, through the page's own button. */
    private fun ScreenTest.savedProject(calls: Calls = Calls()): PlayerViewModel {
        val vm = openChart()
        projectScreen(vm, calls)
        fake.pickers.answers += fake.files.makeFolder(fake.files.root, "Projects")
        click("Choose a projects folder")
        waitFor { vm.projectUri != null && !vm.projectSaving }
        frame()
        return vm
    }

    @Test
    fun aSongWithoutAProjectAsksForAProjectsFolder() = screenTest(fake) {
        val vm = openChart()
        projectScreen(vm, Calls())
        assertFalse(shows("Versions"))
        // No folder picked: still no project.
        click("Choose a projects folder")
        assertNull(vm.projectUri)
        fake.pickers.answers += fake.files.makeFolder(fake.files.root, "Projects")
        click("Choose a projects folder")
        waitFor { vm.projectUri != null }
        frame()
        assertTrue(shows("Versions"))
    }

    @Test
    fun theSongDetailsAreTyped() = screenTest(fake) {
        val vm = savedProject()
        ui.onNodeWithText("Song title (the project's name)").performTextReplacement("My Song")
        ui.onNodeWithText("Artist").performTextReplacement("The Band")
        frame()
        assertEquals("My Song", vm.song.title)
        assertEquals("The Band", vm.song.artist)
        ui.onNodeWithText("Song id (unique)").performTextReplacement("4321")
        frame()
        assertEquals(4321, vm.songId)
        // Not a positive number: the id stays.
        ui.onNodeWithText("Song id (unique)").performTextReplacement("-5")
        frame()
        assertEquals(4321, vm.songId)
        click("New id")
        assertNotEquals(4321, vm.songId)
        assertNotNull(vm.songId)
    }

    @Test
    fun theCoverIsChosenAndRemoved() = screenTest(fake) {
        val vm = savedProject()
        // Cancelled: no cover.
        click("Choose a cover picture")
        assertNull(vm.artworkUri)
        val picture = fake.files.put("Pictures/cover.png", byteArrayOf(1))
        fake.pickers.answers += picture
        click("Choose a cover picture")
        assertEquals(picture, vm.artworkUri)
        assertEquals(listOf("image/*"), fake.pickers.launched.last().second)
        click("None")
        assertNull(vm.artworkUri)
    }

    @Test
    fun theMusicIsChosen() = screenTest(fake) {
        val vm = savedProject()
        assertTrue(shows("Music: none"))
        songs.clickTrack()
        fake.pickers.answers += songs.music
        click("Choose")
        waitFor { !vm.audioConverting && vm.audioName != null }
        frame()
        assertTrue(shows("Music: song.mp3"))
        assertTrue(shows("Change"))
    }

    @Test
    fun theChartSettingsFollowTheChoices() = screenTest(fake) {
        val calls = Calls()
        val vm = savedProject(calls)
        click("Hard")
        assertEquals(Difficulty.Hard, vm.songDifficulty)
        click("Deluxe")
        assertTrue(vm.deluxe)
        click("Deluxe")
        assertFalse(vm.deluxe)
        // The test chart has the Normal defaults, so the Hard export replaces them.
        assertTrue(vm.exportsDefaultTimelines)
        assertTrue(shows("The chart uses the Normal defaults; the export uses the Hard ones."))
        click("Normal")
        assertFalse(shows("The chart uses", substring = true))
        // The only checkbox on the page.
        ui.onNode(isToggleable()).performClick()
        frame()
        assertFalse(vm.exportsDefaultTimelines)
        assertTrue(shows("Use the default speeds and perfect sizes of Normal for each stage"))
        // The colours' Edit comes first (Song), then the tempo's (Chart).
        click("Edit", index = 0)
        click("Edit", index = 1)
        click("Versions")
        clickIcon("Back")
        assertEquals(listOf(1, 1, 1, 1), listOf(calls.colours, calls.tempo, calls.history, calls.back))
    }

    @Test
    fun theProjectFolderFollowsTheTitleWhenThePageCloses() = screenTest(fake) {
        var open by mutableStateOf(true)
        val vm = openChart()
        show { if (open) ProjectScreen(vm, {}, {}, {}, {}) }
        fake.pickers.answers += fake.files.makeFolder(fake.files.root, "Projects")
        click("Choose a projects folder")
        waitFor { vm.projectUri != null && !vm.projectSaving }
        frame()
        ui.onNodeWithText("Song title (the project's name)").performTextReplacement("Renamed")
        open = false
        frame()
        waitFor { vm.projectName == "Renamed" }
    }

    @Test
    fun editorSettingsChangeHowTheEditorPlays() = screenTest(fake) {
        val calls = Calls()
        val vm = openChart()
        show { EditorSettingsScreen(vm, onBack = { calls.back++ }, onCalibrate = { calls.calibrate++ }) }
        click("75%")
        assertEquals(0.75, vm.rate)
        click("1/3")
        assertEquals(BeatSnap.Third, vm.snap)
        // Metronome first, then notes.
        val before = listOf(vm.metronome, vm.vibrateMetronome, vm.hitSounds, vm.vibrateNotes, vm.scrubSound)
        click("Sound", index = 0)
        click("Vibration", index = 0)
        click("Sound", index = 1)
        click("Vibration", index = 1)
        click("Scrub sound")
        assertEquals(before.map { !it }, listOf(vm.metronome, vm.vibrateMetronome, vm.hitSounds, vm.vibrateNotes, vm.scrubSound))
        click("Sync diagnostics")
        assertTrue(vm.syncDiagnostics)
        click("Calibrate")
        clickIcon("Back")
        assertEquals(1, calls.calibrate)
        assertEquals(1, calls.back)
    }
}
