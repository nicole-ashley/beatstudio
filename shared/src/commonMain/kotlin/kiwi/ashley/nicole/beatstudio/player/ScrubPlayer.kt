package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudio
import kiwi.ashley.nicole.beatstudio.core.audio.ScrubHead
import kiwi.ashley.nicole.beatstudio.platform.PcmOutFactory
import kiwi.ashley.nicole.beatstudio.platform.PcmSource
import kiwi.ashley.nicole.beatstudio.platform.PcmSpec

/**
 * The sound of moving the paused track by hand (see [ScrubHead]): tape-like playback while the
 * track is dragged, short bits while the scrub bar moves. Its output has a short buffer. The
 * output keeps running (silent) for a few seconds after the sound stops, so the next drag sounds
 * at once instead of waiting for the output to start; after that it sleeps until the track moves again.
 */
class ScrubPlayer(audio: ScrubAudio, pcmOut: PcmOutFactory) {
    private val spec = PcmSpec(
        // 5 ms chunks: the head reacts to the finger within a chunk or two.
        chunkFrames = 240,
        music = true,
        // About 20 ms between the head and the speaker.
        bufferedChunks = 4,
        // 5 s, ready for the next drag.
        keepRunningChunks = 1000,
    )
    private val head = ScrubHead(audio, spec.sampleRate)
    private val mix = FloatArray(spec.chunkFrames)

    private val out = pcmOut.open(
        spec,
        object : PcmSource {
            override val idle: Boolean get() = head.isIdle

            override fun render(out: ShortArray, heardAtNanos: Long) {
                head.render(mix, spec.chunkFrames)
                for (i in 0 until spec.chunkFrames) out[i] = (mix[i] * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
            }
        },
    )

    /** The paused track was dragged to [seconds] (song time). */
    fun drag(seconds: Double) {
        head.drag(seconds)
        out.wake()
    }

    /** The scrub bar moved to [seconds] while paused. */
    fun snippet(seconds: Double) {
        head.snippet(seconds)
        out.wake()
    }

    /** Silence (the music starts, or the screen closes). */
    fun stop() = head.stop()

    fun release() {
        head.stop()
        out.release()
    }
}
