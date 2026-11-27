package app.beatcomposer.core.export

import app.beatcomposer.core.bundle.BinaryReaderAccess
import app.beatcomposer.core.bundle.BundleFormatException
import app.beatcomposer.core.bundle.BundleRename
import app.beatcomposer.core.bundle.SerializedFile
import app.beatcomposer.core.bundle.UnityBundle

/** Size and format of the cover texture in an artwork.bundle. */
data class ArtworkTexture(val width: Int, val height: Int, val format: Int, val mipCount: Int, val imageSize: Int) {
    /** True for ETC1 (ETC_RGB4, 4 bits per pixel) without mipmaps, which [ArtworkBundle.replaceImage] can write. */
    val isEtc1: Boolean get() = format == FORMAT_ETC_RGB4 && mipCount == 1 && imageSize == width * height / 2

    companion object {
        const val FORMAT_ETC_RGB4 = 34
    }
}

/**
 * Cover art. We cannot build an artwork bundle from scratch yet (it holds a Sprite and a Texture2D),
 * so the export reuses the artwork.bundle of another song folder: renamed so both can load, and
 * optionally with a new picture written over the texture.
 */
object ArtworkBundle {
    fun texture(bundleBytes: ByteArray): ArtworkTexture? {
        for (entry in UnityBundle.read(bundleBytes).entries) {
            if (entry.name.endsWith(".resS") || entry.name.endsWith(".resource")) continue
            val file = SerializedFile.read(entry.data)
            val obj = file.objects.firstOrNull { it.classId == SerializedFile.CLASS_TEXTURE_2D } ?: continue
            val r = BinaryReaderAccess(file.objectData(obj), littleEndian = true)
            r.alignedString() // m_Name
            r.i32() // m_ForcedFallbackFormat
            r.u8() // m_DownscaleFallback
            r.align(4)
            val width = r.i32()
            val height = r.i32()
            val imageSize = r.i32()
            val format = r.i32()
            val mips = r.i32()
            return ArtworkTexture(width, height, format, mips, imageSize)
        }
        return null
    }

    /** A copy of [bundleBytes] under a new CAB name, picture unchanged. */
    fun copy(bundleBytes: ByteArray, newCabName: String): ByteArray = BundleRename.rename(bundleBytes, newCabName)

    /**
     * A copy under a new CAB name with the texture replaced by [etc1], ETC1 blocks for the whole
     * texture (bottom row first, as Unity stores textures). The texture must be ETC1 and stored in
     * the bundle's `.resS` file, as in community artwork bundles.
     */
    fun replaceImage(bundleBytes: ByteArray, etc1: ByteArray, newCabName: String): ByteArray {
        val tex = texture(bundleBytes) ?: throw BundleFormatException("No texture in this artwork bundle")
        if (!tex.isEtc1) throw BundleFormatException("This artwork bundle's texture is not ETC1 (format ${tex.format})")
        require(etc1.size == tex.imageSize) { "Expected ${tex.imageSize} bytes of ETC1 data, got ${etc1.size}" }
        val bundle = UnityBundle.read(bundleBytes)
        val res = bundle.entries.filter { it.name.endsWith(".resS") }
        if (res.size != 1 || res.single().data.size != tex.imageSize) {
            throw BundleFormatException("The texture is not stored in a .resS file of the expected size")
        }
        return BundleRename.withEntries(bundle, newCabName) { name, data -> if (name.endsWith(".resS")) etc1 else data }
    }
}
