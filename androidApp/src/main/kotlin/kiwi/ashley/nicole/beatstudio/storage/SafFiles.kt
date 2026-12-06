package kiwi.ashley.nicole.beatstudio.storage

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.FileEntry
import kiwi.ashley.nicole.beatstudio.platform.Files
import kiwi.ashley.nicole.beatstudio.platform.toDocRef
import kiwi.ashley.nicole.beatstudio.platform.toUri
import java.io.InputStream
import java.io.OutputStream

/**
 * [Files] on the Storage Access Framework: every file access of the app. Folders are listed with
 * one query (DocumentFile asks the provider again for every child's name), and files are written
 * to a `.part` copy first, so a crash or a full disk never leaves a half-written file behind. All
 * of it is blocking: call off the main thread.
 */
class SafFiles(private val context: Context) : Files {
    private val resolver get() = context.contentResolver

    /** Queries [columns] of [uri] (with the query form every provider takes since Android 8). */
    private fun query(uri: Uri, columns: Array<String>): Cursor? = resolver.query(uri, columns, null, null)

    override fun displayName(ref: DocRef, fallback: String): String {
        val uri = ref.toUri()
        try {
            query(uri, arrayOf(OpenableColumns.DISPLAY_NAME))?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        } catch (e: Exception) {
            // Some providers refuse the query: fall back to the uri.
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotEmpty() } ?: fallback
    }

    private fun open(ref: DocRef): InputStream =
        requireNotNull(resolver.openInputStream(ref.toUri())) { "Cannot open ${displayName(ref)}" }

    override fun readBytes(ref: DocRef): ByteArray = open(ref).use { it.readBytes() }

    override fun head(ref: DocRef, n: Int): ByteArray? = try {
        resolver.openInputStream(ref.toUri())?.use { s ->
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

    override fun keepAccess(ref: DocRef, write: Boolean) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or (if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        try {
            resolver.takePersistableUriPermission(ref.toUri(), flags)
        } catch (e: SecurityException) {
            // Not persistable: it still works until the app restarts.
        }
    }

    /** The document uri of a folder picked as a tree, or of a folder found inside one (uris of either kind). */
    private fun folder(ref: DocRef): Uri {
        val uri = ref.toUri()
        return if (DocumentsContract.isDocumentUri(context, uri)) uri
        else DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
    }

    override fun isFolder(ref: DocRef): Boolean = try {
        query(folder(ref), arrayOf(Document.COLUMN_MIME_TYPE))?.use { c ->
            c.moveToFirst() && c.getString(0) == Document.MIME_TYPE_DIR
        } ?: false
    } catch (e: Exception) {
        false
    }

    override fun folderName(ref: DocRef): String? = try {
        query(folder(ref), arrayOf(Document.COLUMN_DISPLAY_NAME))?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    /** In one query. */
    override fun list(dir: DocRef): Map<String, FileEntry> {
        val folder = folder(dir)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getDocumentId(folder))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED)
        val out = LinkedHashMap<String, FileEntry>()
        query(children, columns)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val modified = if (c.isNull(3)) 0L else c.getLong(3)
                val ref = DocumentsContract.buildDocumentUriUsingTree(folder, id).toDocRef()
                out[name] = FileEntry(ref, name, c.getString(2) == Document.MIME_TYPE_DIR, modified)
            }
        } ?: throw IllegalStateException("Cannot read the folder ${folderName(dir) ?: ""}")
        return out
    }

    override fun makeFolder(parent: DocRef, name: String, existing: Map<String, FileEntry>): DocRef {
        existing[name]?.let { if (it.isDirectory) return it.ref else error("$name is a file, not a folder") }
        return DocumentsContract.createDocument(resolver, folder(parent), Document.MIME_TYPE_DIR, name)?.toDocRef()
            ?: error("Cannot create the folder $name")
    }

    override fun rename(ref: DocRef, name: String): DocRef =
        DocumentsContract.renameDocument(resolver, ref.toUri(), name)?.toDocRef() ?: error("Cannot rename to $name")

    override fun delete(ref: DocRef): Boolean = try {
        DocumentsContract.deleteDocument(resolver, ref.toUri())
    } catch (e: Exception) {
        false
    }

    /**
     * Writes [name] in the folder [dir] from [write]: to `name.part` first, then in place of the old
     * file. A crash leaves either the old file or a complete `.part` (see [recover]).
     */
    private fun write(dir: DocRef, name: String, existing: Map<String, FileEntry>, write: (OutputStream) -> Unit): DocRef {
        val partName = name + Files.PART
        existing[partName]?.let { delete(it.ref) }
        var part = DocumentsContract.createDocument(resolver, folder(dir), "application/octet-stream", partName)?.toDocRef()
            ?: error("Cannot create $partName")
        // Some providers add an extension of their own.
        if (displayName(part) != partName) part = rename(part, partName)
        try {
            requireNotNull(resolver.openOutputStream(part.toUri(), "w")) { "Cannot write $name" }.use(write)
        } catch (e: Exception) {
            delete(part)
            throw e
        }
        existing[name]?.let { old -> if (!delete(old.ref)) error("Cannot replace $name") }
        return rename(part, name)
    }

    override fun write(dir: DocRef, name: String, bytes: ByteArray, existing: Map<String, FileEntry>) =
        write(dir, name, existing) { it.write(bytes) }

    override fun copy(source: DocRef, dir: DocRef, name: String, existing: Map<String, FileEntry>) =
        open(source).use { input -> write(dir, name, existing) { input.copyTo(it) } }

    override fun overwrite(ref: DocRef, bytes: ByteArray) {
        requireNotNull(resolver.openOutputStream(ref.toUri(), "wt")) { "Cannot write the file" }.use { it.write(bytes) }
    }

    override fun recover(dir: DocRef, names: Collection<String>, existing: Map<String, FileEntry>): Map<String, FileEntry> {
        var changed = false
        for (name in names) {
            val part = existing[name + Files.PART] ?: continue
            if (existing[name] == null) {
                rename(part.ref, name)
                changed = true
            }
        }
        return if (changed) list(dir) else existing
    }
}
