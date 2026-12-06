package kiwi.ashley.nicole.beatstudio.platform

import android.content.Context
import android.os.Build
import kiwi.ashley.nicole.beatstudio.R
import kiwi.ashley.nicole.beatstudio.online.YouTubeSource
import kiwi.ashley.nicole.beatstudio.player.AudioOutput
import kiwi.ashley.nicole.beatstudio.player.Buzzer
import kiwi.ashley.nicole.beatstudio.storage.SafFiles
import kiwi.ashley.nicole.beatstudio.update.AppUpdater

/** The Android [PlatformServices], one per process. */
object AndroidPlatform {
    @Volatile private var services: PlatformServices? = null
    @Volatile private var updater: AppUpdater? = null

    fun get(context: Context): PlatformServices =
        services ?: synchronized(this) { services ?: create(context.applicationContext).also { services = it } }

    /** The one [AppUpdater], shared by the startup check, the About page and the install result. */
    fun updater(context: Context): AppUpdater =
        updater ?: synchronized(this) { updater ?: AppUpdater(get(context)).also { updater = it } }

    private fun create(app: Context) = PlatformServices(
        files = SafFiles(app),
        settings = { name -> SharedPrefsStore(app.getSharedPreferences(name, Context.MODE_PRIVATE)) },
        cache = CacheDirFiles(app),
        images = AndroidImages(app),
        audioDecoder = MediaCodecDecoder(app),
        audioTags = MediaTagReader(app),
        songPlayer = ExoSongPlayer.Factory(app),
        vorbis = LibVorbisEncoder,
        pcmOut = PcmOutFactory(::AudioTrackPcmOut),
        audioRoute = { onChange -> AudioOutput(app, onChange) },
        haptics = { Buzzer(app) },
        http = UrlConnectionHttp,
        app = appInfo(app),
        installer = PackageAppInstaller(app),
        video = YouTubeSource(app),
        apps = PackageApps(app),
        nanoTime = System::nanoTime,
        pickers = ActivityPickers,
        screen = ViewScreen,
        dates = AndroidDateText,
        licences = AssetLicences(app),
    )

    private fun appInfo(app: Context): AppInfo {
        val info = app.packageManager.getPackageInfo(app.packageName, 0)
        val versionCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        // The package that installed the app, or null (adb, unknown).
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                app.packageManager.getInstallSourceInfo(app.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION") app.packageManager.getInstallerPackageName(app.packageName)
            }
        }.getOrNull()
        return AppInfo(app.getString(R.string.app_name), info.versionName.orEmpty(), versionCode, Build.SUPPORTED_ABIS.toList(), installer)
    }
}
