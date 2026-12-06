package kiwi.ashley.nicole.beatstudio.platform

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kiwi.ashley.nicole.beatstudio.storage.SafFiles
import kiwi.ashley.nicole.beatstudio.testing.contract.FileCacheContract
import kiwi.ashley.nicole.beatstudio.testing.contract.FilesContract
import kiwi.ashley.nicole.beatstudio.testing.contract.KeyValueStoreContract
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

// The Android adapters that need no device, on Robolectric. The audio adapters and haptics are tested
// on a device or emulator (src/androidTest).

private val app: Application get() = ApplicationProvider.getApplicationContext()

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SafFilesContractTest : FilesContract() {
    override val files = SafFiles(app)
    private val tree by lazy { TestDocumentsProvider.install(app, "tree") }
    private var folders = 0

    override fun emptyFolder(): DocRef = files.makeFolder(tree.toDocRef(), "test${folders++}")
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SharedPrefsStoreContractTest : KeyValueStoreContract() {
    override fun open(name: String) = SharedPrefsStore(app.getSharedPreferences("contract-$name", Context.MODE_PRIVATE))
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CacheDirFilesContractTest : FileCacheContract() {
    override val cache = CacheDirFiles(app)
    override val files = SafFiles(app)

    override fun tick() = Thread.sleep(20)
}
