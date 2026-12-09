package kiwi.ashley.nicole.beatstudio.export

import kiwi.ashley.nicole.beatstudio.core.moonscraper.ConversionOptions
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperChart
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.player.TestCharts
import kiwi.ashley.nicole.beatstudio.core.TestPaths
import kiwi.ashley.nicole.beatstudio.core.audio.PcmWem
import kiwi.ashley.nicole.beatstudio.core.audio.SoundBank
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbis
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.platform.InstalledApp
import kiwi.ashley.nicole.beatstudio.platform.VorbisEncoder
import kiwi.ashley.nicole.beatstudio.platform.VorbisStream
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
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

    @Test
    fun remembersThePickedGame() = viewModelTest {
        val notes = apps.apps[1]
        val vm = make { ExportViewModel(fake.services) }
        vm.pickGame(notes)
        assertEquals(notes, vm.game)
        assertEquals(listOf(notes, beatstar), vm.gameCandidates())
        val again = make { ExportViewModel(fake.services) }
        assertEquals(notes, again.game)
    }

    @Test
    fun saysWhenTheGameCannotBeOpened() = viewModelTest {
        fake.decoder.songs[music] = pcm16Chunks(listOf(480), channels = 1, rate = 48000) { _, _ -> 0 }
        val vm = make { ExportViewModel(fake.services) }
        vm.pickSongsFolder(songs)
        vm.start(input())
        apps.launchError = IllegalStateException("blocked")
        vm.exportAndPlay()
        waitUntil { !vm.busy }
        assertEquals("Could not open Beatstar: blocked", vm.error)
        assertTrue(apps.launched.isEmpty())
    }

    @Test
    fun reportsAFailedExport() = viewModelTest {
        val vm = make { ExportViewModel(fake.services) }
        vm.pickSongsFolder(songs)
        vm.start(input().copy(musicUri = null))
        vm.export()
        waitUntil { !vm.busy }
        assertEquals("Export failed: Load the music in the player first", vm.error)
        assertNull(vm.status)
        assertTrue(fake.files.list(songs).isEmpty())
    }

    @Test
    fun usesGameAudioAsItIs() = viewModelTest {
        val wem = PcmWem.build(ByteArray(480 * 4), channels = 2, sampleRate = 48000)
        val sources = listOf(
            fake.files.put("Music/song.wem", wem),
            fake.files.put("Music/audio.bundle", WwiseBank.writeBundle(wem)),
        )
        for (source in sources) {
            val vm = make { ExportViewModel(fake.services) }
            vm.pickSongsFolder(songs)
            vm.start(input().copy(musicUri = source))
            vm.export()
            waitUntil { !vm.busy }
            // The fake decoder has no audio for these files, so any decoding would fail the export.
            assertNull(vm.error)
        }
        assertEquals(1, fake.files.list(songs).size)
    }

    /** A [VorbisEncoder] that gives a fixed Ogg Vorbis stream (3 s at 44.1 kHz stereo) whatever it is given. */
    private class FixedOggEncoder : VorbisEncoder {
        override val available = true
        val started = mutableListOf<Triple<Int, Int, Float>>()
        private val ogg = SystemFileSystem.source(Path(TestPaths.RESOURCES, "fixtures/tones-q4.ogg")).buffered().use { it.readByteArray() }

        override fun start(channels: Int, rate: Int, quality: Float): VorbisStream {
            started += Triple(channels, rate, quality)
            return object : VorbisStream {
                override fun headers() = ogg
                override fun write(pcm: ShortArray, frames: Int) = ByteArray(0)
                override fun finish() = ByteArray(0)
                override fun release() {}
            }
        }
    }

    @Test
    fun withTheVorbisEncoderTheMusicBecomesWwiseVorbisAt44kHzStereo() = viewModelTest {
        val encoder = FixedOggEncoder()
        fake.decoder.songs[music] = pcm16Chunks(listOf(4800), channels = 1, rate = 48000) { f, _ -> f % 100 }
        val vm = make { ExportViewModel(fake.services.copy(vorbis = encoder)) }
        vm.pickSongsFolder(songs)
        vm.start(input())
        vm.export()
        waitUntil { !vm.busy }
        assertNull(vm.error)
        // Mono music is encoded as stereo.
        assertEquals(listOf(Triple(2, 44100, 0.4f)), encoder.started)
        val folder = fake.files.list(songs).values.single()
        val bundle = fake.files.readBytes(fake.files.list(folder.ref).getValue("audio.bundle").ref)
        val wem = SoundBank.extractWem(bundle)
        assertEquals(44100, WwiseVorbis(wem).sampleRate)
    }
}
