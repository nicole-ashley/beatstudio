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
}
