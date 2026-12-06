package kiwi.ashley.nicole.beatstudio.platform

import kiwi.ashley.nicole.beatstudio.core.online.SongName
import kotlinx.coroutines.CoroutineScope

/** A video in the search results. */
data class VideoResult(
    val url: String,
    val name: String,
    val channel: String?,
    /** Seconds, or 0 or less when unknown. */
    val durationSeconds: Long,
    /** A small thumbnail for the list. */
    val thumbnailUrl: String?,
)

/** A video's music and cover, downloaded to the app's cache. */
data class DownloadedVideo(
    val song: SongName,
    val audio: DocRef,
    /** The audio file's name. */
    val audioName: String,
    /** The cover, cut to a square JPEG; null when no thumbnail could be read. */
    val cover: DocRef?,
)

/** One song search, page by page. Blocking: call it off the main thread. */
interface VideoSearch {
    val hasMore: Boolean

    fun first(): List<VideoResult>

    fun more(): List<VideoResult>
}

/** A song's details and the audio stream chosen for it. */
interface VideoStream {
    /** The audio stream's address; it expires after a few hours. */
    val url: String

    /** Whether [url] is recent enough to still work. */
    val isFresh: Boolean
}

/** A short preview of a song played from the web. Main thread only. */
interface VideoPreview {
    /** Starts the stream [url], [durationSeconds] long (0 or less when unknown). */
    fun play(url: String, durationSeconds: Long)

    /** Fades out, then stops. */
    fun stop()

    fun release()
}

/**
 * Songs from an online video service (YouTube Music on Android). Null on platforms without it:
 * the UI then hides the import. The blocking calls run off the main thread.
 */
interface VideoSource {
    fun search(query: String): VideoSearch

    /** Reads a song's details and picks its audio. Throws when it has none that can be downloaded. */
    fun stream(videoUrl: String): VideoStream

    /** Downloads [video]'s audio and cover to the app's cache ([stream] is read again when null or stale). [progress] gets 0 to 1, or -1 when the size is unknown. */
    suspend fun download(video: VideoResult, stream: VideoStream?, progress: (Float) -> Unit): DownloadedVideo

    /** A player for song previews; [onEnded] and [onError] run on the main thread. */
    fun preview(scope: CoroutineScope, onEnded: () -> Unit, onError: (String) -> Unit): VideoPreview

    /** Why [e] happened in words for the user, or null when its message says it. */
    fun explain(e: Exception): String?
}
