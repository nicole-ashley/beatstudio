package kiwi.ashley.nicole.beatstudio.platform

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor

/** [SongPlayer] with ExoPlayer. Use it on the main thread. */
class ExoSongPlayer private constructor(private val player: ExoPlayer) : SongPlayer {
    override val positionMs: Long get() = player.currentPosition

    override val durationMs: Long? get() = player.duration.takeIf { it != C.TIME_UNSET }

    override fun play() = player.play()

    override fun pause() = player.pause()

    override fun seekTo(ms: Long) = player.seekTo(ms)

    override fun setRate(rate: Double) {
        player.playbackParameters = PlaybackParameters(rate.toFloat())
    }

    override fun release() = player.release()

    class Factory(private val context: Context) : SongPlayerFactory {
        /**
         * MP3 files have no exact seek table, so by default ExoPlayer estimates seek positions from
         * the bitrate and can land a second or more away. Index seeking scans the file once and
         * seeks exactly.
         */
        @OptIn(UnstableApi::class)
        override fun open(ref: DocRef, onBuffering: () -> Unit): SongPlayer {
            val extractors = DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
            val player = ExoPlayer.Builder(context, DefaultMediaSourceFactory(context, extractors)).build()
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_BUFFERING) onBuffering()
                }
            })
            player.setMediaItem(MediaItem.fromUri(ref.toUri()))
            player.prepare()
            return ExoSongPlayer(player)
        }
    }
}
