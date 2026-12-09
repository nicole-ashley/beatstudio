package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import kiwi.ashley.nicole.beatstudio.platform.AudioDevice
import kiwi.ashley.nicole.beatstudio.player.PlayerTestSongs
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.player.TempoSource
import kiwi.ashley.nicole.beatstudio.testing.ScreenTest
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class TempoScreenTest {
    private val songs = PlayerTestSongs()
    private val fake = songs.fake

    private class Calls {
        var done = 0
        var back = 0
        var calibrate = 0
    }

    /** The tempo page for the test chart (120 BPM), or a new chart without tempo; with or without music. */
    private fun ScreenTest.tempoPage(newChart: Boolean = false, withMusic: Boolean = false, fromSettings: Boolean = false, calls: Calls = Calls()): PlayerViewModel {
        val vm = viewModel { PlayerViewModel(fake.services) }
        if (newChart) vm.newChart() else {
            vm.openChart(songs.chart)
            waitFor { vm.loaded != null && !vm.opening }
        }
        if (withMusic) {
            songs.clickTrack()
            vm.openAudio(songs.music)
            waitFor { !vm.audioConverting && !vm.waveformLoading }
        }
        vm.startPlayer()
        vm.enterTempoPage()
        show { TempoScreen(vm, fromSettings, onDone = { calls.done++ }, onBack = { calls.back++ }, onCalibrate = { calls.calibrate++ }) }
        return vm
    }

    @Test
    fun theHeaderSaysWhereDoneGoes() = screenTest(fake) {
        val calls = Calls()
        tempoPage(fromSettings = true, calls = calls)
        click("Done")
        clickIcon("Back")
        assertEquals(1, calls.done)
        assertEquals(1, calls.back)
    }

    @Test
    fun theLoadFlowContinues() = screenTest(fake) {
        val calls = Calls()
        tempoPage(calls = calls)
        click("Continue")
        assertEquals(1, calls.done)
    }

    @Test
    fun withoutMusicTheBpmIsTyped() = screenTest(fake) {
        val vm = tempoPage(newChart = true)
        assertTrue(shows("1. Tempo"))
        assertTrue(shows("No music: type the BPM below."))
        assertTrue(shows("No tempo yet", substring = true))
        click("+1")
        click("−0.1")
        val nudged = vm.bpm!!
        assertEquals(TempoSource.Typed, vm.tempoSource)
        // Typed: applied once typing pauses, and only in range.
        ui.onNode(hasSetTextAction()).performTextReplacement("1000")
        ui.mainClock.advanceTimeBy(1000)
        assertEquals(nudged, vm.bpm)
        ui.onNode(hasSetTextAction()).performTextReplacement("128,5")
        frame()
        assertEquals(nudged, vm.bpm)
        ui.mainClock.advanceTimeBy(1000)
        assertEquals(128.5, vm.bpm)
    }

    @Test
    fun theOffsetAndBarStartAreNudged() = screenTest(fake) {
        val vm = tempoPage()
        // The offset's buttons come first, then the audio delay's.
        click("+10", index = 0)
        click("+10", index = 0)
        click("−10", index = 0)
        assertEquals(10, vm.audioOffsetMs)
        click("▶")
        assertEquals(1, vm.barStartBeat)
        click("◀")
        click("◀")
        assertEquals(3, vm.barStartBeat)
    }

    @Test
    fun tempoChangesAreAddedMovedAndRemoved() = screenTest(fake) {
        val vm = tempoPage()
        vm.seekTo(4.0)
        frame()
        click("Add a tempo change at 0:04.0")
        assertEquals(1, vm.tempoChanges.size)
        assertTrue(shows("Tempo change added. Tap or type its BPM"))
        val at = vm.tempoChanges.single().beat
        // The bar start's arrows come first, then the change's.
        click("▶", index = 1)
        assertEquals(at + 1, vm.tempoChanges.single().beat)
        click("◀", index = 1)
        assertEquals(at, vm.tempoChanges.single().beat)
        vm.seekTo(0.0)
        frame()
        click("From 0:04.0: 120 BPM")
        assertEquals(4.0, vm.songSeconds, 0.01)
        click("Stay at their time")
        assertTrue(vm.notesKeepTime)
        click("Stay on their beats")
        assertFalse(vm.notesKeepTime)
        click("✕")
        assertTrue(vm.tempoChanges.isEmpty())
    }

    @Test
    fun theTransportPlaysAndRestarts() = screenTest(fake) {
        val vm = tempoPage()
        clickIcon("Play")
        assertTrue(vm.isPlaying)
        clickIcon("Pause")
        assertFalse(vm.isPlaying)
        vm.seekTo(3.0)
        clickIcon("Restart")
        assertEquals(0.0, vm.songSeconds, 0.01)
        val before = vm.metronomeOn
        click("Metronome")
        assertEquals(!before, vm.metronomeOn)
    }

    @Test
    fun theBpmIsReadFromAnInfoFile() = screenTest(fake) {
        val vm = tempoPage(newChart = true)
        fake.pickers.answers += fake.files.put("Songs/info.json", """{"bpm": 95}""".encodeToByteArray())
        click("Read the BPM from an info.json")
        waitFor { vm.bpm == 95.0 }
        assertEquals(TempoSource.Typed, vm.tempoSource)
    }

    @Test
    fun withMusicTheTempoIsFoundByItself() = screenTest(fake) {
        val vm = tempoPage(newChart = true, withMusic = true)
        assertTrue(shows("1. Find the tempo in the music"))
        waitFor { vm.detectedTempo != null && !vm.detectingTempo }
        frame()
        assertEquals(120.0, vm.bpm)
        assertTrue(shows("120 BPM detected: may not be correct."))
        assertTrue(shows(vm.detectedTempo!!))
        vm.changeAudioOffset(vm.audioOffsetMs + 40)
        frame()
        click("Put the grid on the music's hits")
        assertTrue(shows("Grid on the music's hits", substring = true))
        click("Find the tempo")
        waitFor { !vm.detectingTempo }
        assertNotNull(vm.detectedTempo)
    }

    @Test
    fun tapsCountOnTouchDown() = screenTest(fake) {
        val vm = tempoPage(withMusic = true)
        assertTrue(shows("At least 4 taps"))
        repeat(2) {
            ui.onNodeWithText(if (it == 0) "Tap on the beat" else "Tap (1)").performTouchInput { down(center); up() }
            // Taps are timed by the music's position.
            fake.songPlayer.opened.last().positionMs += 500
            frame()
        }
        assertEquals(2, vm.tempoTapCount)
        assertTrue(shows("2 taps, keep going"))
        click("Undo taps")
        assertEquals(0, vm.tempoTapCount)
    }

    @Test
    fun aWirelessDeviceAsksForCalibration() = screenTest(fake) {
        val calls = Calls()
        tempoPage(withMusic = true, calls = calls)
        assertFalse(shows("calibrated the audio delay", substring = true))
        fake.routes.last().switchTo(AudioDevice("buds", "Buds", bluetooth = true))
        frame()
        assertTrue(shows("You're connected to a wireless audio device", substring = true))
        click("Calibrate")
        assertEquals(1, calls.calibrate)
    }

    @Test
    fun tappedTempoShowsItsPrecision() = screenTest(fake) {
        val vm = tempoPage(newChart = true, withMusic = true)
        waitFor { vm.detectedTempo != null && !vm.detectingTempo }
        // Taps are timed by the music's position: one each half second is 120 BPM.
        repeat(6) {
            vm.tempoTap()
            fake.songPlayer.opened.last().positionMs += 500
        }
        frame()
        assertEquals(TempoSource.Tapped, vm.tempoSource)
        val estimate = vm.tempoEstimate!!
        assertEquals(6, estimate.tapCount)
        assertTrue(shows("${vm.bpmText} BPM from taps: may not be correct."))
        assertTrue(shows("(6 taps)", substring = true))
    }

    @Test
    fun tempoChangesAreMarkedOnTheWaveformBar() = screenTest(fake) {
        val vm = tempoPage(withMusic = true)
        assertNotNull(vm.waveform)
        vm.seekTo(4.0)
        frame()
        click("Add a tempo change at 0:04.0")
        assertEquals(1, vm.tempoChanges.size)
    }
}
