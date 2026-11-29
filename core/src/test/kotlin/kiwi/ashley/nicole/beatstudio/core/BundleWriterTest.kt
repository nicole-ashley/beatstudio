package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.SoundBank
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.bundle.SerializedFile
import kiwi.ashley.nicole.beatstudio.core.bundle.TextAssetBundle
import kiwi.ashley.nicole.beatstudio.core.bundle.TextAssetBundleSpec
import kiwi.ashley.nicole.beatstudio.core.bundle.UnityBundle
import kiwi.ashley.nicole.beatstudio.core.bundle.BundleRename
import kiwi.ashley.nicole.beatstudio.core.export.ArtworkBundle
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.proto.ChartProto
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.random.Random

class BundleWriterTest {
    private val chart = MoonscraperConverter.convert(TestResources.text("charts/basic.chart")).chart

    @Test
    fun `written chart bundle reads back`() {
        val cab = TextAssetBundleSpec.randomCabName(Random(1))
        val bytes = ChartBundle.write(chart, cab)
        assertEquals(chart, ChartBundle.readChart(bytes))
        val bundle = UnityBundle.read(bytes)
        assertEquals("2019.4.23f1", bundle.unityRevision)
        assertEquals(0, bundle.blockCompression)
        assertEquals(cab, bundle.entries.single().name)
        val file = SerializedFile.read(bundle.entries.single().data)
        assertEquals(21, file.version)
        val info = file.assetBundle()!!
        assertEquals("interactions_508", info.name)
        assertEquals(listOf("assets/beatmapinteractions/508.bytes"), info.containerPaths)
        assertEquals("508", file.textAssets().single().name)
    }

    @Test
    fun `platform byte sits where the mod patches it`() {
        // The mod reads byte 187 of chart.bundle and audio.bundle and expects 9 (iOS) or 13 (Android).
        val bytes = ChartBundle.write(chart)
        assertEquals(TextAssetBundle.PLATFORM_ANDROID, bytes[187].toInt())
    }

    @Test
    fun `odd sized scripts are padded and read back`() {
        for (size in 0..9) {
            val script = ByteArray(size) { (it * 7 + 1).toByte() }
            val bytes = TextAssetBundle.write(ChartBundle.spec(), script)
            val asset = SerializedFile.read(UnityBundle.read(bytes).entries.single().data).textAssets().single()
            assertArrayEquals(script, asset.script)
        }
    }

    @Test
    fun `written artwork bundle holds a 512 ETC1 texture`() {
        val etc = ByteArray(ArtworkBundle.ETC1_SIZE) { (it * 31).toByte() }
        val cab = TextAssetBundleSpec.randomCabName(Random(3))
        val bytes = ArtworkBundle.write(etc, cab)
        val tex = ArtworkBundle.texture(bytes)!!
        assertEquals(512, tex.width)
        assertEquals(512, tex.height)
        assertTrue(tex.isEtc1)
        val bundle = UnityBundle.read(bytes)
        assertEquals(listOf(cab, "$cab.resS"), bundle.entries.map { it.name })
        assertArrayEquals(etc, bundle.entries[1].data)
        val info = SerializedFile.read(bundle.entries[0].data).assetBundle()!!
        assertEquals(List(2) { "assets/textures/albumartwork/foofighter_everlong.png" }, info.containerPaths)
        // The mod patches byte 249 of artwork.bundle and expects 9 or 13 there.
        assertEquals(13, bytes[249].toInt())
    }

    @Test
    fun `random CAB names differ`() {
        assertNotEquals(TextAssetBundleSpec.randomCabName(), TextAssetBundleSpec.randomCabName())
        assertTrue(Regex("CAB-[0-9a-f]{32}").matches(TextAssetBundleSpec.randomCabName()))
    }

