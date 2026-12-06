package kiwi.ashley.nicole.beatstudio.core.bundle

/**
 * Gives an existing bundle a new CAB name. Unity will not load two bundles with the same CAB name
 * at once, so a bundle copied from another song (artwork, for instance) must be renamed.
 *
 * The 32 hex digits of the old name are replaced everywhere: in the bundle directory and inside the
 * serialized file (a texture refers to its `.resS` file by that name). The result is written
 * uncompressed with [UnityBundle.write].
 */
object BundleRename {
    private val CAB = Regex("^CAB-([0-9a-f]{32})")

    fun cabName(bundleBytes: ByteArray): String {
        val first = UnityBundle.read(bundleBytes).entries.firstOrNull() ?: throw BundleFormatException("Empty bundle")
        return CAB.find(first.name)?.value ?: throw BundleFormatException("Unexpected bundle file name '${first.name}'")
    }

    fun rename(bundleBytes: ByteArray, newCabName: String): ByteArray =
        withEntries(UnityBundle.read(bundleBytes), newCabName) { _, data -> data }

    /**
     * Renames the bundle and lets [transform] replace entry data (given the entry's new name).
     */
    fun withEntries(bundle: UnityBundle, newCabName: String, transform: (String, ByteArray) -> ByteArray): ByteArray {
        val first = bundle.entries.firstOrNull() ?: throw BundleFormatException("Empty bundle")
        val oldHex = CAB.find(first.name)?.groupValues?.get(1)
            ?: throw BundleFormatException("Unexpected bundle file name '${first.name}'")
        val newHex = CAB.find(newCabName)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Bad CAB name '$newCabName'")
        val entries = bundle.entries.map { e ->
            val name = e.name.replace(oldHex, newHex)
            BundleEntry(name, e.flags, transform(name, replaceAll(e.data, oldHex.encodeToByteArray(), newHex.encodeToByteArray())))
        }
        return UnityBundle.write(entries, bundle.unityRevision)
    }

    private fun replaceAll(data: ByteArray, old: ByteArray, new: ByteArray): ByteArray {
        require(old.size == new.size)
        val out = data.copyOf()
        var i = 0
        outer@ while (i <= out.size - old.size) {
            for (j in old.indices) if (out[i + j] != old[j]) { i++; continue@outer }
            new.copyInto(out, i)
            i += old.size
        }
        return out
    }
}
