package kiwi.ashley.nicole.beatstudio.platform

/**
 * Everything the app needs from the platform, built once by the platform's app shell (MainActivity
 * on Android) and passed to the ViewModels, and to the screens through
 * [LocalPlatform][kiwi.ashley.nicole.beatstudio.ui.LocalPlatform]. Features a platform cannot offer
 * are null, and the UI hides them. Tests replace parts with [copy].
 */
data class PlatformServices(
    val files: Files,
    /** The settings store [name] (each part of the app keeps its own). */
    val settings: (name: String) -> KeyValueStore,
    /** Files the app keeps for itself (see [FileCache]). */
    val cache: FileCache,
    val images: Images,
    val audioDecoder: AudioDecoder,
    val audioTags: AudioTagReader,
    val songPlayer: SongPlayerFactory,
    val vorbis: VorbisEncoder,
    val pcmOut: PcmOutFactory,
    /** Watches the audio output; [onChange] runs on the main thread. */
    val audioRoute: (onChange: (AudioDevice) -> Unit) -> AudioRoute,
    val haptics: () -> Haptics,
    val http: Http,
    val app: AppInfo,
    val installer: AppInstaller?,
    val video: VideoSource?,
    /** Starts the game after an export. */
    val apps: InstalledApps?,
    /** The clock the audio outputs and haptics schedule on, in nanoseconds. */
    val nanoTime: () -> Long,
    val pickers: Pickers,
    val screen: Screen,
    val dates: DateText,
    val licences: Licences,
)
