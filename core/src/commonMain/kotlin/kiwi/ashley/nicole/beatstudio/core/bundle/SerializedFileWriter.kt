package kiwi.ashley.nicole.beatstudio.core.bundle

/**
 * One node of a Unity type tree (the field layout Unity stores next to the objects).
 * [type] and [name] are either local strings or Unity's built-in common strings.
 */
internal data class TypeNode(
    val level: Int,
    val type: TypeString,
    val name: TypeString,
    val byteSize: Int,
    val metaFlags: Int,
    val isArray: Boolean = false,
    val version: Int = 1,
)

/** A type tree string: an offset into Unity's common string table, or a string stored in the file. */
internal sealed interface TypeString {
    data class Common(val offset: Int) : TypeString
    data class Local(val value: String) : TypeString
}

internal class SerializedType(val classId: Int, val typeHash: ByteArray, val nodes: List<TypeNode>) {
    init {
        require(typeHash.size == 16)
    }
}

internal class SerializedObjectData(val pathId: Long, val typeIndex: Int, val data: ByteArray)

/**
 * Writes Unity serialized files in format version 21 (Unity 2019.4), little-endian, with type trees.
 * The layout matches what Unity's own build writes, so a file read with [SerializedFile] and
 * written again with the same values is byte for byte the same.
 */
internal object SerializedFileWriter {
    private const val VERSION = 21
    private const val HEADER_SIZE = 20

    fun write(
        unityVersion: String,
        platform: Int,
        types: List<SerializedType>,
        objects: List<SerializedObjectData>,
    ): ByteArray {
        val meta = BinaryWriter(bigEndian = false)
        meta.cString(unityVersion)
        meta.i32(platform)
        meta.u8(1) // type trees present
        meta.i32(types.size)
        for (type in types) writeType(meta, type)

        meta.i32(objects.size)
        // Object offsets are 8-byte aligned from the start of the data section.
        val starts = IntArray(objects.size)
        var cursor = 0
        objects.forEachIndexed { i, obj ->
            cursor = (cursor + 7) / 8 * 8
            starts[i] = cursor
            cursor += obj.data.size
        }
        objects.forEachIndexed { i, obj ->
            meta.align(4, base = HEADER_SIZE)
            meta.i64(obj.pathId)
            meta.u32(starts[i].toLong())
            meta.u32(obj.data.size.toLong())
            meta.i32(obj.typeIndex)
        }
        meta.i32(0) // script types
        meta.i32(0) // externals
        meta.i32(0) // reference types
        meta.cString("") // user information
        val metaBytes = meta.toByteArray()

        val dataOffset = maxOf(4096, (HEADER_SIZE + metaBytes.size + 15) / 16 * 16)
        val fileSize = dataOffset + cursor

        val out = BinaryWriter(bigEndian = true)
        out.u32(metaBytes.size.toLong())
        out.u32(fileSize.toLong())
        out.i32(VERSION)
        out.u32(dataOffset.toLong())
        out.u8(0) // little-endian
        out.bytes(ByteArray(3))
        out.bytes(metaBytes)
        out.padTo(dataOffset)
        objects.forEachIndexed { i, obj ->
            out.padTo(dataOffset + starts[i])
            out.bytes(obj.data)
        }
        return out.toByteArray()
    }

    private fun writeType(w: BinaryWriter, type: SerializedType) {
        w.i32(type.classId)
        w.u8(0) // not stripped
        w.u16(0xffff) // script type index -1
        w.bytes(type.typeHash)

        // Local strings in order of first use, type before name.
        val local = LinkedHashMap<String, Int>()
        var bufferSize = 0
        fun offsetOf(s: TypeString): Long = when (s) {
            is TypeString.Common -> 0x80000000L or s.offset.toLong()
            is TypeString.Local -> local.getOrPut(s.value) {
                bufferSize.also { bufferSize += s.value.encodeToByteArray().size + 1 }
            }.toLong()
        }
        val offsets = type.nodes.map { offsetOf(it.type) to offsetOf(it.name) }

        w.i32(type.nodes.size)
        w.i32(bufferSize)
        type.nodes.forEachIndexed { index, node ->
            w.u16(node.version)
            w.u8(node.level)
            w.u8(if (node.isArray) 1 else 0)
            w.u32(offsets[index].first)
            w.u32(offsets[index].second)
            w.i32(node.byteSize)
            w.i32(index)
            w.u32(node.metaFlags.toLong() and 0xffffffffL)
            w.i64(0) // reference type hash
        }
        for (s in local.keys) w.cString(s)
        w.i32(0) // type dependencies
    }
}
