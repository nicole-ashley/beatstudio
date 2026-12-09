package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.compose.EditTool
import kiwi.ashley.nicole.beatstudio.core.compose.MarkerKind
import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperProblem
import kiwi.ashley.nicole.beatstudio.core.play.HapticKind
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.testing.viewModelTest
import kiwi.ashley.nicole.beatstudio.testing.waitUntil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerEditingTest {
    private val songs = PlayerTestSongs()
    private val fake = songs.fake

    /** The track position of [beat] now. */
    private fun PlayerViewModel.at(beat: Double) = playfield!!.positionOfBeat(beat, songSeconds)

    private fun PlayerViewModel.notes() = playfield!!.chart.notes

    private fun PlayerViewModel.addTap(beat: Double, lane: Int) {
        selectTool(EditTool.Tap)
        editTap(lane.toDouble(), at(beat))
    }

    @Test
    fun aTapAddsANoteThatCanBeUndone() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        val version = vm.editVersion
        vm.addTap(1.5, 2)
        assertTrue(Note.Tap(1.5, 2) in vm.notes())
        assertTrue(vm.editVersion > version)
        vm.undo()
        assertEquals(4, vm.notes().size)
        vm.redo()
        assertEquals(5, vm.notes().size)
    }

    @Test
    fun aSelectedNoteIsDraggedToAnotherLane() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.selectTool(EditTool.Select)
        vm.editTap(1.0, vm.at(1.0))
        assertEquals(Note.Tap(1.0, 1), vm.editor!!.selected)
        assertTrue(vm.editPress(1.0, vm.at(1.0)))
        vm.editDrag(3.0, vm.at(1.0))
        vm.editRelease()
        assertTrue(Note.Tap(1.0, 3) in vm.notes())
        // A press on nothing scrolls instead.
        assertFalse(vm.editPress(1.0, vm.at(7.0)))
        vm.editCancel()
    }

    @Test
    fun theSelectedNoteIsChanged() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.selectTool(EditTool.Select)
        vm.editTap(1.0, vm.at(1.0))
        vm.setSwipe(Swipe.Up)
        assertEquals(Swipe.Up, vm.editor!!.selected!!.swipe)
        vm.setSize(NoteSize.entries.last())
        assertEquals(NoteSize.entries.last(), vm.editor!!.selected!!.size)
        vm.mirror()
        assertEquals(3, vm.editor!!.selected!!.lane)
        vm.nudge(1, -1)
        assertEquals(2, vm.editor!!.selected!!.lane)
        assertTrue(vm.editor!!.selected!!.startBeat > 1.0)
        vm.deleteSelected()
        assertEquals(3, vm.notes().size)
    }

    @Test
    fun aLongPressSelectsSeveralNotesToCopy() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.selectTool(EditTool.Select)
        vm.editTap(1.0, vm.at(1.0))
        vm.copySelection()
        assertEquals("Copied 1 note", vm.message)
        vm.editLongPress(2.0, vm.at(2.0))
        assertEquals(2, vm.editor!!.selection.size)
        vm.copySelection()
        assertEquals("Copied 2 notes", vm.message)
        vm.seekTo(5.0)
        vm.paste()
        assertEquals(6, vm.notes().size)
    }

    @Test
    fun copyingNothingSaysNothing() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.copySelection()
        assertNull(vm.message)
    }

    @Test
    fun aStageOrARangeIsSelected() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.selectStage()
        assertEquals(3, vm.editor!!.selection.size)
        // After the last stage end there are no notes.
        vm.seekTo(5.0)
        vm.selectStage()
        assertEquals("No notes in this stage", vm.message)
        vm.seekTo(0.0)
        vm.startRange()
        vm.seekTo(1.2)
        vm.selectRange()
        assertEquals(2, vm.editor!!.selection.size)
        vm.startRange()
        vm.cancelRange()
        vm.selectRange()
        assertEquals("No notes in this range", vm.message)
    }

    @Test
    fun holdsAndRailsAreDrawnPointByPoint() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.changeDeluxe(true)
        vm.selectTool(EditTool.Hold)
        vm.editTap(2.0, vm.at(6.0))
        vm.editTap(2.0, vm.at(7.0))
        assertTrue(Note.Hold(NotePoint(6.0, 2), NotePoint(7.0, 2)) in vm.notes())
        vm.selectTool(EditTool.Rail)
        vm.editTap(1.0, vm.at(9.0))
        vm.editTap(2.0, vm.at(10.0))
        vm.cancelRail()
        vm.editTap(1.0, vm.at(9.0))
        vm.editTap(2.0, vm.at(10.0))
        vm.finishRail()
        val rail = vm.notes().filterIsInstance<Note.Rail>().single()
        assertEquals(listOf(NotePoint(9.0, 1), NotePoint(10.0, 2)), rail.points)
        // A press on a point of the selected rail takes that point.
        vm.selectTool(EditTool.Select)
        vm.editPress(2.0, vm.at(10.0))
        vm.editRelease()
        assertEquals(1, vm.editor!!.selectedPoint)
        vm.addPointAfterSelected()
        assertEquals(3, vm.notes().filterIsInstance<Note.Rail>().single().points.size)
        vm.deleteSelectedPoint()
        assertEquals(2, vm.notes().filterIsInstance<Note.Rail>().single().points.size)
    }

    @Test
    fun markersAreAddedChangedAndDeleted() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart() }
        vm.selectTool(EditTool.Mark)
        vm.editTap(1.0, vm.at(6.0))
        vm.cancelMarker()
        vm.editTap(1.0, vm.at(6.0))
        vm.createMarker(MarkerKind.Speed)
        val speed = vm.playfield!!.chart.speeds.single { it.beat == 6.0 }
        vm.changeMultiplier(0.5)
        assertEquals(speed.multiplier + 0.5, vm.playfield!!.chart.speeds.single { it.beat == 6.0 }.multiplier)
        vm.deleteMarker()
        assertTrue(vm.playfield!!.chart.speeds.none { it.beat == 6.0 })
        vm.editTap(1.0, vm.at(7.0))
        vm.createMarker(MarkerKind.Effect)
        vm.toggleEffect(3)
        assertTrue(vm.playfield!!.chart.effects.any { 3 in it.effectIds })
    }

    @Test
    fun issuesAreVisitedInTurn() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.openChart(fake.files.put("Charts/five.chart", TestCharts.FIVE_STAGES.encodeToByteArray()))
        waitUntil { vm.loaded != null && !vm.opening }
        with(songs) { vm.openTestMusic() }
        vm.startPlayer()
        vm.nextIssue()
        assertNull(vm.message)
        vm.addTap(10.0, 1)
        vm.addTap(12.0, 2)
        waitUntil { vm.issues.size == 2 }
        vm.nextIssue()
        assertEquals(5.0, vm.songSeconds)
        assertEquals("This note is after the last stage end", vm.message)
        vm.nextIssue()
        assertEquals(6.0, vm.songSeconds)
        // Then round to the first again.
        vm.nextIssue()
        assertEquals(5.0, vm.songSeconds)
        assertEquals(1, vm.issuesOf(Note.Tap(12.0, 2)).size)
        assertTrue(vm.issuesOf(Note.Tap(1.0, 1)).isEmpty())
        assertNotNull(vm.stats)
    }

    @Test
    fun recordingAddsTheNotesPlayedLive() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openAndStart(withMusic = false) }
        vm.hitSounds = true
        vm.recordDown(1, 0.0)
        assertTrue(vm.pressedLanes.isEmpty())
        vm.toggleRecording()
        vm.recordDown(1, 1.0)
        assertEquals(setOf(1), vm.pressedLanes)
        vm.recordMove(1, 1.1)
        vm.recordSwipe(1, Swipe.Up)
        vm.previewNotes()
        vm.recordUp(1)
        assertEquals(5, vm.notes().size)
        assertEquals(1, vm.notes().count { it.lane == 1 && it.swipe == Swipe.Up })
        vm.recordUp(2)
        vm.pause()
        assertTrue(vm.previewNotes().isEmpty())
    }

    @Test
    fun theFileNameComesFromTheTitle() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart() }
        vm.changeSongDetails("AC/DC: Live?", "")
        assertEquals("AC_DC_ Live_.chart", vm.saveName)
    }

    @Test
    fun notesAChartFileWouldNotKeepAreFound() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        assertTrue(vm.moonscraperIssues().isEmpty())
        val chart = ChartDraft.empty().copy(notes = listOf(Note.Hold(NotePoint(2.0, 1), NotePoint(6.0, 1)), Note.Tap(4.0, 1)))
        val bundle = fake.files.put("Charts/chart.bundle", ChartBundle.write(chart))
        vm.openChart(bundle)
        waitUntil { vm.loaded != null && !vm.opening }
        val (seconds, issue) = vm.moonscraperIssues().single()
        assertEquals(2.0, seconds)
        assertEquals(MoonscraperProblem.InStartLaneOfSustain, issue.problem)
    }

    @Test
    fun aChartThatCannotBeWrittenSaysSo() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.saveChart(DocRef("mem:/nowhere.chart"))
        assertNull(vm.message)
        with(songs) { vm.openTestChart() }
        vm.saveChart(DocRef("mem:/nowhere.chart"))
        waitUntil { vm.message != null }
        assertTrue(vm.message!!.startsWith("Could not save:"))
    }

    @Test
    fun theExportGetsOneTempoAndTheEdits() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        assertNull(vm.exportInput())
        with(songs) { vm.openAndStart() }
        vm.seekTo(2.0)
        vm.addTempoChange()
        vm.setSegmentBpm(1, 60.0)
        vm.addTap(6.0, 1)
        val input = assertNotNull(vm.exportInput())
        assertEquals(120.0, input.bpm)
        assertEquals(songs.music, input.musicUri)
        assertEquals("song.mp3", input.musicName)
        // Beat 6 at 60 BPM after beat 4: two beats there are four at 120.
        assertTrue(input.chart.notes.any { it.startBeat == 8.0 && it.lane == 1 })
        assertEquals(listOf(TempoChange(4.0, 60.0)), vm.tempoChanges)
    }

    @Test
    fun testTapsAreJudgedAndShowWhereTheNotesAreOff() = viewModelTest {
        // 32 notes, one a beat: enough taps for the timing report.
        val chart = ChartDraft.empty().copy(notes = (1..32).map { Note.Tap(it.toDouble(), it % 3 + 1) }, sections = listOf(36.0))
        val bundle = fake.files.put("Charts/long.bundle", ChartBundle.write(chart))
        val vm = make { PlayerViewModel(fake.services) }
        vm.openChart(bundle)
        waitUntil { vm.loaded != null && !vm.opening }
        vm.startPlayer()
        vm.hitSounds = true
        vm.metronome = false
        vm.selectMode(PlayMode.Test)
        vm.play()
        // The cues are scheduled once before the taps (a first schedule starts afresh).
        vm.onFrame()
        val session = vm.session!!
        val timing = vm.playfield!!.timing
        // The first tap is right on time; the others come 60 ms late.
        vm.playfield!!.chart.notes.forEachIndexed { i, note ->
            val t = timing.secondsAt(note.startBeat) + if (i == 0) 0.0 else 0.06
            session.pointerDown(i.toLong(), note.lane.toDouble(), t)
            session.pointerUp(i.toLong(), t)
        }
        vm.onFrame()
        // The hits are felt at once.
        assertTrue(fake.haptics.single().scheduled.any { it.first == 0L && it.second == HapticKind.Note })
        val report = assertNotNull(vm.timingReport)
        assertTrue(report.flagged.isNotEmpty())
        vm.pause()
        vm.nextTimingPassage()
        // Against the taps around it, the one on time stands out as 60 ms off.
        assertEquals("Needs attention: note about 60 ms late (1 tap)", vm.message)
    }
}
