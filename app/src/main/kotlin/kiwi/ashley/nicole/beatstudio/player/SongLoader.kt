package kiwi.ashley.nicole.beatstudio.player

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.export.SongDetails
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.audio.SoundBank
import kiwi.ashley.nicole.beatstudio.core.audio.WemAudio
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.moonscraper.ConversionIssue
import kiwi.ashley.nicole.beatstudio.core.moonscraper.ConversionOptions
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperChart
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.moonscraper.RailMode
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kiwi.ashley.nicole.beatstudio.core.audio.PcmWem
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbis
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
    /** The song folder's audio.bundle, if any. Convert it with [SongLoader.prepareAudio]. */
    val audioBundle: Uri? = null,
    /**
     * Audio offset in seconds: a `.chart` file's `Offset`, or 0 for a game song folder (its audio
     * starts on beat 0). Null when the source does not say.
     */
    val offsetSeconds: Double? = null,
    /** Tempo changes after beat 0 (from a `.chart`); the chart's beats follow them. */
    val tempoChanges: List<TempoChange> = emptyList(),
    /**
     * A Beatstar chart.bundle: exports move every note by the audio offset instead of storing it,
     * so the offset is found again from the music and the notes (see PlayerViewModel).
     */
    val offsetBakedIn: Boolean = false,
    /** From info.json, when the song folder has one. */
    val difficulty: Difficulty? = null,
    /** info.json `maxScore`: the raw score that the game scales to the difficulty's total. */
    val maxScore: Int? = null,
    /** info.json `type` is `Promode` (Deluxe), or null when there is no info.json. */
    val deluxe: Boolean? = null,
    /** The song folder's config.json colours, if any. */
    val colours: SongColours? = null,
) {
    /** True when the tempo page must find the tempo or the offset first. */
    val needsTempo: Boolean get() = bpm == null || offsetSeconds == null
}

