package kiwi.ashley.nicole.beatstudio.core.bundle

/** An object in a serialized file. [dataOffset] is relative to the start of the file. */
class SerializedObject(val pathId: Long, val classId: Int, val dataOffset: Int, val size: Int)

/** A TextAsset found in a serialized file. */
class TextAsset(
    val name: String,
    val pathId: Long,
    val script: ByteArray,
    /** Offset of the script bytes (after their length prefix) inside the serialized file. */
    val scriptOffset: Int,
)

/** The AssetBundle object of a serialized file: its name and the asset paths it lists. */
class AssetBundleInfo(val name: String, val containerPaths: List<String>)

/**
 * Reader for Unity serialized files (format versions 17 to 22), enough to list objects
 * and read TextAssets.
 */
class SerializedFile private constructor(
    val version: Int,
    val unityVersion: String,
    val littleEndian: Boolean,
    val objects: List<SerializedObject>,
    private val data: ByteArray,
) {
    fun textAssets(): List<TextAsset> = objects.filter { it.classId == CLASS_TEXT_ASSET }.map { obj ->
        val r = BinaryReader(data, obj.dataOffset, bigEndian = !littleEndian)
        val name = r.bytes(r.count(1)).decodeToString()
        r.align(4)
        val scriptLength = r.count(1)
        val offset = r.pos
        TextAsset(name, obj.pathId, r.bytes(scriptLength), offset)
    }

    /** The raw bytes of [obj]. */
    fun objectData(obj: SerializedObject): ByteArray {
        if (obj.dataOffset < 0 || obj.size < 0 || obj.size > data.size - obj.dataOffset) throw BundleFormatException("Object ${obj.pathId} is outside the file")
        return data.copyOfRange(obj.dataOffset, obj.dataOffset + obj.size)
    }

    /** Reads the AssetBundle object's name and container paths, or null if there is none. */
    fun assetBundle(): AssetBundleInfo? {
        val obj = objects.firstOrNull { it.classId == CLASS_ASSET_BUNDLE } ?: return null
        val r = BinaryReader(data, obj.dataOffset, bigEndian = !littleEndian)
        fun string(): String = r.bytes(r.count(1)).decodeToString().also { r.align(4) }
        val name = string()
        r.skip(r.i32(), 12) // preloads
        val paths = List(r.count(24)) {
            string().also { r.skip(20) }
        }
        return AssetBundleInfo(name, paths)
    }

    companion object {
        const val CLASS_TEXT_ASSET = 49
        const val CLASS_ASSET_BUNDLE = 142
        const val CLASS_TEXTURE_2D = 28
        private const val CLASS_MONO_BEHAVIOUR = 114

        fun read(data: ByteArray): SerializedFile {
            val r = BinaryReader(data, bigEndian = true)
            r.u32() // metadata size (pre-22)
            r.u32() // file size (pre-22)
            val version = r.i32()
            var dataOffset = r.u32()
            if (version !in 17..22) throw BundleFormatException("Unsupported serialized file version $version")
            val endianness = r.u8()
            r.bytes(3) // reserved
            if (version >= 22) {
                r.u32() // metadata size
                r.i64() // file size
                dataOffset = r.i64()
                r.i64() // unknown
            }
            r.bigEndian = endianness != 0

            val unityVersion = r.cString()
            r.i32() // target platform
            val hasTypeTree = r.u8() != 0
            val typeCount = r.count(23)
            val classIds = IntArray(typeCount)
            for (i in 0 until typeCount) {
                val classId = r.i32()
                r.u8() // is stripped
                val scriptTypeIndex = r.i16()
                if (classId == CLASS_MONO_BEHAVIOUR || scriptTypeIndex >= 0) r.bytes(16) // script id
                r.bytes(16) // old type hash
                if (hasTypeTree) {
                    val nodeCount = r.i32()
                    val stringBufferSize = r.i32()
                    r.skip(nodeCount, if (version >= 19) 32 else 24)
                    r.skip(stringBufferSize)
                    if (version >= 21) r.skip(r.i32(), 4) // dependencies
                }
                classIds[i] = classId
            }

            val objectCount = r.count(20)
            val objects = List(objectCount) {
                r.align(4)
                val pathId = r.i64()
                val byteStart = if (version >= 22) r.i64() else r.u32()
                val size = r.u32()
                val typeIndex = r.i32()
                val classId = classIds.getOrElse(typeIndex) { -1 }
                val start = dataOffset + byteStart
                if (start < 0 || size > data.size || start > data.size - size) throw BundleFormatException("Object $pathId is outside the file")
                SerializedObject(pathId, classId, start.toInt(), size.toInt())
            }
            return SerializedFile(version, unityVersion, endianness == 0, objects, data)
        }
    }
}
