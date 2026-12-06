package kiwi.ashley.nicole.beatstudio.export

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kiwi.ashley.nicole.beatstudio.core.audio.AudioFileKind
import kiwi.ashley.nicole.beatstudio.core.audio.PcmWem
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbisWriter
import kiwi.ashley.nicole.beatstudio.core.audio.Resampler
import kiwi.ashley.nicole.beatstudio.core.audio.SoundBank
import kiwi.ashley.nicole.beatstudio.core.audio.WemAudio
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
import kiwi.ashley.nicole.beatstudio.core.export.ArtworkBundle
import kiwi.ashley.nicole.beatstudio.core.export.SongDetails
import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.InstalledApp
import kiwi.ashley.nicole.beatstudio.platform.InstalledApps
import kiwi.ashley.nicole.beatstudio.platform.PlatformServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the export needs from the player: the chart, its tempo and the music. */
data class ExportInput(
    val chart: BeatstarChart,
    val bpm: Double,
    /** Audio time of beat 0, in seconds. */
    val offsetSeconds: Double,
    /** Title, artist, difficulty, Deluxe, song id and colours as set in the player. */
    val song: SongSettings,
    /** The music file as the user picked it (before any conversion for playback). */
    val musicUri: DocRef?,
    val musicName: String?,
    /** From the song project: the cover and the default-tables choice. */
    val artworkUri: DocRef? = null,
    val useDefaultTimelines: Boolean? = null,
)

class ExportViewModel(private val platform: PlatformServices) : ViewModel() {
    private val prefs = platform.settings("export")
    private val files = platform.files
    private val apps = platform.apps
    private val artwork = ArtworkEncoder(platform.images)

    var input by mutableStateOf<ExportInput?>(null); private set
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var idText by mutableStateOf("")
    var difficulty by mutableStateOf(Difficulty.Normal); private set
    /** Deluxe chart (diagonal swipes, rails); info.json type `Promode`. */
    var deluxe by mutableStateOf(false); private set
    /** Replace the chart's speeds and perfect sizes with the defaults of [difficulty]. */
    var useDefaultTimelines by mutableStateOf(false); private set

    var picture by mutableStateOf<DocRef?>(null); private set
    var pictureName by mutableStateOf<String?>(null); private set

    var songsFolder by mutableStateOf(prefs.getString(KEY_SONGS)?.let(::DocRef)); private set
    var songsFolderName by mutableStateOf(prefs.getString(KEY_SONGS_NAME)); private set

    /** The game app opened by [exportAndPlay], chosen once and remembered. Null where other apps cannot be started. */
    var game by mutableStateOf(prefs.getString(KEY_GAME)?.takeIf { apps != null }?.let { InstalledApp(it, prefs.getString(KEY_GAME_NAME) ?: it) }); private set

    var busy by mutableStateOf(false); private set
    var status by mutableStateOf<String?>(null); private set
    /** How far the running export is, from 0 to 1 (shown as a progress bar while [busy]). */
    var progress by mutableStateOf(0f); private set
    var error by mutableStateOf<String?>(null); private set
    var warnings by mutableStateOf<List<String>>(emptyList()); private set

    val id: Int? get() = idText.trim().toIntOrNull()?.takeIf { it > 0 }
    val canExport: Boolean
        get() = input != null && !busy && songsFolder != null && title.isNotBlank() && id != null &&
            input?.musicUri != null

    fun start(newInput: ExportInput) {
        input = newInput
        val song = newInput.song
        title = song.title?.takeUnless { it == "New chart" }.orEmpty()
        artist = song.artist.orEmpty()
        idText = (song.songId ?: rememberedId(title, artist) ?: SongDetails.randomId()).toString()
        val defaults = SongExport.defaultTimelinesOf(newInput.chart)
        useDefaultTimelines = newInput.useDefaultTimelines ?: (defaults != null)
        picture = newInput.artworkUri
        pictureName = newInput.artworkUri?.let { files.displayName(it) }
        deluxe = song.deluxe ?: SongExport.needsDeluxe(newInput.chart)
        (song.difficulty ?: defaults)?.let { difficulty = it }
        if (game == null) game = defaultGame()
        status = null
        error = null
        warnings = emptyList()
    }

    fun newId() {
        idText = SongDetails.randomId().toString()
    }

