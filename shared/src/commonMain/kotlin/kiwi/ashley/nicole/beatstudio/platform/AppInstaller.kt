package kiwi.ashley.nicole.beatstudio.platform

import kiwi.ashley.nicole.beatstudio.core.update.InstallResult

/** The installed app: its name, version and the device's ABIs. */
data class AppInfo(
    /** The name shown to the user (PR builds have their own). */
    val name: String,
    val versionName: String,
    val versionCode: Long,
    /** The device's ABIs, most preferred first. */
    val abis: List<String>,
    /** The package (store or app manager) that installed the app, or null. */
    val installer: String?,
)

/** Installs an app update the app downloaded itself. Null on platforms that cannot. */
interface AppInstaller {
    /**
     * Installs the APK [name] ([size] bytes, or -1 when unknown) that [write] writes, then asks
     * the system to install it. The result arrives later at [onResult].
     */
    suspend fun install(name: String, size: Long, write: suspend (sink: (bytes: ByteArray, count: Int) -> Unit) -> Unit)

    /** Called with the outcome of each install. */
    var onResult: ((InstallResult) -> Unit)?
}
