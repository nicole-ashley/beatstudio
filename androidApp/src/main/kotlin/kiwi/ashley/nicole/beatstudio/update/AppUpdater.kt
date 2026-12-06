package kiwi.ashley.nicole.beatstudio.update

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kiwi.ashley.nicole.beatstudio.core.update.AppRelease
import kiwi.ashley.nicole.beatstudio.core.update.ReleaseChannel
import kiwi.ashley.nicole.beatstudio.core.update.UpdateState
import kiwi.ashley.nicole.beatstudio.core.update.Updates
import kiwi.ashley.nicole.beatstudio.platform.AndroidPlatform
import kiwi.ashley.nicole.beatstudio.platform.AppInstaller
import kiwi.ashley.nicole.beatstudio.platform.HttpException
import kiwi.ashley.nicole.beatstudio.platform.PlatformServices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Checks GitHub Releases for a newer version on the chosen channel, then downloads the APK for
 * this device and installs it with the platform's [AppInstaller]. One per process ([get]), shared
 * by the startup check and the About page.
 */
class AppUpdater private constructor(private val platform: PlatformServices) {
    private val prefs = platform.settings("updates")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var startupChecked = false

    val installedVersion: String = platform.app.versionName
    /** False for builds with no channel (PR previews, development builds), and where the app cannot update itself. */
    val updatable: Boolean
    var channel by mutableStateOf(ReleaseChannel.Stable); private set
    var state by mutableStateOf<UpdateState>(UpdateState.Idle); private set
    /** A release found by the startup check, until the startup notice is dismissed. */
    var notice by mutableStateOf<AppRelease?>(null); private set

    init {
        val versionCode = platform.app.versionCode
        val stored = prefs.getString(PREF_CHANNEL)?.let { name -> ReleaseChannel.entries.firstOrNull { it.name == name } }
        val startup = Updates.startupChannel(stored, prefs.getLong(PREF_SEEN_VERSION_CODE, -1), installedVersion, versionCode)
        updatable = startup.updatable && platform.installer != null
        channel = startup.channel
        if (startup.save) {
            prefs.edit {
                putString(PREF_CHANNEL, channel.name)
                putLong(PREF_SEEN_VERSION_CODE, versionCode)
            }
        }
        platform.installer?.onResult = { result ->
            scope.launch { state = Updates.afterInstall(state, result, platform.app.abis) }
        }
    }

    /**
     * Checks once per process at startup. A newer version shows the startup dialog, unless a store
     * or app manager keeps the app up to date; the About page shows it either way.
     */
    fun checkAtStartup() {
        if (startupChecked || !updatable) return
        startupChecked = true
        check(notify = !Updates.installedByManager(platform.app.installer))
    }

    fun changeChannel(to: ReleaseChannel) {
        if (to == channel) return
        channel = to
        prefs.edit { putString(PREF_CHANNEL, to.name) }
        if (state !is UpdateState.Downloading && state !is UpdateState.Installing) check()
    }

    fun dismissNotice() { notice = null }

    fun check(notify: Boolean = false) {
        job?.cancel()
        state = UpdateState.Checking
        job = scope.launch {
            state = try {
                val channel = channel
                withContext(Dispatchers.IO) {
                    Updates.check(fetchReleases(), channel, installedVersion, platform.app.abis)
                }.also {
                    if (notify && it is UpdateState.Available) notice = it.release
                }
            } catch (e: CancellationException) {
                throw e // a newer check replaced this one
            } catch (_: Exception) {
                // Shown on the About page only.
                UpdateState.Failed("Could not check for updates")
            }
        }
    }

    private fun fetchReleases(): String {
        val response = platform.http.get(Updates.RELEASES_URL, mapOf("Accept" to "application/vnd.github+json"))
        if (!response.isSuccess) throw HttpException("GitHub answered HTTP ${response.code}", response.code)
        return response.body.decodeToString()
    }

    /** Downloads the available update straight into the installer, then asks the system to install it. */
    fun install() {
        val available = state as? UpdateState.Available ?: return
        val installer = platform.installer ?: return
        notice = null
        job?.cancel()
        state = UpdateState.Downloading(available.release, 0f)
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    installer.install(available.apk.name, available.apk.size.takeIf { it > 0 } ?: -1) { sink ->
                        var total: Long? = null
                        var done = 0L
                        var shown = -1
                        platform.http.download(
                            available.apk.url,
                            onStart = { length -> total = length ?: available.apk.size.takeIf { it > 0 } },
                            onData = { bytes, count ->
                                sink(bytes, count)
                                done += count
                                val t = total
                                val percent = if (t != null) (done * 100 / t).toInt() else -1
                                if (percent != shown) {
                                    shown = percent
                                    val progress = t?.let { done.toFloat() / it }
                                    scope.launch { state = UpdateState.Downloading(available.release, progress) }
                                }
                            },
                        )
                    }
                }
                state = UpdateState.Installing(available.release)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = UpdateState.Failed("Download failed")
            }
        }
    }

    companion object {
        private const val PREF_CHANNEL = "channel"
        private const val PREF_SEEN_VERSION_CODE = "seenVersionCode"

        @Volatile private var instance: AppUpdater? = null

        fun get(context: Context): AppUpdater =
            instance ?: synchronized(this) { instance ?: AppUpdater(AndroidPlatform.get(context)).also { instance = it } }
    }
}
