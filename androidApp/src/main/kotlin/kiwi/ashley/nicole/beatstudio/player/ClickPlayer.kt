package kiwi.ashley.nicole.beatstudio.player

import android.media.AudioAttributes
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import kiwi.ashley.nicole.beatstudio.core.audio.ClickMixer
import kiwi.ashley.nicole.beatstudio.core.audio.ClickSound
import kiwi.ashley.nicole.beatstudio.core.play.ClickOutput

/**
 * Plays the clicks of a [ClickMixer] on one streaming AudioTrack, mixed on a background thread.
 *
 * Clicks are scheduled on [System.nanoTime]: the track's timestamps tell when each written sample
 * comes out of the speaker, so a click lands at that time whatever the phone's output delay, as
 * long as it is scheduled further ahead than that delay. ExoPlayer times the music the same way,
 * so clicks scheduled on the song clock line up with the music.
 */
class ClickPlayer : ClickOutput {
    private val mixer = ClickMixer()
    private val sampleRate = mixer.sampleRate
    private val chunkFrames = mixer.chunkFrames

    private val track: AudioTrack = lowLatencyMonoTrack(sampleRate, chunkFrames, AudioAttributes.USAGE_GAME, AudioAttributes.CONTENT_TYPE_SONIFICATION)

    @Volatile
    private var running = true
    private val thread = Thread({ loop() }, "clicks").apply { start() }

    /** Plays [sound] as soon as possible (a touch, a judged hit). */
    fun play(sound: ClickSound) = schedule(0L, sound)

    override fun schedule(atNanos: Long, sound: ClickSound) = mixer.schedule(atNanos, sound)

    override fun cancelScheduled() = mixer.cancelScheduled()

    fun release() {
        running = false
        thread.join(500)
        try {
            track.stop()
        } catch (e: IllegalStateException) {
            // not playing
        }
        track.release()
    }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val chunk = ShortArray(chunkFrames)
        val ts = AudioTimestamp()
        var written = 0L
        try {
            track.play()
        } catch (e: IllegalStateException) {
            return
        }
        while (running) {
            // When the first frame of this chunk will be heard.
            val now = System.nanoTime()
            val startNanos = if (track.getTimestamp(ts) && ts.nanoTime > 0) {
                ts.nanoTime + (written - ts.framePosition) * NANOS / sampleRate
            } else {
                now + (written - (track.playbackHeadPosition.toLong() and 0xffffffffL)) * NANOS / sampleRate
            }
            mixer.mix(startNanos, chunk)
            val n = track.write(chunk, 0, chunkFrames) // blocks while the buffer is full
            if (n < 0) break
            written += n
        }
    }

    private companion object {
        const val NANOS = 1_000_000_000L
    }
}
