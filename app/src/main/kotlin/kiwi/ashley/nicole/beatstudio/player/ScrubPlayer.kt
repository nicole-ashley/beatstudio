package kiwi.ashley.nicole.beatstudio.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudio
import kiwi.ashley.nicole.beatstudio.core.audio.ScrubHead

/**
 * The sound of moving the paused track by hand (see [ScrubHead]): tape-like playback while the
 * track is dragged, short bits while the scrub bar moves. It has its own low-latency AudioTrack
 * with a short buffer, fed on a background thread. The track keeps running (silent) for a few
 * seconds after the sound stops, so the next drag sounds at once instead of waiting for the
 * track to start; after that the thread sleeps until the track moves again.
 */
class ScrubPlayer(audio: ScrubAudio) {
    private val sampleRate = 48000
    private val head = ScrubHead(audio, sampleRate)
    private val wake = java.lang.Object()

    private val track: AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
        )
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        .setBufferSizeInBytes(
            maxOf(
                AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
                CHUNK_FRAMES * 2 * 4,
            ),
        )
        .build()
        .apply {
            // Only a few chunks queued ahead: the sound follows the finger closely. The track
            // keeps the larger allocation in case this is too little for the phone.
            setBufferSizeInFrames(BUFFERED_CHUNKS * CHUNK_FRAMES)
        }

    @Volatile
    private var running = true
    private val thread = Thread({ loop() }, "scrub").apply { start() }

    /** The paused track was dragged to [seconds] (song time). */
    fun drag(seconds: Double) {
        head.drag(seconds)
        poke()
    }

    /** The scrub bar moved to [seconds] while paused. */
    fun snippet(seconds: Double) {
        head.snippet(seconds)
        poke()
    }

    /** Silence (the music starts, or the screen closes). */
    fun stop() = head.stop()

    fun release() {
        running = false
        head.stop()
        poke()
        thread.join(500)
        try {
            track.stop()
        } catch (e: IllegalStateException) {
            // not playing
        }
        track.release()
    }

    private fun poke() = synchronized(wake) { wake.notifyAll() }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val mix = FloatArray(CHUNK_FRAMES)
        val chunk = ShortArray(CHUNK_FRAMES)
        var playing = false
        var silentChunks = 0
        while (running) {
            val idle = head.isIdle
            silentChunks = if (idle) silentChunks + 1 else 0
            if (idle && (!playing || silentChunks > KEEP_RUNNING_CHUNKS)) {
                if (playing) {
                    // Let the last chunks play out, then sleep until the track moves again.
                    try {
                        track.stop()
                    } catch (e: IllegalStateException) {
                        // not playing
                    }
                    playing = false
                }
                synchronized(wake) {
                    if (running && head.isIdle) {
                        try {
                            wake.wait(1000)
                        } catch (e: InterruptedException) {
                            return
                        }
                    }
                }
                continue
            }
            if (!playing) {
                try {
                    track.play()
                } catch (e: IllegalStateException) {
                    return
                }
                playing = true
            }
            head.render(mix, CHUNK_FRAMES)
            for (i in 0 until CHUNK_FRAMES) chunk[i] = (mix[i] * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
            if (track.write(chunk, 0, CHUNK_FRAMES) < 0) break // blocks while the buffer is full
        }
    }

    companion object {
        /** 5 ms chunks: the head reacts to the finger within a chunk or two. */
        private const val CHUNK_FRAMES = 240
        /** Chunks queued in the track: about 20 ms between the head and the speaker. */
        private const val BUFFERED_CHUNKS = 4
        /** How long the track runs silent after the sound stops (5 s), ready for the next drag. */
        private const val KEEP_RUNNING_CHUNKS = 1000
    }
}
