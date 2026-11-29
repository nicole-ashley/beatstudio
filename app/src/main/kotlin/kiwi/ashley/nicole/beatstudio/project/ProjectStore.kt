package kiwi.ashley.nicole.beatstudio.project

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.project.ProjectFile
import kiwi.ashley.nicole.beatstudio.core.project.ProjectHistory
import kiwi.ashley.nicole.beatstudio.core.project.ProjectMigration
import kiwi.ashley.nicole.beatstudio.core.project.ProjectVersion
import kiwi.ashley.nicole.beatstudio.core.project.VersionInfo
import kiwi.ashley.nicole.beatstudio.core.project.VersionKind
import kiwi.ashley.nicole.beatstudio.core.project.ProjectSettings
import kiwi.ashley.nicole.beatstudio.core.project.SongProject

/** A project folder found in the projects folder, for the list on the first page. */
data class ProjectEntry(
    val uri: Uri,
    val folderName: String,
    val title: String?,
    val artist: String?,
    val lastSaved: Long,
    /** Left out of the list unless hidden projects are shown (the folder stays as it is). */
    val hidden: Boolean = false,
)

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

    /** The projects hidden from the first page, by folder uri. */
    private val hidden: Set<String> get() = prefs.getStringSet(KEY_HIDDEN, null) ?: emptySet()

    fun setHidden(uri: Uri, hide: Boolean) {
        val key = uri.toString()
        prefs.edit().putStringSet(KEY_HIDDEN, if (hide) hidden + key else hidden - key).apply()
    }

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
        val hidden = hidden
        return root.listFiles().filter { it.isDirectory }.mapNotNull { folder ->
            val settingsFile = folder.findFile(SongProject.SETTINGS) ?: return@mapNotNull null
            val settings = try { SongProject.decodeSettings(readText(settingsFile.uri)) } catch (e: Exception) { null }
            ProjectEntry(folder.uri, folder.name ?: "", settings?.title, settings?.artist, settingsFile.lastModified(), folder.uri.toString() in hidden)
        }.sortedByDescending { it.lastSaved }
    }

    fun open(uri: Uri): OpenedProject {
        val dir = dir(uri)
        val settingsFile = dir.findFile(SongProject.SETTINGS) ?: error("No ${SongProject.SETTINGS} in this folder: it is not a project")
        migrate(dir, settingsFile)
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
        // A hidden project stays hidden under its new name.
        if (uri.toString() in hidden) {
            setHidden(uri, false)
            setHidden(dir.uri, true)
        }
        return dir.uri
    }

    /** The uri of [file] in the project folder, or null when it is missing. */
    fun fileUri(uri: Uri, file: ProjectFile?): Uri? = file?.let { dir(uri).findFile(it.file)?.uri }

    fun folderName(uri: Uri): String = DocumentFile.fromTreeUri(context, uri)?.name ?: ""

    // --- version history (see [ProjectHistory]) ---

    private fun historyDir(dir: DocumentFile, create: Boolean): DocumentFile? {
        val existing = dir.findFile(ProjectHistory.FOLDER)
        if (existing != null) return existing.takeIf { it.isDirectory }
        return if (create) dir.createDirectory(ProjectHistory.FOLDER) else null
    }

    private fun versionFiles(history: DocumentFile): List<Pair<DocumentFile, VersionInfo>> =
        history.listFiles().mapNotNull { f -> f.name?.let(ProjectHistory::parseFileName)?.let { f to it } }

    /**
     * Keeps the project as it is on disk now as a version of [kind]. An automatic version that
     * holds the same song as the newest version is not kept (null is returned). Old automatic
     * versions are pruned afterwards. Call after the latest save has been written.
     */
    fun keepVersion(uri: Uri, kind: VersionKind, label: String? = null, now: Long = System.currentTimeMillis()): VersionInfo? {
        val dir = dir(uri)
        val settingsText = dir.findFile(SongProject.SETTINGS)?.let { readText(it.uri) } ?: return null
        val chartText = dir.findFile(SongProject.CHART)?.let { readText(it.uri) } ?: return null
        val settings = SongProject.decodeSettings(settingsText)
        val chart = SongProject.decodeChart(chartText)
        val history = historyDir(dir, create = true) ?: error("Cannot create the ${ProjectHistory.FOLDER} folder")
        val files = versionFiles(history)
        if (kind.automatic) {
            val newest = files.maxByOrNull { it.second.savedAt }
            val same = newest != null && try {
                ProjectHistory.sameContent(ProjectHistory.decode(newest.second.fileName, readText(newest.first.uri)), settings, chart)
            } catch (e: Exception) {
                false
            }
            if (same) return null
        }
        // Two versions in the same millisecond would get the same name.
        val taken = files.map { it.second.savedAt }.toSet()
        var savedAt = now
        while (savedAt in taken) savedAt++
        val name = ProjectHistory.fileName(savedAt, kind)
        val file = history.createFile("application/octet-stream", name) ?: error("Cannot create $name")
        if (file.name != name) file.renameTo(name)
        requireNotNull(resolver.openOutputStream(file.uri, "wt")) { "Cannot write $name" }.use {
            it.write(ProjectHistory.encode(savedAt, kind, label, settings, chart).toByteArray())
        }
        val info = VersionInfo(name, savedAt, kind)
        // Pruning is tidying up: a failure there does not lose the version just kept.
        try {
            val all = versionFiles(history)
            val offset = java.util.TimeZone.getDefault().getOffset(now).toLong()
            val drop = ProjectHistory.toPrune(all.map { it.second }, now, offset).map { it.fileName }.toSet()
            all.filter { it.second.fileName in drop }.forEach { it.first.delete() }
        } catch (e: Exception) {
            // Tried again with the next version.
        }
        return info
    }

    /** The project's kept versions, newest first. Files that cannot be read are left out. */
    fun versions(uri: Uri): List<ProjectVersion> {
        val history = historyDir(dir(uri), create = false) ?: return emptyList()
        return versionFiles(history).mapNotNull { (f, info) ->
            try { ProjectHistory.decode(info.fileName, readText(f.uri)) } catch (e: Exception) { null }
        }.sortedByDescending { it.info.savedAt }
    }

    fun deleteVersion(uri: Uri, fileName: String) {
        val history = historyDir(dir(uri), create = false) ?: return
        history.findFile(fileName)?.takeIf { ProjectHistory.parseFileName(fileName) != null }?.delete()
    }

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

    /**
     * Rewrites `project.json` and the kept versions of a project saved under the app's old name
     * with the new format ids. Best effort: a file that cannot be rewritten still opens, since the
     * decoders accept the old ids too.
     */
    private fun migrate(dir: DocumentFile, settingsFile: DocumentFile) {
        val files = listOf(settingsFile) + (historyDir(dir, create = false)?.let { history -> versionFiles(history).map { it.first } } ?: emptyList())
        for (f in files) {
            try {
                val text = ProjectMigration.migrate(readText(f.uri)) ?: continue
                requireNotNull(resolver.openOutputStream(f.uri, "wt")) { "Cannot write ${f.name}" }.use { it.write(text.toByteArray()) }
            } catch (e: Exception) {
                // Left as it is; tried again the next time the project is opened.
            }
        }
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
        const val KEY_HIDDEN = "hiddenProjects"
    }
}
