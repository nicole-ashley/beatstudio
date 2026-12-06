package kiwi.ashley.nicole.beatstudio.core.update

/** Where an update stands. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease, val apk: ReleaseApk) : UpdateState
    /** [progress] is 0..1, or null when the size is unknown. */
    data class Downloading(val release: AppRelease, val progress: Float?) : UpdateState
    data class Installing(val release: AppRelease) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** How the system's install of a downloaded update ended. */
enum class InstallResult { Success, Cancelled, Failed }

/** The update channel when the app starts. */
data class StartupChannel(
    val channel: ReleaseChannel,
    /** False for builds with no channel (PR previews, development builds): they never update. */
    val updatable: Boolean,
    /** True when [channel] must be stored, with the installed version code as seen. */
    val save: Boolean,
)