    /**
     * Community-built bundles (uncompressed, Unity 2019.4.23f1) kept outside the repository must be
     * rebuilt byte for byte from their contents. Set BEAT_COMPOSER_SAMPLES to run.
     */
    @Test
    fun `rebuilds real community bundles byte for byte`() {
        val dir = System.getenv("BEAT_COMPOSER_SAMPLES")?.takeIf { it.isNotEmpty() }?.let(::File)
        assumeTrue(dir != null && dir.isDirectory, "BEAT_COMPOSER_SAMPLES not set")
        var checked = 0
        for (file in dir!!.listFiles { f -> f.name.endsWith(".bundle") }.orEmpty().sortedBy { it.name }) {
            val original = file.readBytes()
            val bundle = UnityBundle.read(original)
            if (bundle.unityRevision != "2019.4.23f1" || bundle.blockCompression != 0 || bundle.entries.size != 1) continue
            val entry = bundle.entries.single()
            val serialized = SerializedFile.read(entry.data)
            val asset = serialized.textAssets().singleOrNull() ?: continue
            val info = serialized.assetBundle() ?: continue
            val spec = TextAssetBundleSpec(entry.name, asset.name, info.containerPaths.single(), info.name, asset.pathId)
            val rebuilt = TextAssetBundle.write(spec, asset.script)
            assertArrayEquals(original, rebuilt, "${file.name} was not rebuilt identically")
            if (asset.script.size >= 4 && String(asset.script, 0, 4, Charsets.US_ASCII) == "BKHD") {
                // Our bank writer gives the same bank from the media alone.
                val wem = SoundBank.media(asset.script).single().data
                assertArrayEquals(asset.script, WwiseBank.build(wem), "${file.name}: bank")
                assertArrayEquals(original, WwiseBank.writeBundle(wem, entry.name), "${file.name}: audio bundle")
            }
            if (info.name == "interactions_508") {
                // Our own encoder gives the same bundle from the decoded chart.
                assertArrayEquals(original, ChartBundle.write(ChartProto.decode(asset.script), entry.name), file.name)
            }
            println("${file.name}: rebuilt byte for byte")
            checked++
        }
        assumeTrue(checked > 0, "No community-built bundles in $dir")
    }

    /** Community artwork bundles (Sprite + ETC1 Texture2D in a .resS file) can be renamed and repainted. */
    @Test
    fun `renames and repaints real artwork bundles`() {
        val dir = System.getenv("BEAT_COMPOSER_SAMPLES")?.takeIf { it.isNotEmpty() }?.let(::File)
        assumeTrue(dir != null && dir.isDirectory, "BEAT_COMPOSER_SAMPLES not set")
        var checked = 0
        for (file in dir!!.listFiles { f -> f.name.endsWith(".bundle") }.orEmpty().sortedBy { it.name }) {
            val original = file.readBytes()
            val tex = ArtworkBundle.texture(original) ?: continue
            assertTrue(tex.isEtc1, "${file.name}: $tex")
            val source = UnityBundle.read(original)
            if (source.unityRevision == "2019.4.23f1" && source.blockCompression == 0 && tex.width == ArtworkBundle.SIZE) {
                // Our writer builds the same bundle from the picture alone.
                val rebuilt = ArtworkBundle.write(source.entries[1].data, BundleRename.cabName(original))
                assertArrayEquals(original, rebuilt, "${file.name}: artwork rebuilt from scratch")
                println("${file.name}: artwork rebuilt byte for byte")
            }
            val cab = TextAssetBundleSpec.randomCabName(Random(7))
            val etc = ByteArray(tex.imageSize) { it.toByte() }
            val out = ArtworkBundle.replaceImage(original, etc, cab)
            val bundle = UnityBundle.read(out)
            assertEquals(listOf(cab, "$cab.resS"), bundle.entries.map { it.name })
            assertArrayEquals(etc, bundle.entries[1].data)
            val text = String(bundle.entries[0].data, Charsets.ISO_8859_1)
            assertTrue(text.contains("archive:/$cab/$cab.resS"), "${file.name}: texture path renamed")
            assertEquals(tex, ArtworkBundle.texture(out))
            assertEquals(13, out[249].toInt(), "${file.name}: platform byte the mod patches")
            // Renaming back gives the original contents.
            val back = UnityBundle.read(ArtworkBundle.copy(ArtworkBundle.copy(original, cab), BundleRename.cabName(original)))
            UnityBundle.read(original).entries.zip(back.entries).forEach { (a, b) ->
                assertEquals(a.name, b.name)
                assertArrayEquals(a.data, b.data)
            }
            println("${file.name}: artwork ${tex.width}x${tex.height} renamed and repainted")
            checked++
        }
        assumeTrue(checked > 0, "No artwork bundles in $dir")
    }
}
