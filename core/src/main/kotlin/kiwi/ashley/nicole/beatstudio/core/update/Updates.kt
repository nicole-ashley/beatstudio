package kiwi.ashley.nicole.beatstudio.core.update

import kiwi.ashley.nicole.beatstudio.core.project.Json

/** Which releases the app updates to: stable releases only, or betas too. */
enum class ReleaseChannel { Stable, Beta }

/**
 * A version name as CI writes it: `X.Y.Z` with an optional `-suffix` (`beta.N`, `prN.M`, `dev`),
 * ordered like semantic versions: a suffix comes before the plain version, and dot-separated
 * suffix parts compare as numbers when both are numbers.
 */
class AppVersion private constructor(
    val name: String,
    private val core: List<Int>,
    private val pre: List<String>,
) : Comparable<AppVersion> {
    /** A beta, PR or development build. */
    val isPrerelease: Boolean get() = pre.isNotEmpty()

    /** The release channel this build was published on: none for PR (preview) and development builds. */
    val channel: ReleaseChannel?
        get() = when {
            pre.isEmpty() -> ReleaseChannel.Stable
            pre[0] == "beta" -> ReleaseChannel.Beta
            else -> null
        }

    override fun compareTo(other: AppVersion): Int {
        for (i in 0 until 3) {
            val c = core[i].compareTo(other.core[i])
            if (c != 0) return c
        }
        if (pre.isEmpty() || other.pre.isEmpty()) return other.pre.size.compareTo(pre.size).coerceIn(-1, 1)
        for (i in 0 until minOf(pre.size, other.pre.size)) {
            val c = comparePart(pre[i], other.pre[i])
            if (c != 0) return c
        }
        return pre.size.compareTo(other.pre.size)
    }

    override fun equals(other: Any?) = other is AppVersion && compareTo(other) == 0
    override fun hashCode() = core.hashCode() * 31 + pre.hashCode()
    override fun toString() = name

    companion object {
        private val pattern = Regex("""v?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?""")

        /** [text] as a version (a leading `v`, as in a tag, is dropped), or null when it is not one. */
        fun parse(text: String): AppVersion? {
            val m = pattern.matchEntire(text.trim()) ?: return null
            val (major, minor, patch, suffix) = m.destructured
            val core = listOf(major, minor, patch).map { it.toIntOrNull() ?: return null }
            val pre = if (suffix.isEmpty()) emptyList() else suffix.split('.')
            return AppVersion(text.trim().removePrefix("v"), core, pre)
        }

        private fun comparePart(a: String, b: String): Int {
            val x = a.toLongOrNull()
            val y = b.toLongOrNull()
            return when {
                x != null && y != null -> x.compareTo(y)
                x != null -> -1
                y != null -> 1
                else -> a.compareTo(b)
            }
        }
    }
}

/** An APK attached to a release. */
data class ReleaseApk(val name: String, val url: String, val size: Long)

/** A published GitHub release of the app. [notes] is plain text, empty when it has none. */
data class AppRelease(val version: AppVersion, val prerelease: Boolean, val apks: List<ReleaseApk>, val notes: String = "") {
    /**
     * The APK for the first of [abis] (the device's ABIs, most preferred first) that has one,
     * else the universal APK. CI names them `beatstudio-<version>-<abi>.apk`.
     */
    fun apkFor(abis: List<String>): ReleaseApk? =
        abis.firstNotNullOfOrNull { abi -> apks.firstOrNull { it.name.endsWith("-$abi.apk") } }
            ?: apks.firstOrNull { it.name.endsWith("-universal.apk") }
}

object Updates {
    /** The GitHub API address of the app's releases, newest first. */
    const val RELEASES_URL = "https://api.github.com/repos/nicole-ashley/beatstudio/releases?per_page=30"

