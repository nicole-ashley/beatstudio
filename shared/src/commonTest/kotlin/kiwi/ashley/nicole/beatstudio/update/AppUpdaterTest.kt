package kiwi.ashley.nicole.beatstudio.update

import kiwi.ashley.nicole.beatstudio.core.update.InstallResult
import kiwi.ashley.nicole.beatstudio.core.update.ReleaseChannel
import kiwi.ashley.nicole.beatstudio.core.update.UpdateState
import kiwi.ashley.nicole.beatstudio.core.update.Updates
import kiwi.ashley.nicole.beatstudio.platform.AppInfo
import kiwi.ashley.nicole.beatstudio.platform.HttpResponse
import kiwi.ashley.nicole.beatstudio.testing.FakeAppInstaller
import kiwi.ashley.nicole.beatstudio.testing.FakePlatform
import kiwi.ashley.nicole.beatstudio.testing.viewModelTest
import kiwi.ashley.nicole.beatstudio.testing.waitUntil
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdaterTest {
    private val apk = ByteArray(1000) { it.toByte() }

    private fun platform(installer: String? = null, withInstaller: Boolean = true, apkSize: Int = apk.size) =
        FakePlatform(
            app = AppInfo("Beatstudio", "0.1.0", 1, listOf("arm64-v8a"), installer = installer),
            installer = if (withInstaller) FakeAppInstaller() else null,
        ).apply {
            http.page(
                Updates.RELEASES_URL,
                """
                [
                  {"tag_name": "v0.3.0-beta.1", "draft": false, "prerelease": true, "body": "", "assets": [
                    {"name": "beatstudio-0.3.0-beta.1-arm64-v8a.apk", "size": $apkSize, "browser_download_url": "https://x/beta.apk"}
                  ]},
                  {"tag_name": "v0.2.0", "draft": false, "prerelease": false, "body": "", "assets": [
                    {"name": "beatstudio-0.2.0-arm64-v8a.apk", "size": $apkSize, "browser_download_url": "https://x/stable.apk"}
                  ]}
                ]
                """.trimIndent(),
            )
            http.pages["https://x/stable.apk"] = HttpResponse(200, apk)
        }

    private suspend fun AppUpdater.settle() = waitUntil { state !is UpdateState.Checking }

    @Test
    fun startupCheckShowsANoticeForANewerRelease() = viewModelTest {
        val fake = platform()
        val updater = AppUpdater(fake.services)
        assertTrue(updater.updatable)
        updater.checkAtStartup()
        updater.settle()
        val available = assertIs<UpdateState.Available>(updater.state)
        assertEquals("0.2.0", available.release.version.name)
        assertEquals(available.release, updater.notice)
        updater.dismissNotice()
        assertNull(updater.notice)
        // Once per process.
        updater.checkAtStartup()
        assertEquals(1, fake.http.requests.size)
    }

    @Test
    fun startupCheckGivesNoNoticeWhenAStoreUpdatesTheApp() = viewModelTest {
        val updater = AppUpdater(platform(installer = "com.android.vending").services)
        updater.checkAtStartup()
        updater.settle()
        assertIs<UpdateState.Available>(updater.state)
        assertNull(updater.notice)
    }

    @Test
    fun withoutAnInstallerTheAppDoesNotUpdate() = viewModelTest {
        val fake = platform(withInstaller = false)
        val updater = AppUpdater(fake.services)
        assertFalse(updater.updatable)
        updater.checkAtStartup()
        assertEquals(UpdateState.Idle, updater.state)
        assertTrue(fake.http.requests.isEmpty())
    }

    @Test
    fun aFailedCheckIsReported() = viewModelTest {
        val fake = platform()
        fake.http.page(Updates.RELEASES_URL, "", code = 503)
        val updater = AppUpdater(fake.services)
        updater.check()
        updater.settle()
        assertIs<UpdateState.Failed>(updater.state)
    }

    @Test
    fun changingTheChannelStoresItAndChecksAgain() = viewModelTest {
        val fake = platform()
        val updater = AppUpdater(fake.services)
        updater.changeChannel(ReleaseChannel.Stable)
        assertTrue(fake.http.requests.isEmpty())
        updater.changeChannel(ReleaseChannel.Beta)
        assertEquals(ReleaseChannel.Beta, updater.channel)
        assertEquals("Beta", fake.stores.getValue("updates").getString("channel"))
        updater.settle()
        assertEquals("0.3.0-beta.1", assertIs<UpdateState.Available>(updater.state).release.version.name)
        // A new updater starts on the stored channel.
        assertEquals(ReleaseChannel.Beta, AppUpdater(fake.services).channel)
    }

    @Test
    fun installDownloadsTheApkIntoTheInstaller() = viewModelTest {
        val fake = platform()
        val updater = AppUpdater(fake.services)
        updater.check(notify = true)
        updater.settle()
        val release = assertIs<UpdateState.Available>(updater.state).release
        updater.install()
        assertNull(updater.notice)
        waitUntil { updater.state is UpdateState.Installing }
        assertEquals(UpdateState.Installing(release), updater.state)
        assertContentEquals(apk, fake.installer!!.installed.getValue("beatstudio-0.2.0-arm64-v8a.apk"))
        fake.installer!!.finish(InstallResult.Success)
        assertEquals(UpdateState.UpToDate, updater.state)
    }

    @Test
    fun aChannelChangeDuringADownloadWaits() = viewModelTest {
        val fake = platform()
        val updater = AppUpdater(fake.services)
        updater.check()
        updater.settle()
        updater.install()
        assertIs<UpdateState.Downloading>(updater.state)
        updater.changeChannel(ReleaseChannel.Beta)
        assertEquals(1, fake.http.requests.count { it.first == Updates.RELEASES_URL })
    }

    @Test
    fun downloadProgressIsUnknownWithoutAnyLength() = viewModelTest {
        val fake = platform(apkSize = 0)
        fake.http.sendsLength = false
        val updater = AppUpdater(fake.services)
        val seen = mutableListOf<Float?>()
        updater.check()
        updater.settle()
        updater.install()
        waitUntil {
            (updater.state as? UpdateState.Downloading)?.let { seen += it.progress }
            updater.state is UpdateState.Installing
        }
        assertTrue(seen.all { it == null || it == 0f }, "progress $seen")
    }

    @Test
    fun aFailedDownloadIsReported() = viewModelTest {
        val fake = platform()
        fake.http.pages.remove("https://x/stable.apk")
        val updater = AppUpdater(fake.services)
        updater.check()
        updater.settle()
        updater.install()
        waitUntil { updater.state is UpdateState.Failed }
        assertEquals(UpdateState.Failed("Download failed"), updater.state)
    }

    @Test
    fun installNeedsAnAvailableUpdate() = viewModelTest {
        val fake = platform()
        val updater = AppUpdater(fake.services)
        updater.install()
        assertEquals(UpdateState.Idle, updater.state)
        assertTrue(fake.installer!!.installed.isEmpty())
    }
}
