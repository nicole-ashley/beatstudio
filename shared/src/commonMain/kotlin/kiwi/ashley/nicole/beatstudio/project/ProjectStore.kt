package kiwi.ashley.nicole.beatstudio.project

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.project.ProjectFile
import kiwi.ashley.nicole.beatstudio.core.project.ProjectHistory
import kiwi.ashley.nicole.beatstudio.core.project.ProjectSettings
import kiwi.ashley.nicole.beatstudio.core.project.ProjectVersion
import kiwi.ashley.nicole.beatstudio.core.project.SongProject
import kiwi.ashley.nicole.beatstudio.core.project.VersionInfo
import kiwi.ashley.nicole.beatstudio.core.project.VersionKind
import kiwi.ashley.nicole.beatstudio.core.wallClockMillis
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.FileEntry
import kiwi.ashley.nicole.beatstudio.platform.Files
import kiwi.ashley.nicole.beatstudio.platform.KeyValueStore
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlin.time.Instant

/** A project folder found in the projects folder, for the list on the first page. */
data class ProjectEntry(
    val uri: DocRef,
    val folderName: String,
    val title: String?,
    val artist: String?,
    val lastSaved: Long,
    /** Left out of the list unless hidden projects are shown (the folder stays as it is). */
    val hidden: Boolean = false,
)

/** A project read from its folder. */
data class OpenedProject(
    val uri: DocRef,
    val folderName: String,
    val settings: ProjectSettings,
    val chart: BeatstarChart,
    /** The music copy in the folder, or null without music (or if the file is gone). */
    val musicUri: DocRef?,
    val artworkUri: DocRef?,
)

/**
 * Song projects in the user's files (see [Files]): the user picks a
 * projects folder once, and each project is a folder in it (see [SongProject] for what is inside).
 * A project folder picked on its own also works. All of it is blocking: call off the main thread.
 */
class ProjectStore(private val files: Files, private val prefs: KeyValueStore) {
    /** The folder new projects go into, if one was chosen. */
    val projectsFolder: DocRef? get() = prefs.getString(KEY_FOLDER)?.let(::DocRef)
    val projectsFolderName: String? get() = prefs.getString(KEY_FOLDER_NAME)

    /** The project open last, to offer it first. */
    val lastProject: DocRef? get() = prefs.getString(KEY_LAST)?.let(::DocRef)

    /** The projects hidden from the first page, by folder uri. */
    private val hidden: Set<String> get() = prefs.getStringSet(KEY_HIDDEN) ?: emptySet()

    fun setHidden(uri: DocRef, hide: Boolean) {
        prefs.edit { putStringSet(KEY_HIDDEN, if (hide) hidden + uri.value else hidden - uri.value) }
    }

    fun chooseProjectsFolder(tree: DocRef) {
        files.keepAccess(tree)
        val name = files.folderName(tree) ?: tree.value.substringAfterLast('/')
        prefs.edit {
            putString(KEY_FOLDER, tree.value)
            putString(KEY_FOLDER_NAME, name)
        }
    }

    /** A project folder picked directly (not in the projects folder): keep access to it. */
    fun keepAccess(tree: DocRef) = files.keepAccess(tree)

    /** The project folder's files, after finishing a save that was cut short. */
    private fun contents(uri: DocRef): Map<String, FileEntry> {
        if (!files.isFolder(uri)) error("Cannot open the project folder")
        return files.recover(uri, listOf(SongProject.SETTINGS, SongProject.CHART))
    }

    /** The projects in the projects folder, last saved first. */
    fun list(): List<ProjectEntry> {
        val root = projectsFolder ?: return emptyList()
        if (!files.isFolder(root)) return emptyList()
        val hidden = hidden
        return files.list(root).values.filter { it.isDirectory }.mapNotNull { folder ->
            val settingsFile = files.list(folder.ref)[SongProject.SETTINGS] ?: return@mapNotNull null
            val settings = try { SongProject.decodeSettings(files.readText(settingsFile.ref)) } catch (e: Exception) { null }
            ProjectEntry(folder.ref, folder.name, settings?.song?.title, settings?.song?.artist, settingsFile.lastModified, folder.ref.value in hidden)
        }.sortedByDescending { it.lastSaved }
    }

