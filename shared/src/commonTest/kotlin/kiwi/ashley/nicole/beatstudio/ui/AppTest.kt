package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import kiwi.ashley.nicole.beatstudio.core.update.AppRelease
import kiwi.ashley.nicole.beatstudio.core.update.AppVersion
import kiwi.ashley.nicole.beatstudio.core.update.ReleaseChannel
import androidx.compose.ui.test.performTextReplacement
import kiwi.ashley.nicole.beatstudio.platform.VideoResult
import kiwi.ashley.nicole.beatstudio.testing.FakePlatform
import kiwi.ashley.nicole.beatstudio.testing.FakeVideoSource
import androidx.lifecycle.Lifecycle
import kiwi.ashley.nicole.beatstudio.core.audio.PcmWem
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.update.Updates
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.player.PlayerTestSongs
import kiwi.ashley.nicole.beatstudio.player.TestCharts
import kiwi.ashley.nicole.beatstudio.testing.ScreenTest
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import kiwi.ashley.nicole.beatstudio.update.AppUpdater
import kiwi.ashley.nicole.beatstudio.core.update.UpdateState
import kiwi.ashley.nicole.beatstudio.platform.HttpResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The whole app on fake platform services: journeys through its pages. */
@OptIn(ExperimentalTestApi::class)
class AppTest {
    private val video = VideoResult("https://v/1", "Song 1", "Channel", 200, null)
    private val songs = PlayerTestSongs(FakePlatform(video = FakeVideoSource(listOf(video))))
    private val fake = songs.fake
    private val projects = fake.files.makeFolder(fake.files.root, "Projects", emptyMap())

    private fun ScreenTest.app(updater: AppUpdater = AppUpdater(fake.services)) = show { App(fake.services, updater) }

    private fun ScreenTest.waitForText(text: String) = waitFor { shows(text, substring = true) }

    /** From the first page to the editor, with the test chart and no music. */
    private fun ScreenTest.openTheTestChart() {
        fake.pickers.answers += listOf(projects, songs.chart)
        click("Start a new project")
        click("From an existing chart")
        waitForText("Do you have the song's music?")
        click("Continue without music")
        waitFor { shows("Export") }
    }

    @Test
    fun firstPageAsksForAProjectsFolder() = screenTest(fake) {
        app()
        fake.pickers.answers += projects
        assertTrue(shows("Beatstudio"))
        click("Choose a projects folder")
        assertEquals(listOf<Pair<String, Any>>("folder" to Unit), fake.pickers.launched)
        waitForText("No projects yet in Projects")
    }

    @Test
    fun aChartOpensInTheEditorWithTheScreenKeptOn() = screenTest(fake) {
        app()
        assertEquals(0, fake.screen.keptOn)
        openTheTestChart()
        assertEquals(listOf("folder", "file"), fake.pickers.launched.map { it.first })
        waitFor { fake.screen.keptOn == 1 }
        // Back to the first page, which offers the chart again.
        clickIcon("Back")
        waitForText("Back to Test Song")
        click("Back to Test Song")
        waitFor { fake.screen.keptOn == 1 }
    }

    @Test
    fun theSettingsPagesLeadBackToTheEditor() = screenTest(fake) {
        app()
        openTheTestChart()
        // Project settings, its tempo page (Done goes back to the editor), history and colours.
        click("Project")
        waitForText("Song difficulty")
        click("Edit", index = 1)
        waitForText("2. Check and fine-tune")
        click("Done")
        waitFor { shows("Project") }
        // Back from the tempo page opened there also keeps the tempo and returns to the editor.
        click("Project")
        click("Edit", index = 1)
        waitForText("2. Check and fine-tune")
        clickIcon("Back")
        waitFor { shows("Project") }
        click("Project")
        click("Versions")
        waitForText("History")
        clickIcon("Back")
        waitForText("Song difficulty")
        click("Edit", index = 0)
        waitForText("Song colours")
        clickIcon("Back")
        waitForText("Song difficulty")
        clickIcon("Back")
        // Editor settings and the audio delay calibration, which returns there.
        waitFor { showsIcon("Editor settings") }
        clickIcon("Editor settings")
        click("Calibrate")
        waitForText("Audio delay")
        clickIcon("Back")
        waitForText("Music speed")
        clickIcon("Back")
        waitFor { showsIcon("Editor settings") }
    }

    @Test
    fun theTempoPageComesFirstForANewSong() = screenTest(fake) {
        app()
        fake.pickers.answers += projects
        songs.clickTrack()
        fake.pickers.answers += songs.music
        click("Start a new project")
        click("From a local audio file")
        waitForText("1. Find the tempo in the music")
        // Back in the load flow: the first page, the song not kept for the editor.
        clickIcon("Back")
        waitForText("Start a new project")
        assertEquals(0, fake.screen.keptOn)
    }

    @Test
    fun aSongFolderMovesOnOnceItsMusicIsReady() = screenTest(fake) {
        val chart = MoonscraperConverter.convert(TestCharts.BASIC).chart
        fake.files.put("Songs/My song/chart.bundle", ChartBundle.write(chart))
        fake.files.put("Songs/My song/info.json", """{"title": "Song", "bpm": 120}""".encodeToByteArray())
        fake.files.put("Songs/My song/audio.bundle", WwiseBank.writeBundle(PcmWem.build(ByteArray(4800), channels = 2, sampleRate = 48000)))
        app()
        fake.pickers.answers += listOf(projects, DocRef("mem:/Songs/My song"))
        click("Start a new project")
        click("From a mod song folder")
        waitFor { fake.screen.keptOn == 1 }
    }