    /** The published releases in a GitHub releases API answer. Drafts and tags that are not versions are left out. */
    fun parseReleases(json: String): List<AppRelease> {
        val list = Json.parse(json) as? List<*> ?: throw IllegalArgumentException("Not a list of releases")
        return list.mapNotNull { item ->
            val r = item as? Map<*, *> ?: return@mapNotNull null
            if (r["draft"] == true) return@mapNotNull null
            val version = (r["tag_name"] as? String)?.let(AppVersion::parse) ?: return@mapNotNull null
            val apks = (r["assets"] as? List<*>).orEmpty().mapNotNull { a ->
                val asset = a as? Map<*, *> ?: return@mapNotNull null
                val name = asset["name"] as? String ?: return@mapNotNull null
                val url = asset["browser_download_url"] as? String ?: return@mapNotNull null
                if (!name.endsWith(".apk")) return@mapNotNull null
                ReleaseApk(name, url, (asset["size"] as? Double)?.toLong() ?: -1L)
            }
            AppRelease(version, prerelease = r["prerelease"] == true || version.isPrerelease, apks, plainNotes(r["body"] as? String))
        }
    }

    /**
     * Release notes (GitHub Markdown) as plain text: no heading marks, emphasis or HTML comments,
     * list items as bullets, links as their text.
     */
    fun plainNotes(markdown: String?): String {
        if (markdown.isNullOrBlank()) return ""
        return markdown
            .replace("\r\n", "\n")
            .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
            .lines()
            .joinToString("\n") { line ->
                line.trimEnd()
                    .replace(Regex("^#{1,6}\\s+"), "")
                    .replace(Regex("^(\\s*)[*+-]\\s+"), "$1• ")
                    .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
                    .replace(Regex("(\\*\\*|__)(.+?)\\1"), "$2")
                    .replace("`", "")
            }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    /** The newest release on [channel]: Stable sees only stable releases, Beta sees all of them. */
    fun latest(releases: List<AppRelease>, channel: ReleaseChannel): AppRelease? =
        releases.filter { channel == ReleaseChannel.Beta || !it.prerelease }.maxByOrNull { it.version }

    /** [latest] when it is newer than the installed version [installed]. */
    fun newer(installed: String, latest: AppRelease?): AppRelease? {
        if (latest == null) return null
        val current = AppVersion.parse(installed) ?: return latest
        return latest.takeIf { it.version > current }
    }

    /**
     * The channel after the app was installed or updated to [installed]: a beta always sets Beta;
     * a stable release keeps the chosen channel, and sets Stable only when none was chosen yet.
     * Null for a build with no channel (PR and development builds), which never updates.
     */
    fun channelAfterInstall(stored: ReleaseChannel?, installed: String): ReleaseChannel? =
        when (AppVersion.parse(installed)?.channel) {
            ReleaseChannel.Beta -> ReleaseChannel.Beta
            ReleaseChannel.Stable -> stored ?: ReleaseChannel.Stable
            null -> null
        }

    /**
     * Stores and app managers that keep their apps up to date. When one of them installed the app,
     * it does not check for updates by itself.
     */
    val managingInstallers = setOf(
        "com.android.vending", // Google Play
        "com.sec.android.app.samsungapps", // Galaxy Store
        "com.amazon.venezia", // Amazon Appstore
        "com.huawei.appmarket", // AppGallery
        "com.xiaomi.market", "com.xiaomi.mipicks", // Xiaomi GetApps
        "com.heytap.market", "com.oppo.market", // OPPO / OnePlus
        "com.bbk.appstore", // vivo
        "org.fdroid.fdroid", "org.fdroid.basic", // F-Droid
        "com.looker.droidify", // Droid-ify
        "com.machiav3lli.fdroid", // Neo Store
        "app.accrescent.client", // Accrescent
        "com.aurora.store", // Aurora Store
        "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid", // Obtainium
        "com.apkpure.aegon", // APKPure
        "com.uptodown", // Uptodown
    )

    /** The app was installed by a store or app manager that keeps it up to date. */
    fun installedByManager(installer: String?): Boolean = installer != null && installer in managingInstallers
}