    fun open(uri: DocRef): OpenedProject {
        val dir = contents(uri)
        val settingsFile = dir[SongProject.SETTINGS] ?: error("No ${SongProject.SETTINGS} in this folder: it is not a project")
        val settings = SongProject.decodeSettings(files.readText(settingsFile.ref))
        val chartFile = dir[SongProject.CHART] ?: error("The project has no ${SongProject.CHART}")
        val chart = SongProject.decodeChart(files.readText(chartFile.ref))
        prefs.edit { putString(KEY_LAST, uri.value) }
        return OpenedProject(
            uri = uri,
            folderName = files.folderName(uri) ?: "",
            settings = settings,
            chart = chart,
            musicUri = settings.music?.let { dir[it.file]?.ref },
            artworkUri = settings.artwork?.let { dir[it.file]?.ref },
        )
    }

    /** Makes a new, empty project folder for [title] in the projects folder; returns its uri. */
    fun create(title: String?): DocRef {
        val root = projectsFolder ?: error("Choose a projects folder first")
        val existing = files.list(root)
        val name = SongProject.folderName(title, existing.keys)
        val dir = files.makeFolder(root, name, existing)
        prefs.edit { putString(KEY_LAST, dir.value) }
        return dir
    }

    /**
     * Writes the chart, then the settings (so a project.json always comes with its chart), then
     * removes music or cover files the settings no longer name.
     */
    fun save(uri: DocRef, settings: ProjectSettings, chart: BeatstarChart) {
        var dir = contents(uri)
        files.write(uri, SongProject.CHART, SongProject.encodeChart(chart).encodeToByteArray(), dir)
        dir = files.list(uri)
        files.write(uri, SongProject.SETTINGS, SongProject.encodeSettings(settings).encodeToByteArray(), dir)
        // An older music.ogg when the new one is music.mp3: removed only now that project.json names the new one.
        val keep = setOfNotNull(settings.music?.file, settings.artwork?.file)
        for ((name, entry) in dir) {
            val stem = name.substringBefore('.')
            if (!entry.isDirectory && name !in keep && !name.endsWith(Files.PART) && (stem == MUSIC_STEM || stem == ARTWORK_STEM)) {
                files.delete(entry.ref)
            }
        }
    }

    /** Copies the music into the project folder (replacing the last one); null for no music. */
    fun copyMusic(uri: DocRef, source: DocRef?, name: String?): ProjectFile? = source?.let {
        val original = name ?: files.displayName(it)
        copyIn(uri, it, SongProject.musicFileName(original), original)
    }

    fun copyArtwork(uri: DocRef, source: DocRef?): ProjectFile? = source?.let {
        val original = files.displayName(it)
        copyIn(uri, it, SongProject.artworkFileName(original), original)
    }

    /**
     * Renames a project folder that is in the projects folder after [title]; returns its new uri,
     * or null when nothing changed (same name already, or a project kept elsewhere).
     */
    fun rename(uri: DocRef, title: String): DocRef? {
        val root = projectsFolder ?: return null
        val children = files.list(root)
        val current = children.values.firstOrNull { it.ref == uri && it.isDirectory }?.name ?: return null
        val wanted = SongProject.folderName(title, children.keys - current)
        if (wanted == current) return null
        val renamed = files.rename(uri, wanted)
        prefs.edit { putString(KEY_LAST, renamed.value) }
        // A hidden project stays hidden under its new name.
        if (uri.value in hidden) {
            setHidden(uri, false)
            setHidden(renamed, true)
        }
        return renamed
    }

    /** The uri of [file] in the project folder, or null when it is missing. */
    fun fileUri(uri: DocRef, file: ProjectFile?): DocRef? = file?.let { files.list(uri)[it.file]?.ref }

    fun folderName(uri: DocRef): String = files.folderName(uri) ?: ""

    // --- version history (see [ProjectHistory]) ---

