package kiwi.ashley.nicole.beatstudio.platform

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException

/** [FileCache] in the app's cache folder; references are `file:` URIs. */
class CacheDirFiles(private val context: Context) : FileCache {
    private fun dir(folder: String) = File(context.cacheDir, folder).apply { mkdirs() }

    override fun find(folder: String, stem: String): DocRef? {
        val cached = dir(folder).listFiles()?.firstOrNull { it.nameWithoutExtension == stem } ?: return null
        cached.setLastModified(System.currentTimeMillis())
        return Uri.fromFile(cached).toDocRef()
    }

    override fun put(folder: String, name: String, bytes: ByteArray, keep: Int): DocRef {
        val dir = dir(folder)
        val out = File(dir, name)
        val tmp = File(dir, out.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(out)) {
            tmp.delete()
            throw IOException("Could not save $name")
        }
        if (keep != Int.MAX_VALUE) {
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(keep)?.forEach { it.delete() }
        }
        return Uri.fromFile(out).toDocRef()
    }
}
