package kiwi.ashley.nicole.beatstudio.testing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** The ViewModels of one test, cleared (as when their screen closes) when it ends. */
class ViewModels(val scope: TestScope) {
    @PublishedApi internal val store = ViewModelStore()
    @PublishedApi internal var count = 0

    /** Makes a ViewModel the way the app does, so it is cleared at the end of the test. */
    inline fun <reified T : ViewModel> make(noinline create: () -> T): T =
        ViewModelProvider.create(store, viewModelFactory { initializer { create() } })["vm${count++}", T::class]

    /** Clears the ViewModels now, as when their screen closes. */
    fun clear() = store.clear()
}

/**
 * Runs a ViewModel test: the main thread is the test's own dispatcher, and work the ViewModel
 * sends to Dispatchers.IO runs on real threads (wait for it with [waitUntil]). Main is left set
 * afterwards: work cut short by the clearing may still come back to it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun viewModelTest(body: suspend ViewModels.() -> Unit) = runTest {
    Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
    val viewModels = ViewModels(this)
    try {
        viewModels.body()
    } finally {
        viewModels.store.clear()
    }
}

/** Waits (in real time, up to 5 s) until [condition] holds. */
suspend fun waitUntil(condition: () -> Boolean) = withContext(Dispatchers.Default) {
    withTimeout(5_000) { while (!condition()) delay(2) }
}
