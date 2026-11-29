package kiwi.ashley.nicole.beatstudio.core.compose

import kotlin.math.roundToLong

/**
 * Beat grid used to snap recorded notes. [perBeat] is the number of grid steps in one beat
 * (4 = sixteenth notes in 4/4). [Off] still rounds to a fine grid so beats stay exact in a `.chart`.
 */
enum class BeatSnap(val perBeat: Int, val label: String) {
    Beat(1, "1/1"),
    Half(2, "1/2"),
    Third(3, "1/3"),
    Quarter(4, "1/4"),
    Sixth(6, "1/6"),
    Eighth(8, "1/8"),
    Off(48, "Off");

    val stepBeats: Double get() = 1.0 / perBeat

    /** The nearest grid beat. */
    fun snap(beat: Double): Double = (beat * perBeat).roundToLong().toDouble() / perBeat

    /** True when this grid should be drawn (Off is too fine to show). */
    val isVisible: Boolean get() = this != Off
}
