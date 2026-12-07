package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.core.moonscraper.ConversionOptions
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperChart
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.export.ExportInput
import kiwi.ashley.nicole.beatstudio.export.ExportViewModel
import kiwi.ashley.nicole.beatstudio.export.pcm16Chunks
import kiwi.ashley.nicole.beatstudio.platform.InstalledApp
import kiwi.ashley.nicole.beatstudio.player.TestCharts
import kiwi.ashley.nicole.beatstudio.testing.FakeInstalledApps
import kiwi.ashley.nicole.beatstudio.testing.FakePlatform
import kiwi.ashley.nicole.beatstudio.testing.FakeVorbisEncoder
import kiwi.ashley.nicole.beatstudio.testing.ScreenTest
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ExportScreenTest {
    private val beatstar = InstalledApp("org.example.beatmod", "Beat Mod")
    private val apps = FakeInstalledApps(beatstar, InstalledApp("org.example.notes", "Notes"))
    private val fake = FakePlatform(vorbis = FakeVorbisEncoder(available = false), apps = apps)
    private val music = fake.files.put("Music/song.wav", "not RIFF".encodeToByteArray())
    private val songs = fake.files.makeFolder(fake.files.root, "songs")

    private class Calls {
        var back = 0
        var editProject = 0
    }

    private fun input(title: String = "Song", withMusic: Boolean = true) = ExportInput(
        chart = MoonscraperConverter.convert(MoonscraperChart.parse(TestCharts.BASIC), ConversionOptions()).chart,
        bpm = 120.0,
        offsetSeconds = 0.0,
        song = SongSettings(title = title, artist = "Band", songId = 4242),
        musicUri = if (withMusic) music else null,
        musicName = "song.wav",
    )

    private fun ScreenTest.export(input: ExportInput = input(), calls: Calls = Calls()): ExportViewModel {
        fake.decoder.songs[music] = pcm16Chunks(listOf(480), channels = 1, rate = 48000) { _, _ -> 0 }
        val vm = viewModel { ExportViewModel(fake.services) }
        vm.start(input)
        show { ExportScreen(vm, onBack = { calls.back++ }, onEditProject = { calls.editProject++ }) }
        return vm
    }

    @Test
    fun theSongsFolderIsChosenOnceThenTheSongIsWritten() = screenTest(fake) {
        val calls = Calls()
        val vm = export(calls = calls)
        assertTrue(shows("4 notes · 2 stages · 120 BPM · id 4242"))
        assertTrue(shows("Choose the beatstar/songs folder once to export."))
        ui.onNodeWithText("Export").assertIsNotEnabled()
        click("Choose")
        fake.pickers.answers += songs
        click("Choose")
        assertTrue(shows("Songs folder: songs"))
        click("Export")
        waitFor { !vm.busy && vm.status != null }
        frame()
        assertTrue(shows(vm.status!!))
        assertEquals(1, fake.files.list(songs).size)
        click("Edit in Project settings")
        clickIcon("Back")
        assertEquals(1, calls.editProject)
        assertEquals(1, calls.back)
    }

    @Test
    fun whatIsMissingIsSaid() = screenTest(fake) {
        export(input(title = "", withMusic = false))
        assertTrue(shows("Give the song a title in Project settings first."))
        assertTrue(shows("Load the music in the player first."))
    }

    @Test
    fun theGameIsChosenThenStartedAfterTheExport() = screenTest(fake) {
        val vm = export()
        fake.pickers.answers += songs
        click("Choose")
        ui.onNodeWithText("Export & play").assertIsNotEnabled()
        click("Choose game")
        // Apps named like the game first; all apps on request.
        assertTrue(shows("Beat Mod"))
        click("Show all apps")
        assertTrue(shows("Notes"))
        click("Close")
        click("Choose game")
        ui.onAllNodes(isSelectable())[0].performClick()
        settle()
        assertEquals(beatstar, vm.game)
        assertTrue(shows("Change game"))
        click("Export & play in Beat Mod")
        waitFor { apps.launched.isNotEmpty() }
        assertEquals(listOf(beatstar.id), apps.launched)
    }

    @Test
    fun withoutGameAppsNothingIsFound() = screenTest(FakePlatform(vorbis = FakeVorbisEncoder(available = false), apps = FakeInstalledApps())) {
        val vm = viewModel { ExportViewModel(fake.services) }
        vm.start(input())
        show { ExportScreen(vm, {}, {}) }
        click("Choose game")
        assertTrue(shows("No app with \"beat\" in its name was found."))
    }

    @Test
    fun withoutTheGameScreenTheButtonsAreHidden() = screenTest(FakePlatform(apps = null)) {
        val vm = viewModel { ExportViewModel(fake.services) }
        vm.start(input())
        show { ExportScreen(vm, {}, {}) }
        assertTrue(!shows("Choose game"))
        assertNull(vm.game)
    }
}