    fun pickSongsFolder(uri: DocRef) {
        files.keepAccess(uri)
        songsFolder = uri
        songsFolderName = files.folderName(uri) ?: uri.value.substringAfterLast('/')
        prefs.edit {
            putString(KEY_SONGS, uri.value)
            putString(KEY_SONGS_NAME, songsFolderName)
        }
    }

    /**
     * Installed apps that look like Beatstar builds (the label or package mentions "beat"), the
     * chosen one first. The mod builds have no fixed package name, so the user picks one once.
     */
    fun gameCandidates(): List<InstalledApp> {
        val all = allApps()
        val beat = all.filter { "beat" in it.label.lowercase() || "beat" in it.id.lowercase() }
        val chosen = game?.let { g -> all.firstOrNull { it.id == g.id } }
        return (listOfNotNull(chosen) + beat).distinctBy { it.id }
    }

    /** Before the user picks one: the Beatstar replacement mod, when it is installed under the official package. */
    private fun defaultGame(): InstalledApp? = apps?.find(BEATSTAR_PACKAGE)

    /** Every app that can be started, for when the game is not found by [gameCandidates]. */
    fun allApps(): List<InstalledApp> = apps?.launchable().orEmpty()

    fun pickGame(app: InstalledApp) {
        game = app
        prefs.edit {
            putString(KEY_GAME, app.id)
            putString(KEY_GAME_NAME, app.label)
        }
    }

    /** The platform can start the game after an export (see [InstalledApps]). */
    val canPlayGame: Boolean get() = apps != null

    val canExportAndPlay: Boolean get() = canExport && game != null

    /** Exports like [export], then opens the game so the song can be tried at once. */
    fun exportAndPlay() {
        val app = game ?: return
        export { launchGame(app) }
    }

    /**
     * Opens the game. Returns false (and sets [error]) when it is not installed any more. The game
     * reads the songs folder when it starts. If it is already running, the Beatstar mod reloads the
     * songs when "Support" is tapped in its menu.
     */
    private fun launchGame(app: InstalledApp): Boolean {
        val installed = apps ?: return false
        if (installed.find(app.id) == null) {
            error = "${app.label} is not installed. Choose the game again."
            return false
        }
        return try {
            installed.launch(app.id).also { if (!it) error = "Could not open ${app.label}" }
        } catch (e: Exception) {
            error = "Could not open ${app.label}: ${e.message ?: e}"
            false
        }
    }

    /** Builds the song folder and writes it into the songs folder, then calls [onDone] if it worked. */
    fun export(onDone: (() -> Unit)? = null) {
        if (busy) return
        val inp = input ?: return
        val tree = songsFolder ?: return
        val songId = id ?: return
        busy = true
        error = null
        warnings = emptyList()
        status = "Preparing the audio..."
        progress = 0f
        val details = SongDetails(title.trim(), artist.trim(), songId, difficulty, if (deluxe) SongDetails.TYPE_DELUXE else SongDetails.TYPE_REGULAR)
        val pic = picture
        val defaultTimelines = useDefaultTimelines
        viewModelScope.launch {
            try {
                val folder = withContext(Dispatchers.Default) {
                    val audio = gameAudio(inp)
                    report("Making the cover...", 0.95f)
                    val artwork = ArtworkBundle.write(
                        if (pic != null) artwork.fromPicture(pic) else artwork.placeholder(details.title, details.artist),
                    )
                    val chart = if (defaultTimelines) SongExport.withDefaultTimelines(inp.chart, details.difficulty) else inp.chart
                    SongExport.build(chart, inp.bpm, inp.offsetSeconds, details, WwiseBank.writeBundle(audio.wem), artwork, audioAligned = audio.aligned, colours = inp.song.colours)
                }
                status = "Writing the song..."
                val name = SongExport.folderName(details)
                withContext(Dispatchers.IO) { writeFolder(tree, name, folder.files) }
                progress = 1f
                prefs.edit { putInt(idKey(details.title, details.artist), songId) }
                warnings = folder.warnings
                status = "Exported to ${songsFolderName ?: "the songs folder"}/$name"
                onDone?.invoke()
            } catch (e: Exception) {
                status = null
                error = "Export failed: ${e.message ?: e}"
            } finally {
                busy = false
            }
        }
    }

