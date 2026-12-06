package kiwi.ashley.nicole.beatstudio.core.export

import kiwi.ashley.nicole.beatstudio.core.bundle.ArtworkWriter
import kiwi.ashley.nicole.beatstudio.core.bundle.BinaryReaderAccess
import kiwi.ashley.nicole.beatstudio.core.bundle.BundleFormatException
import kiwi.ashley.nicole.beatstudio.core.bundle.BundleRename
import kiwi.ashley.nicole.beatstudio.core.bundle.SerializedFile
import kiwi.ashley.nicole.beatstudio.core.bundle.TextAssetBundleSpec
import kiwi.ashley.nicole.beatstudio.core.bundle.UnityBundle
import kiwi.ashley.nicole.beatstudio.core.image.Etc1

/** Size and format of the cover texture in an artwork.bundle. */
data class ArtworkTexture(val width: Int, val height: Int, val format: Int, val mipCount: Int, val imageSize: Int) {
    /** True for ETC1 (ETC_RGB4, 4 bits per pixel) without mipmaps, which [ArtworkBundle.replaceImage] can write. */
    val isEtc1: Boolean get() = format == FORMAT_ETC_RGB4 && mipCount == 1 && imageSize == width * height / 2

    companion object {
        const val FORMAT_ETC_RGB4 = 34
    }
}

/**
 * Cover art: an artwork.bundle holding a 512 x 512 ETC1 texture and its sprite.
 *
 * [write] builds one from scratch. [copy] and [replaceImage] reuse the artwork.bundle of another
 * song folder (renamed so both can load).
 */
object ArtworkBundle {
    /** The texture size the mod expects. */
    const val SIZE = ArtworkWriter.SIZE

    /** Bytes of ETC1 data [write] takes: 4 bits per pixel. */
    const val ETC1_SIZE = SIZE * SIZE / 2

    /**
     * ETC1 data for [write] from [argb], [SIZE] x [SIZE] pixels (0xAARRGGBB, alpha ignored), top row
     * first. Unity stores textures bottom row first, so the rows are flipped.
     */
    fun encodeCover(argb: IntArray): ByteArray {
        require(argb.size == SIZE * SIZE) { "Expected ${SIZE}x$SIZE pixels, got ${argb.size}" }
        val rgb = ByteArray(SIZE * SIZE * 3)
        var o = 0
        for (y in SIZE - 1 downTo 0) {
            for (x in 0 until SIZE) {
                val p = argb[y * SIZE + x]
                rgb[o++] = (p shr 16).toByte()
                rgb[o++] = (p shr 8).toByte()
                rgb[o++] = p.toByte()
            }
        }
        return Etc1.encode(rgb, SIZE, SIZE)
    }

    /**
     * Writes an artwork.bundle from [etc1], ETC1 blocks for a [SIZE] x [SIZE] picture, bottom row
     * first as Unity stores textures.
     */
    fun write(etc1: ByteArray, cabName: String = TextAssetBundleSpec.randomCabName()): ByteArray {
        require(etc1.size == ETC1_SIZE) { "Expected $ETC1_SIZE bytes of ETC1 data, got ${etc1.size}" }
        return ArtworkWriter.write(etc1, cabName)
    }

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
