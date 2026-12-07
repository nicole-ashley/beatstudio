package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.audio.PcmWem
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.moonscraper.RailMode
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.platform.AudioTags
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.testing.viewModelTest
import kiwi.ashley.nicole.beatstudio.testing.waitUntil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerOpeningTest {
    private val songs = PlayerTestSongs()
    private val fake = songs.fake

    @Test
    fun aChartThatCannotBeReadSetsTheError() = viewModelTest {
        val bad = fake.files.put("Charts/bad.chart", "[Song]\n{\n  Resolution = 0\n}\n".encodeToByteArray())
        val vm = make { PlayerViewModel(fake.services) }
        var opened = false
        vm.openChart(bad) { opened = true }
        waitUntil { !vm.opening }
        assertNotNull(vm.error)
        assertNull(vm.loaded)
        assertFalse(opened)
    }

    @Test
    fun aSongFolderOpensItsChartAndConvertsItsAudio() = viewModelTest {
        val chart = MoonscraperConverter.convert(TestCharts.BASIC).chart
        fake.files.put("Songs/My song/chart.bundle", ChartBundle.write(chart))
        fake.files.put("Songs/My song/info.json", """{"title": "Song", "artist": "Band", "bpm": 120}""".encodeToByteArray())
        val wem = PcmWem.build(ByteArray(4800), channels = 2, sampleRate = 48000)
        fake.files.put("Songs/My song/audio.bundle", WwiseBank.writeBundle(wem))
        val vm = make { PlayerViewModel(fake.services) }
        var opened = false
        vm.openSongFolder(DocRef("mem:/Songs/My song")) { opened = true }
        waitUntil { opened && !vm.audioConverting }
        assertEquals("Song", vm.song.title)
        assertEquals(120.0, vm.bpm)
        assertEquals("audio.bundle", vm.audioName)
        assertEquals(DocRef("mem:/Songs/My song/audio.bundle"), vm.audioSourceUri)
        // The bundle's audio is played from a converted copy.
        assertNotEquals(vm.audioSourceUri, vm.audioUri)
    }

    @Test
    fun infoJsonSetsTheTempoAndTheSong() = viewModelTest {
        val info = fake.files.put("Songs/info.json", """{"title": "From info", "bpm": 150, "maxScore": 9000}""".encodeToByteArray())
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart() }
        vm.changeAudioOffset(250)
        vm.openInfo(info)
        waitUntil { !vm.opening }
        assertEquals(150.0, vm.bpm)
        // Game audio starts on beat 0.
        assertEquals(0, vm.audioOffsetMs)
        assertEquals(TempoSource.Typed, vm.tempoSource)
        assertEquals(9000, vm.loaded?.maxScore)
        assertEquals("From info", vm.song.title)
    }

    @Test
    fun aNewChartIsEmptyAndNeedsItsTempo() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart() }
        vm.newChart()
        assertEquals("New chart", vm.song.title)
        assertTrue(vm.loaded!!.chart.notes.isEmpty())
        assertEquals(PlayerViewModel.PLACEHOLDER_BPM, vm.bpm)
        assertEquals(TempoSource.Placeholder, vm.tempoSource)
        assertNull(vm.audioUri)
    }

    @Test
    fun aNewChartForADownloadedSongTakesItsMusicAndCover() = viewModelTest {
        val cover = fake.files.put("Covers/cover.jpg", byteArrayOf(1))
        val vm = make { PlayerViewModel(fake.services) }
        vm.newChartFromSong("Title", "Artist", songs.music, "Downloaded.m4a", cover)
        waitUntil { !vm.audioConverting }
        assertEquals("Title", vm.song.title)
        assertEquals("Artist", vm.song.artist)
        assertEquals(cover, vm.artworkUri)
        assertEquals("cover.jpg", vm.artworkName)
        assertEquals("Downloaded.m4a", vm.audioName)
        assertEquals(songs.music, vm.audioUri)
    }

    @Test
    fun aJpegTagPictureIsCachedAsJpeg() = viewModelTest {
        fake.tags.tags[songs.music] = AudioTags(null, null, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0, 1))
        val vm = make { PlayerViewModel(fake.services) }
        vm.newChartFromAudio(songs.music)
        waitUntil { !vm.audioConverting && vm.audioUri != null }
        assertTrue(assertNotNull(vm.artworkUri).value.endsWith(".jpg"))
    }

    @Test
    fun skippingTheMusicLeavesTheMetronome() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart(); vm.openTestMusic() }
        vm.skipAudio()
        assertNull(vm.audioUri)
        assertNull(vm.audioName)
        vm.startPlayer()
        assertTrue(vm.metronome)
    }

    @Test
    fun musicThatCannotBeReadIsDropped() = viewModelTest {
        val bad = fake.files.put("Music/bad.wem", WwiseBank.writeBundle(PcmWem.build(ByteArray(400), 2, 48000).also { it[20] = 0x55 }))
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart() }
        vm.openAudio(bad)
        waitUntil { !vm.audioConverting }
        assertNull(vm.audioName)
        assertNull(vm.audioSourceUri)
        assertTrue(vm.error!!.startsWith("Could not read the audio: Unsupported .wem codec"))
    }

    @Test
    fun theWaveformIsReadFromTheMusic() = viewModelTest {
        songs.clickTrack(seconds = 5.0)
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart(); vm.openTestMusic() }
        val waveform = assertNotNull(vm.waveform)
        assertEquals(5.0, waveform.seconds, 0.1)
    }

    @Test
    fun musicThatCannotBeDecodedHasNoWaveform() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart(); vm.openTestMusic() }
        assertNull(vm.waveform)
        assertFalse(vm.waveformLoading)
        assertEquals(songs.music, vm.audioUri)
    }

    @Test
    fun changingTheMusicSwapsThePlayerAndKeepsThePosition() = viewModelTest {
        val other = fake.files.put("Music/other.mp3", "ID3 other".encodeToByteArray())
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.seekTo(3.0)
        vm.play()
        vm.changeMusic(other)
        waitUntil { !vm.audioConverting }
        assertFalse(vm.isPlaying)
        assertEquals("other.mp3", vm.audioName)
        assertEquals(other, vm.audioSourceUri)
        val (first, second) = fake.songPlayer.opened
        assertTrue(first.released)
        assertEquals(other, second.ref)
        assertEquals(3_000L, second.seeks.last())
        assertFalse(vm.metronome)
    }

    @Test
    fun musicThatCannotBeReadKeepsTheOldMusic() = viewModelTest {
        val bad = fake.files.put("Music/bad.bundle", WwiseBank.writeBundle(PcmWem.build(ByteArray(400), 2, 48000).also { it[20] = 0x55 }))
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.changeMusic(bad)
        waitUntil { !vm.audioConverting }
        assertEquals("song.mp3", vm.audioName)
        assertEquals(songs.music, vm.audioUri)
        assertTrue(vm.message!!.startsWith("Could not read the audio:"))
    }

    @Test
    fun anotherRailReadingReloadsTheChart() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart(); vm.openTestMusic() }
        // The file is read again: a change on disk shows it.
        fake.files.overwrite(songs.chart, TestCharts.BASIC.replace("Test Song", "Read again").encodeToByteArray())
        val other = RailMode.entries.first { it != vm.railMode }
        vm.changeRailMode(other)
        waitUntil { !vm.opening }
        assertEquals("Read again", vm.loaded?.song?.title)
        assertEquals(other, vm.railMode)
        // The music stays.
        assertEquals(songs.music, vm.audioUri)
    }

    @Test
    fun anotherRailReadingDoesNotReloadOtherCharts() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.newChart()
        val before = vm.loaded
        vm.changeRailMode(RailMode.entries.first { it != vm.railMode })
        assertFalse(vm.opening)
        assertTrue(vm.loaded === before)
    }
}
