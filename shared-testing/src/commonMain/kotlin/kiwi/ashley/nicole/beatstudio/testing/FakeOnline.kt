package kiwi.ashley.nicole.beatstudio.testing

import kiwi.ashley.nicole.beatstudio.core.online.SongName
import kiwi.ashley.nicole.beatstudio.core.update.InstallResult
import kiwi.ashley.nicole.beatstudio.platform.AppInstaller
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.DownloadedVideo
import kiwi.ashley.nicole.beatstudio.platform.Http
import kiwi.ashley.nicole.beatstudio.platform.HttpException
import kiwi.ashley.nicole.beatstudio.platform.HttpResponse
import kiwi.ashley.nicole.beatstudio.platform.VideoPreview
import kiwi.ashley.nicole.beatstudio.platform.VideoResult
import kiwi.ashley.nicole.beatstudio.platform.VideoSearch
import kiwi.ashley.nicole.beatstudio.platform.VideoSource
import kiwi.ashley.nicole.beatstudio.platform.VideoStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking

/** [Http] that answers from [pages]: unknown addresses get a 404. */
class FakeHttp : Http {
    val pages = mutableMapOf<String, HttpResponse>()
    /** Requests made, as (url, headers). */
    val requests = mutableListOf<Pair<String, Map<String, String>>>()
    /** False to start downloads without a length, as a server that does not send one. */
    var sendsLength = true

    fun page(url: String, body: String, code: Int = 200) {
        pages[url] = HttpResponse(code, body.encodeToByteArray())
    }

    override fun get(url: String, headers: Map<String, String>, maxBytes: Int): HttpResponse {
        requests += url to headers
        val response = pages[url] ?: HttpResponse(404, ByteArray(0))
        if (response.body.size > maxBytes) throw HttpException("The answer is too big")
        return response
    }

    override fun download(url: String, onStart: (length: Long?) -> Unit, onData: (bytes: ByteArray, count: Int) -> Unit) {
        val response = get(url, emptyMap(), Int.MAX_VALUE)
        if (!response.isSuccess) throw HttpException("HTTP ${response.code}", response.code)
        onStart(if (sendsLength) response.body.size.toLong() else null)
        // In two parts, as a real download comes in several.
        val half = response.body.size / 2
        onData(response.body.copyOf(half), half)
        onData(response.body.copyOfRange(half, response.body.size), response.body.size - half)
    }
}

/** [AppInstaller] that keeps what was installed; the test answers with [finish]. */
class FakeAppInstaller : AppInstaller {
    override var onResult: ((InstallResult) -> Unit)? = null
    /** Installed APKs, by name. */
    val installed = mutableMapOf<String, ByteArray>()

    override suspend fun install(name: String, size: Long, write: suspend (sink: (bytes: ByteArray, count: Int) -> Unit) -> Unit) {
        var bytes = ByteArray(0)
        write { b, count -> bytes += b.copyOf(count) }
        installed[name] = bytes
    }

    fun finish(result: InstallResult) = onResult?.invoke(result)
}

/**
 * [VideoSource] with fixed [results]; downloads give [download] or fail. [failing] makes searches
 * and stream lookups throw; [held] keeps downloads going; [endPreview] and [failPreview] act as the preview player would.
 */
class FakeVideoSource(
    private val results: List<VideoResult> = emptyList(),
    private val pageSize: Int = 10,
    var download: DownloadedVideo? = DownloadedVideo(SongName("Title", "Artist"), DocRef("mem:/video/audio.m4a"), "audio.m4a", null),
) : VideoSource {
    val previews = mutableListOf<String>()
    var failing = false
    /** Downloads wait until they are cancelled, as a long one would. */
    var held = false
    /** The progress a held download reports before it waits. */
    var heldProgress = 0f
    /** When set, a search waits for it, so a test can see the app while it searches. */
    var searchGate: CompletableDeferred<Unit>? = null
    private var onPreviewEnded: (() -> Unit)? = null
    private var onPreviewError: ((String) -> Unit)? = null

    fun endPreview() = onPreviewEnded?.invoke()

    fun failPreview(message: String) = onPreviewError?.invoke(message)

    override fun search(query: String): VideoSearch = object : VideoSearch {
        private var shown = 0
        private val matching = results.filter { it.name.contains(query, ignoreCase = true) }

        override val hasMore get() = shown < matching.size

        override fun first(): List<VideoResult> {
            searchGate?.let { runBlocking { it.await() } }
            return more()
        }

        override fun more(): List<VideoResult> {
            if (failing) error("No connection")
            return matching.drop(shown).take(pageSize).also { shown += it.size }
        }
    }

    override fun stream(videoUrl: String): VideoStream = if (failing) error("No connection") else object : VideoStream {
        override val url = "$videoUrl#audio"
        override val isFresh = true
    }

    override suspend fun download(video: VideoResult, stream: VideoStream?, progress: (Float) -> Unit): DownloadedVideo {
        if (held) {
            if (heldProgress > 0f) progress(heldProgress)
            awaitCancellation()
        }
        progress(1f)
        return download ?: error("Download failed")
    }

    override fun preview(scope: CoroutineScope, onEnded: () -> Unit, onError: (String) -> Unit): VideoPreview {
        onPreviewEnded = onEnded
        onPreviewError = onError
        return player
    }

    private val player = object : VideoPreview {
        override fun play(url: String, durationSeconds: Long) {
            previews += url
        }

        override fun stop() {
            stops++
        }

        override fun release() {}
    }

    /** Times the preview was stopped. */
    var stops = 0

    override fun explain(e: Exception): String? = null
}
