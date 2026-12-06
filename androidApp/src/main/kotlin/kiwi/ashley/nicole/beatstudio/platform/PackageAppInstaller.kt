package kiwi.ashley.nicole.beatstudio.platform

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kiwi.ashley.nicole.beatstudio.core.update.InstallResult
import kiwi.ashley.nicole.beatstudio.update.InstallReceiver

/**
 * [AppInstaller] with Android's [PackageInstaller]: the APK is written straight into an install
 * session, then the system installs it. [InstallReceiver] passes the result to [deliver].
 */
class PackageAppInstaller(private val app: Context) : AppInstaller {
    override var onResult: ((InstallResult) -> Unit)? = null

    override suspend fun install(name: String, size: Long, write: suspend (sink: (bytes: ByteArray, count: Int) -> Unit) -> Unit) {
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
                session.openWrite(name, 0, size).use { out ->
                    write { bytes, count -> out.write(bytes, 0, count) }
                    session.fsync(out)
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

    /** The install session's [status] (a PackageInstaller status), from [InstallReceiver]. */
    fun deliver(status: Int) {
        val result = when (status) {
            PackageInstaller.STATUS_SUCCESS -> InstallResult.Success
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallResult.Cancelled
            else -> InstallResult.Failed
        }
        onResult?.invoke(result)
    }
}
