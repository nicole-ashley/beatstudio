package kiwi.ashley.nicole.beatstudio.export

import kiwi.ashley.nicole.beatstudio.core.moonscraper.ConversionOptions
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperChart
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.player.TestCharts
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.platform.InstalledApp
import kiwi.ashley.nicole.beatstudio.testing.FakeInstalledApps
import kiwi.ashley.nicole.beatstudio.testing.FakePlatform
import kiwi.ashley.nicole.beatstudio.testing.FakeVorbisEncoder
import kiwi.ashley.nicole.beatstudio.testing.viewModelTest
import kiwi.ashley.nicole.beatstudio.testing.waitUntil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExportViewModelTest {
    private val beatstar = InstalledApp("com.spaceapegames.beatstar", "Beatstar")
    private val apps = FakeInstalledApps(beatstar, InstalledApp("org.example.notes", "Notes"))
    // Without the Vorbis encoder the export writes PCM, which needs no real encoder.
    private val fake = FakePlatform(vorbis = FakeVorbisEncoder(available = false), apps = apps)
    private val music = fake.files.put("Music/song.wav", "not RIFF".encodeToByteArray())
    private val songs = fake.files.makeFolder(fake.files.root, "songs")

    private fun input(title: String = "Song") = ExportInput(
        chart = MoonscraperConverter.convert(MoonscraperChart.parse(TestCharts.BASIC), ConversionOptions()).chart,
        bpm = 120.0,
        offsetSeconds = 0.0,
        song = SongSettings(title = title, artist = "Band", songId = 4242),
        musicUri = music,
        musicName = "song.wav",
    )

    @Test
    fun writesTheSongFolder() = viewModelTest {
        fake.decoder.songs[music] = pcm16Chunks(listOf(4800), channels = 2, rate = 48000) { f, _ -> f % 100 }
        val vm = make { ExportViewModel(fake.services) }
        vm.start(input())
        assertFalse(vm.canExport)
        vm.pickSongsFolder(songs)
        assertTrue(songs in fake.files.kept)
        assertTrue(vm.canExport)
        vm.export()
        waitUntil { !vm.busy }
        assertNull(vm.error)
        val folder = fake.files.list(songs).values.single()
        assertEquals("Band_-_Song_4242", folder.name)
        val names = fake.files.list(folder.ref).keys
        assertEquals(setOf(SongExport.INFO_FILE, "chart.bundle", "audio.bundle", "artwork.bundle", "config.json"), names)
        assertEquals(listOf("Song" to "Band"), fake.images.titleCards)
        assertEquals(1f, vm.progress)
    }

    @Test
    fun remembersTheSongsFolderAndTheId() = viewModelTest {
        fake.decoder.songs[music] = pcm16Chunks(listOf(480), channels = 1, rate = 48000) { _, _ -> 0 }
        val first = make { ExportViewModel(fake.services) }
        first.pickSongsFolder(songs)
        first.start(input().copy(song = SongSettings(title = "Song", artist = "Band")))
        val id = first.id
        first.export()
        waitUntil { !first.busy }
        val second = make { ExportViewModel(fake.services) }
        assertEquals(songs, second.songsFolder)
        assertEquals("songs", second.songsFolderName)
        second.start(input().copy(song = SongSettings(title = "Song", artist = "Band")))
        assertEquals(id, second.id)
    }

    @Test
    fun startsTheChosenGame() = viewModelTest {
        fake.decoder.songs[music] = pcm16Chunks(listOf(480), channels = 1, rate = 48000) { _, _ -> 0 }
        val vm = make { ExportViewModel(fake.services) }
        vm.pickSongsFolder(songs)
        vm.start(input())
        assertTrue(vm.canPlayGame)
        // The Beatstar mod under the official package is chosen until the user picks another.
        assertEquals(beatstar, vm.game)
        assertEquals(listOf(beatstar), vm.gameCandidates())
        assertEquals(2, vm.allApps().size)
        vm.exportAndPlay()
        waitUntil { !vm.busy }
        assertEquals(listOf(beatstar.id), apps.launched)
    }

    @Test
    fun saysWhenTheGameIsGone() = viewModelTest {
        fake.decoder.songs[music] = pcm16Chunks(listOf(480), channels = 1, rate = 48000) { _, _ -> 0 }
        val vm = make { ExportViewModel(fake.services) }
        vm.pickSongsFolder(songs)
        vm.start(input())
        apps.apps.remove(beatstar)
        vm.exportAndPlay()
        waitUntil { !vm.busy }
        assertEquals("Beatstar is not installed. Choose the game again.", vm.error)
    }

    @Test
    fun hidesTheGameWhereAppsCannotBeStarted() = viewModelTest {
        val vm = make { ExportViewModel(FakePlatform(apps = null).services) }
        vm.start(input())
        assertFalse(vm.canPlayGame)
        assertNull(vm.game)
        assertFalse(vm.canExportAndPlay)
    }
}
