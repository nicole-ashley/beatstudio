package kiwi.ashley.nicole.beatstudio.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kiwi.ashley.nicole.beatstudio.platform.AndroidPlatform
import kiwi.ashley.nicole.beatstudio.platform.PackageAppInstaller

/** Receives the update's install session status: shows the system's confirmation, or reports the result. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
            return
        }
        // The updater listens to the installer; make sure it exists after a process restart.
        AndroidPlatform.updater(context)
        (AndroidPlatform.get(context).installer as? PackageAppInstaller)?.deliver(status)
    }
}
