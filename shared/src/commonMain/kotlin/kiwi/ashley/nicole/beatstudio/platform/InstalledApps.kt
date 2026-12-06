package kiwi.ashley.nicole.beatstudio.platform

/** An app on the device that can be started. */
data class InstalledApp(val id: String, val label: String)

/** The apps on the device, to start the game after an export. Null on platforms that cannot list or start other apps. */
interface InstalledApps {
    /** The app [id] if it is installed and can be started. */
    fun find(id: String): InstalledApp?

    /** The apps that can be started, by label, without this one. */
    fun launchable(): List<InstalledApp>

    /** Starts [id]; false when it cannot be started. */
    fun launch(id: String): Boolean
}
