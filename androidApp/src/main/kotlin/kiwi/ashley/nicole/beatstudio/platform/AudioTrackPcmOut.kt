package kiwi.ashley.nicole.beatstudio.platform

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process

/**
 * [PcmOut] on a low-latency mono 16-bit streaming [AudioTrack], fed from a thread of its own at
 * audio priority. Its buffer holds at least four chunks (or the phone's minimum, when that is
 * more). Timed chunks are timed with the track's timestamps, on [System.nanoTime].
 */
class AudioTrackPcmOut(private val spec: PcmSpec, private val source: PcmSource) : PcmOut {
    private val track: AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(if (spec.music) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_GAME)
                .setContentType(if (spec.music) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(spec.sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
        )
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        .setBufferSizeInBytes(
            maxOf(
                AudioTrack.getMinBufferSize(spec.sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
                spec.chunkFrames * 2 * 4,
            ),
        )
        .build()
        .apply {
            // Fewer chunks queued ahead follow the source closely. The track keeps the larger
            // allocation in case this is too little for the phone.
            spec.bufferedChunks?.let { setBufferSizeInFrames(it * spec.chunkFrames) }
        }

    private val wakeLock = Object()

    @Volatile
    private var running = true
    private val thread = Thread({ loop() }, if (spec.music) "pcm-music" else "pcm-sound").apply { start() }

    override fun wake() = synchronized(wakeLock) { wakeLock.notifyAll() }

    override fun release() {
        running = false
        wake()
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
        val chunk = ShortArray(spec.chunkFrames)
        val ts = AudioTimestamp()
        val keepRunning = spec.keepRunningChunks
        var written = 0L
        var playing = false
        var silentChunks = 0
        while (running) {
            if (keepRunning != null) {
                val idle = source.idle
                silentChunks = if (idle) silentChunks + 1 else 0
                if (idle && (!playing || silentChunks > keepRunning)) {
                    if (playing) {
                        // Let the last chunks play out, then sleep until the source wakes the output.
                        try {
                            track.stop()
                        } catch (e: IllegalStateException) {
                            // not playing
                        }
                        playing = false
                    }
                    synchronized(wakeLock) {
                        if (running && source.idle) {
                            try {
                                wakeLock.wait(1000)
                            } catch (e: InterruptedException) {
                                return
                            }
                        }
                    }
                    continue
                }
            }
            if (!playing) {
                try {
                    track.play()
                } catch (e: IllegalStateException) {
                    return
                }
                playing = true
            }
            // When the first frame of this chunk will be heard.
            val heardAt = if (!spec.timed) 0L else if (track.getTimestamp(ts) && ts.nanoTime > 0) {
                ts.nanoTime + (written - ts.framePosition) * NANOS / spec.sampleRate
            } else {
                System.nanoTime() + (written - (track.playbackHeadPosition.toLong() and 0xffffffffL)) * NANOS / spec.sampleRate
            }
            source.render(chunk, heardAt)
            val n = track.write(chunk, 0, spec.chunkFrames) // blocks while the buffer is full
            if (n < 0) break
            written += n
        }
    }

    private companion object {
        const val NANOS = 1_000_000_000L
    }
}
