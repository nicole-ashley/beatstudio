package kiwi.ashley.nicole.beatstudio.online

import android.app.Application
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

/** The "Search YouTube Music" page: the search, the preview of a song, and its download. */
class YouTubeViewModel(app: Application) : AndroidViewModel(app) {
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

    private var search: YouTube.Search? = null
    private var searchJob: Job? = null
    private var downloadJob: Job? = null
    private val thumbnails = LruCache<String, ImageBitmap>(80)

    /** The song tapped last: its preview plays, and it can be confirmed. */
    var selected by mutableStateOf<VideoResult?>(null); private set
    /** True while the selected song's audio is being found. */
    var previewLoading by mutableStateOf(false); private set
    /** True while the preview plays (or is starting). */
    var previewing by mutableStateOf(false); private set
    private var previewJob: Job? = null
    private var preview: SongPreview? = null
    /** Songs whose audio was found for a preview, so the download does not look again. */
    private val streams = HashMap<String, YouTube.SongStream>()

    /** The song's details read before, while its stream address still works. */
    private fun freshStream(url: String): YouTube.SongStream? = streams[url]?.takeIf { it.isFresh }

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
                val song = freshStream(video.url) ?: withContext(Dispatchers.IO) { YouTube.songStream(video.url) }.also { streams[video.url] = it }
                if (selected != video) return@launch
                val player = preview ?: SongPreview(
                    getApplication(), viewModelScope,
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
                val (s, first) = withContext(Dispatchers.IO) { YouTube.Search(text).let { it to it.first() } }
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
                    val root = File(getApplication<Application>().cacheDir, "youtube")
                    cleanOld(root)
                    // A new folder each time: an open project may still be copying the last one.
                    val dir = File(root, System.currentTimeMillis().toString())
                    YouTube.download(video, freshStream(video.url), dir) { p -> viewModelScope.launch { progress = p } }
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
    suspend fun thumbnail(url: String): ImageBitmap? {
        thumbnails.get(url)?.let { return it }
        val image = withContext(Dispatchers.IO) {
            try {
                HttpDownloader.getBytes(url).let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
            } catch (e: Exception) {
                null
            }
        }
        image?.let { thumbnails.put(url, it) }
        return image
    }

    fun cachedThumbnail(url: String): ImageBitmap? = thumbnails.get(url)

    /** Downloads older than a day: their projects have long copied them. */
    private fun cleanOld(root: File) {
        val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        root.listFiles()?.filter { it.lastModified() < dayAgo }?.forEach { it.deleteRecursively() }
    }

    private fun explain(what: String, e: Exception): String = when (e) {
        is ReCaptchaException -> "$what: YouTube wants to check you are not a robot. Try again later."
        is ContentNotAvailableException -> "$what: ${e.message ?: "this video is not available"}"
        // Also what Android throws when the app may not use the network (a per-app network
        // switch, a firewall or a private DNS that blocks the host).
        is java.net.UnknownHostException ->
            "$what: could not find ${e.message ?: "YouTube"}. Check the internet connection, and that Beatstudio may use the network " +
                "(the app's Network or mobile data setting, a VPN, firewall or Private DNS)."
        else -> "$what: ${e.message ?: e}"
    }
}
