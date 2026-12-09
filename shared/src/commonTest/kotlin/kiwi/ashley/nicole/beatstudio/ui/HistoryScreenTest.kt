package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import kiwi.ashley.nicole.beatstudio.core.project.VersionKind
import kiwi.ashley.nicole.beatstudio.player.PlayerTestSongs
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.testing.ScreenTest
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class HistoryScreenTest {
    private val songs = PlayerTestSongs()
    private val fake = songs.fake

    private class Calls {
        var back = 0
        var restored = 0
    }

    /** The test chart (4 notes, 3 in the first stage) as a project, in the editor, and its history page. */
    private fun ScreenTest.history(calls: Calls = Calls(), project: Boolean = true): PlayerViewModel {
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.openChart(songs.chart)
        waitFor { vm.loaded != null && !vm.opening }
        if (project) {
            vm.chooseProjectsFolder(fake.files.makeFolder(fake.files.root, "Projects"))
            vm.ensureProject()
            waitFor { vm.projectUri != null && !vm.projectSaving }
        }
        vm.startPlayer()
        show { HistoryScreen(vm, onBack = { calls.back++ }, onRestored = { calls.restored++ }) }
        return vm
    }

    private fun ScreenTest.keep(vm: PlayerViewModel, name: String) {
        val before = vm.versions.size
        ui.onNode(hasSetTextAction()).performTextReplacement(name)
        click("Keep version")
        waitFor { vm.versions.size > before && !vm.versionsLoading }
        frame()
    }

    @Test
    fun withoutAProjectThereAreNoVersions() = screenTest(fake) {
        val calls = Calls()
        history(calls, project = false)
        assertTrue(shows("No versions yet."))
        clickIcon("Back")
        assertEquals(1, calls.back)
    }

    @Test
    fun versionsAreKeptNamedOrNot() = screenTest(fake) {
        val vm = history()
        keep(vm, "Before chorus")
        assertTrue(vm.message != null)
        assertTrue(shows("Before chorus"))
        assertTrue(shows("Kept by you · date ", substring = true))
        keep(vm, "")
        assertTrue(shows("Kept by you"))
        assertEquals(VersionKind.Named, vm.versions.first().info.kind)
    }

    @Test
    fun versionsAreComparedWithTheChartNow() = screenTest(fake) {
        val vm = history()
        keep(vm, "Four notes")
        // The first stage's three notes deleted: the version has more.
        vm.selectStage()
        vm.deleteSelected()
        frame()
        assertTrue(shows("4 notes (3 more than now) · 2 stages · 120 BPM", substring = true))
        keep(vm, "One note")
        vm.undo()
        frame()
        assertTrue(shows("1 notes (3 fewer than now)", substring = true))
        // A tempo change shows in the summary.
        vm.seekTo(2.0)
        vm.addTempoChange()
        keep(vm, "Changed tempo")
        assertTrue(shows("120 BPM, 1 tempo change", substring = true))
    }

    @Test
    fun aVersionIsRestoredAfterAsking() = screenTest(fake) {
        val calls = Calls()
        val vm = history(calls)
        keep(vm, "Four notes")
        vm.selectStage()
        vm.deleteSelected()
        frame()
        click("Restore", index = 0)
        assertTrue(shows("Go back to this version?"))
        click("Cancel")
        assertEquals(0, calls.restored)
        click("Restore", index = 0)
        // The dialog's button comes after the rows' buttons.
        click("Restore", index = vm.versions.size)
        waitFor { calls.restored == 1 }
        assertEquals(4, vm.playfield!!.chart.notes.size)
    }

    @Test
    fun aVersionIsDeletedAfterAsking() = screenTest(fake) {
        val vm = history()
        keep(vm, "Unwanted")
        clickIcon("Delete", index = 0)
        assertTrue(shows("Delete this version?"))
        click("Cancel")
        assertTrue(shows("Unwanted"))
        clickIcon("Delete", index = 0)
        click("Delete", index = 0)
        waitFor { vm.versions.none { it.label == "Unwanted" } }
        frame()
        assertFalse(shows("Unwanted"))
    }

    @Test
    fun theMessageGoesAfterAWhile() = screenTest(fake) {
        val vm = history()
        keep(vm, "Kept")
        assertTrue(vm.message != null)
        ui.mainClock.advanceTimeBy(2600)
        assertNull(vm.message)
    }

    @Test
    fun anOpenedProjectStartsWithTheVersionItWasOpenedAt() = screenTest(fake) {
        val first = viewModel { PlayerViewModel(fake.services) }
        first.openChart(songs.chart)
        waitFor { first.loaded != null && !first.opening }
        first.startPlayer()
        first.seekTo(1.0)
        first.addTempoChange()
        first.seekTo(3.0)
        first.addTempoChange()
        first.chooseProjectsFolder(fake.files.makeFolder(fake.files.root, "Projects"))
        first.ensureProject()
        waitFor { first.projectUri != null && !first.projectSaving }
        val vm = viewModel { PlayerViewModel(fake.services) }
        vm.openProject(first.projectUri!!)
        waitFor { vm.projectUri != null && vm.versions.isNotEmpty() && !vm.versionsLoading }
        show { HistoryScreen(vm, onBack = {}, onRestored = {}) }
        assertEquals(VersionKind.Opened, vm.versions.single().info.kind)
        assertTrue(shows("When the project was opened", substring = true))
        assertTrue(shows("120 BPM, 2 tempo changes", substring = true))
    }
}
