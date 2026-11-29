package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.bundle.Lz4
import kiwi.ashley.nicole.beatstudio.core.bundle.SerializedFile
import kiwi.ashley.nicole.beatstudio.core.bundle.UnityBundle
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.proto.ChartProto
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.junit.jupiter.api.Test

/** Bundle reading, tested on synthetic bundles built from our own test charts. */
class ChartBundleTest {
    private val chart = MoonscraperConverter.convert(TestResources.text("charts/basic.chart")).chart
    private val script = ChartProto.encode(chart)

    @ParameterizedTest
    @ValueSource(ints = [21, 22])
    fun `reads the TextAsset from a serialized file`(version: Int) {
        val built = TestBundles.serializedFile(version, "508", script)
        val file = SerializedFile.read(built.bytes)
        assertEquals(version, file.version)
        val asset = file.textAssets().single()
        assertEquals("508", asset.name)
        assertEquals(built.scriptOffsetInFile, asset.scriptOffset)
        assertArrayEquals(script, asset.script)
    }

    @Test
    fun `reads an uncompressed UnityFS bundle`() {
        val bytes = TestBundles.uncompressedBundle(TestBundles.serializedFile(21, "508", script).bytes)
        val bundle = UnityBundle.read(bytes)
        assertEquals("2019.4.23f1", bundle.unityRevision)
        assertEquals(0, bundle.blockCompression)
        assertEquals(chart, ChartBundle.readChart(bytes))
    }

    @Test
    fun `reads an LZ4 UnityFS bundle with block info at the end`() {
        val bytes = TestBundles.lz4Bundle(TestBundles.serializedFile(22, "1", script).bytes)
        val bundle = UnityBundle.read(bytes)
        assertEquals("0.0.0", bundle.unityRevision)
        assertEquals(2, bundle.blockCompression)
        assertEquals(chart, ChartBundle.readChart(bytes))
    }

    @Test
    fun `test LZ4 compressor really emits matches and round-trips`() {
        val data = TestBundles.serializedFile(22, "1", script).bytes
        val compressed = TestBundles.lz4Compress(data)
        assert(compressed.size < data.size) { "expected some compression" }
        assertArrayEquals(data, Lz4.decompress(compressed, data.size))
    }
}
