package app.beatcomposer.project

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import app.beatcomposer.core.model.BeatstarChart
import app.beatcomposer.core.project.ProjectFile
import app.beatcomposer.core.project.ProjectSettings
import app.beatcomposer.core.project.SongProject

/** A project folder found in the projects folder, for the list on the first page. */
data class ProjectEntry(val uri: Uri, val folderName: String, val title: String?, val artist: String?, val lastSaved: Long)

/** A project read from its folder. */
data class OpenedProject(
    val uri: Uri,
    val folderName: String,
    val settings: ProjectSettings,
    val chart: BeatstarChart,
    /** The music copy in the folder, or null without music (or if the file is gone). */
    val musicUri: Uri?,
    val artworkUri: Uri?,
)

/**
 * Song projects on the phone's storage, through the Storage Access Framework: the user picks a
 * projects folder once, and each project is a folder in it (see [SongProject] for what is inside).
 * A project folder picked on its own also works. All of it is blocking: call off the main thread.
 */
class ProjectStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("projects", Context.MODE_PRIVATE)
    private val resolver get() = context.contentResolver

    /** The folder new projects go into, if one was chosen. */
    val projectsFolder: Uri? get() = prefs.getString(KEY_FOLDER, null)?.let(Uri::parse)
    val projectsFolderName: String? get() = prefs.getString(KEY_FOLDER_NAME, null)

    /** The project open last, to offer it first. */
    val lastProject: Uri? get() = prefs.getString(KEY_LAST, null)?.let(Uri::parse)

    fun chooseProjectsFolder(tree: Uri) {
        keepAccess(tree)
        val name = DocumentFile.fromTreeUri(context, tree)?.name ?: tree.lastPathSegment
        prefs.edit().putString(KEY_FOLDER, tree.toString()).putString(KEY_FOLDER_NAME, name).apply()
    }

    /** A project folder picked directly (not in the projects folder): keep access to it. */
    fun keepAccess(tree: Uri) {
        try {
            resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: SecurityException) {
            // Not persistable: it still works until the app restarts.
        }
    }

    private fun dir(uri: Uri): DocumentFile =
        DocumentFile.fromTreeUri(context, uri)?.takeIf { it.isDirectory } ?: throw IllegalStateException("Cannot open the project folder")

    /** The projects in the projects folder, last saved first. */
    fun list(): List<ProjectEntry> {
        val root = projectsFolder?.let { DocumentFile.fromTreeUri(context, it) } ?: return emptyList()
        if (!root.isDirectory) return emptyList()
        return root.listFiles().filter { it.isDirectory }.mapNotNull { folder ->
            val settingsFile = folder.findFile(SongProject.SETTINGS) ?: return@mapNotNull null
            val settings = try { SongProject.decodeSettings(readText(settingsFile.uri)) } catch (e: Exception) { null }
            ProjectEntry(folder.uri, folder.name ?: "", settings?.title, settings?.artist, settingsFile.lastModified())
        }.sortedByDescending { it.lastSaved }
    }

    fun open(uri: Uri): OpenedProject {
        val dir = dir(uri)
        val settingsFile = dir.findFile(SongProject.SETTINGS) ?: error("No ${SongProject.SETTINGS} in this folder: it is not a project")
        val settings = SongProject.decodeSettings(readText(settingsFile.uri))
        val chartFile = dir.findFile(SongProject.CHART) ?: error("The project has no ${SongProject.CHART}")
        val chart = SongProject.decodeChart(readText(chartFile.uri))
        prefs.edit().putString(KEY_LAST, uri.toString()).apply()
        return OpenedProject(
            uri = uri,
            folderName = dir.name ?: "",
            settings = settings,
            chart = chart,
            musicUri = settings.music?.let { dir.findFile(it.file)?.uri },
            artworkUri = settings.artwork?.let { dir.findFile(it.file)?.uri },
        )
    }

    /** Makes a new, empty project folder for [title] in the projects folder; returns its uri. */
    fun create(title: String?): Uri {
        val root = projectsFolder?.let { DocumentFile.fromTreeUri(context, it) } ?: error("Choose a projects folder first")
        val taken = root.listFiles().mapNotNull { it.name }.toSet()
        val name = SongProject.folderName(title, taken)
        val dir = root.createDirectory(name) ?: error("Cannot create the folder $name")
        prefs.edit().putString(KEY_LAST, dir.uri.toString()).apply()
        return dir.uri
    }

    /** Writes the chart, then the settings (so a project.json always comes with its chart). */
    fun save(uri: Uri, settings: ProjectSettings, chart: BeatstarChart) {
        val dir = dir(uri)
        write(dir, SongProject.CHART, SongProject.encodeChart(chart).toByteArray())
        write(dir, SongProject.SETTINGS, SongProject.encodeSettings(settings).toByteArray())
    }

    /** Copies the music into the project folder (replacing the last one); null for no music. */
    fun copyMusic(uri: Uri, source: Uri?, name: String?): ProjectFile? =
        source?.let { copyIn(dir(uri), it, SongProject.musicFileName(name ?: displayName(it)), name ?: displayName(it)) }

    fun copyArtwork(uri: Uri, source: Uri?): ProjectFile? =
        source?.let { copyIn(dir(uri), it, SongProject.artworkFileName(displayName(it)), displayName(it)) }

    /**
     * Renames a project folder that is in the projects folder after [title]; returns its new uri,
     * or null when nothing changed (same name already, or a project kept elsewhere).
     */
    fun rename(uri: Uri, title: String): Uri? {
        val root = projectsFolder?.let { DocumentFile.fromTreeUri(context, it) } ?: return null
        val children = root.listFiles()
        val dir = children.firstOrNull { it.uri == uri && it.isDirectory } ?: return null
        val current = dir.name ?: return null
        val wanted = SongProject.folderName(title, children.mapNotNull { it.name }.filter { it != current }.toSet())
        if (wanted == current) return null
        if (!dir.renameTo(wanted)) error("Cannot rename the folder to $wanted")
        prefs.edit().putString(KEY_LAST, dir.uri.toString()).apply()
        return dir.uri
    }

    /** The uri of [file] in the project folder, or null when it is missing. */
    fun fileUri(uri: Uri, file: ProjectFile?): Uri? = file?.let { dir(uri).findFile(it.file)?.uri }

    fun folderName(uri: Uri): String = DocumentFile.fromTreeUri(context, uri)?.name ?: ""

    private fun copyIn(dir: DocumentFile, source: Uri, fileName: String, originalName: String): ProjectFile {
        // The file may already be the project's own copy (the project was opened from this folder).
        val existing = dir.findFile(fileName)
        if (existing != null && existing.uri == source) return ProjectFile(fileName, originalName)
        val tmpName = "$fileName.part"
        dir.findFile(tmpName)?.delete()
        val tmp = dir.createFile("application/octet-stream", tmpName) ?: error("Cannot create $tmpName")
        requireNotNull(resolver.openInputStream(source)) { "Cannot read $originalName" }.use { input ->
            requireNotNull(resolver.openOutputStream(tmp.uri, "wt")) { "Cannot write $tmpName" }.use { input.copyTo(it) }
        }
        // Other files of the same kind (an older music.ogg when the new one is music.mp3) go too.
        val prefix = fileName.substringBefore('.')
        for (f in dir.listFiles()) {
            val n = f.name ?: continue
            if (f.uri != tmp.uri && (n == fileName || n.substringBefore('.') == prefix && !n.endsWith(".part"))) f.delete()
        }
        if (!tmp.renameTo(fileName)) error("Cannot rename $tmpName")
        return ProjectFile(fileName, originalName)
    }

    private fun write(dir: DocumentFile, name: String, bytes: ByteArray) {
        val file = dir.findFile(name) ?: dir.createFile("application/octet-stream", name) ?: error("Cannot create $name")
        if (file.name != name) file.renameTo(name)
        requireNotNull(resolver.openOutputStream(file.uri, "wt")) { "Cannot write $name" }.use { it.write(bytes) }
    }

    private fun readText(uri: Uri): String =
        requireNotNull(resolver.openInputStream(uri)) { "Cannot open $uri" }.use { it.readBytes().decodeToString() }

    fun displayName(uri: Uri): String {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { return it }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    private companion object {
        const val KEY_FOLDER = "projectsFolder"
        const val KEY_FOLDER_NAME = "projectsFolderName"
        const val KEY_LAST = "lastProject"
    }
}
