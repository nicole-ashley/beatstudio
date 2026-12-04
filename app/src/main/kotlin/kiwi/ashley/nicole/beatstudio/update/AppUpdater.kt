package kiwi.ashley.nicole.beatstudio.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kiwi.ashley.nicole.beatstudio.core.update.AppRelease
import kiwi.ashley.nicole.beatstudio.core.update.ReleaseApk
import kiwi.ashley.nicole.beatstudio.core.update.ReleaseChannel
import kiwi.ashley.nicole.beatstudio.core.update.Updates
import kiwi.ashley.nicole.beatstudio.online.HttpDownloader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

/**
 * Checks GitHub Releases for a newer version on the chosen channel, then downloads the APK for
 * this device and installs it with [PackageInstaller]. One per process ([get]), shared by the
 * startup check and the About page.
 */
class AppUpdater private constructor(private val app: Context) {
    private val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var startupChecked = false

    val installedVersion: String
    /** False for builds with no channel (PR previews, development builds): they never update. */
    val updatable: Boolean
    var channel by mutableStateOf(ReleaseChannel.Stable); private set
    var state by mutableStateOf<UpdateState>(UpdateState.Idle); private set
    /** A release found by the startup check, until the startup notice is dismissed. */
    var notice by mutableStateOf<AppRelease?>(null); private set

    init {
        val info = app.packageManager.getPackageInfo(app.packageName, 0)
        installedVersion = info.versionName.orEmpty()
        val versionCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        val stored = prefs.getString(PREF_CHANNEL, null)?.let { name -> ReleaseChannel.entries.firstOrNull { it.name == name } }
        val inferred = Updates.channelAfterInstall(stored, installedVersion)
        updatable = inferred != null
        // First start after an install or update: the installed build may set the channel.
        channel = if (inferred != null && prefs.getLong(PREF_SEEN_VERSION_CODE, -1) != versionCode) {
            inferred.also { prefs.edit().putString(PREF_CHANNEL, it.name).putLong(PREF_SEEN_VERSION_CODE, versionCode).apply() }
        } else {
            stored ?: ReleaseChannel.Stable
        }
    }

    /** The package that installed the app, or null (adb, unknown). */
    private fun installer(): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            app.packageManager.getInstallSourceInfo(app.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION") app.packageManager.getInstallerPackageName(app.packageName)
        }
    }.getOrNull()

    /** Checks once per process at startup, unless a store or app manager keeps the app up to date. */
    fun checkAtStartup() {
        if (startupChecked || !updatable) return
        startupChecked = true
        if (Updates.installedByManager(installer())) return
        check(fromStartup = true)
    }

    fun changeChannel(to: ReleaseChannel) {
        if (to == channel) return
        channel = to
        prefs.edit().putString(PREF_CHANNEL, to.name).apply()
        if (state !is UpdateState.Downloading && state !is UpdateState.Installing) check()
    }

    fun dismissNotice() { notice = null }

    /** Checks when nothing has checked yet (the startup check was skipped), so the About page always has a status. */
    fun checkIfIdle() {
        if (state == UpdateState.Idle) check()
    }

    fun check(fromStartup: Boolean = false) {
        job?.cancel()
        state = UpdateState.Checking
        job = scope.launch {
            state = try {
                val releases = withContext(Dispatchers.IO) { Updates.parseReleases(fetchReleases()) }
                val latest = Updates.latest(releases, channel)
                val release = Updates.newer(installedVersion, latest)
                val apk = release?.apkFor(Build.SUPPORTED_ABIS.toList())
                if (release == null || apk == null) {
                    UpdateState.UpToDate
                } else {
                    if (fromStartup) notice = release
                    UpdateState.Available(release, apk)
                }
            } catch (e: CancellationException) {
                throw e // a newer check replaced this one
            } catch (_: Exception) {
                // Shown on the About page; the startup check never shows a dialog for it.
                UpdateState.Failed("Could not check for updates")
            }
        }
    }

    private fun fetchReleases(): String {
        val connection = HttpDownloader.open(Updates.RELEASES_URL)
        try {
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("GitHub answered HTTP $code")
            return connection.inputStream.use { HttpDownloader.readCapped(it, HttpDownloader.MAX_PAGE_BYTES).decodeToString() }
        } finally {
            connection.disconnect()
        }
    }

    /** Downloads the available update straight into an install session, then asks the system to install it. */
    fun install() {
        val available = state as? UpdateState.Available ?: return
        notice = null
        job?.cancel()
        state = UpdateState.Downloading(available.release, 0f)
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) { download(available) }
                state = UpdateState.Installing(available.release)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = UpdateState.Failed("Download failed")
            }
        }
    }

    private suspend fun download(available: UpdateState.Available) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 31) {
            // An update of an app we installed ourselves goes ahead without asking again.
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        var committed = false
        try {
            installer.openSession(sessionId).use { session ->
                val connection = HttpDownloader.open(available.apk.url)
                try {
                    val code = connection.responseCode
                    if (code !in 200..299) throw IOException("Download failed: HTTP $code")
                    val total = connection.contentLengthLong.takeIf { it > 0 } ?: available.apk.size.takeIf { it > 0 }
                    session.openWrite(available.apk.name, 0, total ?: -1).use { out ->
                        connection.inputStream.use { input ->
                            val buffer = ByteArray(64 * 1024)
                            var done = 0L
                            var shown = -1
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                done += n
                                val percent = if (total != null) (done * 100 / total).toInt() else -1
                                if (percent != shown) {
                                    shown = percent
                                    withContext(Dispatchers.Main) {
                                        state = UpdateState.Downloading(available.release, total?.let { done.toFloat() / it })
                                    }
                                }
                            }
                        }
                        session.fsync(out)
                    }
                } finally {
                    connection.disconnect()
                }
                val intent = Intent(app, InstallReceiver::class.java)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(app, sessionId, intent, flags).intentSender)
                committed = true
            }
        } finally {
            if (!committed) runCatching { installer.abandonSession(sessionId) }
        }
    }

    /** The install session's result, from [InstallReceiver]. */
    internal fun onInstallResult(status: Int) {
        val release = (state as? UpdateState.Installing)?.release
        state = when {
            status == PackageInstaller.STATUS_SUCCESS -> UpdateState.UpToDate
            status == PackageInstaller.STATUS_FAILURE_ABORTED && release != null -> {
                // Cancelled: offer it again.
                release.apkFor(Build.SUPPORTED_ABIS.toList())?.let { UpdateState.Available(release, it) } ?: UpdateState.Idle
            }
            else -> UpdateState.Failed("Install failed")
        }
    }

    companion object {
        private const val PREF_CHANNEL = "channel"
        private const val PREF_SEEN_VERSION_CODE = "seenVersionCode"

        // Holds the application context only, which lives as long as the process.
        @SuppressLint("StaticFieldLeak")
        @Volatile private var instance: AppUpdater? = null

        fun get(context: Context): AppUpdater =
            instance ?: synchronized(this) { instance ?: AppUpdater(context.applicationContext).also { instance = it } }
    }
}
