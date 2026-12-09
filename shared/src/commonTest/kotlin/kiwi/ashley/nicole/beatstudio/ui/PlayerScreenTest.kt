package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.compose.EditTool
import kiwi.ashley.nicole.beatstudio.core.model.Effects
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.player.PlayMode
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.player.TestCharts
import kiwi.ashley.nicole.beatstudio.testing.ScreenTest
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PlayerScreenTest {
    private class Calls {
        var back = 0
        var export = 0
        var project = 0
        var settings = 0
    }

    /** Opens [chart] (the test chart by default) in the player and shows its screen. */
    private fun ScreenTest.player(chart: DocRef? = null, calls: Calls = Calls()): PlayerViewModel {
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.openChart(chart ?: fake.files.put("Charts/song.chart", TestCharts.BASIC.encodeToByteArray()))
        waitFor { vm.loaded != null && !vm.opening }
        vm.startPlayer()
        show {
            PlayerScreen(vm, onBack = { calls.back++ }, onExport = { calls.export++ }, onOpenProject = { calls.project++ }, onOpenSettings = { calls.settings++ })
        }
        return vm
    }

    private fun PlayerViewModel.position(beat: Double) = playfield!!.positionOfBeat(beat, songSeconds)

    @Test
    fun theModesShowTheirOwnHintsAndControls() = screenTest {
        val vm = player()
        click("Test")
        assertEquals(PlayMode.Test, vm.mode)
        assertTrue(shows("Play to start. Drag the track to scroll"))
        assertTrue(shows("P+ 0"))
        clickIcon("Play")
        assertTrue(vm.isPlaying)
        assertTrue(shows("Tap, hold and swipe the notes as they reach the line"))
        clickIcon("Pause")
        assertFalse(vm.isPlaying)
        click("Record")
        assertEquals(PlayMode.Record, vm.mode)
        assertTrue(shows("Press the red button to record, or play to listen"))
        clickIcon("Play")
        assertTrue(shows("Listening: press the red button to record"))
        clickIcon("Record")
        assertTrue(vm.isLiveRecording)
        assertTrue(shows("Tap, hold, slide or swipe along the music"))
        clickIcon("Stop recording")
        assertFalse(vm.isPlaying)
        click("Edit")
        assertEquals(PlayMode.Edit, vm.mode)
        // From the start: the short song may have played to its end in real time.
        vm.seekTo(0.0)
        clickIcon("Play")
        assertTrue(shows("Listening. Back returns to where you pressed play"))
    }

    @Test
    fun backSaysWhereItGoes() = screenTest {
        val vm = player()
        vm.seekTo(2.0)
        vm.play()
        vm.pause()
        vm.scrubTo(10.0)
        frame()
        clickIcon("Back to where you pressed play")
        assertEquals(2.0, vm.songSeconds)
        clickIcon("Back to the start")
        assertEquals(0.0, vm.songSeconds)
    }

    @Test
    fun theHeaderLeadsToTheOtherPages() = screenTest {
        val calls = Calls()
        player(calls = calls)
        clickIcon("Back")
        click("Project")
        clickIcon("Editor settings")
        click("Export")
        click("Beatstar (mod song folder)")
        assertEquals(1, calls.back)
        assertEquals(1, calls.project)
        assertEquals(1, calls.settings)
        assertEquals(1, calls.export)
    }

    @Test
    fun aChartFileIsSavedWhereThePickerSays() = screenTest {
        val vm = player()
        val out = fake.files.put("Export/out.chart", ByteArray(0))
        fake.pickers.answers += out
        click("Export")
        click("Moonscraper .chart")
        assertEquals(listOf<Pair<String, Any>>("create" to "Test Song.chart"), fake.pickers.launched)
        waitFor { vm.message != null }
        assertEquals("Saved 4 notes", vm.message)
    }

    @Test
    fun notesAChartFileLosesAreShownFirst() = screenTest {
        val chart = ChartDraft.empty().copy(notes = listOf(Note.Hold(NotePoint(2.0, 1), NotePoint(6.0, 1)), Note.Tap(4.0, 1)), sections = listOf(8.0))
        val vm = player(fake.files.put("Charts/chart.bundle", ChartBundle.write(chart)))
        click("Export")
        click("Moonscraper .chart")
        assertTrue(shows("Not all of this chart fits in a .chart"))
        click("Cancel")
        assertTrue(fake.pickers.launched.isEmpty())
        click("Export")
        click("Moonscraper .chart")
        click("Export anyway")
        assertEquals(listOf("create"), fake.pickers.launched.map { it.first })
        assertEquals(1, vm.moonscraperIssues().size)
    }

    @Test
    fun eachToolHasItsHint() = screenTest {
        val vm = player()
        // Rails are Deluxe only.
        assertFalse(shows("Rail"))
        vm.changeDeluxe(true)
        frame()
        for ((tool, hint) in listOf(
            EditTool.Tap to "Tap to add a tap. Drag a note to move it, elsewhere to scroll",
            EditTool.Hold to "Tap where the hold starts, then where it ends. Drag a note to move it",
            EditTool.Rail to "Tap each point of the rail, then Done. Drag the new rail to move it",
            EditTool.Mark to "Tap a line to edit it, or an empty spot to add a stage end, speed, perfect or effect",
            EditTool.Erase to "Tap a note to delete it",
            EditTool.Select to "Tap a note to select it, drag it to move it, long press to select several. Drag elsewhere to scroll",
        )) {
            click(tool.name)
            assertEquals(tool, vm.editTool)
            assertTrue(shows(hint), hint)
        }
    }

    @Test
    fun undoAndRedoFollowTheEdits() = screenTest {
        val vm = player()
        vm.selectTool(EditTool.Tap)
        vm.editTap(2.0, vm.position(0.5))
        frame()
        assertTrue(shows("5 notes · stats", substring = true))
        clickIcon("Undo")
        assertEquals(4, vm.playfield!!.chart.notes.size)
        clickIcon("Redo")
        assertEquals(5, vm.playfield!!.chart.notes.size)
    }

    @Test
    fun aSelectedNoteIsChangedFromItsControls() = screenTest {
        val vm = player()
        vm.editTap(1.0, vm.position(1.0))
        frame()
        click("↑")
        assertEquals(Swipe.Up, vm.editor!!.selected!!.swipe)
        click("–")
        assertNull(vm.editor!!.selected!!.swipe)
        click("/1")
        click("Delete")
        assertEquals(3, vm.playfield!!.chart.notes.size)
    }

    @Test
    fun severalSelectedNotesMoveTogether() = screenTest {
        val vm = player()
        vm.editTap(1.0, vm.position(1.0))
        vm.editLongPress(2.0, vm.position(2.0))
        frame()
        click("Lane ▶")
        assertEquals(listOf(2, 3), vm.editor!!.selection.map { it.lane }.sorted())
        click("Copy")
        assertEquals("Copied 2 notes", vm.message)
        click("Mirror")
        click("Delete")
        assertEquals(2, vm.playfield!!.chart.notes.size)
    }

    @Test
    fun aStageOrARangeIsChosenFromTheHitLine() = screenTest {
        val vm = player()
        click("Stage")
        assertEquals(3, vm.editor!!.selection.size)
        vm.editTap(1.0, vm.position(7.0))
        frame()
        click("From here")
        assertTrue(shows("Scroll to the end of the section"))
        vm.seekTo(1.2)
        frame()
        // The tool chip comes first; the range's own button second.
        click("Select", index = 1)
        assertEquals(2, vm.editor!!.selection.size)
    }

    @Test
    fun aRailIsDrawnPointByPoint() = screenTest {
        val vm = player()
        vm.changeDeluxe(true)
        frame()
        click("Rail")
        vm.editTap(1.0, vm.position(6.0))
        frame()
        assertTrue(shows("1 points"))
        vm.editTap(2.0, vm.position(7.0))
        frame()
        click("Done")
        assertEquals(1, vm.playfield!!.chart.notes.count { it is Note.Rail })
        // The new rail is selected: points can be added once one is touched.
        assertTrue(shows("+ Point"))
    }

    @Test
    fun aMarkerIsAddedAndChanged() = screenTest {
        val vm = player()
        click("Mark")
        vm.editTap(1.0, vm.position(6.0))
        frame()
        click("Speed")
        val before = vm.playfield!!.chart.speeds.single { it.beat == 6.0 }.multiplier
        click("+0.05")
        assertEquals(before + 0.05, vm.playfield!!.chart.speeds.single { it.beat == 6.0 }.multiplier, 1e-9)
        click("Delete")
        assertTrue(vm.playfield!!.chart.speeds.none { it.beat == 6.0 })
    }

    @Test
    fun issuesAreCountedAndVisited() = screenTest {
        val vm = player(fake.files.put("Charts/five.chart", TestCharts.FIVE_STAGES.encodeToByteArray()))
        vm.selectTool(EditTool.Tap)
        vm.editTap(1.0, vm.position(10.0))
        waitFor { shows("⚠ 1 issue") }
        click("⚠ 1 issue")
        assertEquals("This note is after the last stage end", vm.message)
        // The message goes after a moment.
        ui.mainClock.advanceTimeBy(3_000)
        assertNull(vm.message)
    }

    @Test
    fun theNoteCountOpensTheStatistics() = screenTest {
        val vm = player()
        waitFor { vm.stats != null }
        click("4 notes · stats")
        assertTrue(shows("Stage", substring = true))
    }

    /** A chart of 32 notes, one a beat: enough taps for the timing report. */
    private fun ScreenTest.longChart() =
        fake.files.put("Charts/long.bundle", ChartBundle.write(ChartDraft.empty().copy(notes = (1..32).map { Note.Tap(it.toDouble(), it % 3 + 1) }, sections = listOf(36.0))))

    @Test
    fun aTestRunIsSummedUpAndItsPassagesVisited() = screenTest {
        val vm = player(longChart())
        click("Test")
        vm.play()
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
        vm.pause()
        frame()
        assertTrue(shows("Notes: ", substring = true))
        click("Next")
        assertEquals("Needs attention: note about 60 ms late (1 tap)", vm.message)
    }

    @Test
    fun lateRecordedTapsCanBeCorrected() = screenTest {
        val vm = player()
        click("Record")
        clickIcon("Record")
        // Every tap 40 ms after a beat (120 BPM: one each half second of song), timed by the
        // song's clock (a frame takes too long to wait on).
        repeat(7) {
            val beat = kotlin.math.ceil(vm.tapNow() / 0.5) * 0.5
            while (vm.tapNow() < beat + 0.04) continue
            vm.recordDown(it.toLong(), 1.0)
            vm.recordUp(it.toLong())
        }
        frame()
        val late = vm.measuredLatenessMs!!
        assertTrue(shows("Your taps are about $late ms late on the beat"))
        click("Correct")
        assertEquals(late, vm.tapDelayMs)
    }

    @Test
    fun stageEndsAreAddedUpToTheLimit() = screenTest {
        val vm = player()
        click("Mark")
        // Two stages: three more fit.
        for (beat in listOf(10.0, 12.0, 14.0)) {
            vm.editTap(1.0, vm.position(beat))
            frame()
            click("Stage")
        }
        assertEquals(5, vm.playfield!!.chart.sections.size)
        assertTrue(shows("End of stage 5 of 5. Drag the line to move it"))
        vm.editTap(1.0, vm.position(16.0))
        frame()
        assertTrue(shows("A chart has at most 5 stages", substring = true))
        click("Cancel")
        // A stage end is selected by tapping it, and deleted.
        vm.editTap(1.0, vm.position(14.0))
        frame()
        click("Delete")
        assertEquals(4, vm.playfield!!.chart.sections.size)
    }

    @Test
    fun anEffectTakesOneOrMoreEffects() = screenTest {
        val vm = player()
        click("Mark")
        vm.editTap(1.0, vm.position(6.0))
        frame()
        click("Effect")
        assertTrue(shows("Pick one or more effects. Drag the line to move it"))
        val before = vm.playfield!!.chart.effects.single { it.beat == 6.0 }.effectIds
        ui.onNodeWithText("▾", substring = true).performClick()
        settle()
        ui.onNodeWithText("BlackCirclePump", substring = true).performClick()
        settle()
        assertEquals(before + 2, vm.playfield!!.chart.effects.single { it.beat == 6.0 }.effectIds)
        val label = (before + 2).joinToString(" + ") { Effects.name(it)!! } + "  ▾"
        assertTrue(shows(label), "no $label")
        // The first tap outside the menu closes it.
        click("Delete")
        click("Delete")
        assertTrue(vm.playfield!!.chart.effects.none { it.beat == 6.0 })
    }

    @Test
    fun touchesOnTheTrackGoToTheModesInput() = screenTest {
        val vm = player()
        val notes = vm.playfield!!.chart.notes.size
        // Edit, Tap tool: a tap adds a note.
        vm.selectTool(EditTool.Tap)
        frame()
        ui.onRoot().performTouchInput { click(center) }
        settle()
        assertEquals(notes + 1, vm.playfield!!.chart.notes.size)
        // Test, paused: a drag scrolls.
        click("Test")
        val at = vm.songSeconds
        ui.onRoot().performTouchInput { swipeDown(startY = centerY - 200f, endY = centerY + 200f) }
        settle()
        assertTrue(vm.songSeconds != at)
        // Record, live: touches are recorded.
        click("Record")
        clickIcon("Record")
        ui.onRoot().performTouchInput { click(center) }
        settle()
        assertTrue(vm.isLiveRecording)
        clickIcon("Stop recording")
        assertTrue(vm.playfield!!.chart.notes.size > notes + 1)
    }
}
