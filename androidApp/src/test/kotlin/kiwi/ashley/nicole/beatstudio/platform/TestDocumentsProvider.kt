package kiwi.ashley.nicole.beatstudio.platform

import android.content.ComponentName
import android.content.Context
import android.content.IntentFilter
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * A Storage Access Framework provider over a folder of the test's own files, so [kiwi.ashley.nicole.beatstudio.storage.SafFiles]
 * runs on the same calls as with a real folder the user picked. Document ids are paths below the folder.
 */
class TestDocumentsProvider : DocumentsProvider() {
    private val base: File get() = File(context!!.filesDir, "documents").apply { mkdirs() }

    private fun file(id: String) = File(base, id)

    private fun idOf(file: File) = file.relativeTo(base).path

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: ROOT_COLUMNS).apply {
        newRow().add(Root.COLUMN_ROOT_ID, "root").add(Root.COLUMN_DOCUMENT_ID, "").add(Root.COLUMN_TITLE, "Test")
    }

    private fun MatrixCursor.addFile(file: File) {
        val flags = Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or
            (if (file.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else 0)
        newRow()
            .add(Document.COLUMN_DOCUMENT_ID, idOf(file))
            .add(Document.COLUMN_DISPLAY_NAME, file.name)
            .add(Document.COLUMN_MIME_TYPE, if (file.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream")
            .add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            .add(Document.COLUMN_FLAGS, flags)
            .add(Document.COLUMN_SIZE, file.length())
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val file = file(documentId)
        require(file.exists()) { "No document $documentId" }
        return MatrixCursor(projection ?: DOCUMENT_COLUMNS).apply { addFile(file) }
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor =
        MatrixCursor(projection ?: DOCUMENT_COLUMNS).apply {
            file(parentDocumentId).listFiles()?.sortedBy { it.name }?.forEach { addFile(it) }
        }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val file = file(documentId)
        require(file.isFile) { "No file $documentId" }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val file = File(file(parentDocumentId), displayName)
        require(!file.exists()) { "$displayName exists" }
        if (mimeType == Document.MIME_TYPE_DIR) check(file.mkdir()) else check(file.createNewFile())
        return idOf(file)
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val from = file(documentId)
        val to = File(from.parentFile, displayName)
        require(!to.exists()) { "$displayName exists" }
        check(from.renameTo(to))
        return idOf(to)
    }

    override fun deleteDocument(documentId: String) {
        check(file(documentId).deleteRecursively())
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String) =
        parentDocumentId.isEmpty() || documentId.startsWith("$parentDocumentId/")

    companion object {
        const val AUTHORITY = "kiwi.ashley.nicole.beatstudio.test.documents"
        private val ROOT_COLUMNS = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE)
        private val DOCUMENT_COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS, Document.COLUMN_SIZE,
        )

        /** Registers the provider (as a documents provider) and returns the tree URI of a new folder [folder] in it. */
        fun install(context: Context, folder: String): Uri {
            val info = ProviderInfo().apply {
                authority = AUTHORITY
                packageName = context.packageName
                name = TestDocumentsProvider::class.java.name
                exported = true
                grantUriPermissions = true
                readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
                writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
            }
            Robolectric.buildContentProvider(TestDocumentsProvider::class.java).create(info)
            // DocumentsContract.isDocumentUri asks the package manager which providers are documents providers.
            val packages = shadowOf(context.packageManager)
            packages.addOrUpdateProvider(info)
            packages.addIntentFilterForProvider(
                ComponentName(context.packageName, info.name),
                IntentFilter(DocumentsContract.PROVIDER_INTERFACE),
            )
            File(File(context.filesDir, "documents"), folder).mkdirs()
            return DocumentsContract.buildTreeDocumentUri(AUTHORITY, folder)
        }
    }
}
