package kiwi.ashley.nicole.beatstudio.testing

import androidx.compose.ui.graphics.ImageBitmap
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.FileCache
import kiwi.ashley.nicole.beatstudio.platform.Files
import kiwi.ashley.nicole.beatstudio.platform.Images
import kiwi.ashley.nicole.beatstudio.platform.InstalledApp
import kiwi.ashley.nicole.beatstudio.platform.InstalledApps
import kiwi.ashley.nicole.beatstudio.platform.Pixels

/** [Images] with the pictures given for each file; a title card is one solid colour. */
class FakeImages : Images {
    val pictures = mutableMapOf<DocRef, Pixels>()
    val titleCards = mutableListOf<Pair<String, String>>()

    override fun decode(ref: DocRef, minSide: Int) = pictures[ref]

    /** Bytes are "w,h,argb" with the colour in hex, for thumbnails. */
    override fun decode(bytes: ByteArray): Pixels? = runCatching {
        val (w, h, argb) = bytes.decodeToString().split(',')
        Pixels(w.toInt(), h.toInt(), IntArray(w.toInt() * h.toInt()) { argb.toLong(16).toInt() })
    }.getOrNull()

    override fun titleCard(title: String, artist: String, size: Int): Pixels {
        titleCards += title to artist
        return Pixels(size, size, IntArray(size * size) { TITLE_CARD })
    }

    /** A blank picture of the same size. */
    override fun bitmap(pixels: Pixels): ImageBitmap = ImageBitmap(pixels.width, pixels.height)

    companion object {
        const val TITLE_CARD = 0xFF1B1B26.toInt()
    }
}

/** [FileCache] kept in [files] under `cache/<folder>`, oldest first by use. */
class FakeFileCache(private val files: FakeFiles) : FileCache {
    private val used = mutableListOf<DocRef>()

    private fun folderRef(folder: String) = files.makeFolder(files.makeFolder(files.root, "cache"), folder)

    override fun find(folder: String, stem: String): DocRef? {
        val ref = files.list(folderRef(folder)).values.firstOrNull { it.name.substringBeforeLast('.') == stem }?.ref ?: return null
        used.remove(ref)
        used += ref
        return ref
    }

    override fun put(folder: String, name: String, bytes: ByteArray, keep: Int): DocRef {
        val dir = folderRef(folder)
        val ref = files.write(dir, name, bytes)
        used.remove(ref)
        used += ref
        val inFolder = used.filter { files.list(dir).values.any { e -> e.ref == it } }
        inFolder.dropLast(keep).forEach {
            files.delete(it)
            used.remove(it)
        }
        return ref
    }

    /** The names in [folder]. */
    fun names(folder: String): Set<String> = files.list(folderRef(folder)).keys - Files.PART
}

/** [InstalledApps] with the given apps; [launched] records what was started. */
class FakeInstalledApps(vararg apps: InstalledApp) : InstalledApps {
    val apps = apps.toMutableList()
    val launched = mutableListOf<String>()

    /** Thrown by [launch] when set, like a platform that refuses to start the app. */
    var launchError: Exception? = null

    override fun find(id: String) = apps.firstOrNull { it.id == id }

    override fun launchable() = apps.sortedBy { it.label.lowercase() }

    override fun launch(id: String): Boolean {
        launchError?.let { throw it }
        if (find(id) == null) return false
        launched += id
        return true
    }
}
