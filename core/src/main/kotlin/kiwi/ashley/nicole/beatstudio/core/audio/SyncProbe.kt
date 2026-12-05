package kiwi.ashley.nicole.beatstudio.core.audio

import kotlin.math.abs

/**
 * The output delay the phone reports for an audio track, in ms: the frames its mixer has taken
 * ([headFrames]) but that are not heard yet. [presentedFrames] is heard at [presentedNanos], as
 * an audio timestamp gives them; [nowNanos] is now, on the same clock.
 */
fun reportedOutputDelayMs(headFrames: Long, presentedFrames: Long, presentedNanos: Long, nowNanos: Long, sampleRate: Int): Double {
    val presentedNow = presentedFrames + (nowNanos - presentedNanos) / 1e9 * sampleRate
    return (headFrames - presentedNow) * 1000.0 / sampleRate
}

/**
 * How far an audio clock (the music position, or the frames an output has played) strays from
 * the system clock while it runs: positive when the audio runs fast. A clock that follows the
 * real sound would show a drift that a fixed delay cannot correct; a flat one means the phone
 * sees none.
 *
 * Measuring starts once the audio has run [settleSeconds] from the first sample, so a slow start
 * (Bluetooth) does not count. A jump (a seek, a restart) starts again from there.
 */
class ClockDrift(private val settleSeconds: Double = 1.0) {
    private var firstAudio = Double.NaN
    private var anchorAudio = Double.NaN
    private var anchorNanos = 0L
    private var lastDriftMs = 0.0

    /** Audio clock minus system clock since measuring started, in ms (NaN before it starts). */
    var driftMs = Double.NaN
        private set

    /** Seconds measured (0 before it starts). */
    var seconds = 0.0
        private set

    fun reset() {
        firstAudio = Double.NaN
        anchorAudio = Double.NaN
        driftMs = Double.NaN
        seconds = 0.0
        lastDriftMs = 0.0
    }

    /** [audioSeconds] is the audio clock at [nanos] (system clock), already divided by the playback speed. */
    fun update(audioSeconds: Double, nanos: Long) {
        if (firstAudio.isNaN()) firstAudio = audioSeconds
        if (anchorAudio.isNaN()) {
            if (audioSeconds - firstAudio < settleSeconds) return
            anchorAudio = audioSeconds
            anchorNanos = nanos
        }
        val ran = (nanos - anchorNanos) / 1e9
        val drift = (audioSeconds - anchorAudio - ran) * 1000
        if (abs(drift - lastDriftMs) > JUMP_MS) {
            reset()
            firstAudio = audioSeconds
            return
        }
        lastDriftMs = drift
        driftMs = drift
        seconds = ran
    }

    private companion object {
        /** A change bigger than this between two samples is a jump, not a drift. */
        const val JUMP_MS = 100.0
    }
}
