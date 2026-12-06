package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.export.SongInfo
import kiwi.ashley.nicole.beatstudio.core.audio.AudioFileKind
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
import kiwi.ashley.nicole.beatstudio.core.hex
import kiwi.ashley.nicole.beatstudio.core.sha256
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.FileCache
import kiwi.ashley.nicole.beatstudio.platform.Files

/** A chart ready to play, with what we know about its song. */
data class LoadedChart(
    val chart: BeatstarChart,
    val sourceName: String,
    /** Null when the source does not say (a chart.bundle without info.json). */
    val bpm: Double?,
    /** Title, artist, difficulty, Deluxe and colours, as far as the source says. */
    val song: SongSettings = SongSettings(),
    val issues: List<ConversionIssue> = emptyList(),
    /** The song folder's audio.bundle, if any. Convert it with [SongLoader.prepareAudio]. */
    val audioBundle: DocRef? = null,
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
    /** info.json `maxScore`: the raw score that the game scales to the difficulty's total. */
    val maxScore: Int? = null,
) {
    /** True when the tempo page must find the tempo or the offset first. */
    val needsTempo: Boolean get() = bpm == null || offsetSeconds == null
}

class SongLoader(private val files: Files, private val cache: FileCache) {
    fun displayName(ref: DocRef): String = files.displayName(ref, fallback = "chart")

    private fun readBytes(ref: DocRef): ByteArray = files.readBytes(ref)

    /**
     * Loads a Moonscraper `.chart`, a Beatstar `chart.bundle`, or raw chart bytes.
     * The format is detected from the content, not the file name.
     */
    fun loadChart(ref: DocRef, railMode: RailMode = RailMode.StartLane): LoadedChart {
        val name = displayName(ref)
        val bytes = readBytes(ref)
        return when {
            AudioFileKind.of(bytes) == AudioFileKind.UnityBundle -> LoadedChart(ChartBundle.readChart(bytes), name, bpm = null, offsetBakedIn = true)
            looksLikeMoonscraper(bytes) -> {
                val text = bytes.decodeToString()
                val parsed = MoonscraperChart.parse(text)
                val result = MoonscraperConverter.convert(parsed, ConversionOptions(railMode = railMode, keepTempoChanges = true))
                LoadedChart(
                    chart = result.chart,
                    sourceName = name,
                    bpm = result.bpm.takeIf { result.hasTempo },
                    tempoChanges = result.tempoChanges,
                    song = SongSettings(title = parsed.song["Name"], artist = parsed.song["Artist"]),
                    issues = result.issues,
                    offsetSeconds = parsed.song["Offset"]?.toDoubleOrNull(),
                )
            }
            else -> LoadedChart(kiwi.ashley.nicole.beatstudio.core.proto.ChartProto.decode(bytes), name, bpm = null)
        }
    }

    fun loadInfo(ref: DocRef): SongInfo = SongInfo.parse(readBytes(ref).decodeToString())

    /** A mod song folder: info.json + chart.bundle (audio.bundle holds Wwise audio we cannot play yet). */
    fun loadSongFolder(folder: DocRef): LoadedChart {
        val dir = files.list(folder)
        val chartFile = dir["chart.bundle"] ?: error("No chart.bundle in this folder")
        val info = dir[SongExport.INFO_FILE]?.let { loadInfo(it.ref) }
        val loaded = loadChart(chartFile.ref)
        // A config.json that cannot be read only loses the colours, not the song.
        val colours = dir["config.json"]?.let { f -> runCatching { SongColours.parseConfig(files.readText(f.ref)) }.getOrNull() }
        val audioBundle = dir["audio.bundle"]?.ref
        val folderName = files.folderName(folder)
        val song = (info?.settings ?: SongSettings()).copy(colours = colours).or(loaded.song)
        val bpm = info?.bpm
        val offset = info?.offset
        if (bpm != null && offset != null) {
            // Our export wrote the offset it moved the notes by: move them back.
            val shift = offset * bpm / 60.0
            return loaded.copy(
                chart = loaded.chart.mapBeats { it - shift },
                audioBundle = audioBundle,
                sourceName = folderName ?: loaded.sourceName,
                bpm = bpm,
                offsetSeconds = offset,
                song = song,
                offsetBakedIn = false,
            )
        }
        return loaded.copy(
            audioBundle = audioBundle,
            sourceName = folderName ?: loaded.sourceName,
            bpm = info?.bpm ?: loaded.bpm,
            // Game audio starts on beat 0, so a known BPM comes with a zero offset.
            offsetSeconds = loaded.offsetSeconds ?: info?.bpm?.let { 0.0 },
            song = song,
            maxScore = info?.maxScore,
        )
    }

    /**
     * Returns a file the player can play. Beatstar audio (an audio bundle, a game cache `__data`
     * file or a raw Wwise .wem) is converted to Ogg Vorbis in the app's cache; anything else is
     * played as it is. Slow for big files: call off the main thread.
     */
    fun prepareAudio(ref: DocRef): DocRef {
        val kind = files.head(ref, AudioFileKind.HEAD_BYTES)?.let(AudioFileKind::of) ?: return ref
        if (kind == AudioFileKind.Other) return ref
        val bytes = readBytes(ref)
        val fromBundle = kind == AudioFileKind.UnityBundle
        val wem = if (fromBundle) SoundBank.extractWem(bytes) else bytes
        // An ordinary WAV file is played as it is. A .wem (Wwise Vorbis, PCM with Wwise's extensible
        // fmt chunk, ADPCM or Opus) is turned into an Ogg or a plain WAV that the platform can play.
        val isPlainWav = !fromBundle && wem.size > 22 && wem[20].toInt() == 1 && wem[21].toInt() == 0
        if (isPlainWav) return ref
        val codec = WwiseBank.codecName(wem)
        val key = sha256(wem).joinToString("") { hex(it.toInt() and 0xFF, 2) }.take(32)
        cache.find(AUDIO_CACHE, key)?.let { return it }
        val (ext, playable) = WemAudio.toPlayable(wem)
            ?: if (fromBundle) throw IllegalArgumentException("Unsupported .wem codec ($codec)") else return ref
        // Keep the most recently used conversions only.
        return cache.put(AUDIO_CACHE, "$key.$ext", playable, keep = AUDIO_CACHE_FILES)
    }

    private companion object {
        const val AUDIO_CACHE = "audio"
        const val AUDIO_CACHE_FILES = 12
    }

    private fun looksLikeMoonscraper(bytes: ByteArray): Boolean {
        val head = bytes.copyOfRange(0, minOf(bytes.size, 256)).decodeToString().trimStart('﻿', ' ', '\r', '\n', '\t')
        return head.startsWith("[")
    }
}
