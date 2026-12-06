package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import kiwi.ashley.nicole.beatstudio.player.TestCharts
import kiwi.ashley.nicole.beatstudio.testing.FakePlatform
import kiwi.ashley.nicole.beatstudio.update.AppUpdater
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlin.test.assertEquals

/** The whole app on fake platform services: a few journeys through its screens. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class AppTest {
    private val fake = FakePlatform()
    private val projects = fake.files.makeFolder(fake.files.root, "Projects", emptyMap())
    /** What the platform's activity is: the ViewModels' store (as long as the test) and a started lifecycle. */
    private val owner = object : ViewModelStoreOwner, LifecycleOwner {
        override val viewModelStore = ViewModelStore()
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }
    private val chart = fake.files.put("Charts/song.chart", TestCharts.BASIC.encodeToByteArray())

    /**
     * Shows the app and runs [body]. The ViewModels are cleared at the end, as when the app closes,
     * so their timers (the project autosave) stop before the test's clock runs out its work.
     */
    private fun appTest(body: ComposeUiTest.() -> Unit) = runComposeUiTest {
        try {
            showApp()
            body()
        } finally {
            owner.viewModelStore.clear()
        }
    }

    private fun ComposeUiTest.showApp() {
        // The ViewModels' main thread, as in viewModelTest.
        Dispatchers.setMain(UnconfinedTestDispatcher())
        // The editor and progress indicators draw every frame, so the clock is moved by hand.
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalLifecycleOwner provides owner) {
                App(fake.services, AppUpdater(fake.services))
            }
        }
    }

    private fun ComposeUiTest.click(text: String) {
        onNodeWithText(text).performScrollTo().performClick()
        mainClock.advanceTimeByFrame()
    }

    /** Moves the clock a frame at a time until [condition] holds (up to 5 s in real time, as work runs on other threads). */
    private fun ComposeUiTest.waitFor(condition: () -> Boolean) {
        val end = TimeSource.Monotonic.markNow() + 5.seconds
        while (!condition()) {
            check(end.hasNotPassedNow()) { "Timed out" }
            mainClock.advanceTimeByFrame()
        }
    }

    private fun ComposeUiTest.waitForText(text: String) = waitFor {
        onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun firstPageAsksForAProjectsFolder() = appTest {
        fake.pickers.answers += projects
        onNodeWithText("Beatstudio").assertExists()
        click("Choose a projects folder")
        assertEquals(listOf<Pair<String, Any>>("folder" to Unit), fake.pickers.launched)
        waitForText("No projects yet in Projects")
    }

    @Test
    fun aChartOpensInTheEditorWithTheScreenKeptOn() = appTest {
        // No projects folder yet: it is asked for first, then the chart.
        fake.pickers.answers += listOf(projects, chart)
        click("Start a new project")
        click("From an existing chart")
        assertEquals(listOf("folder", "file"), fake.pickers.launched.map { it.first })
        waitForText("Do you have the song's music?")
        assertEquals(0, fake.screen.keptOn)
        click("Continue without music")
        waitFor { fake.screen.keptOn == 1 }
    }

    @Test
    fun aboutShowsTheLicenceText() = appTest {
        click("About")
        click("Licence")
        waitForText("Licence GPL-3.0.txt")
    }
}
