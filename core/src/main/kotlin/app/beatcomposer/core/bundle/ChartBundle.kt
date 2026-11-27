package app.beatcomposer.core.bundle

import app.beatcomposer.core.model.BeatstarChart
import app.beatcomposer.core.proto.ChartProto

/** Reads the chart out of a Beatstar chart.bundle. */
object ChartBundle {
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
}
