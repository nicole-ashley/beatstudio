package kiwi.ashley.nicole.beatstudio.platform

/** An audio output (the phone's speaker, wired or Bluetooth headphones...). [key] identifies it in settings; [name] is shown. */
data class AudioDevice(val key: String, val name: String, val bluetooth: Boolean)

/** The audio output in use, for settings kept per device such as the audio delay. */
interface AudioRoute {
    val current: AudioDevice

    /** Looks at the output again (devices can switch without being added or removed). */
    fun refresh()

    fun release()
}
