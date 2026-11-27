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
import app.beatcomposer.core.audio.SoundBank
import app.beatcomposer.core.audio.WwiseBank
import app.beatcomposer.core.bundle.TextAssetBundleSpec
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
)

/** Where the song audio comes from. */
enum class AudioSource {
    /** The music loaded in the player: reused as is when it is Beatstar audio, else written as PCM. */
    Music,

    /** A .wem file made with Wwise (Wwise Vorbis, like the converter site expects). */
    WemFile,

    /** The audio.bundle of another song folder. */
    AudioBundle,
}

class ExportViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("export", Context.MODE_PRIVATE)

    var input by mutableStateOf<ExportInput?>(null); private set
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var idText by mutableStateOf("")
    var difficulty by mutableStateOf(Difficulty.Normal)
    var promode by mutableStateOf(false)
    /** Replace the chart's speeds and perfect sizes with the defaults of [difficulty]. */
    var useDefaultTimelines by mutableStateOf(false)

    var audioSource by mutableStateOf(AudioSource.Music)
    var audioFile by mutableStateOf<Uri?>(null); private set
    var audioFileName by mutableStateOf<String?>(null); private set

    var artworkTemplate by mutableStateOf(prefs.getString(KEY_ARTWORK, null)?.let(Uri::parse)); private set
    var artworkTemplateName by mutableStateOf(prefs.getString(KEY_ARTWORK_NAME, null)); private set
    var picture by mutableStateOf<Uri?>(null); private set
    var pictureName by mutableStateOf<String?>(null); private set

    var songsFolder by mutableStateOf(prefs.getString(KEY_SONGS, null)?.let(Uri::parse)); private set
    var songsFolderName by mutableStateOf(prefs.getString(KEY_SONGS_NAME, null)); private set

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
        idText = rememberedId(title, artist)?.toString() ?: SongDetails.randomId().toString()
        val defaults = SongExport.defaultTimelinesOf(newInput.chart)
        useDefaultTimelines = defaults != null
        if (defaults != null) difficulty = defaults
        audioSource = AudioSource.Music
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

    fun pickArtworkTemplate(uri: Uri) {
        keepAccess(uri, write = false)
        artworkTemplate = uri
        artworkTemplateName = displayName(uri)
        prefs.edit().putString(KEY_ARTWORK, uri.toString()).putString(KEY_ARTWORK_NAME, artworkTemplateName).apply()
    }

    fun clearArtwork() {
        artworkTemplate = null
        artworkTemplateName = null
        prefs.edit().remove(KEY_ARTWORK).remove(KEY_ARTWORK_NAME).apply()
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

    /** Builds the song folder and writes it into the songs folder. */
    fun export() {
        val inp = input ?: return
        val tree = songsFolder ?: return
        val songId = id ?: return
        busy = true
        error = null
        warnings = emptyList()
        status = "Preparing the audio..."
        val details = SongDetails(title.trim(), artist.trim(), songId, difficulty, if (promode) "Promode" else "Regular")
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val notes = mutableListOf<String>()
                    val audio = audioBundle(inp, notes)
                    status = "Writing the song..."
                    val artwork = artworkTemplate?.let { artworkBundle(it) }
                    val chart = if (useDefaultTimelines) SongExport.withDefaultTimelines(inp.chart, difficulty) else inp.chart
                    val folder = SongExport.build(chart, inp.bpm, inp.offsetSeconds, details, audio, artwork)
                    val name = SongExport.folderName(details)
                    writeFolder(tree, name, folder.files)
                    name to (notes + folder.warnings)
                }
                prefs.edit().putInt(idKey(details.title, details.artist), songId).apply()
                warnings = result.second
                status = "Exported to ${songsFolderName ?: "the songs folder"}/${result.first}"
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

    private fun wem(inp: ExportInput, notes: MutableList<String>): ByteArray = when (audioSource) {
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
                notes += "Audio: PCM .wem (experimental), %.0f s, %d Hz, %s.".format(
                    decoded.seconds, decoded.sampleRate, if (decoded.channels == 2) "stereo" else "mono",
                )
                PcmWem.build(decoded.pcm, decoded.channels, decoded.sampleRate)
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

    private fun artworkBundle(template: Uri): ByteArray {
        val bytes = read(template)
        val cab = TextAssetBundleSpec.randomCabName()
        val pic = picture ?: return ArtworkBundle.copy(bytes, cab)
        val tex = ArtworkBundle.texture(bytes) ?: throw IllegalArgumentException("No texture in the artwork.bundle")
        require(tex.isEtc1) { "This artwork.bundle's texture format (${tex.format}) cannot be replaced yet" }
        status = "Encoding the picture..."
        return ArtworkBundle.replaceImage(bytes, ArtworkEncoder.encode(getApplication(), pic, tex.width, tex.height), cab)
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
        const val KEY_ARTWORK = "artworkTemplate"
        const val KEY_ARTWORK_NAME = "artworkTemplateName"
        const val KEY_SONGS = "songsFolder"
        const val KEY_SONGS_NAME = "songsFolderName"
    }
}
