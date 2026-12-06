package kiwi.ashley.nicole.beatstudio.platform

import android.content.Context
import android.content.Intent

/** [InstalledApps] with the package manager. */
class PackageApps(private val context: Context) : InstalledApps {
    private val pm get() = context.packageManager

    override fun find(id: String): InstalledApp? {
        if (pm.getLaunchIntentForPackage(id) == null) return null
        val label = try {
            pm.getApplicationLabel(pm.getApplicationInfo(id, 0)).toString()
        } catch (e: Exception) {
            id
        }
        return InstalledApp(id, label)
    }

    override fun launchable(): List<InstalledApp> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0)
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.id != context.packageName }
            .distinctBy { it.id }
            .sortedBy { it.label.lowercase() }
    }

    override fun launch(id: String): Boolean {
        val intent = pm.getLaunchIntentForPackage(id) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        context.startActivity(intent)
        return true
    }
}
