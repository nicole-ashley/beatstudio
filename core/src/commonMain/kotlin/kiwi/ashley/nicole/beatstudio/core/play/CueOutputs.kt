package kiwi.ashley.nicole.beatstudio.core.play

import kiwi.ashley.nicole.beatstudio.core.audio.ClickSound

/** Plays click sounds so that each is heard at the time given, in nanoseconds on the [CueScheduler]'s clock. */
interface ClickOutput {
    fun schedule(atNanos: Long, sound: ClickSound)

    /** Drops the clicks scheduled ahead. Sounding ones finish. */
    fun cancelScheduled()
}

/** The kinds of vibration felt with the rhythm. */
enum class HapticKind { Beat, Accent, Note }

/** Vibrates so that each vibration is felt at the time given, in nanoseconds on the [CueScheduler]'s clock. */
interface HapticOutput {
    /** [tag] lets [cancel] drop this one vibration. */
    fun schedule(atNanos: Long, kind: HapticKind, tag: Any? = null)

    /** Drops the vibration scheduled with [tag], if it has not been felt yet. */
    fun cancel(tag: Any)

    /** Drops the vibrations scheduled ahead. */
    fun cancelScheduled()
}
