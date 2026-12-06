package kiwi.ashley.nicole.beatstudio.testing

import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.testing.contract.FileCacheContract
import kiwi.ashley.nicole.beatstudio.testing.contract.FilesContract
import kiwi.ashley.nicole.beatstudio.testing.contract.KeyValueStoreContract

// The fakes keep state the way the platforms do, so they pass the same contracts as the real adapters.
// (The audio fakes play back what a test gives them instead, so they have no contract.)

class FakeFilesContractTest : FilesContract() {
    override val files = FakeFiles()
    private var folders = 0

    override fun emptyFolder(): DocRef = files.makeFolder(files.root, "test${folders++}")
}

class FakeKeyValueStoreContractTest : KeyValueStoreContract() {
    private val stores = mutableMapOf<String, FakeKeyValueStore>()

    override fun open(name: String) = stores.getOrPut(name) { FakeKeyValueStore() }
}

class FakeFileCacheContractTest : FileCacheContract() {
    override val files = FakeFiles()
    override val cache = FakeFileCache(files)
}
