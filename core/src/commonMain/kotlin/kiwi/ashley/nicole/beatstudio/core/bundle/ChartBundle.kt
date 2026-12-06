package kiwi.ashley.nicole.beatstudio.core.bundle

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.proto.ChartProto
import kiwi.ashley.nicole.beatstudio.core.proto.ProtoLayout

/** Reads and writes the chart in a Beatstar chart.bundle. */
object ChartBundle {
    /**
     * Where the mod looks for the chart: it loads `Assets/beatmapInteractions/508.bytes` from the
     * song folder's chart.bundle. The names and path id are those of community-built chart bundles.
     */
    fun spec(cabName: String = TextAssetBundleSpec.randomCabName()) = TextAssetBundleSpec(
        cabName = cabName,
        assetName = "508",
        containerPath = "assets/beatmapinteractions/508.bytes",
        bundleName = "interactions_508",
        assetPathId = 2902017690923178573L,
    )

    /** Returns the raw ChartProto bytes of the first TextAsset in the bundle. */
    fun extractChartBytes(bundleBytes: ByteArray): ByteArray {
        val bundle = UnityBundle.read(bundleBytes)
        for (entry in bundle.entries) {
            if (entry.name.endsWith(".resS") || entry.name.endsWith(".resource")) continue
            val asset = SerializedFile.read(entry.data).textAssets().firstOrNull()
            if (asset != null) return asset.script
        }
        throw BundleFormatException("No TextAsset found in the bundle")
    }

    fun readChart(bundleBytes: ByteArray): BeatstarChart = ChartProto.decode(extractChartBytes(bundleBytes))

    /** Writes a chart.bundle for the mod, with the community converter's field layout. */
    fun write(chart: BeatstarChart, cabName: String = TextAssetBundleSpec.randomCabName()): ByteArray =
        TextAssetBundle.write(spec(cabName), ChartProto.encode(chart, ProtoLayout.Converter))
}
