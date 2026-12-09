package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.PcmChunk
import kiwi.ashley.nicole.beatstudio.testing.viewModelTest
import kiwi.ashley.nicole.beatstudio.testing.waitUntil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerTempoTest {
    private val songs = PlayerTestSongs()
    private val fake = songs.fake

    /** The test chart's notes, moved later by [beats] (as an export moves them by its offset). */
    private fun bakedChart(beats: Double) = MoonscraperConverter.convert(TestCharts.BASIC).chart.mapBeats { it + beats }

    private fun assertBeats(expected: List<Double>, actual: List<Double>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) -> assertEquals(e, a, 0.05) }
    }

    @Test
    fun theTempoPageHasItsOwnPosition() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.selectMode(PlayMode.Test)
        vm.seekTo(6.0)
        vm.play()
        vm.enterTempoPage()
        assertFalse(vm.isPlaying)
        assertEquals(PlayMode.Edit, vm.mode)
        assertEquals(0.0, vm.songSeconds)
        vm.seekTo(3.0)
        vm.leaveTempoPage(confirmed = false)
        assertEquals(6.0, vm.songSeconds)
        vm.enterTempoPage()
        assertEquals(3.0, vm.songSeconds)
        vm.play()
        vm.leaveTempoPage(confirmed = true)
        assertFalse(vm.isPlaying)
        assertFalse(vm.needsTempo)
    }

    @Test
    fun aTypedTempoIsKeptWithinLimits() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.setSegmentBpm(0, 130.0)
        assertNull(vm.bpm)
        with(songs) { vm.openAndStart() }
        vm.setSegmentBpm(0, 130.1234)
        assertEquals(130.123, vm.bpm)
        assertEquals(TempoSource.Typed, vm.tempoSource)
        vm.setSegmentBpm(0, 5.0)
        vm.setSegmentBpm(0, 2000.0)
        vm.setSegmentBpm(3, 100.0)
        assertEquals(130.123, vm.bpm)
    }

    @Test
    fun tempoChangesAreAddedMovedAndRemoved() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.seekTo(2.0)
        vm.addTempoChange()
        assertEquals(listOf(TempoChange(4.0, 120.0)), vm.tempoChanges)
        assertEquals("Tempo change added. Tap or type its BPM", vm.message)
        // Just before it, the nearest beat already has the change.
        vm.seekTo(1.9)
        vm.addTempoChange()
        assertEquals("There is already a tempo change on this beat", vm.message)
        assertEquals(1, vm.tempoChanges.size)
        vm.seekTo(2.0)
        assertEquals(1, vm.tempoSegmentIndex)
        vm.setSegmentBpm(1, 60.0)
        assertEquals(listOf(TempoChange(4.0, 60.0)), vm.tempoChanges)
        // The first tempo stays as it is.
        assertEquals(120.0, vm.bpm)
        vm.moveTempoChange(1, 2)
        assertEquals(6.0, vm.tempoChanges.single().beat)
        vm.moveTempoChange(0, 2)
        vm.removeTempoChange(0)
        assertEquals(6.0, vm.tempoChanges.single().beat)
        vm.removeTempoChange(1)
        assertTrue(vm.tempoChanges.isEmpty())
        assertEquals(0, vm.tempoSegmentIndex)
    }

    @Test
    fun theBarStartGoesRoundTheBar() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.shiftBarStart(-1)
        assertEquals(3, vm.barStartBeat)
        vm.shiftBarStart(2)
        assertEquals(1, vm.barStartBeat)
    }

    @Test
    fun theTempoIsFoundInTheMusic() = viewModelTest {
        songs.clickTrack(bpm = 128.0, offsetSeconds = 0.1)
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.detectTempo()
        waitUntil { !vm.detectingTempo }
        assertEquals(128.0, vm.bpm)
        assertEquals(100.0, vm.audioOffsetMs.toDouble(), 10.0)
        assertEquals(TempoSource.Detected, vm.tempoSource)
        assertEquals("Found 128 BPM, offset ${vm.audioOffsetMs} ms", vm.detectedTempo)
    }

    @Test
    fun withNoHitsBeforeTheFirstTempoChangeTheFoundOffsetIsKept() = viewModelTest {
        // The clicks start after the change at beat 1 (0.5 s), so there is nothing to align to before it.
        songs.clickTrack(bpm = 128.0, offsetSeconds = 0.6)
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.seekTo(0.5)
        vm.addTempoChange()
        assertEquals(1.0, vm.tempoChanges.single().beat)
        vm.detectTempo()
        waitUntil { !vm.detectingTempo }
        assertEquals(128.0, vm.bpm)
        // 0.6 s is 131 ms after a beat of the 128 BPM grid.
        assertEquals(131.0, vm.audioOffsetMs.toDouble(), 10.0)
        assertEquals(1, vm.tempoChanges.size)
    }

    @Test
    fun silenceHasNoTempo() = viewModelTest {
        fake.decoder.songs[songs.music] = PlayerTestSongs.clicks(120.0, offsetSeconds = 1000.0, seconds = 20.0)
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.detectTempo()
        waitUntil { !vm.detectingTempo }
        assertEquals("No steady beat found: tap the tempo instead.", vm.detectedTempo)
        assertEquals(120.0, vm.bpm)
        vm.alignGridToMusic()
        assertEquals("No steady beat found in the music", vm.message)
    }

    @Test
    fun withoutMusicThereIsNothingToListenTo() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart(withMusic = false) }
        vm.detectTempo()
        assertFalse(vm.detectingTempo)
        vm.alignGridToMusic()
        assertNull(vm.message)
        assertNull(vm.detectedTempo)
    }

    @Test
    fun theTempoIsFoundByItselfOnceForANewSong() = viewModelTest {
        songs.clickTrack(bpm = 100.0)
        val vm = make { PlayerViewModel(fake.services) }
        vm.newChart()
        with(songs) { vm.openTestMusic() }
        vm.startPlayer()
        vm.autoDetectTempo()
        assertNull(vm.detectedTempo)
        vm.enterTempoPage()
        vm.autoDetectTempo()
        waitUntil { !vm.detectingTempo }
        assertEquals(100.0, vm.bpm)
        vm.setSegmentBpm(0, 90.0)
        vm.autoDetectTempo()
        assertFalse(vm.detectingTempo)
        assertEquals(90.0, vm.bpm)
    }

    @Test
    fun theGridIsPutOnTheMusicsHits() = viewModelTest {
        songs.clickTrack(bpm = 120.0, offsetSeconds = 0.08)
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.alignGridToMusic()
        assertEquals(80.0, vm.audioOffsetMs.toDouble(), 10.0)
        assertEquals("Grid on the music's hits (offset ${vm.audioOffsetMs} ms)", vm.message)
    }

    @Test
    fun aGameChartGetsItsOffsetBackWhenTheTempoIsFound() = viewModelTest {
        fake.files.put("Songs/A/chart.bundle", ChartBundle.write(bakedChart(0.2)))
        songs.clickTrack(bpm = 120.0, offsetSeconds = 0.1)
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSongFolder(DocRef("mem:/Songs/A"))
        waitUntil { vm.loaded != null && !vm.opening }
        assertTrue(vm.needsTempo)
        with(songs) { vm.openTestMusic() }
        vm.startPlayer()
        vm.detectTempo()
        waitUntil { !vm.detectingTempo }
        assertEquals(120.0, vm.bpm)
        assertEquals(100.0, vm.audioOffsetMs.toDouble(), 15.0)
        assertEquals("Offset found in the music and the notes: ${vm.audioOffsetMs} ms", vm.message)
        assertEquals("Found 120 BPM, offset ${vm.audioOffsetMs} ms", vm.detectedTempo)
        // The notes keep their time: back near the beats they had before the export.
        assertBeats(listOf(1.0, 2.0, 3.0, 5.0), vm.playfield!!.chart.notes.map { it.startBeat })
    }

    @Test
    fun aGameSongFolderGetsItsOffsetBackWhenItsMusicIsRead() = viewModelTest {
        fake.files.put("Songs/A/chart.bundle", ChartBundle.write(bakedChart(0.2)))
        fake.files.put("Songs/A/info.json", """{"bpm": 120}""".encodeToByteArray())
        songs.clickTrack(bpm = 120.0, offsetSeconds = 0.1)
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSongFolder(DocRef("mem:/Songs/A"))
        waitUntil { vm.loaded != null && !vm.opening }
        assertFalse(vm.needsTempo)
        with(songs) { vm.openTestMusic() }
        assertEquals(100.0, vm.audioOffsetMs.toDouble(), 15.0)
        assertBeats(listOf(1.0, 2.0, 3.0, 5.0), vm.loaded!!.chart.notes.map { it.startBeat })
    }

    @Test
    fun aGameChartWithInfoGetsItsOffsetBack() = viewModelTest {
        val bundle = fake.files.put("Songs/chart.bundle", ChartBundle.write(bakedChart(0.2)))
        val info = fake.files.put("Songs/info.json", """{"bpm": 120}""".encodeToByteArray())
        songs.clickTrack(bpm = 120.0, offsetSeconds = 0.1)
        val vm = make { PlayerViewModel(fake.services) }
        vm.openChart(bundle)
        waitUntil { vm.loaded != null && !vm.opening }
        with(songs) { vm.openTestMusic() }
        vm.openInfo(info)
        waitUntil { !vm.opening }
        assertEquals(100.0, vm.audioOffsetMs.toDouble(), 15.0)
    }

    @Test
    fun tappingSetsTheTempoAndCanBeUndone() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart(withMusic = false) }
        vm.enterTempoPage()
        repeat(6) {
            vm.tempoTap()
            withContext(Dispatchers.Default) { delay(300) }
        }
        assertTrue(vm.isPlaying)
        assertEquals(6, vm.tempoTapCount)
        assertNotNull(vm.tempoEstimate)
        assertEquals(TempoSource.Tapped, vm.tempoSource)
        // 300 ms apart: about 200 BPM.
        assertEquals(200.0, vm.bpm!!, 25.0)
        vm.undoTempoTaps()
        assertEquals(120.0, vm.bpm)
        assertEquals(0, vm.audioOffsetMs)
        assertEquals(TempoSource.Placeholder, vm.tempoSource)
        assertEquals(0, vm.tempoTapCount)
        assertNull(vm.tempoEstimate)
        assertEquals("Taps undone", vm.message)
    }

    @Test
    fun tappingAfterATempoChangeSetsThatPart() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart(withMusic = false) }
        vm.seekTo(1.0)
        vm.addTempoChange()
        repeat(6) {
            vm.tempoTap()
            withContext(Dispatchers.Default) { delay(300) }
        }
        assertEquals(120.0, vm.bpm)
        assertEquals(200.0, vm.tempoChanges.single().bpm, 25.0)
    }

    @Test
    fun aTempoChangeInTheMusicIsFound() = viewModelTest {
        // 120 BPM for 20 s, then 150 BPM.
        val first = PlayerTestSongs.clicks(120.0, 0.0, 20.0)
        val second = PlayerTestSongs.clicks(150.0, 0.0, 20.0).map {
            PcmChunk(it.bytes, it.size, it.encoding, it.channels, it.sampleRate, it.positionSeconds + 20.0, 40.0)
        }
        fake.decoder.songs[songs.music] = first + second
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.detectTempo()
        waitUntil { !vm.detectingTempo }
        assertEquals(120.0, vm.bpm)
        val change = vm.tempoChanges.single()
        assertEquals(150.0, change.bpm, 1.0)
        assertEquals(40.0, change.beat, 2.0)
        assertTrue(vm.detectedTempo!!.contains(", 1 tempo change"), vm.detectedTempo)
    }
}
