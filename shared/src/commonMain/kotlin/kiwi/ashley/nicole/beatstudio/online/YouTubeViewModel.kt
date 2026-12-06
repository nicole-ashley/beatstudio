package kiwi.ashley.nicole.beatstudio.online

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kiwi.ashley.nicole.beatstudio.platform.DownloadedVideo
import kiwi.ashley.nicole.beatstudio.platform.Pixels
import kiwi.ashley.nicole.beatstudio.platform.PlatformServices
import kiwi.ashley.nicole.beatstudio.platform.VideoPreview
import kiwi.ashley.nicole.beatstudio.platform.VideoResult
import kiwi.ashley.nicole.beatstudio.platform.VideoSearch
import kiwi.ashley.nicole.beatstudio.platform.VideoSource
import kiwi.ashley.nicole.beatstudio.platform.VideoStream
import kiwi.ashley.nicole.beatstudio.platform.getBytes

/** The "Search YouTube Music" page: the search, the preview of a song, and its download. */
class YouTubeViewModel(private val platform: PlatformServices) : ViewModel() {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<VideoResult>>(emptyList()); private set
    var searching by mutableStateOf(false); private set
    var loadingMore by mutableStateOf(false); private set
    var hasMore by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    /** The video being downloaded, or null. */
    var downloading by mutableStateOf<VideoResult?>(null); private set
    /** 0 to 1, or below 0 while the size is unknown. */
    var progress by mutableFloatStateOf(0f); private set

    private val source: VideoSource = requireNotNull(platform.video) { "No video source on this platform" }
    private var search: VideoSearch? = null
    private var searchJob: Job? = null
    private var downloadJob: Job? = null
    /** The last thumbnails read, least recently used first. */
    private val thumbnails = LinkedHashMap<String, Pixels>()

    /** The song tapped last: its preview plays, and it can be confirmed. */
    var selected by mutableStateOf<VideoResult?>(null); private set
    /** True while the selected song's audio is being found. */
    var previewLoading by mutableStateOf(false); private set
    /** True while the preview plays (or is starting). */
    var previewing by mutableStateOf(false); private set
    private var previewJob: Job? = null
    private var preview: VideoPreview? = null
    /** Songs whose audio was found for a preview, so the download does not look again. */
    private val streams = HashMap<String, VideoStream>()

    /** The song's details read before, while its stream address still works. */
    private fun freshStream(url: String): VideoStream? = streams[url]?.takeIf { it.isFresh }

    /** Taps a song: plays its preview, or stops it when it is the one playing. */
    fun tap(video: VideoResult) {
        if (downloading != null) return
        if (selected == video && (previewing || previewLoading)) {
            stopPreview()
            return
        }
        stopPreview()
        selected = video
        error = null
        previewLoading = true
        previewing = true
        previewJob = viewModelScope.launch {
            try {
                val song = freshStream(video.url) ?: withContext(Dispatchers.IO) { source.stream(video.url) }.also { streams[video.url] = it }
                if (selected != video) return@launch
                val player = preview ?: source.preview(
                    viewModelScope,
                    onEnded = { previewing = false },
                    onError = { message ->
                        error = message
                        previewing = false
                    },
                ).also { preview = it }
                player.play(song.url, video.durationSeconds)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                previewing = false
                error = explain("Could not play this song", e)
            } finally {
                previewLoading = false
            }
        }
    }

    /** Fades the preview out. The song stays selected. */
    fun stopPreview() {
        previewJob?.cancel()
        previewLoading = false
        previewing = false
        preview?.stop()
    }

    override fun onCleared() {
        preview?.release()
        preview = null
    }

    fun search() {
        val text = query.trim()
        if (text.isEmpty()) return
        searchJob?.cancel()
        searching = true
        loadingMore = false
        error = null
        results = emptyList()
        hasMore = false
        stopPreview()
        selected = null
        searchJob = viewModelScope.launch {
            try {
                val (s, first) = withContext(Dispatchers.IO) { source.search(text).let { it to it.first() } }
                search = s
                results = first
                hasMore = s.hasMore
                if (first.isEmpty()) error = "Nothing found for \"$text\""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = explain("Could not search YouTube", e)
            } finally {
                searching = false
            }
        }
    }

    fun loadMore() {
        val s = search ?: return
        if (loadingMore || searching || !hasMore) return
        loadingMore = true
        searchJob = viewModelScope.launch {
            try {
                val more = withContext(Dispatchers.IO) { s.more() }
                if (search === s) {
                    results = (results + more).distinctBy { it.url }
                    hasMore = s.hasMore
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = explain("Could not load more results", e)
            } finally {
                loadingMore = false
            }
        }
    }

    /** Downloads [video]'s music and cover, then hands them to [onReady] (on the main thread). */
    fun download(video: VideoResult, onReady: (DownloadedVideo) -> Unit) {
        if (downloading != null) return
        stopPreview()
        downloading = video
        progress = 0f
        error = null
        downloadJob = viewModelScope.launch {
            try {
                val downloaded = withContext(Dispatchers.IO) {
                    source.download(video, freshStream(video.url)) { p -> viewModelScope.launch { progress = p } }
                }
                onReady(downloaded)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = explain("Could not download this video", e)
            } finally {
                downloading = null
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloading = null
    }

    /** A result's thumbnail, from the cache or the web (null when it cannot be read). */
    suspend fun thumbnail(url: String): Pixels? {
        cachedThumbnail(url)?.let { return it }
        val image = withContext(Dispatchers.IO) {
            try {
                platform.images.decode(platform.http.getBytes(url))
            } catch (e: Exception) {
                null
            }
        }
        if (image != null) {
            thumbnails[url] = image
            if (thumbnails.size > THUMBNAILS) thumbnails.remove(thumbnails.keys.first())
        }
        return image
    }

    /** A thumbnail read before, or null (marked as just used). */
    fun cachedThumbnail(url: String): Pixels? = thumbnails.remove(url)?.also { thumbnails[url] = it }

    private fun explain(what: String, e: Exception): String = "$what: ${source.explain(e) ?: e.message ?: e}"

    private companion object {
        const val THUMBNAILS = 80
    }
}
