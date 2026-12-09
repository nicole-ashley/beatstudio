package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import kotlinx.coroutines.CompletableDeferred
import kiwi.ashley.nicole.beatstudio.online.YouTubeViewModel
import kiwi.ashley.nicole.beatstudio.platform.DownloadedVideo
import kiwi.ashley.nicole.beatstudio.platform.VideoResult
import kiwi.ashley.nicole.beatstudio.testing.FakePlatform
import kiwi.ashley.nicole.beatstudio.testing.FakeVideoSource
import kiwi.ashley.nicole.beatstudio.testing.ScreenTest
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class YouTubeScreenTest {
    private val videos = (1..12).map { VideoResult("https://v/$it", "Song $it", "Channel", 200, "https://t/$it") } +
        VideoResult("https://v/long", "Long mix", null, 3700, null)
    private val fake = FakePlatform(video = FakeVideoSource(videos, pageSize = 10))
    private val source get() = fake.video!!

    private class Calls {
        var back = 0
        val downloaded = mutableListOf<DownloadedVideo>()
    }

    private fun ScreenTest.youTube(calls: Calls = Calls()): YouTubeViewModel {
        val vm = viewModel { YouTubeViewModel(fake.services) }
        show { YouTubeScreen(vm, onDownloaded = { calls.downloaded += it }, onBack = { calls.back++ }) }
        return vm
    }

    private fun ScreenTest.search(vm: YouTubeViewModel, query: String) {
        ui.onNode(hasSetTextAction()).performTextReplacement(query)
        clickIcon("Search")
        waitFor { !vm.searching }
        frame()
    }

    @Test
    fun resultsAreSearchedAndMoreAreLoaded() = screenTest(fake) {
        fake.http.page("https://t/1", "2,1,ff102030")
        val vm = youTube()
        search(vm, "song")
        assertEquals(10, vm.results.size)
        assertTrue(shows("Song 1"))
        assertTrue(shows("Channel  ·  3:20"))
        click("More results")
        waitFor { !vm.loadingMore }
        frame()
        assertFalse(shows("More results"))
        search(vm, "mix")
        // An hour or more shows the hours; no channel, no channel shown.
        assertTrue(shows("1:01:40"))
        search(vm, "nothing")
        assertTrue(shows("Nothing found for \"nothing\""))
    }

    @Test
    fun aTappedSongPlaysUntilTappedAgain() = screenTest(fake) {
        val calls = Calls()
        val vm = youTube(calls)
        search(vm, "song")
        click("Song 2")
        waitFor { !vm.previewLoading }
        frame()
        assertEquals(listOf("https://v/2#audio"), source.previews)
        assertTrue(showsIcon("Stop the preview"))
        click("Song 2")
        assertTrue(showsIcon("Play a preview"))
        // Leaving stops the preview.
        val stops = source.stops
        clickIcon("Back")
        assertEquals(1, calls.back)
        assertTrue(source.stops > stops)
    }

    @Test
    fun aChosenSongIsDownloaded() = screenTest(fake) {
        val calls = Calls()
        val vm = youTube(calls)
        search(vm, "song")
        click("Song 1")
        click("Use this song")
        waitFor { calls.downloaded.isNotEmpty() }
        assertEquals("Title", calls.downloaded.single().song.title)
    }

    @Test
    fun aDownloadCanBeCancelled() = screenTest(fake) {
        source.held = true
        val calls = Calls()
        val vm = youTube(calls)
        search(vm, "song")
        click("Song 1")
        click("Use this song")
        assertTrue(shows("Downloading"))
        click("Cancel")
        assertNull(vm.downloading)
        assertFalse(shows("Downloading"))
        assertTrue(calls.downloaded.isEmpty())
    }

    @Test
    fun leavingThePageStopsThePreview() = screenTest(fake) {
        var open by mutableStateOf(true)
        val vm = viewModel { YouTubeViewModel(fake.services) }
        show { if (open) YouTubeScreen(vm, {}, {}) }
        search(vm, "song")
        click("Song 1")
        val stops = source.stops
        open = false
        frame()
        assertTrue(source.stops > stops)
    }

    @Test
    fun theKeyboardsSearchKeySearches() = screenTest(fake) {
        val vm = youTube()
        ui.onNode(hasSetTextAction()).performTextReplacement("song")
        ui.onNode(hasSetTextAction()).performImeAction()
        waitFor { !vm.searching }
        assertEquals(10, vm.results.size)
    }

    @Test
    fun aSearchShowsWhileItRuns() = screenTest(fake) {
        val gate = CompletableDeferred<Unit>()
        source.searchGate = gate
        val vm = viewModel { YouTubeViewModel(fake.services) }
        vm.query = "song"
        vm.search()
        show { YouTubeScreen(vm, onDownloaded = {}, onBack = {}) }
        assertTrue(shows("Searching..."))
        gate.complete(Unit)
        waitFor { !vm.searching }
    }

    @Test
    fun aDownloadShowsItsProgress() = screenTest(fake) {
        source.held = true
        source.heldProgress = 0.4f
        val vm = youTube()
        search(vm, "song")
        click("Song 1")
        click("Use this song")
        waitFor { vm.progress == 0.4f }
        frame()
        assertTrue(ui.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo(0.4f, 0f..1f))).fetchSemanticsNodes().isNotEmpty())
        click("Cancel")
    }
}
