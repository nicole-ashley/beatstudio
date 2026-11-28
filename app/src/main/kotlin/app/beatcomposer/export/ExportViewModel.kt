package app.beatcomposer.export

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.beatcomposer.core.audio.AdpcmWem
import app.beatcomposer.core.audio.OpusWem
import app.beatcomposer.core.audio.PcmWem
import app.beatcomposer.core.audio.Resampler
import app.beatcomposer.core.audio.SoundBank
import app.beatcomposer.core.audio.WwiseBank
import app.beatcomposer.core.export.ArtworkBundle
import app.beatcomposer.core.export.SongDetails
import app.beatcomposer.core.export.SongExport
import app.beatcomposer.core.model.BeatstarChart
import app.beatcomposer.core.model.Difficulty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the export needs from the player: the chart, its tempo and the music. */
data class ExportInput(
    val chart: BeatstarChart,
    val bpm: Double,
    /** Audio time of beat 0, in seconds. */
    val offsetSeconds: Double,
    val title: String?,
    val artist: String?,
    /** The music file as the user picked it (before any conversion for playback). */
    val musicUri: Uri?,
    val musicName: String?,
    /** The difficulty chosen in the player, if any. */
    val difficulty: Difficulty? = null,
    /** Deluxe as chosen in the player. */
    val deluxe: Boolean? = null,
    /** From the song project: the id of the last export, the cover and the default-tables choice. */
    val songId: Int? = null,
    val artworkUri: Uri? = null,
    val useDefaultTimelines: Boolean? = null,
)

/** Where the song audio comes from. */
enum class AudioSource {
    /** The music loaded in the player: reused as is when it is Beatstar audio, else encoded as [MusicCodec]. */
    Music,

    /** A .wem file made with Wwise (Wwise Vorbis, like the converter site expects). */
    WemFile,

    /** The audio.bundle of another song folder. */
    AudioBundle,
}

/** How the export writes music that is not Beatstar audio already (all at 48 kHz, the game's rate). */
enum class MusicCodec(val label: String) {
    PlatinumAdpcm("ADPCM"),
    ImaAdpcm("IMA ADPCM"),
    Opus("Opus"),
    Pcm("PCM"),
}

/** An installed app that "Export & play" can open: the modded Beatstar or Beatclone. */
data class GameApp(val packageName: String, val label: String)

class ExportViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("export", Context.MODE_PRIVATE)

    var input by mutableStateOf<ExportInput?>(null); private set
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var idText by mutableStateOf("")
    var difficulty by mutableStateOf(Difficulty.Normal); private set
    /** Deluxe chart (diagonal swipes, rails); info.json type `Promode`. */
    var deluxe by mutableStateOf(false); private set
    /** Replace the chart's speeds and perfect sizes with the defaults of [difficulty]. */
    var useDefaultTimelines by mutableStateOf(false)
    /** The difficulty whose default tables the chart already has, or null if its values are its own. */
    var chartDefaults by mutableStateOf<Difficulty?>(null); private set

    var audioSource by mutableStateOf(AudioSource.Music)
    /** How to write the music in the player when it is not Beatstar audio. */
    var musicCodec by mutableStateOf(MusicCodec.PlatinumAdpcm)
    val opusAvailable: Boolean by lazy { OpusEncoder.isAvailable() }
    var audioFile by mutableStateOf<Uri?>(null); private set
    var audioFileName by mutableStateOf<String?>(null); private set

    var picture by mutableStateOf<Uri?>(null); private set
    var pictureName by mutableStateOf<String?>(null); private set

    var songsFolder by mutableStateOf(prefs.getString(KEY_SONGS, null)?.let(Uri::parse)); private set
    var songsFolderName by mutableStateOf(prefs.getString(KEY_SONGS_NAME, null)); private set

    /** The game app opened by [exportAndPlay], chosen once and remembered. */
    var game by mutableStateOf(prefs.getString(KEY_GAME, null)?.let { GameApp(it, prefs.getString(KEY_GAME_NAME, null) ?: it) }); private set

    var busy by mutableStateOf(false); private set
    var status by mutableStateOf<String?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var warnings by mutableStateOf<List<String>>(emptyList()); private set

    val id: Int? get() = idText.trim().toIntOrNull()?.takeIf { it > 0 }
    val canExport: Boolean
        get() = input != null && !busy && songsFolder != null && title.isNotBlank() && id != null &&
            (audioSource == AudioSource.Music && input?.musicUri != null || audioSource != AudioSource.Music && audioFile != null)

    fun start(newInput: ExportInput) {
        input = newInput
        title = newInput.title?.takeUnless { it == "New chart" }.orEmpty()
        artist = newInput.artist.orEmpty()
        idText = (newInput.songId ?: rememberedId(title, artist) ?: SongDetails.randomId()).toString()
        val defaults = SongExport.defaultTimelinesOf(newInput.chart)
        chartDefaults = defaults
        useDefaultTimelines = newInput.useDefaultTimelines ?: (defaults != null)
        picture = newInput.artworkUri
        pictureName = newInput.artworkUri?.let(::displayName)
        deluxe = newInput.deluxe ?: SongExport.needsDeluxe(newInput.chart)
        (newInput.difficulty ?: defaults)?.let { difficulty = it }
        audioSource = AudioSource.Music
        if (game == null) game = defaultGame()
        status = null
        error = null
        warnings = emptyList()
    }

    fun newId() {
        idText = SongDetails.randomId().toString()
    }

    fun pickAudioFile(uri: Uri) {
        audioFile = uri
        audioFileName = displayName(uri)
    }

    fun pickPicture(uri: Uri?) {
        picture = uri
        pictureName = uri?.let(::displayName)
    }

    fun pickSongsFolder(uri: Uri) {
        keepAccess(uri, write = true)
        songsFolder = uri
        songsFolderName = DocumentFile.fromTreeUri(getApplication(), uri)?.name ?: uri.lastPathSegment
        prefs.edit().putString(KEY_SONGS, uri.toString()).putString(KEY_SONGS_NAME, songsFolderName).apply()
    }

    /**
     * Installed apps that look like Beatstar builds (the label or package mentions "beat"), the
     * chosen one first. The mod builds have no fixed package name, so the user picks one once.
     */
    fun gameCandidates(): List<GameApp> {
        val pm = getApplication<Application>().packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val own = getApplication<Application>().packageName
        val all = pm.queryIntentActivities(launcher, 0)
            .map { GameApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.packageName != own }
            .distinctBy { it.packageName }
        val beat = all.filter { "beat" in it.label.lowercase() || "beat" in it.packageName.lowercase() }
        val chosen = game?.let { g -> all.firstOrNull { it.packageName == g.packageName } }
        return (listOfNotNull(chosen) + beat.sortedBy { it.label.lowercase() }).distinctBy { it.packageName }
    }

    /** Before the user picks one: the Beatstar replacement mod, when it is installed under the official package. */
    private fun defaultGame(): GameApp? {
        val pm = getApplication<Application>().packageManager
        if (pm.getLaunchIntentForPackage(BEATSTAR_PACKAGE) == null) return null
        val label = try {
            pm.getApplicationLabel(pm.getApplicationInfo(BEATSTAR_PACKAGE, 0)).toString()
        } catch (e: Exception) {
            "Beatstar"
        }
        return GameApp(BEATSTAR_PACKAGE, label)
    }

    /** Every launchable app, for when the game is not found by [gameCandidates]. */
    fun allApps(): List<GameApp> {
        val pm = getApplication<Application>().packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val own = getApplication<Application>().packageName
        return pm.queryIntentActivities(launcher, 0)
            .map { GameApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.packageName != own }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun pickGame(app: GameApp) {
        game = app
        prefs.edit().putString(KEY_GAME, app.packageName).putString(KEY_GAME_NAME, app.label).apply()
    }

    val canExportAndPlay: Boolean get() = canExport && game != null

    /** Exports like [export], then opens the game so the song can be tried at once. */
    fun exportAndPlay() {
        val app = game ?: return
        export { launchGame(app) }
    }

    /** Opens the game. Returns false (and sets [error]) when it is not installed any more. */
    private fun launchGame(app: GameApp): Boolean {
        val context = getApplication<Application>()
        val intent = context.packageManager.getLaunchIntentForPackage(app.packageName)
        if (intent == null) {
            error = "${app.label} is not installed. Choose the game again."
            return false
        }
        // The game reads the songs folder when it starts. If it is already running, the Beatstar mod
        // reloads the songs when "Support" is tapped in its menu.
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            error = "Could not open ${app.label}: ${e.message ?: e}"
            false
        }
    }

    /** Builds the song folder and writes it into the songs folder, then calls [onDone] if it worked. */
    fun export(onDone: (() -> Unit)? = null) {
        val inp = input ?: return
        val tree = songsFolder ?: return
        val songId = id ?: return
        busy = true
        error = null
        warnings = emptyList()
        status = "Preparing the audio..."
        val details = SongDetails(title.trim(), artist.trim(), songId, difficulty, if (deluxe) SongDetails.TYPE_DELUXE else SongDetails.TYPE_REGULAR)
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val notes = mutableListOf<String>()
                    val audio = audioBundle(inp, notes)
                    status = "Writing the song..."
                    val artwork = artworkBundle(details)
                    val chart = if (useDefaultTimelines) SongExport.withDefaultTimelines(inp.chart, difficulty) else inp.chart
                    val folder = SongExport.build(chart, inp.bpm, inp.offsetSeconds, details, audio, artwork, audioAligned = audioAligned)
                    val name = SongExport.folderName(details)
                    writeFolder(tree, name, folder.files)
                    name to (notes + folder.warnings)
                }
                prefs.edit().putInt(idKey(details.title, details.artist), songId).apply()
                warnings = result.second
                status = "Exported to ${songsFolderName ?: "the songs folder"}/${result.first}"
                onDone?.invoke()
            } catch (e: Exception) {
                status = null
                error = "Export failed: ${e.message ?: e}"
            } finally {
                busy = false
            }
        }
    }

    /** Writes only the .wem the export would use, for testing elsewhere. */
    fun saveWem(target: Uri) {
        val inp = input ?: return
        busy = true
        error = null
        status = "Preparing the audio..."
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val wem = wem(inp, mutableListOf())
                    write(target, wem)
                }
                status = "Saved the .wem"
            } catch (e: Exception) {
                status = null
                error = "Could not save the .wem: ${e.message ?: e}"
            } finally {
                busy = false
            }
        }
    }

    // --- work, off the main thread ---

    /** The last [wem] padded the audio with the offset (see [SongExport.wholeBeatAlignment]). */
    @Volatile
    private var audioAligned = false

    private fun wem(inp: ExportInput, notes: MutableList<String>): ByteArray = when (audioSource.also { audioAligned = false }) {
        AudioSource.WemFile -> read(requireNotNull(audioFile) { "Choose a .wem file" }).also {
            require(WwiseBank.isWem(it)) { "This file is not a .wem" }
            notes += "Audio: ${WwiseBank.codecName(it)} .wem from ${audioFileName ?: "file"}."
        }
        AudioSource.AudioBundle -> SoundBank.extractWem(read(requireNotNull(audioFile) { "Choose an audio.bundle" })).also {
            notes += "Audio: ${WwiseBank.codecName(it)} from ${audioFileName ?: "audio.bundle"}."
        }
        AudioSource.Music -> {
            val uri = requireNotNull(inp.musicUri) { "Load the music in the player first" }
            val beatstar = beatstarWem(uri)
            if (beatstar != null) {
                notes += "Audio: ${WwiseBank.codecName(beatstar)} reused from ${inp.musicName ?: "the music file"}."
                beatstar
            } else {
                val decoded = AudioDecoder.decode(getApplication(), uri) { p -> status = "Decoding the music... ${(p * 100).toInt()}%" }
                val codec = musicCodec
                notes += "Audio: %s .wem (experimental), %.0f s, %s, from %d Hz to 48 kHz.".format(
                    codec.label, decoded.seconds, if (decoded.channels == 2) "stereo" else "mono", decoded.sampleRate,
                )
                status = "Converting to 48 kHz..."
                val rate = Resampler.GAME_RATE
                val resampled = Resampler.resample(decoded.pcm, decoded.channels, decoded.sampleRate, rate) { p ->
                    status = "Converting to 48 kHz... ${(p * 100).toInt()}%"
                }
                // Audio we write ourselves takes the offset (a little silence in front), so the notes
                // only move by whole beats and stay on the grid when the song is opened again.
                val silence = SongExport.wholeBeatAlignment(inp.bpm, inp.offsetSeconds).second
                audioAligned = true
                val pcm = SongExport.padPcm(resampled, decoded.channels, rate, silence)
                status = "Encoding ${codec.label}..."
                when (codec) {
                    MusicCodec.Pcm -> PcmWem.build(pcm, decoded.channels, rate)
                    MusicCodec.PlatinumAdpcm, MusicCodec.ImaAdpcm -> {
                        val adpcm = if (codec == MusicCodec.PlatinumAdpcm) AdpcmWem.Codec.Platinum else AdpcmWem.Codec.Ima
                        AdpcmWem.build(adpcm, pcm, decoded.channels, rate) { p -> status = "Encoding ${codec.label}... ${(p * 100).toInt()}%" }
                    }
                    MusicCodec.Opus -> {
                        val opus = OpusEncoder.encode(pcm, decoded.channels) { p -> status = "Encoding Opus... ${(p * 100).toInt()}%" }
                        OpusWem.build(opus.packets, decoded.channels, pcm.size / (2L * decoded.channels), opus.preSkip)
                    }
                }
            }
        }
    }

    private fun audioBundle(inp: ExportInput, notes: MutableList<String>): ByteArray = WwiseBank.writeBundle(wem(inp, notes))

    /** The .wem inside Beatstar audio (an audio bundle or a Wwise Vorbis .wem), or null for other files. */
    private fun beatstarWem(uri: Uri): ByteArray? {
        val head = getApplication<Application>().contentResolver.openInputStream(uri)?.use { s ->
            ByteArray(24).also { b -> var n = 0; while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r } }
        } ?: return null
        val tag = String(head, 0, 4, Charsets.US_ASCII)
        if (tag == "Unit") return SoundBank.extractWem(read(uri))
        if (tag == "RIFF" && (head[20].toInt() and 0xff) == 0xff && (head[21].toInt() and 0xff) == 0xff) return read(uri)
        return null
    }

    /** The cover: the chosen picture, or a plain one with the title. */
    private fun artworkBundle(details: SongDetails): ByteArray {
        status = "Making the cover..."
        val pic = picture
        val etc1 = if (pic != null) ArtworkEncoder.fromPicture(getApplication(), pic) else ArtworkEncoder.placeholder(details.title, details.artist)
        return ArtworkBundle.write(etc1)
    }

    private fun writeFolder(tree: Uri, name: String, files: Map<String, ByteArray>) {
        val context = getApplication<Application>()
        val root = DocumentFile.fromTreeUri(context, tree) ?: throw IllegalStateException("Cannot open the songs folder")
        val dir = root.findFile(name)?.takeIf { it.isDirectory } ?: root.createDirectory(name)
            ?: throw IllegalStateException("Cannot create the folder $name")
        for ((fileName, bytes) in files) {
            val file = dir.findFile(fileName) ?: dir.createFile("application/octet-stream", fileName)
                ?: throw IllegalStateException("Cannot create $fileName")
            if (file.name != fileName) file.renameTo(fileName)
            write(file.uri, bytes)
        }
    }

    private fun read(uri: Uri): ByteArray =
        requireNotNull(getApplication<Application>().contentResolver.openInputStream(uri)) { "Cannot open $uri" }.use { it.readBytes() }

    private fun write(uri: Uri, bytes: ByteArray) {
        requireNotNull(getApplication<Application>().contentResolver.openOutputStream(uri, "wt")) { "Cannot write $uri" }.use { it.write(bytes) }
    }

    // --- helpers ---

    private fun keepAccess(uri: Uri, write: Boolean) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or (if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        try {
            getApplication<Application>().contentResolver.takePersistableUriPermission(uri, flags)
        } catch (e: SecurityException) {
            // Not persistable: it still works until the app restarts.
        }
    }

    private fun displayName(uri: Uri): String {
        getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { return it }
        }
        return uri.lastPathSegment ?: "file"
    }

    private fun idKey(title: String, artist: String) = "id:" + artist.trim().lowercase() + "|" + title.trim().lowercase()

    private fun rememberedId(title: String, artist: String): Int? =
        prefs.getInt(idKey(title, artist), 0).takeIf { it > 0 && title.isNotBlank() }

    /** Suggested file name for [saveWem]. */
    val wemName: String get() = (title.ifBlank { "song" }).replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".wem"

    private companion object {
        const val KEY_SONGS = "songsFolder"
        const val KEY_SONGS_NAME = "songsFolderName"
        const val KEY_GAME = "gamePackage"
        const val KEY_GAME_NAME = "gameName"
        /** The Beatstar replacement mod keeps the official game's package. */
        const val BEATSTAR_PACKAGE = "com.spaceapegames.beatstar"
    }
}
