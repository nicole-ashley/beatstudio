package app.beatcomposer.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Plays short synthesized clicks with low latency: a metronome tick, an accented tick for
 * the first beat of a bar, and a hit sound for notes. Each sound has a few static
 * AudioTracks used in turn, so fast notes can overlap.
 */
class ClickPlayer {
    enum class Sound { Tick, Accent, Hit }

    private val sampleRate = 44100
    private val pools: Map<Sound, List<AudioTrack>> = mapOf(
        Sound.Tick to List(3) { track(tone(1500.0, 0.03, 0.35)) },
        Sound.Accent to List(3) { track(tone(2200.0, 0.04, 0.5)) },
        Sound.Hit to List(4) { track(tone(880.0, 0.06, 0.45, noise = 0.25)) },
    )
    private val next = HashMap<Sound, Int>()

    fun play(sound: Sound) {
        val pool = pools.getValue(sound)
        val i = next.getOrDefault(sound, 0)
        next[sound] = (i + 1) % pool.size
        val t = pool[i]
        try {
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
            t.reloadStaticData()
            t.play()
        } catch (e: IllegalStateException) {
            // A track can fail if the audio device changed; skipping a click is fine.
        }
    }

    fun release() = pools.values.flatten().forEach { it.release() }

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

    private fun track(pcm: ShortArray): AudioTrack {
        val t = AudioTrack.Builder()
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
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        t.write(pcm, 0, pcm.size)
        return t
    }
}
