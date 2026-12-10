package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.compose.EditTool
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.testing.viewModelTest
import kiwi.ashley.nicole.beatstudio.testing.waitUntil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerPlaybackTest {
    private val songs = PlayerTestSongs()
    private val fake = songs.fake

    @Test
    fun theRecordButtonRecordsFromHereAndStops() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.toggleRecording()
        assertEquals(PlayMode.Record, vm.mode)
        assertTrue(vm.isPlaying)
        assertTrue(vm.recordArmed)
        assertTrue(vm.isLiveRecording)
        vm.toggleRecording()
        assertFalse(vm.isPlaying)
        assertFalse(vm.recordArmed)
        // Play alone only listens in record mode.
        vm.play()
        assertFalse(vm.isLiveRecording)
    }

    @Test
    fun anotherModePausesAndCancelsTheEdit() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        assertTrue(vm.isEditing)
        vm.play()
        vm.selectMode(PlayMode.Test)
        assertFalse(vm.isPlaying)
        assertEquals(PlayMode.Test, vm.mode)
        assertFalse(vm.isEditing)
        vm.selectMode(PlayMode.Test)
        assertEquals(PlayMode.Test, vm.mode)
    }

    @Test
    fun backGoesToWhereTheMusicStartedThenToTheStart() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.seekTo(2.0)
        vm.play()
        assertEquals(2.0, vm.listenStart)
        vm.pause()
        vm.scrubTo(10.0)
        assertTrue(vm.backGoesToListenStart)
        vm.back()
        assertEquals(2.0, vm.songSeconds)
        assertFalse(vm.backGoesToListenStart)
        vm.back()
        assertEquals(0.0, vm.songSeconds)
        vm.seekTo(4.0)
        vm.restart()
        assertEquals(0.0, vm.songSeconds)
    }

    @Test
    fun scrollingMovesThePausedTrackAndPlaysTheScrubSound() = viewModelTest {
        songs.clickTrack(seconds = 10.0)
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        val scrub = fake.pcmOut.opened.last { it.spec.music }
        vm.scrollBy(0.5)
        assertTrue(vm.songSeconds > 0.0)
        assertEquals(1, scrub.wakes)
        val after = vm.songSeconds
        vm.scrollBy(-100.0)
        assertEquals(0.0, vm.songSeconds)
        vm.changeScrubSound(false)
        vm.scrollBy(0.5)
        assertEquals(2, scrub.wakes)
        vm.play()
        vm.scrollBy(0.5)
        assertEquals(after, vm.songSeconds, 0.5)
        // The choice is kept.
        assertFalse(make { PlayerViewModel(fake.services) }.scrubSound)
    }

    @Test
    fun scrubbingWhilePlayingPausesUntilTheFingerLifts() = viewModelTest {
        songs.clickTrack(seconds = 10.0)
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        val player = fake.songPlayer.opened.single()
        vm.play()
        vm.scrubTo(5.0)
        assertFalse(vm.isPlaying)
        assertEquals(5.0, vm.songSeconds)
        assertEquals(1, fake.pcmOut.opened.last { it.spec.music }.wakes)
        vm.endScrub()
        assertTrue(vm.isPlaying)
        assertEquals(5_000L, player.seeks.last())
        // Only once.
        vm.pause()
        vm.endScrub()
        assertFalse(vm.isPlaying)
    }

    @Test
    fun scrubbingWithoutThePlayerSeeks() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart() }
        vm.scrubTo(3.0)
        assertEquals(3.0, vm.songSeconds)
    }

    @Test
    fun pinchZoomsTheEditorWithinLimits() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        val start = vm.editScale
        vm.zoomBy(2.0)
        assertEquals(start * 2, vm.editScale)
        vm.zoomBy(100.0)
        assertEquals(12.0, vm.editScale)
        vm.zoomBy(0.0)
        vm.zoomBy(Double.NaN)
        assertEquals(12.0, vm.editScale)
        vm.zoomBy(0.0001)
        assertEquals(0.4, vm.editScale)
        vm.play()
        vm.zoomBy(2.0)
        assertEquals(0.4, vm.editScale)
    }

    @Test
    fun theScrollSpeedReachesThePlayfield() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.selectMode(PlayMode.Test)
        vm.changeScrollScale(3.5)
        assertEquals(3.5, vm.playfield!!.approachSecondsPerUnit)
    }

    @Test
    fun theAudioOffsetMovesTheGrid() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.changeAudioOffset(40)
        assertEquals(40, vm.audioOffsetMs)
        with(songs) { vm.openAndStart() }
        val notes = vm.playfield!!.chart.notes
        vm.changeAudioOffset(250)
        assertEquals(250, vm.audioOffsetMs)
        assertEquals(0.25, vm.playfield!!.timing.offsetSeconds)
        // The notes keep their beats.
        assertEquals(notes, vm.playfield!!.chart.notes)
    }

    @Test
    fun framesRunOnlyWhileSomethingMoves() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.onFrame()
        assertEquals(0, vm.frame)
        vm.keepDrawing()
        vm.onFrame()
        vm.onFrame()
        assertEquals(2, vm.frame)
        fake.nanos += 1_000_000_000L
        vm.onFrame()
        assertEquals(2, vm.frame)
    }

    @Test
    fun oneSwitchForTheWholeMetronome() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.changeVibrateMetronome(true)
        assertTrue(vm.metronomeOn)
        vm.toggleMetronome()
        assertFalse(vm.metronome)
        assertFalse(vm.vibrateMetronome)
        assertFalse(vm.metronomeOn)
        vm.toggleMetronome()
        assertTrue(vm.metronome)
        assertFalse(vm.vibrateMetronome)
    }

    @Test
    fun turningDeluxeOffLeavesTheRailTool() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.changeDeluxe(true)
        assertTrue(vm.deluxe)
        vm.selectTool(EditTool.Rail)
        vm.changeDeluxe(false)
        assertEquals(EditTool.Select, vm.editTool)
        vm.selectTool(EditTool.Tap)
        vm.changeDeluxe(true)
        assertEquals(EditTool.Tap, vm.editTool)
    }

    @Test
    fun theDifficultyBringsItsDefaultTables() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        // The converter gives a .chart the default tables of its difficulty.
        val start = vm.songDifficulty
        assertEquals(start, vm.chartDefaultTimelines)
        val other = Difficulty.entries.first { it != start }
        val version = vm.editVersion
        vm.changeSongDifficulty(other)
        assertEquals(other, vm.songDifficulty)
        assertEquals(other, vm.chartDefaultTimelines)
        assertEquals(version + 1, vm.editVersion)
        vm.undo()
        assertEquals(start, SongExport.defaultTimelinesOf(vm.playfield!!.chart))
    }

    @Test
    fun theSameDifficultyChangesNothing() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        val version = vm.editVersion
        vm.changeSongDifficulty(vm.songDifficulty)
        assertEquals(version, vm.editVersion)
        assertTrue(!vm.draft!!.canUndo)
    }

    @Test
    fun editsAreKeptWhenThePlayerCloses() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.selectTool(EditTool.Tap)
        val pf = vm.playfield!!
        vm.editTap(1.0, pf.positionOfBeat(0.5, vm.songSeconds))
        assertEquals(5, vm.playfield!!.chart.notes.size)
        vm.stopPlayer()
        assertNull(vm.playfield)
        assertEquals(5, vm.loaded!!.chart.notes.size)
        vm.startPlayer()
        assertEquals(5, vm.playfield!!.chart.notes.size)
    }

    @Test
    fun theCalibrationClicksAndVibratesOnTheBeat() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.play()
        vm.enterCalibration()
        assertFalse(vm.isPlaying)
        vm.onCalibrationFrame()
        // It starts a beat ahead.
        assertEquals(-1, vm.calibrationBeat)
        assertTrue(fake.haptics.single().scheduled.isNotEmpty())
        vm.leaveCalibration()
        assertTrue(fake.haptics.single().scheduled.isEmpty())
    }

    @Test
    fun theTapDelayStaysInItsRange() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.changeTapDelay(10_000)
        assertEquals(PlayerViewModel.TAP_DELAY_RANGE.last, vm.tapDelayMs)
        vm.changeAudioDelay(-10_000)
        assertEquals(PlayerViewModel.AUDIO_DELAY_RANGE.first, vm.audioDelayMs)
        // Nothing measured yet: nothing to apply.
        vm.applyMeasuredLateness()
        assertNull(vm.message)
    }

    @Test
    fun theSongLengthComesFromTheMusicWhenLonger() = viewModelTest {
        fake.songPlayer.durationMs = 0
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.onFrame()
        assertEquals(vm.playfield!!.lengthSeconds, vm.lengthSeconds)
    }

    @Test
    fun theViewModelLetsGoOfItsPlayersWhenCleared() = viewModelTest {
        songs.clickTrack(seconds = 5.0)
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        clear()
        assertTrue(fake.songPlayer.opened.single().released)
        assertTrue(fake.pcmOut.opened.all { it.released })
        assertTrue(fake.haptics.single().released)
        assertTrue(fake.routes.single().released)
    }

    @Test
    fun syncDiagnosticsMeasureOnceTheClockHasSettled() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        assertNull(vm.syncReading())
        vm.changeSyncDiagnostics(true)
        vm.togglePlay()
        vm.onFrame()
        // The clock is still settling on the music.
        assertNull(vm.syncReading()!!.playerOffsetMs)
        fake.nanos += 5_000_000_000L
        vm.onFrame()
        val r = vm.syncReading()!!
        assertEquals(5, r.seconds)
        assertNotNull(r.playerOffsetMs)
        assertEquals(vm.audioDelayMs, r.audioDelayMs)
        // A seek starts again.
        vm.seekTo(1.0)
        assertNull(vm.syncReading()!!.playerOffsetMs)
        vm.changeSyncDiagnostics(false)
        assertNull(vm.syncReading())
    }

    @Test
    fun playToggles() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.togglePlay()
        assertTrue(vm.isPlaying)
        // The music stopped to buffer: the song clock waits for it.
        fake.songPlayer.opened.single().onBuffering()
        assertTrue(vm.isPlaying)
        vm.togglePlay()
        assertFalse(vm.isPlaying)
        fake.songPlayer.opened.single().onBuffering()
        assertFalse(vm.isPlaying)
    }

    @Test
    fun withoutThePlayerThereIsNothingToCheck() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart() }
        vm.changeDeluxe(true)
        assertTrue(vm.issues.isEmpty())
        assertNull(vm.stats)
    }

    @Test
    fun recordingMeasuresHowLateTheTouchesAre() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart(withMusic = false) }
        vm.toggleRecording()
        // On the beat (120 BPM), as well as the test's timing allows.
        repeat(7) { i ->
            vm.recordDown(i.toLong(), 1.0)
            vm.recordUp(i.toLong())
            withContext(Dispatchers.Default) { delay(500) }
        }
        val late = assertNotNull(vm.measuredLatenessMs)
        vm.applyMeasuredLateness()
        assertEquals(late, vm.tapDelayMs)
        assertEquals("Tap delay set to $late ms", vm.message)
        assertNull(vm.measuredLatenessMs)
    }
}
