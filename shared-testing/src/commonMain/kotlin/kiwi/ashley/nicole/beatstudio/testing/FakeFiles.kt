package kiwi.ashley.nicole.beatstudio.testing

import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.FileEntry
import kiwi.ashley.nicole.beatstudio.platform.Files

/** In-memory [Files]: references are paths such as `mem:/songs/a.chart`; [root] is an empty folder. */
class FakeFiles : Files {
    private class Node(var name: String, var parent: String?, val folder: Boolean, var bytes: ByteArray = ByteArray(0), var modified: Long)

    private val nodes = LinkedHashMap<String, Node>()
    private var clock = 0L

    /** Folders and files kept by [keepAccess]. */
    val kept = mutableSetOf<DocRef>()

    val root = DocRef("mem:/")

    /** When true, reading a folder and every change fail, like a storage that was removed. */
    var broken = false

    private fun checkWorking() {
        if (broken) error("Storage unavailable")
    }

    init {
        nodes[root.value] = Node("", null, folder = true, modified = 0)
    }

    private fun node(ref: DocRef) = nodes[ref.value] ?: throw IllegalArgumentException("No such file: $ref")

    private fun childRef(parent: DocRef, name: String) = DocRef(parent.value.trimEnd('/') + "/" + name)

    /** Puts a file at [path] (folders are made as needed) and returns its reference. */
    fun put(path: String, bytes: ByteArray): DocRef {
        var dir = root
        val parts = path.trim('/').split('/')
        for (part in parts.dropLast(1)) dir = makeFolder(dir, part)
        val ref = childRef(dir, parts.last())
        nodes[ref.value] = Node(parts.last(), dir.value, folder = false, bytes = bytes, modified = ++clock)
        return ref
    }

    fun bytes(ref: DocRef): ByteArray = node(ref).bytes

    override fun displayName(ref: DocRef, fallback: String) = nodes[ref.value]?.name?.ifEmpty { null } ?: fallback

    override fun readBytes(ref: DocRef) = node(ref).bytes.copyOf()

    override fun head(ref: DocRef, n: Int) = nodes[ref.value]?.bytes?.let { it.copyOf(minOf(n, it.size)) }

    override fun keepAccess(ref: DocRef, write: Boolean) {
        kept += ref
    }

    override fun isFolder(ref: DocRef) = nodes[ref.value]?.folder == true

    override fun folderName(ref: DocRef) = nodes[ref.value]?.takeIf { it.folder }?.name

    override fun list(dir: DocRef): Map<String, FileEntry> {
        checkWorking()
        require(isFolder(dir)) { "Not a folder: $dir" }
        return nodes.filterValues { it.parent == dir.value }.entries
            .associate { (ref, n) -> n.name to FileEntry(DocRef(ref), n.name, n.folder, n.modified) }
    }

    override fun makeFolder(parent: DocRef, name: String, existing: Map<String, FileEntry>): DocRef {
        checkWorking()
        existing[name]?.let { if (it.isDirectory) return it.ref else error("$name is a file, not a folder") }
        val ref = childRef(parent, name)
        nodes[ref.value] = Node(name, parent.value, folder = true, modified = ++clock)
        return ref
    }

    override fun rename(ref: DocRef, name: String): DocRef {
        checkWorking()
        val n = node(ref)
        val parent = DocRef(requireNotNull(n.parent))
        val to = childRef(parent, name)
        require(to.value !in nodes) { "$name exists" }
        nodes.remove(ref.value)
        n.name = name
        nodes[to.value] = n
        // What is inside a folder moves with it.
        val prefix = ref.value + "/"
        for (key in nodes.keys.filter { it.startsWith(prefix) }) {
            val child = nodes.remove(key)!!
            child.parent = to.value + child.parent!!.removePrefix(ref.value)
            nodes[to.value + key.removePrefix(ref.value)] = child
        }
        return to
    }

    override fun delete(ref: DocRef): Boolean {
        checkWorking()
        return nodes.remove(ref.value) != null
    }

    override fun write(dir: DocRef, name: String, bytes: ByteArray, existing: Map<String, FileEntry>): DocRef {
        checkWorking()
        // Replaced in one step, as the real write's rename does.
        existing[name]?.let { if (it.ref != childRef(dir, name)) delete(it.ref) }
        val ref = childRef(dir, name)
        nodes[ref.value] = Node(name, dir.value, folder = false, bytes = bytes.copyOf(), modified = ++clock)
        return ref
    }

    override fun overwrite(ref: DocRef, bytes: ByteArray) {
        checkWorking()
        val n = node(ref)
        require(!n.folder) { "$ref is a folder" }
        n.bytes = bytes.copyOf()
        n.modified = ++clock
    }

    override fun copy(source: DocRef, dir: DocRef, name: String, existing: Map<String, FileEntry>) =
        write(dir, name, readBytes(source), existing)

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