    /** Sets [status] and [progress] (never backwards) from a worker thread. */
    private fun report(text: String?, value: Float) {
        viewModelScope.launch(Dispatchers.Main) {
            if (busy) {
                if (text != null) status = text
                progress = maxOf(progress, value)
            }
        }
    }

    // --- work, off the main thread ---

    /** The song's `.wem`, and whether it already holds the offset as silence (see [SongExport.wholeBeatAlignment]). */
    private class GameAudio(val wem: ByteArray, val aligned: Boolean)

    private suspend fun gameAudio(inp: ExportInput): GameAudio {
        val uri = requireNotNull(inp.musicUri) { "Load the music in the player first" }
        beatstarWem(uri)?.let { return GameAudio(it, aligned = false) }
        report("Decoding the music...", 0f)
        var decoded: DecodedAudio? = platform.audioDecoder.decodeAll(uri) { p -> report(null, 0.5f * p) }
        val channels = decoded!!.channels
        val inRate = decoded.sampleRate
        // Audio we write ourselves takes the offset (a little silence in front), so the notes
        // only move by whole beats and stay on the grid when the song is opened again.
        val silence = SongExport.wholeBeatAlignment(inp.bpm, inp.offsetSeconds).second
        // Each step drops the copy before it, so at most two copies of the song are in memory.
        return if (platform.vorbis.available) {
            // Wwise Vorbis like the community converter makes: 44.1 kHz stereo, libvorbis quality 0.4.
            report("Converting to 44.1 kHz...", 0.5f)
            var pcm: ByteArray? = Resampler.resample(decoded.pcm, channels, inRate, VORBIS_RATE) { p -> report(null, 0.5f + 0.1f * p) }
            decoded = null
            report("Encoding the music...", 0.6f)
            val ogg = platform.vorbis.encode(
                pcm!!, channels, VORBIS_RATE, VORBIS_QUALITY, outChannels = 2,
                silenceFrames = SongExport.padFrames(silence, VORBIS_RATE),
            ) { p -> report(null, 0.6f + 0.35f * p) }
            pcm = null
            GameAudio(WwiseVorbisWriter.fromOgg(ogg), aligned = true)
        } else {
            report("Converting to 48 kHz...", 0.5f)
            val rate = Resampler.GAME_RATE
            var pcm: ByteArray? = Resampler.resample(decoded.pcm, channels, inRate, rate) { p -> report(null, 0.5f + 0.4f * p) }
            decoded = null
            pcm = SongExport.padPcm(pcm!!, channels, rate, silence)
            GameAudio(PcmWem.build(pcm, channels, rate), aligned = true)
        }
    }

    /** The .wem inside Wwise audio (an audio bundle or any .wem), or null for other files. */
    private fun beatstarWem(uri: DocRef): ByteArray? =
        when (files.head(uri, AudioFileKind.HEAD_BYTES)?.let(AudioFileKind::of)) {
            AudioFileKind.UnityBundle -> SoundBank.extractWem(files.readBytes(uri))
            AudioFileKind.Riff -> WemAudio.forGame(files.readBytes(uri))
            else -> null
        }

    /** Writes the song folder file by file through `.part` copies, `info.json` last, so the game never sees a half-written song. */
    private fun writeFolder(tree: DocRef, name: String, songFiles: Map<String, ByteArray>) {
        val dir = files.makeFolder(tree, name)
        val existing = files.list(dir)
        for ((fileName, bytes) in songFiles.entries.sortedBy { it.key == SongExport.INFO_FILE }) files.write(dir, fileName, bytes, existing)
    }

    private fun idKey(title: String, artist: String) = "id:" + artist.trim().lowercase() + "|" + title.trim().lowercase()

    private fun rememberedId(title: String, artist: String): Int? =
        prefs.getInt(idKey(title, artist), 0).takeIf { it > 0 && title.isNotBlank() }


    private companion object {
        const val VORBIS_RATE = 44100
        const val VORBIS_QUALITY = 0.4f
        const val KEY_SONGS = "songsFolder"
        const val KEY_SONGS_NAME = "songsFolderName"
        const val KEY_GAME = "gamePackage"
        const val KEY_GAME_NAME = "gameName"
        /** The Beatstar replacement mod keeps the official game's package. */
        const val BEATSTAR_PACKAGE = "com.spaceapegames.beatstar"
    }
}
