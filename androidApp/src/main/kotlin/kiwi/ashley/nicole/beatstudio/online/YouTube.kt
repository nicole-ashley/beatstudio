package kiwi.ashley.nicole.beatstudio.online

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kiwi.ashley.nicole.beatstudio.core.online.AudioChoice
import kiwi.ashley.nicole.beatstudio.core.online.AudioOption
import kiwi.ashley.nicole.beatstudio.core.online.CoverCrop
import kiwi.ashley.nicole.beatstudio.core.online.ImageOption
import kiwi.ashley.nicole.beatstudio.core.online.ThumbnailChoice
import kiwi.ashley.nicole.beatstudio.core.online.VideoTitles
import kiwi.ashley.nicole.beatstudio.platform.DownloadedVideo
import kiwi.ashley.nicole.beatstudio.platform.HttpException
import kiwi.ashley.nicole.beatstudio.platform.UrlConnectionHttp
import kiwi.ashley.nicole.beatstudio.platform.VideoResult
import kiwi.ashley.nicole.beatstudio.platform.VideoSearch
import kiwi.ashley.nicole.beatstudio.platform.VideoStream
import kiwi.ashley.nicole.beatstudio.platform.getBytes
import kiwi.ashley.nicole.beatstudio.platform.toDocRef
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.abs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * Searches YouTube and downloads a video's audio and thumbnail, with NewPipe Extractor
 * (GPL v3, https://github.com/TeamNewPipe/NewPipeExtractor). Everything here blocks: call it
 * off the main thread.
 */
object YouTube {
    private val ready: Unit by lazy { NewPipe.init(HttpDownloader()) }

    /** One YouTube Music song search (square covers, clean names), page by page. */
    class Search(query: String) : VideoSearch {
        private val extractor: SearchExtractor
        private var next: Page? = null

        init {
            ready
            extractor = ServiceList.YouTube.getSearchExtractor(query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), "")
        }

        override val hasMore: Boolean get() = next != null

        override fun first(): List<VideoResult> {
            extractor.fetchPage()
            val page = extractor.initialPage
            next = if (page.hasNextPage()) page.nextPage else null
            return page.items.mapNotNull(::toResult)
        }

        override fun more(): List<VideoResult> {
            val from = next ?: return emptyList()
            val page = extractor.getPage(from)
            next = if (page.hasNextPage()) page.nextPage else null
            return page.items.mapNotNull(::toResult)
        }

        private fun toResult(item: Any): VideoResult? {
            if (item !is StreamInfoItem) return null
            if (item.streamType == StreamType.LIVE_STREAM || item.streamType == StreamType.AUDIO_LIVE_STREAM) return null
            return VideoResult(
                url = item.url,
                name = item.name,
                channel = item.uploaderName,
                durationSeconds = item.duration,
                thumbnailUrl = listThumbnail(item.thumbnails),
            )
        }
    }

    /** The thumbnail nearest 320 pixels wide (enough for the list, and quick to load). */
    private fun listThumbnail(images: List<Image>): String? =
        images.minByOrNull { if (it.width > 0) abs(it.width - 320) else Int.MAX_VALUE }?.url

    /** A song's details and the audio stream chosen for it (for the preview and the download). */
    class SongStream(val info: StreamInfo, val stream: AudioStream) : VideoStream {
        /** The stream's address; it expires after a few hours. */
        override val url: String get() = stream.content

        private val readAt = System.currentTimeMillis()

        /** Whether [url] is recent enough to still work (YouTube's addresses last a few hours). */
        override val isFresh: Boolean get() = System.currentTimeMillis() - readAt < FRESH_MS
    }

    private const val FRESH_MS = 60 * 60 * 1000L

    /** Reads a song's details and picks its audio. Throws when it has none that can be downloaded. */
    fun songStream(url: String): SongStream {
        ready
        val info = StreamInfo.getInfo(ServiceList.YouTube, url)
        val streams = info.audioStreams
        val choice = AudioChoice.pick(
            streams.map {
                AudioOption(
                    format = it.format?.suffix,
                    bitrate = it.averageBitrate,
                    progressive = it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl,
                    original = it.audioTrackType?.let { type -> type == AudioTrackType.ORIGINAL },
                )
            },
        ) ?: throw IOException("This video has no audio that can be downloaded")
        return SongStream(info, streams[choice])
    }

    /**
     * Downloads [video]'s audio and cover into [dir] (emptied first), from its [song] details
     * (read again when null). [progress] gets 0 to 1 as the audio arrives.
     */
    suspend fun download(video: VideoResult, song: SongStream?, dir: File, progress: (Float) -> Unit): DownloadedVideo {
        val chosen = song ?: songStream(video.url)
        currentCoroutineContext().ensureActive()
        val info = chosen.info
        val stream = chosen.stream

        dir.deleteRecursively()
        dir.mkdirs()
        val name = VideoTitles.parse(info.name ?: video.name, info.uploaderName ?: video.channel)
        val audio = File(dir, fileName(name.title) + "." + (stream.format?.suffix ?: "m4a"))
        val partial = File(dir, audio.name + ".part")
        partial.outputStream().buffered().use { out -> downloadAudio(stream, out, progress) }
        if (!partial.renameTo(audio)) throw IOException("Could not save the audio")

        val cover = try {
            saveCover(info.thumbnails.ifEmpty { listOfNotNull(video.thumbnailUrl?.let { Image(it, -1, -1, Image.ResolutionLevel.UNKNOWN) }) }, File(dir, "cover.jpg"))
        } catch (e: Exception) {
            null
        }
        return DownloadedVideo(name, Uri.fromFile(audio).toDocRef(), audio.name, cover?.let { Uri.fromFile(it).toDocRef() })
    }

    /** A file name from the song title: letters, digits and a few signs. */
    private fun fileName(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N} ._()&'-]"), "").trim().take(60).ifEmpty { "music" }

    /**
     * Downloads a progressive stream in 1 MiB ranges: YouTube slows long single reads down.
     * Each range is a POST with a request number, as YouTube's own players send them.
     * [progress] gets -1 when the size is unknown.
     */
    private suspend fun downloadAudio(stream: AudioStream, out: OutputStream, progress: (Float) -> Unit) {
        val url = stream.content
        val total = stream.itagItem?.contentLength?.takeIf { it > 0 }
        var position = 0L
        var number = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val last = (position + CHUNK - 1).let { if (total != null) minOf(it, total - 1) else it }
            val connection = streamConnection(url, position, last, number++)
            var code = 0
            var read = 0L
            try {
                code = connection.responseCode
                // Past the end of a file of unknown size: done.
                if (code == 416 && total == null && position > 0) break
                if (code != 206 && code != 200) throw IOException("The audio download failed (HTTP $code)")
                read = connection.inputStream.use { copy(it, out, MAX_AUDIO_BYTES - position) }
            } finally {
                connection.disconnect()
            }
            position += read
            progress(if (total != null) (position.toFloat() / total).coerceIn(0f, 1f) else -1f)
            // 200: the server ignored the range and sent the whole file.
            if (code == 200 || read < last - (position - read) + 1) break
            if (total != null && position >= total) break
        }
        if (position == 0L || total != null && position < total) throw IOException("The audio download stopped early")
    }

    /**
     * Opens bytes [from] to [to] (to the end when null) of a stream, as YouTube's players ask:
     * a POST with a request number and the user agent of the client the address was made for.
     */
    fun streamConnection(url: String, from: Long, to: Long?, number: Int): java.net.HttpURLConnection {
        val connection = HttpDownloader.open(if (url.contains("&rn=")) url else "$url&rn=$number")
        if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) {
            connection.setRequestProperty("User-Agent", YoutubeParsingHelper.getVisionOsUserAgent(null))
        } else if (YoutubeParsingHelper.isWebStreamingUrl(url)) {
            connection.setRequestProperty("Origin", "https://www.youtube.com")
            connection.setRequestProperty("Referer", "https://www.youtube.com/")
        }
        connection.setRequestProperty("Range", "bytes=$from-${to ?: ""}")
        connection.requestMethod = "POST"
        connection.doOutput = true
        val body = byteArrayOf(0x78, 0)
        connection.setFixedLengthStreamingMode(body.size)
        connection.outputStream.use { it.write(body) }
        return connection
    }

    /** The largest song file downloaded: far above any song's audio. */
    private const val MAX_AUDIO_BYTES = 200L * 1024 * 1024

    /** Copies [input] to [out]; throws when it is longer than [max] bytes. */
    private suspend fun copy(input: InputStream, out: OutputStream, max: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var count = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            if (count + n > max) throw IOException("The audio file is too big (over ${MAX_AUDIO_BYTES / (1024 * 1024)} MB)")
            out.write(buffer, 0, n)
            count += n
        }
        return count
    }

    /** The biggest thumbnail that loads, without black bars, cut to a centred square. */
    private fun saveCover(images: List<Image>, file: File): File? {
        val remaining = images.toMutableList()
        while (remaining.isNotEmpty()) {
            val i = ThumbnailChoice.pick(remaining.map { ImageOption(it.width, it.height) }) ?: break
            val image = remaining.removeAt(i)
            val bitmap = try {
                UrlConnectionHttp.getBytes(image.url).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            } catch (e: IOException) {
                null
            } catch (e: HttpException) {
                null
            } ?: continue
            try {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                val square = CoverCrop.centredSquare(CoverCrop.withoutBars(pixels, bitmap.width, bitmap.height))
                val side = minOf(square.width, COVER_SIZE)
                val cut = Bitmap.createBitmap(bitmap, square.left, square.top, square.width, square.height)
                val scaled = if (side == square.width) cut else Bitmap.createScaledBitmap(cut, side, side, true)
                file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                return file
            } finally {
                bitmap.recycle()
            }
        }
        return null
    }

    private const val COVER_SIZE = 720
    private const val CHUNK = 1L shl 20
}
