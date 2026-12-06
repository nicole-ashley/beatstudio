package kiwi.ashley.nicole.beatstudio.platform

import android.content.Context

/** [Licences] from the APK's assets/licenses (see copyLicences in build.gradle.kts). */
class AssetLicences(private val context: Context) : Licences {
    override fun read(file: String): String = context.assets.open("licenses/$file").bufferedReader().use { it.readText() }
}
