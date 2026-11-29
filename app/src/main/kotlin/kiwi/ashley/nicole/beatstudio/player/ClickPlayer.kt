package kiwi.ashley.nicole.beatstudio.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Plays short synthesized clicks (a metronome tick, an accented tick for the first beat of a bar,
 * and a hit sound for notes) on one streaming AudioTrack, mixed on a background thread.
 *
 * Clicks can be scheduled for an exact time ([System.nanoTime]): the track's timestamps tell when
 * each written sample comes out of the speaker, so a click lands at that time whatever the
 * phone's output delay, as long as it is scheduled further ahead than that delay. ExoPlayer times
 * the music the same way, so clicks scheduled on the song clock line up with the music.
 */
class ClickPlayer {
    enum class Sound { Tick, Accent, Hit }

    private val sampleRate = 48000
    private val sounds: Map<Sound, ShortArray> = mapOf(
        Sound.Tick to tone(1500.0, 0.04, 0.8),
        Sound.Accent to tone(2200.0, 0.05, 1.0),
        Sound.Hit to tone(880.0, 0.06, 0.45, noise = 0.25),
    )

    private class Event(val atNanos: Long, val pcm: ShortArray)

    /** A sound being mixed: [index] is the sample of [pcm] at the first frame of the next chunk (negative: starts later). */
    private class Voice(val pcm: ShortArray, var index: Int)

    private val lock = Any()
    private val pending = ArrayList<Event>()
    private val voices = ArrayList<Voice>()

    private val track: AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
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

    @Volatile
    private var running = true
    private val thread = Thread({ loop() }, "clicks").apply { start() }

    /** Plays [sound] as soon as possible (a touch, a judged hit). */
    fun play(sound: Sound) = schedule(0L, sound)

    /** End of the output already mixed, as [System.nanoTime] of when it is heard. */
    @Volatile
    private var mixedUntilNanos = 0L

    /**
     * Plays [sound] so that it is heard at [atNanos] ([System.nanoTime]). A time already mixed is
     * dropped, so clicks scheduled again after a reset are not doubled (0 plays at once).
     */
    fun schedule(atNanos: Long, sound: Sound) {
        if (atNanos != 0L && atNanos < mixedUntilNanos) return
        synchronized(lock) { pending += Event(atNanos, sounds.getValue(sound)) }
    }

    /** Drops the clicks scheduled ahead (on pause, seek, or a tempo change). Sounding ones finish. */
    fun cancelScheduled() {
        synchronized(lock) { pending.clear() }
    }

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
        val chunk = ShortArray(CHUNK_FRAMES)
        val mix = IntArray(CHUNK_FRAMES)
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
            val endNanos = startNanos + CHUNK_FRAMES * NANOS / sampleRate
            synchronized(lock) {
                val it = pending.iterator()
                while (it.hasNext()) {
                    val e = it.next()
                    if (e.atNanos >= endNanos) continue
                    val offset = ((e.atNanos - startNanos) * sampleRate / NANOS).toInt().coerceIn(0, CHUNK_FRAMES - 1)
                    voices += Voice(e.pcm, -offset)
                    it.remove()
                }
            }
            mixedUntilNanos = endNanos
            mix.fill(0)
            val vs = voices.iterator()
            while (vs.hasNext()) {
                val v = vs.next()
                for (i in 0 until CHUNK_FRAMES) {
                    val s = v.index + i
                    if (s >= 0 && s < v.pcm.size) mix[i] += v.pcm[s].toInt()
                }
                v.index += CHUNK_FRAMES
                if (v.index >= v.pcm.size) vs.remove()
            }
            for (i in 0 until CHUNK_FRAMES) chunk[i] = mix[i].coerceIn(-32768, 32767).toShort()
            val n = track.write(chunk, 0, CHUNK_FRAMES) // blocks while the buffer is full
            if (n < 0) break
            written += n
        }
    }

    private fun tone(freq: Double, seconds: Double, volume: Double, noise: Double = 0.0): ShortArray {
        val n = (sampleRate * seconds).toInt()
        val rnd = java.util.Random(7)
        return ShortArray(n) { i ->
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 6.0 / seconds)
            val s = sin(2 * PI * freq * t) * (1 - noise) + (rnd.nextDouble() * 2 - 1) * noise
            (s * env * volume * Short.MAX_VALUE).toInt().toShort()
        }
    }

    companion object {
        /** 5 ms chunks: a click is placed to the sample inside its chunk. */
        private const val CHUNK_FRAMES = 240
        private const val NANOS = 1_000_000_000L
    }
}
