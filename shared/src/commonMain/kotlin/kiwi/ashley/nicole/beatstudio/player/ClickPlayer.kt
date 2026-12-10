package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.audio.ClickMixer
import kiwi.ashley.nicole.beatstudio.core.audio.ClickSound
import kiwi.ashley.nicole.beatstudio.core.audio.OutputDelayMeter
import kiwi.ashley.nicole.beatstudio.core.play.ClickOutput
import kiwi.ashley.nicole.beatstudio.platform.PcmOutFactory
import kiwi.ashley.nicole.beatstudio.platform.PcmSource
import kiwi.ashley.nicole.beatstudio.platform.PcmSpec

/**
 * Plays the clicks of a [ClickMixer] on a timed audio output. Clicks are scheduled on the
 * platform's clock ([kiwi.ashley.nicole.beatstudio.platform.PlatformServices.nanoTime]): the
 * output says when each chunk will be heard, so a click lands at its time whatever the phone's
 * output delay, as long as it is scheduled further ahead than that delay. The music is timed the
 * same way, so clicks scheduled on the song clock line up with it.
 *
 * The output runs all the time, so [outputDelay] follows the output delay the phone reports
 * ([nanoTime] is the platform's clock).
 */
class ClickPlayer(pcmOut: PcmOutFactory, private val nanoTime: () -> Long) : ClickOutput {
    private val mixer = ClickMixer()
    val outputDelay = OutputDelayMeter()

    private val out = pcmOut.open(
        PcmSpec(sampleRate = mixer.sampleRate, chunkFrames = mixer.chunkFrames, timed = true),
        object : PcmSource {
            override val idle: Boolean get() = false

            override fun render(out: ShortArray, heardAtNanos: Long) {
                outputDelay.record(nanoTime(), heardAtNanos)
                mixer.mix(heardAtNanos, out)
            }
        },
    )

    /** Plays [sound] as soon as possible (a touch, a judged hit). */
    fun play(sound: ClickSound) = schedule(0L, sound)

    override fun schedule(atNanos: Long, sound: ClickSound) = mixer.schedule(atNanos, sound)

    override fun cancelScheduled() = mixer.cancelScheduled()

    fun release() = out.release()
}
