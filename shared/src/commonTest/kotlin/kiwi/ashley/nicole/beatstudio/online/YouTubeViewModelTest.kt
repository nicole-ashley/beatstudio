package kiwi.ashley.nicole.beatstudio.online

import kiwi.ashley.nicole.beatstudio.platform.DownloadedVideo
import kiwi.ashley.nicole.beatstudio.platform.VideoResult
import kiwi.ashley.nicole.beatstudio.testing.FakePlatform
import kiwi.ashley.nicole.beatstudio.testing.FakeVideoSource
import kiwi.ashley.nicole.beatstudio.testing.viewModelTest
import kiwi.ashley.nicole.beatstudio.testing.waitUntil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class YouTubeViewModelTest {
    private val videos = (1..15).map { VideoResult("https://v/$it", "Song $it", "Channel", 200, "https://t/$it") }
    private val fake = FakePlatform(video = FakeVideoSource(videos, pageSize = 10))

    @Test
    fun searchesAndLoadsMore() = viewModelTest {
        val vm = make { YouTubeViewModel(fake.services) }
        vm.query = "song"
        vm.search()
        waitUntil { !vm.searching }
        assertEquals(10, vm.results.size)
        assertTrue(vm.hasMore)
        vm.loadMore()
        waitUntil { !vm.loadingMore }
        assertEquals(15, vm.results.size)
        assertFalse(vm.hasMore)
    }

    @Test
    fun saysWhenNothingIsFound() = viewModelTest {
        val vm = make { YouTubeViewModel(fake.services) }
        vm.query = "nothing"
        vm.search()
        waitUntil { !vm.searching }
        assertEquals("Nothing found for \"nothing\"", vm.error)
    }

    @Test
    fun readsEachThumbnailOnce() = viewModelTest {
        fake.http.page("https://t/1", "2,1,ff102030")
        val vm = make { YouTubeViewModel(fake.services) }
        assertNull(vm.cachedThumbnail("https://t/1"))
        val image = assertNotNull(vm.thumbnail("https://t/1"))
        assertEquals(2, image.width)
        assertSame(image, vm.thumbnail("https://t/1"))
        assertEquals(1, fake.http.requests.size)
        assertNull(vm.thumbnail("https://t/missing"))
    }

    @Test
    fun downloadsASong() = viewModelTest {
        val vm = make { YouTubeViewModel(fake.services) }
        var got: DownloadedVideo? = null
        vm.download(videos[0]) { got = it }
        waitUntil { vm.downloading == null }
        assertEquals("Title", assertNotNull(got).song.title)
    }

    private val source get() = fake.video!!

    @Test
    fun tappingASongPlaysItsPreviewAndTappingAgainStopsIt() = viewModelTest {
        val vm = make { YouTubeViewModel(fake.services) }
        vm.tap(videos[0])
        waitUntil { !vm.previewLoading }
        assertEquals(videos[0], vm.selected)
        assertTrue(vm.previewing)
        assertEquals(listOf("https://v/1#audio"), source.previews)
        vm.tap(videos[0])
        assertFalse(vm.previewing)
        assertEquals(videos[0], vm.selected)
        // Tapped again, it plays from the stream found before.
        vm.tap(videos[0])
        waitUntil { !vm.previewLoading }
        assertEquals(2, source.previews.size)
    }

    @Test
    fun theEndOrAnErrorOfThePreviewStopsIt() = viewModelTest {
        val vm = make { YouTubeViewModel(fake.services) }
        vm.tap(videos[0])
        waitUntil { !vm.previewLoading }
        source.endPreview()
        assertFalse(vm.previewing)
        vm.tap(videos[1])
        waitUntil { !vm.previewLoading }
        source.failPreview("Cannot play")
        assertFalse(vm.previewing)
        assertEquals("Cannot play", vm.error)
    }

    @Test
    fun aSongWhoseAudioCannotBeFoundSaysSo() = viewModelTest {
        source.failing = true
        val vm = make { YouTubeViewModel(fake.services) }
        vm.tap(videos[0])
        waitUntil { !vm.previewLoading }
        assertFalse(vm.previewing)
        assertEquals("Could not play this song: No connection", vm.error)
    }

    @Test
    fun songsCannotBeTappedDuringADownload() = viewModelTest {
        source.held = true
        val vm = make { YouTubeViewModel(fake.services) }
        vm.download(videos[0]) {}
        vm.tap(videos[1])
        assertNull(vm.selected)
        vm.cancelDownload()
        assertNull(vm.downloading)
    }

    @Test
    fun aFailedSearchSaysSo() = viewModelTest {
        source.failing = true
        val vm = make { YouTubeViewModel(fake.services) }
        vm.query = "song"
        vm.search()
        waitUntil { !vm.searching }
        assertEquals("Could not search YouTube: No connection", vm.error)
    }

    @Test
    fun aFailedLoadMoreSaysSo() = viewModelTest {
        val vm = make { YouTubeViewModel(fake.services) }
        vm.query = "song"
        vm.search()
        waitUntil { !vm.searching }
        source.failing = true
        vm.loadMore()
        waitUntil { !vm.loadingMore }
        assertEquals("Could not load more results: No connection", vm.error)
        assertEquals(10, vm.results.size)
    }

    @Test
    fun aFailedDownloadSaysSo() = viewModelTest {
        source.download = null
        val vm = make { YouTubeViewModel(fake.services) }
        var got: DownloadedVideo? = null
        vm.download(videos[0]) { got = it }
        waitUntil { vm.downloading == null }
        assertNull(got)
        assertEquals("Could not download this video: Download failed", vm.error)
    }
}
