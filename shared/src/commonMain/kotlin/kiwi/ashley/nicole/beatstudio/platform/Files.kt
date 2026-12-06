package kiwi.ashley.nicole.beatstudio.platform

/** A file or folder the platform can open: an opaque reference (a content URI on Android). */
data class DocRef(val value: String) {
    override fun toString() = value
}

/** A file or folder in a folder listing. */
data class FileEntry(val ref: DocRef, val name: String, val isDirectory: Boolean, val lastModified: Long)

/**
 * The user's files and folders: names, reads, folder listings and safe writes. Writes go to a
 * `.part` copy first and replace the old file only when complete, so a crash or a full disk
 * never leaves a half-written file. All of it is blocking: call it off the main thread.
 */
interface Files {
    /** The name the user sees for [ref], or [fallback]. */
    fun displayName(ref: DocRef, fallback: String = "file"): String

    fun readBytes(ref: DocRef): ByteArray

    fun readText(ref: DocRef): String = readBytes(ref).decodeToString()

    /** The first [n] bytes of [ref] (fewer only when the file is shorter), or null when it cannot be opened. */
    fun head(ref: DocRef, n: Int): ByteArray?

    /** Keeps access to a picked folder or file after the app restarts, when the platform allows it. */
    fun keepAccess(ref: DocRef, write: Boolean = true)

    /** Whether [ref] is a folder that can be read. */
    fun isFolder(ref: DocRef): Boolean

    /** The name of the folder [ref], or null. */
    fun folderName(ref: DocRef): String?

    /** What is in the folder [dir], by name. */
    fun list(dir: DocRef): Map<String, FileEntry>

    /** Makes the folder [name] in [parent] (or returns it when it is there already). */
    fun makeFolder(parent: DocRef, name: String, existing: Map<String, FileEntry> = list(parent)): DocRef

    /** Renames [ref] to [name]; returns its new reference. */
    fun rename(ref: DocRef, name: String): DocRef

    fun delete(ref: DocRef): Boolean

    /** Writes [bytes] as [name] in the folder [dir], safely (see [Files]). [existing] is [dir]'s listing. */
    fun write(dir: DocRef, name: String, bytes: ByteArray, existing: Map<String, FileEntry> = list(dir)): DocRef

    /** Replaces the contents of the file [ref] (one the user picked to save to) with [bytes]. */
    fun overwrite(ref: DocRef, bytes: ByteArray)

    /** Copies the file [source] to [name] in the folder [dir], safely (see [Files]). */
    fun copy(source: DocRef, dir: DocRef, name: String, existing: Map<String, FileEntry> = list(dir)): DocRef

    /**
     * Finishes a write that was stopped between removing the old file and renaming the new one:
     * a lone complete `name.part` becomes `name`. Returns the listing as it is afterwards.
     */
    fun recover(dir: DocRef, names: Collection<String>, existing: Map<String, FileEntry> = list(dir)): Map<String, FileEntry>

    companion object {
        /** The suffix of a file being written. */
        const val PART = ".part"
    }
}
