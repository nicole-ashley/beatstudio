package kiwi.ashley.nicole.beatstudio.platform

import kiwi.ashley.nicole.beatstudio.core.play.HapticKind
import kiwi.ashley.nicole.beatstudio.core.play.HapticOutput

/** Vibrations for the rhythm (silent without a vibrator). */
interface Haptics : HapticOutput {
    /** Vibrates now. */
    fun now(kind: HapticKind)

    fun release()
}
