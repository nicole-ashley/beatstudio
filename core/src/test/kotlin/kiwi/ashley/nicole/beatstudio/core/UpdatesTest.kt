package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.update.AppVersion
import kiwi.ashley.nicole.beatstudio.core.update.ReleaseChannel
import kiwi.ashley.nicole.beatstudio.core.update.Updates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UpdatesTest {
    private fun v(s: String) = AppVersion.parse(s)!!

    @Test
    fun `versions order like CI names them`() {
        val ordered = listOf("0.1.0-beta.9", "0.1.0-beta.10", "0.1.0", "0.2.0-beta.1", "0.2.0", "0.10.0", "1.0.0")
        assertEquals(ordered, ordered.reversed().map(::v).sorted().map { it.name })
        assertEquals(v("v1.2.3"), v("1.2.3"))
        assertTrue(v("0.1.0-beta.285").isPrerelease)
        assertTrue(v("0.1.0-dev").isPrerelease)
        assertFalse(v("0.1.0").isPrerelease)
        assertNull(AppVersion.parse("nightly"))
    }

    private val releasesJson = """
        [
          {"tag_name": "v0.2.0-beta.3", "draft": false, "prerelease": true, "body": "Beta built from abc.", "assets": [
            {"name": "beatstudio-0.2.0-beta.3-arm64-v8a.apk", "size": 100, "browser_download_url": "https://x/b3-arm64.apk"},
            {"name": "beatstudio-0.2.0-beta.3-universal.apk", "size": 300, "browser_download_url": "https://x/b3-universal.apk"}
          ]},
          {"tag_name": "v0.3.0", "draft": true, "prerelease": false, "assets": []},
          {"tag_name": "v0.1.0", "draft": false, "prerelease": false, "assets": [
            {"name": "beatstudio-0.1.0-x86.apk", "size": 90, "browser_download_url": "https://x/s-x86.apk"},
            {"name": "notes.txt", "size": 1, "browser_download_url": "https://x/notes.txt"}
          ]},
          {"tag_name": "latest", "draft": false, "prerelease": false, "assets": []}
        ]
    """.trimIndent()

    @Test
    fun `picks the newest release on each channel`() {
        val releases = Updates.parseReleases(releasesJson)
        assertEquals(listOf("0.2.0-beta.3", "0.1.0"), releases.map { it.version.name })
        assertEquals("0.1.0", Updates.latest(releases, ReleaseChannel.Stable)!!.version.name)
        assertEquals("0.2.0-beta.3", Updates.latest(releases, ReleaseChannel.Beta)!!.version.name)
        assertEquals(listOf("beatstudio-0.1.0-x86.apk"), releases[1].apks.map { it.name })
    }

    @Test
    fun `offers only a newer release`() {
        val beta = Updates.latest(Updates.parseReleases(releasesJson), ReleaseChannel.Beta)
        assertEquals(beta, Updates.newer("0.2.0-beta.2", beta))
        assertEquals(beta, Updates.newer("0.1.0", beta))
        assertNull(Updates.newer("0.2.0-beta.3", beta))
        assertNull(Updates.newer("0.2.0", beta))
        assertNull(Updates.newer("0.1.0", null))
    }

    @Test
    fun `picks the APK for the device ABI, else the universal one`() {
        val beta = Updates.parseReleases(releasesJson)[0]
        assertEquals("https://x/b3-arm64.apk", beta.apkFor(listOf("arm64-v8a", "armeabi-v7a"))!!.url)
        assertEquals(100L, beta.apkFor(listOf("arm64-v8a"))!!.size)
        assertEquals("https://x/b3-universal.apk", beta.apkFor(listOf("x86_64", "x86"))!!.url)
        assertNull(Updates.parseReleases(releasesJson)[1].apkFor(listOf("arm64-v8a")))
    }

    @Test
    fun `installing a beta sets Beta, installing a stable only fills an unset channel`() {
        assertEquals(ReleaseChannel.Beta, Updates.channelAfterInstall(null, "0.2.0-beta.3"))
        assertEquals(ReleaseChannel.Beta, Updates.channelAfterInstall(ReleaseChannel.Stable, "0.2.0-beta.3"))
        assertEquals(ReleaseChannel.Stable, Updates.channelAfterInstall(null, "0.2.0"))
        assertEquals(ReleaseChannel.Beta, Updates.channelAfterInstall(ReleaseChannel.Beta, "0.2.0"))
        assertEquals(ReleaseChannel.Stable, Updates.channelAfterInstall(ReleaseChannel.Stable, "0.2.0"))
    }

    @Test
    fun `preview and development builds have no channel`() {
        assertNull(Updates.channelAfterInstall(ReleaseChannel.Beta, "0.2.0-pr49.335"))
        assertNull(Updates.channelAfterInstall(null, "0.1.0-dev"))
        assertNull(Updates.channelAfterInstall(ReleaseChannel.Stable, "nonsense"))
        assertEquals(ReleaseChannel.Beta, v("0.2.0-beta.3").channel)
        assertEquals(ReleaseChannel.Stable, v("0.2.0").channel)
    }

    @Test
    fun `stores and app managers turn the startup check off`() {
        assertTrue(Updates.installedByManager("com.android.vending"))
        assertTrue(Updates.installedByManager("dev.imranr.obtainium"))
        assertFalse(Updates.installedByManager("com.google.android.packageinstaller"))
        assertFalse(Updates.installedByManager(null))
    }

    @Test
    fun `release notes become plain text`() {
        assertEquals("Beta built from abc.", Updates.parseReleases(releasesJson)[0].notes)
        assertEquals("", Updates.parseReleases(releasesJson)[1].notes)
        val md = "<!-- Release notes -->\r\n## What's Changed\r\n* **Faster** `track` by @someone in [#42](https://x/42)\r\n  - nested\r\n\r\n\r\n\r\nFull list"
        assertEquals("What's Changed\n• Faster track by @someone in #42\n  • nested\n\nFull list", Updates.plainNotes(md))
    }
}
