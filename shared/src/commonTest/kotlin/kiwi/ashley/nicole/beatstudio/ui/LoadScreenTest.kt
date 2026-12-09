package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import kiwi.ashley.nicole.beatstudio.core.audio.PcmWem
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.moonscraper.RailMode
import kiwi.ashley.nicole.beatstudio.core.project.ProjectSettings
import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.player.PlayerTestSongs
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.player.TestCharts
import kiwi.ashley.nicole.beatstudio.project.ProjectStore
import kiwi.ashley.nicole.beatstudio.testing.ScreenTest
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LoadScreenTest {
    private val songs = PlayerTestSongs()
    private val fake = songs.fake
    private val projectsFolder = fake.files.makeFolder(fake.files.root, "Projects")

    private class Calls {
        var askMusic = 0
        var folderOpened = 0
        var continued = 0
        var back = 0
        var youTube = 0
        var about = 0
    }

    private fun ScreenTest.load(step: LoadStep, calls: Calls = Calls(), vm: PlayerViewModel = viewModel { PlayerViewModel(fake.services) }): PlayerViewModel {
        show {
            LoadScreen(
                vm, step,
                onAskMusic = { calls.askMusic++ },
                onFolderOpened = { calls.folderOpened++ },
                onContinue = { calls.continued++ },
                onBack = { calls.back++ },
                onSearchYouTube = { calls.youTube++ },
                onAbout = { calls.about++ },
            )
        }
        return vm
    }

    /** Projects saved in the projects folder, which is chosen. */
    private fun projects(vararg titles: String) {
        val store = ProjectStore(fake.files, fake.services.settings("projects"))
        store.chooseProjectsFolder(projectsFolder)
        val chart = MoonscraperConverter.convert(TestCharts.BASIC).chart
        for (t in titles) store.save(store.create(t), ProjectSettings(song = SongSettings(title = t, artist = "Band"), bpm = 120.0), chart)
    }

    @Test
    fun aNewProjectAsksForTheProjectsFolderFirst() = screenTest(fake) {
        val calls = Calls()
        load(LoadStep.Choose, calls)
        assertTrue(shows("Beatstudio"))
        // Cancelled: nothing starts.
        click("Start a new project")
        click("From YouTube Music")
        assertEquals(0, calls.youTube)
        fake.pickers.answers += projectsFolder
        click("Start a new project")
        click("From YouTube Music")
        assertEquals(1, calls.youTube)
        assertEquals(listOf("folder", "folder"), fake.pickers.launched.map { it.first })
        waitFor { shows("No projects yet in Projects. Start one below.") }
        // Now it is chosen: the start goes straight on.
        click("Start a new project")
        click("From YouTube Music")
        assertEquals(2, calls.youTube)
        click("Start a new project")
        click("Cancel")
        assertFalse(shows("From YouTube Music"))
        click("About")
        assertEquals(1, calls.about)
    }

    @Test
    fun aChartFileAsksForTheMusic() = screenTest(fake) {
        projects()
        val calls = Calls()
        val vm = load(LoadStep.Choose, calls)
        // Cancelled: nothing opens.
        click("Start a new project")
        click("From an existing chart")
        assertNull(vm.loaded)
        fake.pickers.answers += songs.chart
        click("Start a new project")
        click("From an existing chart")
        waitFor { calls.askMusic == 1 }
        assertEquals(listOf("*/*"), fake.pickers.launched.last().second)
    }

    @Test
    fun anAudioFileStartsANewChart() = screenTest(fake) {
        projects()
        val calls = Calls()
        val vm = load(LoadStep.Choose, calls)
        click("Start a new project")
        click("From a local audio file")
        assertEquals(0, calls.folderOpened)
        songs.clickTrack()
        fake.pickers.answers += songs.music
        click("Start a new project")
        click("From a local audio file")
        assertEquals(1, calls.folderOpened)
        assertNotNull(vm.loaded)
    }

    @Test
    fun aSongFolderOpensAndPreparesItsMusic() = screenTest(fake) {
        projects()
        val chart = MoonscraperConverter.convert(TestCharts.BASIC).chart
        fake.files.put("Songs/My song/chart.bundle", ChartBundle.write(chart))
        fake.files.put("Songs/My song/info.json", """{"title": "Song", "bpm": 120}""".encodeToByteArray())
        fake.files.put("Songs/My song/audio.bundle", WwiseBank.writeBundle(PcmWem.build(ByteArray(4800), channels = 2, sampleRate = 48000)))
        val calls = Calls()
        load(LoadStep.Choose, calls)
        click("Start a new project")
        click("From a mod song folder")
        assertEquals(0, calls.folderOpened)
        fake.pickers.answers += DocRef("mem:/Songs/My song")
        click("Start a new project")
        click("From a mod song folder")
        waitFor { calls.folderOpened == 1 }
    }

    @Test
    fun projectsAreListedLastOpenedFirstAndCanBeHidden() = screenTest(fake) {
        projects("Alpha", "Beta")
        val calls = Calls()
        val vm = load(LoadStep.Choose, calls)
        waitFor { vm.projectList.size == 2 }
        frame()
        assertTrue(shows("Alpha") && shows("Beta"))
        assertTrue(shows("Band  ·  saved", substring = true))
        click("Beta")
        waitFor { calls.folderOpened == 1 }
        assertEquals("Beta", vm.lastProject?.title)
        // Hidden: out of the list until shown again.
        clickIcon("More", index = 0)
        click("Hide")
        assertFalse(shows("Beta"))
        click("Show hidden (1)")
        assertTrue(shows("Beta"))
        clickIcon("More", index = 0)
        click("Unhide")
        assertFalse(shows("Show hidden", substring = true))
        assertFalse(shows("Hide hidden"))
    }

    @Test
    fun aProjectFolderIsOpenedDirectly() = screenTest(fake) {
        projects("Alpha")
        val calls = Calls()
        load(LoadStep.Choose, calls)
        click("Open a project folder")
        assertEquals(0, calls.folderOpened)
        fake.pickers.answers += fake.files.list(projectsFolder).values.first().ref
        click("Open a project folder")
        waitFor { calls.folderOpened == 1 }
        val other = fake.files.makeFolder(fake.files.root, "Other")
        fake.pickers.answers += other
        click("Change projects folder")
        waitFor { shows("No projects yet in Other. Start one below.") }
    }

    @Test
    fun theOpenChartCanBeContinued() = screenTest(fake) {
        val calls = Calls()
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.openChart(songs.chart)
        waitFor { vm.loaded != null && !vm.opening }
        load(LoadStep.Choose, calls, vm)
        click("Back to Test Song")
        assertEquals(1, calls.continued)
    }

    @Test
    fun theMusicStepLeadsToTheTempoOrTheEditor() = screenTest(fake) {
        val calls = Calls()
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.openChart(songs.chart)
        waitFor { vm.loaded != null && !vm.opening }
        load(LoadStep.Music, calls, vm)
        // What was opened.
        assertTrue(shows("4 notes: 4 taps, 0 holds, 0 rails, 0 swipes"))
        assertTrue(shows("Next: the editor."))
        ui.onNodeWithText("Continue").assertIsNotEnabled()
        click("Legacy")
        assertEquals(RailMode.Legacy, vm.railMode)
        click("Current")
        assertEquals(RailMode.StartLane, vm.railMode)
        // Cancelled, then chosen.
        click("Choose an audio file")
        assertNull(vm.audioName)
        songs.clickTrack()
        fake.pickers.answers += songs.music
        click("Choose an audio file")
        waitFor { !vm.audioConverting && vm.audioName != null }
        frame()
        assertTrue(shows("Music: song.mp3 (change)"))
        click("Continue")
        click("Continue without music")
        assertNull(vm.audioName)
        click("Back")
        assertEquals(2, calls.continued)
        assertEquals(1, calls.back)
    }

    @Test
    fun aNewChartNeedsItsTempoNext() = screenTest(fake) {
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.newChart()
        load(LoadStep.Music, vm = vm)
        assertTrue(shows("Next: find the song's tempo, so the beat grid lines up with the music."))
        // An empty chart has nothing to sum up.
        assertFalse(shows("notes:", substring = true))
    }

    @Test
    fun conversionIssuesAreListed() = screenTest(fake) {
        val chart = fake.files.put("Charts/odd.chart", TestCharts.BASIC.replace("1536 = E \"section stage2\"", "1536 = E \"section stage2\"\n  1600 = E \"bogus\"").encodeToByteArray())
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.openChart(chart)
        waitFor { vm.loaded != null && !vm.opening }
        load(LoadStep.Music, vm = vm)
        assertTrue(shows("Error at tick 1600: Unknown effect 'bogus'"))
    }

    @Test
    fun aSongFolderWhoseMusicCannotBeReadOffersToContinue() = screenTest(fake) {
        val calls = Calls()
        // A song folder whose music cannot be read: the step stays, with the error.
        val chart = MoonscraperConverter.convert(TestCharts.BASIC).chart
        fake.files.put("Songs/My song/chart.bundle", ChartBundle.write(chart))
        fake.files.put("Songs/My song/info.json", """{"bpm": 120}""".encodeToByteArray())
        // A .wem in a codec this app does not convert (MP3 in a RIFF wrapper).
        val wem = PcmWem.build(ByteArray(400), channels = 2, sampleRate = 48000).also { it[20] = 0x55; it[21] = 0 }
        fake.files.put("Songs/My song/audio.bundle", WwiseBank.writeBundle(wem))
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.openSongFolder(DocRef("mem:/Songs/My song"))
        waitFor { vm.error != null && !vm.audioConverting }
        load(LoadStep.Preparing, calls, vm)
        assertTrue(shows(vm.error!!))
        assertFalse(shows("Preparing the music..."))
        click("Continue")
        click("Back")
        assertEquals(1, calls.continued)
        assertEquals(1, calls.back)
    }

    @Test
    fun thePreparingStepWaitsWhileTheMusicIsConverted() = screenTest(fake) {
        val gate = CompletableDeferred<Unit>()
        fake.tags.gate = gate
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.newChartFromAudio(songs.music)
        load(LoadStep.Preparing, vm = vm)
        assertTrue(shows("Preparing the music..."))
        assertFalse(shows("Continue"))
        gate.complete(Unit)
        waitFor { !vm.audioConverting }
    }
}