/** Song details from a mod song folder's info.json. */
data class SongInfo(
    val title: String?,
    val artist: String?,
    val bpm: Double?,
    val difficulty: Int?,
    /** The offset our export moved the notes by (not written by other tools), in seconds. */
    val offset: Double? = null,
    val maxScore: Int? = null,
    val type: String? = null,
)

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
            bytes.startsWith("UnityFS") -> LoadedChart(ChartBundle.readChart(bytes), name, bpm = null, offsetBakedIn = true)
            looksLikeMoonscraper(bytes) -> {
                val text = bytes.decodeToString()
                val parsed = MoonscraperChart.parse(text)
                val result = MoonscraperConverter.convert(parsed, ConversionOptions(railMode = railMode, keepTempoChanges = true))
                LoadedChart(
                    chart = result.chart,
                    sourceName = name,
                    bpm = result.bpm.takeIf { result.hasTempo },
                    tempoChanges = result.tempoChanges,
                    title = parsed.song["Name"],
                    artist = parsed.song["Artist"],
                    issues = result.issues,
                    offsetSeconds = parsed.song["Offset"]?.toDoubleOrNull(),
                )
            }
            else -> LoadedChart(kiwi.ashley.nicole.beatstudio.core.proto.ChartProto.decode(bytes), name, bpm = null)
        }
    }

    fun loadInfo(uri: Uri): SongInfo = parseInfo(readBytes(uri).decodeToString())

    /** A mod song folder: info.json + chart.bundle (audio.bundle holds Wwise audio we cannot play yet). */
    fun loadSongFolder(treeUri: Uri): LoadedChart {
        val dir = requireNotNull(DocumentFile.fromTreeUri(context, treeUri)) { "Cannot open folder" }
        val chartFile = dir.findFile("chart.bundle") ?: error("No chart.bundle in this folder")
        val info = dir.findFile("info.json")?.let { loadInfo(it.uri) }
        val loaded = loadChart(chartFile.uri)
        // A config.json that cannot be read only loses the colours, not the song.
        val colours = dir.findFile("config.json")?.let { f -> runCatching { SongColours.parseConfig(readBytes(f.uri).decodeToString()) }.getOrNull() }
        val bpm = info?.bpm
        val offset = info?.offset
        if (bpm != null && offset != null) {
            // Our export wrote the offset it moved the notes by: move them back.
            val shift = offset * bpm / 60.0
            return loaded.copy(
                chart = loaded.chart.mapBeats { it - shift },
                audioBundle = dir.findFile("audio.bundle")?.uri,
                sourceName = dir.name ?: loaded.sourceName,
                bpm = bpm,
                offsetSeconds = offset,
                title = info.title ?: loaded.title,
                artist = info.artist ?: loaded.artist,
                offsetBakedIn = false,
                colours = colours,
            )
        }
        return loaded.copy(
            audioBundle = dir.findFile("audio.bundle")?.uri,
            sourceName = dir.name ?: loaded.sourceName,
            bpm = info?.bpm ?: loaded.bpm,
            // Game audio starts on beat 0, so a known BPM comes with a zero offset.
            offsetSeconds = loaded.offsetSeconds ?: info?.bpm?.let { 0.0 },
            title = info?.title ?: loaded.title,
            artist = info?.artist ?: loaded.artist,
            difficulty = info?.difficulty?.let(Difficulty::fromId),
            maxScore = info?.maxScore,
            deluxe = info?.type?.let { it == SongDetails.TYPE_DELUXE },
            colours = colours,
        )
    }

    /**
     * Returns a Uri the player can play. Beatstar audio (an audio bundle, a game cache
     * `__data` file or a raw Wwise .wem) is converted to Ogg Vorbis in the app's cache;
     * anything else is played as it is. Slow for big files: call off the main thread.
     */
    fun prepareAudio(uri: Uri): Uri {
        val head = resolver.openInputStream(uri)?.use { s -> ByteArray(4).also { s.read(it) } } ?: return uri
        val tag = String(head, Charsets.US_ASCII)
        if (tag != "Unit" && tag != "RIFF") return uri
        val bytes = readBytes(uri)
        val fromBundle = bytes.startsWith("UnityFS")
        val wem = if (fromBundle) SoundBank.extractWem(bytes) else bytes
        // An ordinary WAV file is played as it is. A .wem (Wwise Vorbis, PCM with Wwise's extensible
        // fmt chunk, ADPCM or Opus) is turned into an Ogg or a plain WAV that Android can play.
        val isPlainWav = !fromBundle && wem.size > 22 && wem[20].toInt() == 1 && wem[21].toInt() == 0
        if (isPlainWav) return uri
        val codec = WwiseBank.codecName(wem)
        val dir = java.io.File(context.cacheDir, "audio").apply { mkdirs() }
        val cached = dir.listFiles()?.firstOrNull { it.nameWithoutExtension == "%08x".format(wem.contentHashCode()) }
        if (cached != null) return Uri.fromFile(cached)
        val (ext, playable) = WemAudio.toPlayable(wem)
            ?: if (fromBundle) throw IllegalArgumentException("Unsupported .wem codec ($codec)") else return uri
        val out = java.io.File(dir, "%08x.%s".format(wem.contentHashCode(), ext))
        val tmp = java.io.File(dir, out.name + ".tmp")
        tmp.writeBytes(playable)
        tmp.renameTo(out)
        return Uri.fromFile(out)
    }

    private fun parseInfo(json: String): SongInfo {
        val o = JSONObject(json)
        return SongInfo(
            title = o.optString("title").ifBlank { null },
            artist = o.optString("artist").ifBlank { null },
            bpm = o.optDouble("bpm").takeUnless { it.isNaN() },
            difficulty = if (o.has("difficulty")) o.optInt("difficulty") else null,
            offset = o.optDouble("offset").takeUnless { it.isNaN() },
            maxScore = o.optInt("maxScore", 0).takeIf { it > 0 },
            type = o.optString("type").ifBlank { null },
        )
    }

    private fun ByteArray.startsWith(prefix: String): Boolean =
        size >= prefix.length && prefix.indices.all { this[it] == prefix[it].code.toByte() }

    private fun looksLikeMoonscraper(bytes: ByteArray): Boolean {
        val head = bytes.copyOfRange(0, minOf(bytes.size, 256)).decodeToString().trimStart('﻿', ' ', '\r', '\n', '\t')
        return head.startsWith("[Song]") || head.startsWith("[")
    }
}
