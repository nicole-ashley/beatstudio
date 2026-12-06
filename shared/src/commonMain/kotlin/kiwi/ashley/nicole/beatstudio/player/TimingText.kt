package kiwi.ashley.nicole.beatstudio.player

import kotlin.math.abs
import kotlin.math.roundToInt

/** How far off taps were, as the notes' fault: taps late on a note mean it comes too early. */
fun timingOffsetText(offset: Double): String =
    "${abs(offset * 1000).roundToInt()} ms " + if (offset > 0) "early" else "late"