    private fun historyDir(dir: DocRef, contents: Map<String, FileEntry>, create: Boolean): DocRef? {
        val existing = contents[ProjectHistory.FOLDER]
        if (existing != null) return existing.ref.takeIf { existing.isDirectory }
        return if (create) files.makeFolder(dir, ProjectHistory.FOLDER, contents) else null
    }

    private fun versionFiles(history: Map<String, FileEntry>): List<Pair<FileEntry, VersionInfo>> =
        history.values.mapNotNull { f -> ProjectHistory.parseFileName(f.name)?.let { f to it } }

    /**
     * Keeps the project as it is on disk now as a version of [kind]. An automatic version that
     * holds the same song as the newest version is not kept (null is returned). Old automatic
     * versions are pruned afterwards. Call after the latest save has been written.
     */
    fun keepVersion(uri: DocRef, kind: VersionKind, label: String? = null, now: Long = wallClockMillis()): VersionInfo? {
        val dir = contents(uri)
        val settingsText = dir[SongProject.SETTINGS]?.let { files.readText(it.ref) } ?: return null
        val chartText = dir[SongProject.CHART]?.let { files.readText(it.ref) } ?: return null
        val settings = SongProject.decodeSettings(settingsText)
        val chart = SongProject.decodeChart(chartText)
        val history = historyDir(uri, dir, create = true) ?: error("Cannot create the ${ProjectHistory.FOLDER} folder")
        val historyFiles = files.list(history)
        val versions = versionFiles(historyFiles)
        if (kind.automatic) {
            val newest = versions.maxByOrNull { it.second.savedAt }
            val same = newest != null && try {
                ProjectHistory.sameContent(ProjectHistory.decode(newest.second.fileName, files.readText(newest.first.ref)), settings, chart)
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
        files.write(history, name, ProjectHistory.encode(savedAt, kind, label, settings, chart).encodeToByteArray(), historyFiles)
        val info = VersionInfo(name, savedAt, kind)
        // Pruning is tidying up: a failure there does not lose the version just kept.
        try {
            val all = versions.map { it.second } + info
            val offset = TimeZone.currentSystemDefault().offsetAt(Instant.fromEpochMilliseconds(now)).totalSeconds * 1000L
            val drop = ProjectHistory.toPrune(all, now, offset).map { it.fileName }.toSet()
            versions.filter { it.second.fileName in drop }.forEach { files.delete(it.first.ref) }
        } catch (e: Exception) {
            // Tried again with the next version.
        }
        return info
    }

    /** The project's kept versions, newest first. Files that cannot be read are left out. */
    fun versions(uri: DocRef): List<ProjectVersion> {
        val history = historyDir(uri, files.list(uri), create = false) ?: return emptyList()
        return versionFiles(files.list(history)).mapNotNull { (f, info) ->
            try { ProjectHistory.decode(info.fileName, files.readText(f.ref)) } catch (e: Exception) { null }
        }.sortedByDescending { it.info.savedAt }
    }

    fun deleteVersion(uri: DocRef, fileName: String) {
        if (ProjectHistory.parseFileName(fileName) == null) return
        val history = historyDir(uri, files.list(uri), create = false) ?: return
        files.list(history)[fileName]?.let { files.delete(it.ref) }
    }

    /**
     * Copies [source] into the project folder as [fileName], through a `.part` copy, so the last copy
     * stays until the new one is complete. Other files of the same kind are removed by [save].
     */
    private fun copyIn(dir: DocRef, source: DocRef, fileName: String, originalName: String): ProjectFile {
        val contents = files.list(dir)
        // The file may already be the project's own copy (the project was opened from this folder).
        if (contents[fileName]?.ref == source) return ProjectFile(fileName, originalName)
        files.copy(source, dir, fileName, contents)
        return ProjectFile(fileName, originalName)
    }

    fun displayName(uri: DocRef): String = files.displayName(uri)

    private companion object {
        const val KEY_FOLDER = "projectsFolder"
        const val KEY_FOLDER_NAME = "projectsFolderName"
        const val KEY_LAST = "lastProject"
        const val KEY_HIDDEN = "hiddenProjects"
        val MUSIC_STEM = SongProject.musicFileName(null)
        val ARTWORK_STEM = SongProject.artworkFileName(null)
    }
}
