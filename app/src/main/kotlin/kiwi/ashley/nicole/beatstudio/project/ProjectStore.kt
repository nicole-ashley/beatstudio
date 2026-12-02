package kiwi.ashley.nicole.beatstudio.project

import android.content.Context
import android.net.Uri
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.project.ProjectFile
import kiwi.ashley.nicole.beatstudio.core.project.ProjectHistory
import kiwi.ashley.nicole.beatstudio.core.project.ProjectMigration
import kiwi.ashley.nicole.beatstudio.core.project.ProjectSettings
import kiwi.ashley.nicole.beatstudio.core.project.ProjectVersion
import kiwi.ashley.nicole.beatstudio.core.project.SongProject
import kiwi.ashley.nicole.beatstudio.core.project.VersionInfo
import kiwi.ashley.nicole.beatstudio.core.project.VersionKind
import kiwi.ashley.nicole.beatstudio.storage.SafEntry
import kiwi.ashley.nicole.beatstudio.storage.SafFiles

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
    val files = SafFiles(context)

    /** The folder new projects go into, if one was chosen. */
    val projectsFolder: Uri? get() = prefs.getString(KEY_FOLDER, null)?.let(Uri::parse)
    val projectsFolderName: String? get() = prefs.getString(KEY_FOLDER_NAME, null)

    /** The project open last, to offer it first. */
    val lastProject: Uri? get() = prefs.getString(KEY_LAST, null)?.let(Uri::parse)

    /** The projects hidden from the first page, by folder uri. */
    private val hidden: Set<String> get() = prefs.getStringSet(KEY_HIDDEN, null) ?: emptySet()

    fun setHidden(uri: Uri, hide: Boolean) {
        prefs.edit().putStringSet(KEY_HIDDEN, if (hide) hidden + uri.toString() else hidden - uri.toString()).apply()
    }

    fun chooseProjectsFolder(tree: Uri) {
        files.keepAccess(tree)
        val name = files.folderName(tree) ?: tree.lastPathSegment
        prefs.edit().putString(KEY_FOLDER, tree.toString()).putString(KEY_FOLDER_NAME, name).apply()
    }

    /** A project folder picked directly (not in the projects folder): keep access to it. */
    fun keepAccess(tree: Uri) = files.keepAccess(tree)

    /** The project folder's files, after finishing a save that was cut short. */
    private fun contents(uri: Uri): Map<String, SafEntry> {
        if (!files.isFolder(uri)) error("Cannot open the project folder")
        return files.recover(uri, listOf(SongProject.SETTINGS, SongProject.CHART))
    }

    /** The projects in the projects folder, last saved first. */
    fun list(): List<ProjectEntry> {
        val root = projectsFolder ?: return emptyList()
        if (!files.isFolder(root)) return emptyList()
        val hidden = hidden
        return files.list(root).values.filter { it.isDirectory }.mapNotNull { folder ->
            val settingsFile = files.list(folder.uri)[SongProject.SETTINGS] ?: return@mapNotNull null
            val settings = try { SongProject.decodeSettings(files.readText(settingsFile.uri)) } catch (e: Exception) { null }
            ProjectEntry(folder.uri, folder.name, settings?.song?.title, settings?.song?.artist, settingsFile.lastModified, folder.uri.toString() in hidden)
        }.sortedByDescending { it.lastSaved }
    }

    fun open(uri: Uri): OpenedProject {
        val dir = contents(uri)
        val settingsFile = dir[SongProject.SETTINGS] ?: error("No ${SongProject.SETTINGS} in this folder: it is not a project")
        migrate(uri, dir, settingsFile)
        val settings = SongProject.decodeSettings(files.readText(settingsFile.uri))
        val chartFile = dir[SongProject.CHART] ?: error("The project has no ${SongProject.CHART}")
        val chart = SongProject.decodeChart(files.readText(chartFile.uri))
        prefs.edit().putString(KEY_LAST, uri.toString()).apply()
        return OpenedProject(
            uri = uri,
            folderName = files.folderName(uri) ?: "",
            settings = settings,
            chart = chart,
            musicUri = settings.music?.let { dir[it.file]?.uri },
            artworkUri = settings.artwork?.let { dir[it.file]?.uri },
        )
    }

    /** Makes a new, empty project folder for [title] in the projects folder; returns its uri. */
    fun create(title: String?): Uri {
        val root = projectsFolder ?: error("Choose a projects folder first")
        val existing = files.list(root)
        val name = SongProject.folderName(title, existing.keys)
        val dir = files.makeFolder(root, name, existing)
        prefs.edit().putString(KEY_LAST, dir.toString()).apply()
        return dir
    }

    /**
     * Writes the chart, then the settings (so a project.json always comes with its chart), then
     * removes music or cover files the settings no longer name.
     */
    fun save(uri: Uri, settings: ProjectSettings, chart: BeatstarChart) {
        var dir = contents(uri)
        files.write(uri, SongProject.CHART, SongProject.encodeChart(chart).toByteArray(), dir)
        dir = files.list(uri)
        files.write(uri, SongProject.SETTINGS, SongProject.encodeSettings(settings).toByteArray(), dir)
        // An older music.ogg when the new one is music.mp3: removed only now that project.json names the new one.
        val keep = setOfNotNull(settings.music?.file, settings.artwork?.file)
        for ((name, entry) in dir) {
            val stem = name.substringBefore('.')
            if (!entry.isDirectory && name !in keep && !name.endsWith(SafFiles.PART) && (stem == MUSIC_STEM || stem == ARTWORK_STEM)) {
                files.delete(entry.uri)
            }
        }
    }

    /** Copies the music into the project folder (replacing the last one); null for no music. */
    fun copyMusic(uri: Uri, source: Uri?, name: String?): ProjectFile? = source?.let {
        val original = name ?: files.displayName(it)
        copyIn(uri, it, SongProject.musicFileName(original), original)
    }

    fun copyArtwork(uri: Uri, source: Uri?): ProjectFile? = source?.let {
        val original = files.displayName(it)
        copyIn(uri, it, SongProject.artworkFileName(original), original)
    }

    /**
     * Renames a project folder that is in the projects folder after [title]; returns its new uri,
     * or null when nothing changed (same name already, or a project kept elsewhere).
     */
    fun rename(uri: Uri, title: String): Uri? {
        val root = projectsFolder ?: return null
        val children = files.list(root)
        val current = children.values.firstOrNull { it.uri == uri && it.isDirectory }?.name ?: return null
        val wanted = SongProject.folderName(title, children.keys - current)
        if (wanted == current) return null
        val renamed = files.rename(uri, wanted)
        prefs.edit().putString(KEY_LAST, renamed.toString()).apply()
        // A hidden project stays hidden under its new name.
        if (uri.toString() in hidden) {
            setHidden(uri, false)
            setHidden(renamed, true)
        }
        return renamed
    }

    /** The uri of [file] in the project folder, or null when it is missing. */
    fun fileUri(uri: Uri, file: ProjectFile?): Uri? = file?.let { files.list(uri)[it.file]?.uri }

    fun folderName(uri: Uri): String = files.folderName(uri) ?: ""

    // --- version history (see [ProjectHistory]) ---

    private fun historyDir(dir: Uri, contents: Map<String, SafEntry>, create: Boolean): Uri? {
        val existing = contents[ProjectHistory.FOLDER]
        if (existing != null) return existing.uri.takeIf { existing.isDirectory }
        return if (create) files.makeFolder(dir, ProjectHistory.FOLDER, contents) else null
    }

    private fun versionFiles(history: Map<String, SafEntry>): List<Pair<SafEntry, VersionInfo>> =
        history.values.mapNotNull { f -> ProjectHistory.parseFileName(f.name)?.let { f to it } }

    /**
     * Keeps the project as it is on disk now as a version of [kind]. An automatic version that
     * holds the same song as the newest version is not kept (null is returned). Old automatic
     * versions are pruned afterwards. Call after the latest save has been written.
     */
    fun keepVersion(uri: Uri, kind: VersionKind, label: String? = null, now: Long = System.currentTimeMillis()): VersionInfo? {
        val dir = contents(uri)
        val settingsText = dir[SongProject.SETTINGS]?.let { files.readText(it.uri) } ?: return null
        val chartText = dir[SongProject.CHART]?.let { files.readText(it.uri) } ?: return null
        val settings = SongProject.decodeSettings(settingsText)
        val chart = SongProject.decodeChart(chartText)
        val history = historyDir(uri, dir, create = true) ?: error("Cannot create the ${ProjectHistory.FOLDER} folder")
        val historyFiles = files.list(history)
        val versions = versionFiles(historyFiles)
        if (kind.automatic) {
            val newest = versions.maxByOrNull { it.second.savedAt }
            val same = newest != null && try {
                ProjectHistory.sameContent(ProjectHistory.decode(newest.second.fileName, files.readText(newest.first.uri)), settings, chart)
            } catch (e: Exception) {
                false
            }
            if (same) return null
        }
        // Two versions in the same millisecond would get the same name.
        val taken = versions.map { it.second.savedAt }.toSet()
        var savedAt = now
        while (savedAt in taken) savedAt++
        val name = ProjectHistory.fileName(savedAt, kind)
        files.write(history, name, ProjectHistory.encode(savedAt, kind, label, settings, chart).toByteArray(), historyFiles)
        val info = VersionInfo(name, savedAt, kind)
        // Pruning is tidying up: a failure there does not lose the version just kept.
        try {
            val all = versions.map { it.second } + info
            val offset = java.util.TimeZone.getDefault().getOffset(now).toLong()
            val drop = ProjectHistory.toPrune(all, now, offset).map { it.fileName }.toSet()
            versions.filter { it.second.fileName in drop }.forEach { files.delete(it.first.uri) }
        } catch (e: Exception) {
            // Tried again with the next version.
        }
        return info
    }

    /** The project's kept versions, newest first. Files that cannot be read are left out. */
    fun versions(uri: Uri): List<ProjectVersion> {
        val history = historyDir(uri, files.list(uri), create = false) ?: return emptyList()
        return versionFiles(files.list(history)).mapNotNull { (f, info) ->
            try { ProjectHistory.decode(info.fileName, files.readText(f.uri)) } catch (e: Exception) { null }
        }.sortedByDescending { it.info.savedAt }
    }

    fun deleteVersion(uri: Uri, fileName: String) {
        if (ProjectHistory.parseFileName(fileName) == null) return
        val history = historyDir(uri, files.list(uri), create = false) ?: return
        files.list(history)[fileName]?.let { files.delete(it.uri) }
    }

    /**
     * Copies [source] into the project folder as [fileName], through a `.part` copy, so the last copy
     * stays until the new one is complete. Other files of the same kind are removed by [save].
     */
    private fun copyIn(dir: Uri, source: Uri, fileName: String, originalName: String): ProjectFile {
        val contents = files.list(dir)
        // The file may already be the project's own copy (the project was opened from this folder).
        if (contents[fileName]?.uri == source) return ProjectFile(fileName, originalName)
        files.open(source).use { input -> files.write(dir, fileName, contents) { input.copyTo(it) } }
        return ProjectFile(fileName, originalName)
    }

    /**
     * Rewrites `project.json` and the kept versions of a project saved under the app's old name
     * with the new format ids. Best effort: a file that cannot be rewritten still opens, since the
     * decoders accept the old ids too.
     */
    private fun migrate(dir: Uri, contents: Map<String, SafEntry>, settingsFile: SafEntry) {
        val targets = mutableListOf(dir to settingsFile)
        historyDir(dir, contents, create = false)?.let { history ->
            val historyFiles = files.list(history)
            versionFiles(historyFiles).mapTo(targets) { history to it.first }
        }
        for ((folder, f) in targets) {
            try {
                val text = ProjectMigration.migrate(files.readText(f.uri)) ?: continue
                files.write(folder, f.name, text.toByteArray())
            } catch (e: Exception) {
                // Left as it is; tried again the next time the project is opened.
            }
        }
    }

    fun displayName(uri: Uri): String = files.displayName(uri)

    private companion object {
        const val KEY_FOLDER = "projectsFolder"
        const val KEY_FOLDER_NAME = "projectsFolderName"
        const val KEY_LAST = "lastProject"
        const val KEY_HIDDEN = "hiddenProjects"
        val MUSIC_STEM = SongProject.musicFileName(null)
        val ARTWORK_STEM = SongProject.artworkFileName(null)
    }
}
