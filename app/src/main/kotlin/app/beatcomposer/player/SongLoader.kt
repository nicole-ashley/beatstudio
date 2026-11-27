package app.beatcomposer.player

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import app.beatcomposer.core.bundle.ChartBundle
import app.beatcomposer.core.model.BeatstarChart
import app.beatcomposer.core.moonscraper.ConversionIssue
import app.beatcomposer.core.moonscraper.ConversionOptions
import app.beatcomposer.core.moonscraper.MoonscraperChart
import app.beatcomposer.core.moonscraper.MoonscraperConverter
import app.beatcomposer.core.moonscraper.RailMode
import org.json.JSONObject

/** A chart ready to play, with what we know about its song. */
data class LoadedChart(
    val chart: BeatstarChart,
    val sourceName: String,
    /** Null when the source does not say (a chart.bundle without info.json). */
    val bpm: Double?,
    val title: String? = null,
    val artist: String? = null,
    val issues: List<ConversionIssue> = emptyList(),
)

/** Song details from a mod song folder's info.json. */
data class SongInfo(val title: String?, val artist: String?, val bpm: Double?, val difficulty: Int?)

class SongLoader(private val context: Context) {
    private val resolver get() = context.contentResolver

    fun displayName(uri: Uri): String {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { return it }
        }
        return uri.lastPathSegment ?: "chart"
    }

    private fun readBytes(uri: Uri): ByteArray =
        requireNotNull(resolver.openInputStream(uri)) { "Cannot open $uri" }.use { it.readBytes() }

    /**
     * Loads a Moonscraper `.chart`, a Beatstar `chart.bundle`, or raw chart bytes.
     * The format is detected from the content, not the file name.
     */
    fun loadChart(uri: Uri, railMode: RailMode = RailMode.StartLane): LoadedChart {
        val name = displayName(uri)
        val bytes = readBytes(uri)
        return when {
            bytes.startsWith("UnityFS") -> LoadedChart(ChartBundle.readChart(bytes), name, bpm = null)
            looksLikeMoonscraper(bytes) -> {
                val text = bytes.decodeToString()
                val parsed = MoonscraperChart.parse(text)
                val result = MoonscraperConverter.convert(parsed, ConversionOptions(railMode = railMode))
                LoadedChart(
                    chart = result.chart,
                    sourceName = name,
                    bpm = result.bpm,
                    title = parsed.song["Name"],
                    artist = parsed.song["Artist"],
                    issues = result.issues,
                )
            }
            else -> LoadedChart(app.beatcomposer.core.proto.ChartProto.decode(bytes), name, bpm = null)
        }
    }

    fun loadInfo(uri: Uri): SongInfo = parseInfo(readBytes(uri).decodeToString())

    /** A mod song folder: info.json + chart.bundle (audio.bundle holds Wwise audio we cannot play yet). */
    fun loadSongFolder(treeUri: Uri): LoadedChart {
        val dir = requireNotNull(DocumentFile.fromTreeUri(context, treeUri)) { "Cannot open folder" }
        val chartFile = dir.findFile("chart.bundle") ?: error("No chart.bundle in this folder")
        val info = dir.findFile("info.json")?.let { loadInfo(it.uri) }
        val loaded = loadChart(chartFile.uri)
        return loaded.copy(
            sourceName = dir.name ?: loaded.sourceName,
            bpm = info?.bpm ?: loaded.bpm,
            title = info?.title ?: loaded.title,
            artist = info?.artist ?: loaded.artist,
        )
    }

    private fun parseInfo(json: String): SongInfo {
        val o = JSONObject(json)
        return SongInfo(
            title = o.optString("title").ifBlank { null },
            artist = o.optString("artist").ifBlank { null },
            bpm = o.optDouble("bpm").takeUnless { it.isNaN() },
            difficulty = if (o.has("difficulty")) o.optInt("difficulty") else null,
        )
    }

    private fun ByteArray.startsWith(prefix: String): Boolean =
        size >= prefix.length && prefix.indices.all { this[it] == prefix[it].code.toByte() }

    private fun looksLikeMoonscraper(bytes: ByteArray): Boolean {
        val head = bytes.copyOfRange(0, minOf(bytes.size, 256)).decodeToString().trimStart('﻿', ' ', '\r', '\n', '\t')
        return head.startsWith("[Song]") || head.startsWith("[")
    }
}
