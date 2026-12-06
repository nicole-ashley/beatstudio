package kiwi.ashley.nicole.beatstudio.core.bundle

import kiwi.ashley.nicole.beatstudio.core.hex
import kotlin.random.Random

/**
 * What goes into a bundle holding one TextAsset, the way Beatstar's chart and audio bundles are made.
 *
 * @param cabName the bundle's internal file name, `CAB-` and 32 hex digits. Unity refuses to load
 *   two bundles with the same one at the same time, so every exported song needs its own.
 * @param assetName the TextAsset's name (`508` for charts, `TST00026` for audio banks).
 * @param containerPath the lower-case asset path the game loads it by.
 * @param bundleName the AssetBundle's own name.
 */
data class TextAssetBundleSpec(
    val cabName: String,
    val assetName: String,
    val containerPath: String,
    val bundleName: String,
    val assetPathId: Long,
) {
    init {
        require(CAB_NAME.matches(cabName)) { "Bad CAB name '$cabName'" }
    }

    companion object {
        private val CAB_NAME = Regex("CAB-[0-9a-f]{32}")

        /** A fresh random CAB name. */
        fun randomCabName(random: Random = Random.Default): String =
            "CAB-" + (0 until 16).joinToString("") { hex(random.nextInt(256), 2) }
    }
}

/** Writes bundles holding a single TextAsset (Unity 2019.4, Android, uncompressed). */
object TextAssetBundle {
    const val PLATFORM_ANDROID = 13
    private const val ASSET_BUNDLE_PATH_ID = 1L

    fun write(spec: TextAssetBundleSpec, script: ByteArray): ByteArray {
        val textAsset = BinaryWriter(bigEndian = false).apply {
            alignedString(spec.assetName)
            i32(script.size)
            bytes(script)
            align(4)
        }.toByteArray()

        val assetBundle = BinaryWriter(bigEndian = false).apply {
            alignedString(spec.bundleName)
            // m_PreloadTable: the TextAsset
            i32(1)
            i32(0); i64(spec.assetPathId)
            // m_Container: path -> (preload index 0, 1 entry, the TextAsset)
            i32(1)
            alignedString(spec.containerPath)
            i32(0); i32(1); i32(0); i64(spec.assetPathId)
            // m_MainAsset: none
            i32(0); i32(0); i32(0); i64(0)
            i32(1) // m_RuntimeCompatibility
            alignedString(spec.bundleName)
            i32(0) // m_Dependencies
            u8(0); align(4) // m_IsStreamedSceneAssetBundle
            i32(0) // m_ExplicitDataLayout
            i32(7) // m_PathFlags
            i32(0) // m_SceneHashes
        }.toByteArray()

        val file = SerializedFileWriter.write(
            unityVersion = UnityBundle.DEFAULT_REVISION,
            platform = PLATFORM_ANDROID,
            types = listOf(TypeTrees.assetBundle, TypeTrees.textAsset),
            objects = listOf(
                SerializedObjectData(ASSET_BUNDLE_PATH_ID, 0, assetBundle),
                SerializedObjectData(spec.assetPathId, 1, textAsset),
            ),
        )
        return UnityBundle.write(listOf(BundleEntry(spec.cabName, FLAG_SERIALIZED_FILE, file)))
    }

    /** Node flag of a serialized file in the bundle directory. */
    internal const val FLAG_SERIALIZED_FILE = 4
}
