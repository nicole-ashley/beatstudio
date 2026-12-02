package kiwi.ashley.nicole.beatstudio.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * The audio output in use (the phone's speaker, wired or Bluetooth headphones...), for settings
 * kept per device such as the audio delay. [onChange] runs on the main thread when it changes.
 */
class AudioOutput(context: Context, private val onChange: (Device) -> Unit) {
    /** [key] identifies the device in settings; [name] is shown. */
    data class Device(val key: String, val name: String, val bluetooth: Boolean)

    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    var current: Device = find()
        private set

    private val handler = Handler(Looper.getMainLooper())

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = devicesChanged()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = devicesChanged()
    }

    init {
        audio.registerAudioDeviceCallback(callback, handler)
    }

    /** Media can switch to a new device a moment after it connects: look again shortly after. */
    private fun devicesChanged() {
        refresh()
        handler.removeCallbacksAndMessages(this)
        handler.postAtTime(::refresh, this, android.os.SystemClock.uptimeMillis() + SETTLE_MS)
    }

    /** Looks at the output again (devices can switch without being added or removed). */
    fun refresh() {
        val device = find()
        if (device != current) {
            current = device
            onChange(device)
        }
    }

    fun release() {
        handler.removeCallbacksAndMessages(this)
        audio.unregisterAudioDeviceCallback(callback)
    }

    private fun find(): Device {
        val routed = if (Build.VERSION.SDK_INT >= 33) {
            val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            audio.getAudioDevicesForAttributes(media).firstOrNull()?.let { routed ->
                audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == routed.type && it.address == routed.address }
            }
        } else {
            null
        }
        // Before Android 13 (or when the routing is unknown), the output Android prefers for media.
        val info = routed ?: audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).minByOrNull { PRIORITY.indexOf(it.type).let { i -> if (i < 0) Int.MAX_VALUE else i } }
        return info?.let(::describe) ?: SPEAKER
    }

    private fun describe(info: AudioDeviceInfo): Device {
        val name = info.productName?.toString()?.takeIf { it.isNotBlank() }
        return when (info.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> SPEAKER
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> Device("wired", "Wired headphones", bluetooth = false)
            else -> Device("${info.type}:${name.orEmpty()}", name ?: "Audio device", bluetooth = info.type in BLUETOOTH)
        }
    }

    private companion object {
        const val SETTLE_MS = 1000L
        val SPEAKER = Device("speaker", "Phone speaker", bluetooth = false)

        val BLUETOOTH: Set<Int> = buildSet {
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
            if (Build.VERSION.SDK_INT >= 28) add(AudioDeviceInfo.TYPE_HEARING_AID)
            if (Build.VERSION.SDK_INT >= 31) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
            if (Build.VERSION.SDK_INT >= 33) add(AudioDeviceInfo.TYPE_BLE_BROADCAST)
        }

        /** Media goes to the first of these that is connected. */
        val PRIORITY: List<Int> = buildList {
            if (Build.VERSION.SDK_INT >= 31) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            if (Build.VERSION.SDK_INT >= 28) add(AudioDeviceInfo.TYPE_HEARING_AID)
            add(AudioDeviceInfo.TYPE_USB_HEADSET)
            add(AudioDeviceInfo.TYPE_USB_DEVICE)
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        }
    }
}
