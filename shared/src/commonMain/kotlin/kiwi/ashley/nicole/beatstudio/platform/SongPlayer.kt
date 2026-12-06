package kiwi.ashley.nicole.beatstudio.platform

/**
 * Plays the song's music in the player and on the tempo page (ExoPlayer on Android). Its position
 * drives the song clock (see [kiwi.ashley.nicole.beatstudio.core.audio.PlaybackClock]).
 */
interface SongPlayer {
    /** Where the music is, in ms, as the platform's player reports it. */
    val positionMs: Long

    /** The music's length in ms, or null until it is known. */
    val durationMs: Long?

    fun play()

    fun pause()

    fun seekTo(ms: Long)

    /** Playback speed: 1 is normal. */
    fun setRate(rate: Double)

    fun release()
}

/** Opens a [SongPlayer]. */
fun interface SongPlayerFactory {
    /**
     * Opens [ref], paused at the start. [onBuffering] runs on the main thread when the music stops
     * to buffer: the song clock waits for it to be heard again.
     */
    fun open(ref: DocRef, onBuffering: () -> Unit): SongPlayer
}
