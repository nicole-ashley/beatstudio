package kiwi.ashley.nicole.beatstudio.online

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Plays a short preview of a song straight from YouTube: from 0:30 (or the start of a short
 * song), fading in, and fading out when stopped. Main thread only.
 */
@OptIn(UnstableApi::class)
class SongPreview(
    context: Context,
    private val scope: CoroutineScope,
    /** The song played to its end. */
    private val onEnded: () -> Unit,
    private val onError: (String) -> Unit,
) {
    private val player = ExoPlayer.Builder(context)
        .setMediaSourceFactory(ProgressiveMediaSource.Factory(DataSource.Factory { YouTubeDataSource() }))
        .build()
        .apply {
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) onEnded()
                }

                override fun onPlayerError(error: PlaybackException) {
                    onError("Could not play the preview: ${error.cause?.message ?: error.message}")
                }
            })
        }
    private var fade: Job? = null

    /** Starts [url] (an audio stream address), [durationSeconds] long (0 or less when unknown). */
    fun play(url: String, durationSeconds: Long) {
        fade?.cancel()
        val start = if (durationSeconds <= 0 || durationSeconds > START_SECONDS + 15) START_SECONDS * 1000L else 0L
        player.volume = 0f
        player.setMediaItem(MediaItem.fromUri(url), start)
        player.prepare()
        player.play()
        fade = scope.launch {
            // Wait for the sound to start, then fade in.
            var waited = 0L
            while (!player.isPlaying) {
                if (waited > 30_000 || player.playbackState == Player.STATE_IDLE) return@launch
                delay(30)
                waited += 30
            }
            ramp(0f, 1f, FADE_IN_MS)
        }
    }

    /** Fades out, then stops. */
    fun stop() {
        fade?.cancel()
        if (!player.isPlaying) {
            player.stop()
            return
        }
        val from = player.volume
        fade = scope.launch {
            ramp(from, 0f, FADE_OUT_MS)
            player.stop()
        }
    }

    fun release() {
        fade?.cancel()
        player.release()
    }

    private suspend fun ramp(from: Float, to: Float, ms: Long) {
        val steps = (ms / STEP_MS).coerceAtLeast(1)
        for (i in 1..steps) {
            player.volume = from + (to - from) * i / steps
            delay(STEP_MS)
        }
    }

    private companion object {
        const val START_SECONDS = 30
        const val FADE_IN_MS = 1500L
        const val FADE_OUT_MS = 600L
        const val STEP_MS = 30L
    }
}

/** Reads a YouTube audio stream for the player, asking for it as YouTube's own players do. */
@OptIn(UnstableApi::class)
private class YouTubeDataSource : BaseDataSource(true) {
    private var connection: HttpURLConnection? = null
    private var input: InputStream? = null
    private var spec: DataSpec? = null
    private var remaining = C.LENGTH_UNSET.toLong()
    private var requests = 0

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        transferInitializing(dataSpec)
        val to = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.position + dataSpec.length - 1 else null
        val c = YouTube.streamConnection(dataSpec.uri.toString(), dataSpec.position, to, requests++)
        connection = c
        val code = c.responseCode
        if (code !in 200..299) {
            close()
            throw HttpDataSource.InvalidResponseCodeException(code, null, null, emptyMap(), dataSpec, ByteArray(0))
        }
        val stream = c.inputStream
        // A 200 is the whole file: skip to the position asked for.
        if (code == 200 && dataSpec.position > 0) {
            var skip = dataSpec.position
            while (skip > 0) {
                val n = stream.skip(skip)
                if (n <= 0) throw IOException("Could not seek in the preview")
                skip -= n
            }
        }
        input = stream
        val length = c.contentLengthLong.let { if (it >= 0 && code == 206) it else if (it >= 0) it - dataSpec.position else C.LENGTH_UNSET.toLong() }
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else length
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val want = if (remaining > 0) minOf(length.toLong(), remaining).toInt() else length
        val n = input?.read(buffer, offset, want) ?: return C.RESULT_END_OF_INPUT
        if (n < 0) return C.RESULT_END_OF_INPUT
        if (remaining > 0) remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = spec?.uri

    override fun close() {
        val wasOpen = input != null
        try {
            input?.close()
        } catch (_: IOException) {
        } finally {
            input = null
            connection?.disconnect()
            connection = null
            if (wasOpen) transferEnded()
        }
    }
}
