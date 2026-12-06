package kiwi.ashley.nicole.beatstudio.online

import android.content.Context
import kiwi.ashley.nicole.beatstudio.platform.DownloadedVideo
import kiwi.ashley.nicole.beatstudio.platform.VideoPreview
import kiwi.ashley.nicole.beatstudio.platform.VideoResult
import kiwi.ashley.nicole.beatstudio.platform.VideoSearch
import kiwi.ashley.nicole.beatstudio.platform.VideoSource
import kiwi.ashley.nicole.beatstudio.platform.VideoStream
import java.io.File
import kotlinx.coroutines.CoroutineScope
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

/** [VideoSource] on YouTube Music, with NewPipe Extractor ([YouTube]). Downloads go to the app's cache. */
class YouTubeSource(private val app: Context) : VideoSource {
    override fun search(query: String): VideoSearch = YouTube.Search(query)

    override fun stream(videoUrl: String): VideoStream = YouTube.songStream(videoUrl)

    override suspend fun download(video: VideoResult, stream: VideoStream?, progress: (Float) -> Unit): DownloadedVideo {
        val root = File(app.cacheDir, "youtube")
        cleanOld(root)
        // A new folder each time: an open project may still be copying the last one.
        val dir = File(root, System.currentTimeMillis().toString())
        return YouTube.download(video, (stream as? YouTube.SongStream)?.takeIf { it.isFresh }, dir, progress)
    }

    override fun preview(scope: CoroutineScope, onEnded: () -> Unit, onError: (String) -> Unit): VideoPreview =
        SongPreview(app, scope, onEnded, onError)

    override fun explain(e: Exception): String? = when (e) {
        is ReCaptchaException -> "YouTube wants to check you are not a robot. Try again later."
        is ContentNotAvailableException -> e.message ?: "this video is not available"
        // Also what Android throws when the app may not use the network (a per-app network
        // switch, a firewall or a private DNS that blocks the host).
        is java.net.UnknownHostException ->
            "could not find ${e.message ?: "YouTube"}. Check the internet connection, and that Beatstudio may use the network " +
                "(the app's Network or mobile data setting, a VPN, firewall or Private DNS)."
        else -> null
    }

    /** Downloads older than a day: their projects have long copied them. */
    private fun cleanOld(root: File) {
        val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        root.listFiles()?.filter { it.lastModified() < dayAgo }?.forEach { it.deleteRecursively() }
    }
}
