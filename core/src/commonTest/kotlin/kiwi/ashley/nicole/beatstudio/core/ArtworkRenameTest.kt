package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.bundle.BundleEntry
import kiwi.ashley.nicole.beatstudio.core.bundle.BundleFormatException
import kiwi.ashley.nicole.beatstudio.core.bundle.BundleRename
import kiwi.ashley.nicole.beatstudio.core.bundle.TextAssetBundleSpec
import kiwi.ashley.nicole.beatstudio.core.bundle.UnityBundle
import kiwi.ashley.nicole.beatstudio.core.export.ArtworkBundle
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Renaming and re-imaging artwork bundles built by [ArtworkBundle.write]. */
class ArtworkRenameTest {
    private val etc = ByteArray(ArtworkBundle.ETC1_SIZE) { (it * 7).toByte() }
    private val oldCab = TextAssetBundleSpec.randomCabName(Random(1))
    private val newCab = TextAssetBundleSpec.randomCabName(Random(2))
    private val original = ArtworkBundle.write(etc, oldCab)

    @Test
    fun `cab name is read from the first entry`() {
        assertEquals(oldCab, BundleRename.cabName(original))
    }

    @Test
    fun `a copy carries the new cab name everywhere and keeps the picture`() {
        val copy = ArtworkBundle.copy(original, newCab)
        val bundle = UnityBundle.read(copy)
        assertEquals(listOf(newCab, "$newCab.resS"), bundle.entries.map { it.name })
        assertContentEquals(etc, bundle.entries[1].data)
        val serialized = bundle.entries[0].data.decodeToString()
        assertFalse(oldCab.removePrefix("CAB-") in serialized)
        assertEquals(ArtworkBundle.texture(original), ArtworkBundle.texture(copy))
    }

    @Test
    fun `replacing the image swaps the resS data under the new name`() {
        val picture = ByteArray(ArtworkBundle.ETC1_SIZE) { 5 }
        val out = UnityBundle.read(ArtworkBundle.replaceImage(original, picture, newCab))
        assertEquals("$newCab.resS", out.entries[1].name)
        assertContentEquals(picture, out.entries[1].data)
    }

    @Test
    fun `replacing the image refuses data of the wrong size`() {
        assertFailsWith<IllegalArgumentException> { ArtworkBundle.replaceImage(original, ByteArray(10), newCab) }
    }

    @Test
    fun `replacing the image refuses a bundle without a texture`() {
        val bundle = UnityBundle.write(listOf(BundleEntry("$oldCab.resS", 0, ByteArray(4))))
        assertEquals(null, ArtworkBundle.texture(bundle))
        assertFailsWith<BundleFormatException> { ArtworkBundle.replaceImage(bundle, etc, newCab) }
    }

    @Test
    fun `replacing the image refuses a texture whose data is not in one resS file`() {
        val split = UnityBundle.read(original).entries.let { listOf(it[0], it[1], BundleEntry("$oldCab-2.resS", it[1].flags, ByteArray(4))) }
        assertFailsWith<BundleFormatException> { ArtworkBundle.replaceImage(UnityBundle.write(split), etc, newCab) }
    }

    @Test
    fun `renaming refuses bundles without a cab entry`() {
        val empty = UnityBundle.write(emptyList())
        assertFailsWith<BundleFormatException> { BundleRename.cabName(empty) }
        assertFailsWith<BundleFormatException> { BundleRename.rename(empty, newCab) }
        val odd = UnityBundle.write(listOf(BundleEntry("archive:/other", 4, ByteArray(4))))
        assertFailsWith<BundleFormatException> { BundleRename.cabName(odd) }
        assertFailsWith<BundleFormatException> { BundleRename.rename(odd, newCab) }
    }

    @Test
    fun `renaming refuses a new name that is not a cab name`() {
        assertFailsWith<IllegalArgumentException> { BundleRename.rename(original, "artwork") }
    }

    @Test
    fun `texture flags ETC1 only for unmipped ETC_RGB4 of the right size`() {
        val tex = ArtworkBundle.texture(original)!!
        assertFalse(tex.copy(format = 4).isEtc1)
        assertFalse(tex.copy(mipCount = 2).isEtc1)
        assertFalse(tex.copy(imageSize = 1).isEtc1)
    }
}
