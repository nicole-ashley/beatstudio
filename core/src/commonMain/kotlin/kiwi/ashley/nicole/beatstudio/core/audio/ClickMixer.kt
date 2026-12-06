package kiwi.ashley.nicole.beatstudio.core.audio

import kiwi.ashley.nicole.beatstudio.core.SeededRandom
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** The synthesized click sounds: a metronome tick, an accented tick for the first beat of a bar, and a note hit. */
enum class ClickSound { Tick, Accent, Hit }

/**
 * Mixes short synthesized clicks into mono 16-bit chunks, each click placed to the sample at the
 * time it must be heard. The platform's audio output calls [mix] on its own thread with the time
 * the chunk's first frame will be heard; [schedule] and [cancelScheduled] can be called from any
 * thread. Times are nanoseconds on the output's clock.
 */
class ClickMixer(val sampleRate: Int = 48000, val chunkFrames: Int = sampleRate / 200) {
    private val sounds: Map<ClickSound, ShortArray> = mapOf(
        ClickSound.Tick to tone(1500.0, 0.04, 0.8),
        ClickSound.Accent to tone(2200.0, 0.05, 1.0),
        ClickSound.Hit to tone(880.0, 0.06, 0.45, noise = 0.25),
    )

    private class Event(val atNanos: Long, val pcm: ShortArray)

    /** A sound being mixed: [index] is the sample of [pcm] at the first frame of the next chunk (negative: starts later). */
    private class Voice(val pcm: ShortArray, var index: Int)

    private val lock = SynchronizedObject()
    private val pending = ArrayList<Event>()
    private val voices = ArrayList<Voice>()
    private val mixed = IntArray(chunkFrames)

    /** End of the output already mixed, as the time it is heard. */
    @Volatile
    private var mixedUntilNanos = 0L

    /**
     * Plays [sound] so that it is heard at [atNanos]. A time already mixed is dropped, so clicks
     * scheduled again after a reset are not doubled (0 plays at once).
     */
    fun schedule(atNanos: Long, sound: ClickSound) {
        if (atNanos != 0L && atNanos < mixedUntilNanos) return
        synchronized(lock) { pending += Event(atNanos, sounds.getValue(sound)) }
    }

    /** Drops the clicks scheduled ahead (on pause, seek, or a tempo change). Sounding ones finish. */
    fun cancelScheduled() {
        synchronized(lock) { pending.clear() }
    }

    /** Mixes the next [chunkFrames] frames into [out]; their first frame is heard at [startNanos]. */
    fun mix(startNanos: Long, out: ShortArray) {
        require(out.size >= chunkFrames) { "Chunk too small" }
        val endNanos = startNanos + chunkFrames * NANOS / sampleRate
        synchronized(lock) {
            val it = pending.iterator()
            while (it.hasNext()) {
                val e = it.next()
                if (e.atNanos >= endNanos) continue
                val offset = ((e.atNanos - startNanos) * sampleRate / NANOS).toInt().coerceIn(0, chunkFrames - 1)
                voices += Voice(e.pcm, -offset)
                it.remove()
            }
        }
        mixedUntilNanos = endNanos
        mixed.fill(0)
        val vs = voices.iterator()
        while (vs.hasNext()) {
            val v = vs.next()
            for (i in 0 until chunkFrames) {
                val s = v.index + i
                if (s >= 0 && s < v.pcm.size) mixed[i] += v.pcm[s].toInt()
            }
            v.index += chunkFrames
            if (v.index >= v.pcm.size) vs.remove()
        }
        for (i in 0 until chunkFrames) out[i] = mixed[i].coerceIn(-32768, 32767).toShort()
    }

    private fun tone(freq: Double, seconds: Double, volume: Double, noise: Double = 0.0): ShortArray {
        val n = (sampleRate * seconds).toInt()
        val rnd = SeededRandom(7)
        return ShortArray(n) { i ->
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 6.0 / seconds)
            val s = sin(2 * PI * freq * t) * (1 - noise) + (rnd.nextDouble() * 2 - 1) * noise
            (s * env * volume * Short.MAX_VALUE).toInt().toShort()
        }
    }

    private companion object {
        const val NANOS = 1_000_000_000L
    }
}
