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
import app.beatcomposer.core.audio.PcmWem
import app.beatcomposer.core.audio.WwiseVorbisWriter
import app.beatcomposer.core.audio.Resampler
import app.beatcomposer.core.audio.SoundBank
import app.beatcomposer.core.audio.WemAudio
import app.beatcomposer.core.audio.WwiseBank
import app.beatcomposer.core.export.ArtworkBundle
import app.beatcomposer.core.export.SongDetails
import app.beatcomposer.core.export.SongColours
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
    val colours: SongColours? = null,
)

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
    var useDefaultTimelines by mutableStateOf(false); private set

    /** True when the player's music is not Wwise audio, so the export converts it (Wwise Vorbis, or PCM without the encoder) (null: not checked yet). */
    var musicNeedsConversion by mutableStateOf<Boolean?>(null); private set

    var picture by mutableStateOf<Uri?>(null); private set
    var pictureName by mutableStateOf<String?>(null); private set

    var songsFolder by mutableStateOf(prefs.getString(KEY_SONGS, null)?.let(Uri::parse)); private set
    var songsFolderName by mutableStateOf(prefs.getString(KEY_SONGS_NAME, null)); private set

    /** The game app opened by [exportAndPlay], chosen once and remembered. */
    var game by mutableStateOf(prefs.getString(KEY_GAME, null)?.let { GameApp(it, prefs.getString(KEY_GAME_NAME, null) ?: it) }); private set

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
        title = newInput.title?.takeUnless { it == "New chart" }.orEmpty()
        artist = newInput.artist.orEmpty()
        idText = (newInput.songId ?: rememberedId(title, artist) ?: SongDetails.randomId()).toString()
        val defaults = SongExport.defaultTimelinesOf(newInput.chart)
        useDefaultTimelines = newInput.useDefaultTimelines ?: (defaults != null)
        picture = newInput.artworkUri
        pictureName = newInput.artworkUri?.let(::displayName)
        deluxe = newInput.deluxe ?: SongExport.needsDeluxe(newInput.chart)
        (newInput.difficulty ?: defaults)?.let { difficulty = it }
        musicNeedsConversion = null
        newInput.musicUri?.let { uri ->
            viewModelScope.launch {
                musicNeedsConversion = withContext(Dispatchers.IO) { runCatching { beatstarWem(uri) == null }.getOrNull() }
            }
        }
        if (game == null) game = defaultGame()
        status = null
        error = null
        warnings = emptyList()
    }

    fun newId() {
        idText = SongDetails.randomId().toString()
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
        progress = 0f
        val details = SongDetails(title.trim(), artist.trim(), songId, difficulty, if (deluxe) SongDetails.TYPE_DELUXE else SongDetails.TYPE_REGULAR)
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val notes = mutableListOf<String>()
                    val audio = audioBundle(inp, notes)
                    status = "Writing the song..."
                    progress = maxOf(progress, 0.95f)
                    val artwork = artworkBundle(details)
                    val chart = if (useDefaultTimelines) SongExport.withDefaultTimelines(inp.chart, difficulty) else inp.chart
                    val folder = SongExport.build(chart, inp.bpm, inp.offsetSeconds, details, audio, artwork, audioAligned = audioAligned, colours = inp.colours)
                    val name = SongExport.folderName(details)
                    writeFolder(tree, name, folder.files)
                    progress = 1f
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

    // --- work, off the main thread ---

    /** The last [wem] padded the audio with the offset (see [SongExport.wholeBeatAlignment]). */
    @Volatile
    private var audioAligned = false

    private fun wem(inp: ExportInput, notes: MutableList<String>): ByteArray {
        audioAligned = false
        val uri = requireNotNull(inp.musicUri) { "Load the music in the player first" }
        val beatstar = beatstarWem(uri)
        return if (beatstar != null) {
            notes += "Audio: ${WwiseBank.codecName(beatstar)} reused from ${inp.musicName ?: "the music file"}."
            beatstar
        } else {
            val decoded = AudioDecoder.decode(getApplication(), uri) { p -> status = "Decoding the music..."; progress = 0.5f * p }
            // Audio we write ourselves takes the offset (a little silence in front), so the notes
            // only move by whole beats and stay on the grid when the song is opened again.
            val silence = SongExport.wholeBeatAlignment(inp.bpm, inp.offsetSeconds).second
            val layout = if (decoded.channels == 2) "stereo" else "mono"
            if (VorbisEncoder.available) {
                // Wwise Vorbis like the community converter makes: 44.1 kHz stereo, libvorbis quality 0.4.
                notes += "Audio: Wwise Vorbis .wem, %.0f s, %s, from %d Hz to 44.1 kHz.".format(decoded.seconds, layout, decoded.sampleRate)
                status = "Converting to 44.1 kHz..."
                val rate = VORBIS_RATE
                val resampled = Resampler.resample(decoded.pcm, decoded.channels, decoded.sampleRate, rate) { p ->
                    progress = 0.5f + 0.1f * p
                }
                val stereo = if (decoded.channels == 2) resampled else toStereo(resampled)
                audioAligned = true
                val pcm = SongExport.padPcm(stereo, 2, rate, silence)
                status = "Encoding the music..."
                val ogg = VorbisEncoder.encode(pcm, 2, rate, VORBIS_QUALITY) { p -> progress = 0.6f + 0.35f * p }
                WwiseVorbisWriter.fromOgg(ogg)
            } else {
                notes += "Audio: PCM .wem, %.0f s, %s, from %d Hz to 48 kHz. Works on Android; not yet confirmed on iOS.".format(
                    decoded.seconds, layout, decoded.sampleRate,
                )
                status = "Converting to 48 kHz..."
                val rate = Resampler.GAME_RATE
                val resampled = Resampler.resample(decoded.pcm, decoded.channels, decoded.sampleRate, rate) { p ->
                    progress = 0.5f + 0.4f * p
                }
                audioAligned = true
                val pcm = SongExport.padPcm(resampled, decoded.channels, rate, silence)
                PcmWem.build(pcm, decoded.channels, rate)
            }
        }
    }

    /** Mono 16-bit PCM to stereo: each sample twice. */
    private fun toStereo(pcm: ByteArray): ByteArray {
        val out = ByteArray(pcm.size * 2)
        var i = 0
        while (i + 1 < pcm.size) {
            out[2 * i] = pcm[i]; out[2 * i + 1] = pcm[i + 1]
            out[2 * i + 2] = pcm[i]; out[2 * i + 3] = pcm[i + 1]
            i += 2
        }
        return out
    }

    private fun audioBundle(inp: ExportInput, notes: MutableList<String>): ByteArray = WwiseBank.writeBundle(wem(inp, notes))

    /** The .wem inside Wwise audio (an audio bundle or any .wem), or null for other files. */
    private fun beatstarWem(uri: Uri): ByteArray? {
        val head = getApplication<Application>().contentResolver.openInputStream(uri)?.use { s ->
            ByteArray(24).also { b -> var n = 0; while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r } }
        } ?: return null
        val tag = String(head, 0, 4, Charsets.US_ASCII)
        if (tag == "Unit") return SoundBank.extractWem(read(uri))
        if (tag == "RIFF") return WemAudio.forGame(read(uri))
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
