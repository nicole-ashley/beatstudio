package kiwi.ashley.nicole.beatstudio.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import java.io.InputStream

/** A file or folder in a folder picked through the Storage Access Framework. */
data class SafEntry(val uri: Uri, val name: String, val isDirectory: Boolean, val lastModified: Long)

/**
 * Every Storage Access Framework access of the app: file names, reads, folder listings and safe
 * writes. Folders are listed with one query (DocumentFile asks the provider again for every
 * child's name), and files are written to a `.part` copy first, so a crash or a full disk never
 * leaves a half-written file behind. All of it is blocking: call off the main thread.
 */
class SafFiles(private val context: Context) {
    private val resolver get() = context.contentResolver

    /** The name the user sees for [uri], or [fallback]. */
    fun displayName(uri: Uri, fallback: String = "file"): String {
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        } catch (e: Exception) {
            // Some providers refuse the query: fall back to the uri.
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotEmpty() } ?: fallback
    }

    fun open(uri: Uri): InputStream = requireNotNull(resolver.openInputStream(uri)) { "Cannot open ${displayName(uri)}" }

    fun readBytes(uri: Uri): ByteArray = open(uri).use { it.readBytes() }

    fun readText(uri: Uri): String = readBytes(uri).decodeToString()

    /** The first [n] bytes of [uri] (fewer only when the file is shorter), or null when it cannot be opened. */
    fun head(uri: Uri, n: Int): ByteArray? = try {
        resolver.openInputStream(uri)?.use { s ->
            val b = ByteArray(n)
            var read = 0
            while (read < n) {
                val r = s.read(b, read, n - read)
                if (r < 0) break
                read += r
            }
            b.copyOf(read)
        }
    } catch (e: Exception) {
        null
    }

    /** Keeps access to a picked folder or file after the app restarts, when the provider allows it. */
    fun keepAccess(uri: Uri, write: Boolean = true) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or (if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        try {
            resolver.takePersistableUriPermission(uri, flags)
        } catch (e: SecurityException) {
            // Not persistable: it still works until the app restarts.
        }
    }

    /** The document uri of a folder picked as a tree, or of a folder found inside one (uris of either kind). */
    fun folder(uri: Uri): Uri =
        if (DocumentsContract.isDocumentUri(context, uri)) uri
        else DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))

    /** Whether [uri] is a folder that can be read. */
    fun isFolder(uri: Uri): Boolean = try {
        resolver.query(folder(uri), arrayOf(Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
            c.moveToFirst() && c.getString(0) == Document.MIME_TYPE_DIR
        } ?: false
    } catch (e: Exception) {
        false
    }

    /** The name of the folder [uri], or null. */
    fun folderName(uri: Uri): String? = try {
        resolver.query(folder(uri), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    /** What is in the folder [uri], in one query, by name. */
    fun list(uri: Uri): Map<String, SafEntry> {
        val dir = folder(uri)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(dir, DocumentsContract.getDocumentId(dir))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED)
        val out = LinkedHashMap<String, SafEntry>()
        resolver.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val modified = if (c.isNull(3)) 0L else c.getLong(3)
                out[name] = SafEntry(DocumentsContract.buildDocumentUriUsingTree(dir, id), name, c.getString(2) == Document.MIME_TYPE_DIR, modified)
            }
        } ?: throw IllegalStateException("Cannot read the folder ${folderName(dir) ?: ""}")
        return out
    }

    /** Makes the folder [name] in [parent] (or returns it when it is there already). */
    fun makeFolder(parent: Uri, name: String, existing: Map<String, SafEntry> = list(parent)): Uri {
        existing[name]?.let { if (it.isDirectory) return it.uri else error("$name is a file, not a folder") }
        return DocumentsContract.createDocument(resolver, folder(parent), Document.MIME_TYPE_DIR, name)
            ?: error("Cannot create the folder $name")
    }

    /** Renames [uri] to [name]; returns its new uri. */
    fun rename(uri: Uri, name: String): Uri =
        DocumentsContract.renameDocument(resolver, uri, name) ?: error("Cannot rename to $name")

    fun delete(uri: Uri): Boolean = try {
        DocumentsContract.deleteDocument(resolver, uri)
    } catch (e: Exception) {
        false
    }

    /**
     * Writes [name] in the folder [dir] from [write]: to `name.part` first, then in place of the old
     * file. A crash leaves either the old file or a complete `.part` (see [recover]). Returns the uri.
     */
    fun write(dir: Uri, name: String, existing: Map<String, SafEntry> = list(dir), write: (java.io.OutputStream) -> Unit): Uri {
        val partName = name + PART
        existing[partName]?.let { delete(it.uri) }
        var part = DocumentsContract.createDocument(resolver, folder(dir), "application/octet-stream", partName)
            ?: error("Cannot create $partName")
        // Some providers add an extension of their own.
        if (displayName(part) != partName) part = rename(part, partName)
        try {
            requireNotNull(resolver.openOutputStream(part, "w")) { "Cannot write $name" }.use(write)
        } catch (e: Exception) {
            delete(part)
            throw e
        }
        existing[name]?.let { old -> if (!delete(old.uri)) error("Cannot replace $name") }
        return rename(part, name)
    }

    fun write(dir: Uri, name: String, bytes: ByteArray, existing: Map<String, SafEntry> = list(dir)): Uri =
        write(dir, name, existing) { it.write(bytes) }

    /**
     * Finishes a [write] that was stopped between removing the old file and renaming the new one:
     * a lone complete `name.part` becomes `name`. Returns the listing as it is afterwards.
     */
    fun recover(dir: Uri, names: Collection<String>, existing: Map<String, SafEntry> = list(dir)): Map<String, SafEntry> {
        var changed = false
        for (name in names) {
            val part = existing[name + PART] ?: continue
            if (existing[name] == null) {
                rename(part.uri, name)
                changed = true
            }
        }
        return if (changed) list(dir) else existing
    }

    companion object {
        const val PART = ".part"
    }
}