    @Test
    fun aSongFolderWhoseMusicCannotBeReadStopsAtThePreparingStep() = screenTest(fake) {
        val chart = MoonscraperConverter.convert(TestCharts.BASIC).chart
        fake.files.put("Songs/My song/chart.bundle", ChartBundle.write(chart))
        fake.files.put("Songs/My song/info.json", """{"title": "Song", "bpm": 120}""".encodeToByteArray())
        // A .wem in a codec this app does not convert (MP3 in a RIFF wrapper).
        val wem = PcmWem.build(ByteArray(400), channels = 2, sampleRate = 48000).also { it[20] = 0x55; it[21] = 0 }
        fake.files.put("Songs/My song/audio.bundle", WwiseBank.writeBundle(wem))
        app()
        fake.pickers.answers += listOf(projects, DocRef("mem:/Songs/My song"))
        click("Start a new project")
        click("From a mod song folder")
        waitForText("Unsupported .wem codec")
        click("Continue")
        waitFor { shows("Export") }
    }

    @Test
    fun theExportPageOpensFromTheEditorAndGoesBack() = screenTest(fake) {
        app()
        openTheTestChart()
        click("Export")
        click("Beatstar (mod song folder)")
        waitForText("Export to Beatstar")
        clickIcon("Back")
        waitFor { shows("Export") }
        click("Export")
        click("Beatstar (mod song folder)")
        waitForText("Export to Beatstar")
        click("Edit in Project settings")
        waitForText("Song difficulty")
    }

    @Test
    fun leavingTheAppSavesTheProject() = screenTest(fake) {
        app()
        openTheTestChart()
        val project = fake.files.list(projects).values.single()
        val saved = fake.files.list(project.ref).values.maxOf { it.lastModified }
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        frame()
        waitFor { fake.files.list(project.ref).values.maxOf { it.lastModified } > saved }
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        frame()
    }

    @Test
    fun aNewerVersionIsOfferedAtStartup() = screenTest(fake) {
        fake.http.page(
            Updates.RELEASES_URL,
            """[{"tag_name": "v9.0.0", "draft": false, "prerelease": false, "body": "", "assets": [
                {"name": "beatstudio-9.0.0-arm64-v8a.apk", "size": 10, "browser_download_url": "https://x/new.apk"}]}]""",
        )
        app()
        waitForText("Update available")
        click("Later")
        assertFalse(shows("Update available"))
    }

    @Test
    fun installingTheNewerVersionShowsItsProgressOnTheAboutPage() = screenTest(fake) {
        fake.http.page(
            Updates.RELEASES_URL,
            """[{"tag_name": "v9.0.0", "draft": false, "prerelease": false, "body": "", "assets": [
                {"name": "beatstudio-9.0.0-arm64-v8a.apk", "size": 10, "browser_download_url": "https://x/new.apk"}]}]""",
        )
        fake.http.pages["https://x/new.apk"] = HttpResponse(200, ByteArray(10))
        val updater = AppUpdater(fake.services)
        app(updater)
        waitForText("Update available")
        click("Install")
        assertFalse(shows("Update available"))
        waitFor { updater.state is UpdateState.Installing }
        frame()
        assertTrue(shows("Installing 9.0.0"))
        assertTrue(shows("Third-party licences"))
    }

    @Test
    fun aDownloadingUpdateShowsHowFarItIs() = screenTest(fake) {
        val release = AppRelease(AppVersion.parse("9.0.0")!!, prerelease = false, apks = emptyList())
        show { UpdateSection(ReleaseChannel.Stable, UpdateState.Downloading(release, 0.25f), {}, {}, {}) }
        assertTrue(shows("Downloading 9.0.0"))
        assertTrue(ui.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo(0.25f, 0f..1f))).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aboutShowsTheLicenceText() = screenTest(fake) {
        app()
        click("About")
        click("Licence")
        waitForText("Licence GPL-3.0.txt")
        clickIcon("Back")
        clickIcon("Back")
        waitForText("Start a new project")
    }

    @Test
    fun youTubeIsSearchedFromTheStartDialog() = screenTest(fake) {
        app()
        fake.pickers.answers += projects
        click("Start a new project")
        click("From YouTube Music")
        waitFor { showsIcon("Back") }
        clickIcon("Back")
        waitForText("Start a new project")
    }

    @Test
    fun aDownloadedSongStartsANewProjectAtTheTempoPage() = screenTest(fake) {
        val audio = fake.video!!.download!!.audio
        fake.files.put("video/audio.m4a", "m4a".encodeToByteArray())
        songs.clickTrack(ref = audio)
        app()
        fake.pickers.answers += projects
        click("Start a new project")
        click("From YouTube Music")
        ui.onNode(hasSetTextAction()).performTextReplacement("song")
        clickIcon("Search")
        waitForText("Song 1")
        click("Song 1")
        click("Use this song")
        waitForText("1. Find the tempo in the music")
        assertEquals(1, fake.screen.keptOn)
    }
}
