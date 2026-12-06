package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.platform.AudioDevice
import kiwi.ashley.nicole.beatstudio.platform.AudioTags
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.Pixels
import kiwi.ashley.nicole.beatstudio.testing.FakeAudioRoute
import kiwi.ashley.nicole.beatstudio.testing.FakePlatform
import kiwi.ashley.nicole.beatstudio.testing.viewModelTest
import kiwi.ashley.nicole.beatstudio.testing.waitUntil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerViewModelTest {
    private val fake = FakePlatform()
    private val chart = fake.files.put("Charts/song.chart", TestCharts.BASIC.encodeToByteArray())
    private val music = fake.files.put("Music/song.mp3", "ID3 music".encodeToByteArray())

    private suspend fun PlayerViewModel.openTestChart() {
        openChart(chart)
        waitUntil { loaded != null && !opening }
    }

    private suspend fun PlayerViewModel.openTestMusic() {
        openAudio(music)
        waitUntil { !audioConverting }
    }

    @Test
    fun playsWithTheMetronomeWithoutMusic() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.openTestChart()
        assertEquals("Test Song", vm.song.title)
        vm.startPlayer()
        assertNotNull(vm.playfield)
        assertTrue(vm.metronome)
        assertTrue(fake.songPlayer.opened.isEmpty())
        vm.play()
        assertTrue(vm.isPlaying)
        vm.pause()
        assertFalse(vm.isPlaying)
    }

    @Test
    fun drivesTheSongPlayer() = viewModelTest {
        fake.songPlayer.durationMs = 90_000
        val vm = make { PlayerViewModel(fake.services) }
        vm.openTestChart()
        vm.openTestMusic()
        assertEquals(music, vm.audioUri)
        assertEquals("song.mp3", vm.audioName)
        vm.startPlayer()
        val player = fake.songPlayer.opened.single()
        assertEquals(music, player.ref)
        assertFalse(vm.metronome)
        vm.changeRate(1.5)
        assertEquals(1.5, player.rate)
        vm.play()
        assertTrue(player.playing)
        vm.seekTo(12.5)
        assertEquals(12_500L, player.seeks.last())
        vm.onFrame()
        assertEquals(90.0, vm.lengthSeconds)
        vm.pause()
        assertFalse(player.playing)
        vm.stopPlayer()
        assertTrue(player.released)
    }

    @Test
    fun scrubbingMovesThePausedTrackWithoutSeeking() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.openTestChart()
        vm.openTestMusic()
        vm.startPlayer()
        val player = fake.songPlayer.opened.single()
        vm.scrubTo(4.0)
        assertEquals(4.0, vm.songSeconds)
        assertTrue(player.seeks.isEmpty())
        // The audio seeks when it plays.
        vm.play()
        assertEquals(4_000L, player.seeks.single())
    }

    @Test
    fun keepsSettingsBetweenRuns() = viewModelTest {
        val first = make { PlayerViewModel(fake.services) }
        assertTrue(first.vibrateNotes)
        first.changeVibrateNotes(false)
        first.changeTapDelay(40)
        val second = make { PlayerViewModel(fake.services) }
        assertFalse(second.vibrateNotes)
        assertEquals(40, second.tapDelayMs)
    }

    @Test
    fun keepsAnAudioDelayForEachOutput() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        val route = fake.routes.single()
        assertFalse(vm.audioDelaySet)
        vm.changeAudioDelay(120)
        val buds = AudioDevice("bt:buds", "Buds", bluetooth = true)
        route.switchTo(buds)
        assertEquals(buds, vm.outputDevice)
        assertEquals(0, vm.audioDelayMs)
        assertFalse(vm.audioDelaySet)
        vm.changeAudioDelay(250)
        route.switchTo(FakeAudioRoute.SPEAKER)
        assertEquals(120, vm.audioDelayMs)
        assertTrue(vm.audioDelaySet)
    }

    @Test
    fun newSongFromAFileTakesItsTagsAndCover() = viewModelTest {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2)
        fake.tags.tags[music] = AudioTags("Tagged", "Band", png)
        val vm = make { PlayerViewModel(fake.services) }
        vm.newChartFromAudio(music)
        waitUntil { !vm.audioConverting && vm.audioUri != null }
        assertEquals("Tagged", vm.song.title)
        assertEquals("Band", vm.song.artist)
        val cover = assertNotNull(vm.artworkUri)
        assertTrue(cover.value.endsWith(".png"))
        assertEquals(png.toList(), fake.files.bytes(cover).toList())
    }

    @Test
    fun newSongWithoutTagsUsesTheFileName() = viewModelTest {
        val file = fake.files.put("Music/Artist - Title.mp3", "ID3".encodeToByteArray())
        val vm = make { PlayerViewModel(fake.services) }
        vm.newChartFromAudio(file)
        waitUntil { !vm.audioConverting && vm.audioUri != null }
        assertEquals("Title", vm.song.title)
        assertEquals("Artist", vm.song.artist)
        assertNull(vm.artworkUri)
    }

    @Test
    fun aCoverGivesTheSongItsColours() = viewModelTest {
        val cover = DocRef("mem:/cover.png")
        fake.images.pictures[cover] = Pixels(1, 1, intArrayOf(0xFF2060C0.toInt()))
        val vm = make { PlayerViewModel(fake.services) }
        vm.openTestChart()
        vm.changeCover(cover)
        waitUntil { vm.songColours != null }
        assertEquals(cover, vm.artworkUri)
    }

    @Test
    fun savesAChartFile() = viewModelTest {
        val out = fake.files.put("Export/out.chart", ByteArray(0))
        val vm = make { PlayerViewModel(fake.services) }
        vm.openTestChart()
        vm.startPlayer()
        vm.saveChart(out)
        waitUntil { vm.message != null }
        assertEquals("Saved 4 notes", vm.message)
        assertTrue(fake.files.bytes(out).decodeToString().startsWith("[Song]"))
    }

    @Test
    fun everySongBecomesAProjectAndIsSaved() = viewModelTest {
        val projects = fake.files.makeFolder(fake.files.root, "Projects")
        val vm = make { PlayerViewModel(fake.services) }
        vm.chooseProjectsFolder(projects)
        assertTrue(vm.hasProjectsFolder)
        vm.openTestChart()
        vm.openTestMusic()
        vm.startPlayer()
        vm.ensureProject()
        waitUntil { vm.projectUri != null && !vm.opening }
        vm.saveProject(force = true)
        waitUntil { vm.projectSavedAt != null && !vm.projectSaving }
        val dir = assertNotNull(vm.projectUri)
        val names = fake.files.list(dir).keys
        assertTrue("project.json" in names, "$names")
        assertTrue("chart.json" in names)
        assertTrue("music.mp3" in names, "$names")
        vm.refreshProjects()
        waitUntil { !vm.projectListLoading && vm.projectList.isNotEmpty() }
        assertEquals("Test Song", vm.projectList.single().title)
    }
}
