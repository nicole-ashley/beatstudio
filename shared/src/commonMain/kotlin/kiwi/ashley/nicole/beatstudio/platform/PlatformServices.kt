package kiwi.ashley.nicole.beatstudio.platform

import kiwi.ashley.nicole.beatstudio.core.play.HapticOutput

/**
 * Everything the app needs from the platform, built once by the platform's app shell (MainActivity
 * on Android) and passed to the ViewModels. Features a platform cannot offer are null, and the UI
 * hides them.
 */
class PlatformServices(
    val files: Files,
    /** The settings store [name] (each part of the app keeps its own). */
    val settings: (name: String) -> KeyValueStore,
    val audioDecoder: AudioDecoder,
    val vorbis: VorbisEncoder,
    val pcmOut: PcmOutFactory,
    /** Watches the audio output; [onChange] runs on the main thread. */
    val audioRoute: (onChange: (AudioDevice) -> Unit) -> AudioRoute,
    /** Vibrations for the rhythm (silent without a vibrator). */
    val haptics: () -> HapticOutput,
    val http: Http,
    val app: AppInfo,
    val installer: AppInstaller?,
    val video: VideoSource?,
    /** The clock the audio outputs and haptics schedule on, in nanoseconds. */
    val nanoTime: () -> Long,
)
