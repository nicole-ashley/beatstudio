package kiwi.ashley.nicole.beatstudio.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kiwi.ashley.nicole.beatstudio.ui.LocalPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * A screen test on [fake] platform services: what the platform's activity is (a ViewModel store
 * for the test and a resumed lifecycle), and the test's [ui]. The clock moves only by hand, as
 * the editor and progress indicators draw every frame.
 */
@OptIn(ExperimentalTestApi::class)
class ScreenTest(val ui: ComposeUiTest, val fake: FakePlatform) {
    class Owner : ViewModelStoreOwner, LifecycleOwner {
        override val viewModelStore = ViewModelStore()
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    val owner = Owner()
    @PublishedApi internal var count = 0

    /** Makes a ViewModel in the test's store, as the app does. */
    inline fun <reified T : ViewModel> viewModel(noinline create: () -> T): T =
        ViewModelProvider.create(owner.viewModelStore, viewModelFactory { initializer { create() } })["vm${count++}", T::class]

    /** Shows [content] with the platform and the test's ViewModel store and lifecycle. */
    fun show(content: @Composable () -> Unit) {
        ui.setContent {
            CompositionLocalProvider(
                LocalPlatform provides fake.services,
                LocalViewModelStoreOwner provides owner,
                LocalLifecycleOwner provides owner,
            ) { content() }
        }
        ui.mainClock.advanceTimeByFrame()
    }

    fun frame() = ui.mainClock.advanceTimeByFrame()

    /** Lets menus and dialogs finish opening or closing. */
    fun settle() = ui.mainClock.advanceTimeBy(400)

    /** The node with [text] (whole), scrolled into view if it is in a scrolling column. */
    fun node(text: String): SemanticsNodeInteraction = ui.onNodeWithText(text, useUnmergedTree = true)

    /**
     * Scrolls each scrolling parent of [node], innermost first, until the node is inside it, and
     * lets each scroll finish. Not performScrollTo: it waits for the scroll with the clock running
     * by itself, which never ends on pages that draw every frame.
     */
    private fun scrollIntoView(node: SemanticsNodeInteraction) {
        var parent = node.fetchSemanticsNode().parent
        while (parent != null) {
            val scroller = parent
            parent = scroller.parent
            val scrollBy = scroller.config.getOrNull(SemanticsActions.ScrollBy)?.action ?: continue
            val view = scroller.boundsInRoot
            val bounds = node.fetchSemanticsNode().boundsInRoot
            fun past(from: Float, to: Float, min: Float, max: Float) = when {
                to > max -> to - max
                from < min -> from - min
                else -> 0f
            }
            val dx = past(bounds.left, bounds.right, view.left, view.right)
            val dy = past(bounds.top, bounds.bottom, view.top, view.bottom)
            if (dx != 0f || dy != 0f) {
                ui.runOnUiThread { scrollBy(dx, dy) }
                settle()
            }
        }
    }

    /** Clicks the node with [text] (the [index]th when several have it), then lets what it opens settle. */
    fun click(text: String, index: Int? = null) {
        val node = if (index == null) ui.onNodeWithText(text) else ui.onAllNodesWithText(text)[index]
        scrollIntoView(node)
        node.performClick()
        settle()
    }

    /** Clicks the icon with [description] (the [index]th when several have it). */
    fun clickIcon(description: String, index: Int? = null) {
        val node = if (index == null) ui.onNodeWithContentDescription(description) else ui.onAllNodesWithContentDescription(description)[index]
        node.performClick()
        settle()
    }

    fun shows(text: String, substring: Boolean = false) =
        ui.onAllNodes(hasText(text, substring = substring), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    fun showsIcon(description: String) = ui.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()

    /** Moves the clock a frame at a time until [condition] holds (up to 5 s in real time, as work runs on other threads). */
    fun waitFor(condition: () -> Boolean) {
        val end = TimeSource.Monotonic.markNow() + 5.seconds
        while (!condition()) {
            check(end.hasNotPassedNow()) { "Timed out" }
            frame()
        }
    }
}

/**
 * Runs a screen test, in a tall window so that most pages fit without scrolling (a page that draws
 * every frame cannot scroll, as scrolling needs the clock to run by itself). The ViewModels' main
 * thread is the test's own (as in [viewModelTest]), and they are cleared at the end, as when the
 * app closes, so their timers stop.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
fun screenTest(fake: FakePlatform = FakePlatform(), body: ScreenTest.() -> Unit) = runSkikoComposeUiTest(Size(1024f, 2400f)) {
    Dispatchers.setMain(UnconfinedTestDispatcher())
    mainClock.autoAdvance = false
    val test = ScreenTest(this, fake)
    try {
        test.body()
    } finally {
        test.owner.viewModelStore.clear()
    }
}
