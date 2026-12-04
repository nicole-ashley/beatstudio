package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudio

/**
 * Beat tracking with aubio (native, see src/main/cpp): the song times of the beats it hears.
 * [kiwi.ashley.nicole.beatstudio.core.audio.TempoDetection] turns them into a tempo map.
 */
object AubioBeats {
    /** False when the native library could not be loaded. */
    val available: Boolean by lazy { runCatching { System.loadLibrary("beataubio") }.isSuccess }

    /** The beats in [audio] (the whole song, mono), in seconds; null when aubio is not available. */
    fun beats(audio: ScrubAudio): DoubleArray? {
        if (!available) return null
        return nativeBeats(audio.samples, audio.size, audio.sampleRate)
    }

    @JvmStatic
    private external fun nativeBeats(samples: ShortArray, size: Int, sampleRate: Int): DoubleArray?
}
