package kiwi.ashley.nicole.beatstudio.core.compose

/**
 * Audio delay calibration: taps on a steady beat at [bpm], with beat 0 at time 0. The delay is how
 * late the last [window] taps were against their beats, averaged (the circular mean of
 * [TapTempo.offsetFor], so a tap just before a beat and one just after it average out). A pause
 * longer than [TapTempo]'s reset starts again.
 */
class TapCalibration(val bpm: Double = 120.0, private val window: Int = 4) {
    private val taps = TapTempo(maxTaps = window)

    /** Taps in the current series (not capped at [window]). */
    var tapCount: Int = 0
        private set

    fun reset() {
        taps.reset()
        tapCount = 0
    }

    /** Adds a tap at [seconds] on the beat clock. */
    fun tap(seconds: Double) {
        taps.tap(seconds)
        // TapTempo starts a new series after a pause; count from there.
        tapCount = if (taps.tapCount == 1) 1 else tapCount + 1
    }

    /**
     * How late the last [window] taps were, in seconds, or null before [window] taps. Positive
     * is late. Between -[EARLIEST_BEATS] and 1 - [EARLIEST_BEATS] of a beat: being late is more
     * likely than being early, especially with Bluetooth.
     */
    val delaySeconds: Double?
        get() {
            if (taps.tapCount < window) return null
            val beat = 60.0 / bpm
            val offset = taps.offsetFor(bpm)
            return if (offset < -EARLIEST_BEATS * beat) offset + beat else offset
        }

    companion object {
        const val EARLIEST_BEATS = 0.3
    }
}
