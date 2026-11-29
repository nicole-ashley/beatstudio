package kiwi.ashley.nicole.beatstudio.core.project

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart

/** Why a version of a project was kept. Only [Named] versions are never removed by [ProjectHistory.toPrune]. */
enum class VersionKind(val id: String) {
    /** The project as it was when it was opened: the start of a working session. */
    Opened("opened"),
    /** Kept by itself every few minutes while the project is open and changing. */
    Auto("auto"),
    /** Kept by the user, usually with a name. */
    Named("named"),
    /** The project as it was just before an older version was restored, so the restore can be undone. */
    BeforeRestore("before-restore"),
    ;

    val automatic: Boolean get() = this != Named

    companion object {
        fun fromId(id: String?): VersionKind? = entries.firstOrNull { it.id == id }
    }
}

/** A version file in the project's history folder, as its name tells: when it was kept, and why. */
data class VersionInfo(val fileName: String, val savedAt: Long, val kind: VersionKind)

/** A kept version of a project: its settings and its chart at [VersionInfo.savedAt]. */
data class ProjectVersion(
    val info: VersionInfo,
    /** The name the user gave it, if any. */
    val label: String?,
    val settings: ProjectSettings,
    val chart: BeatstarChart,
)

/**
 * Earlier versions of a song project, kept in the [FOLDER] folder inside the project folder, one
 * JSON file per version holding a copy of `project.json` and `chart.json`. The music and the cover
 * are not copied (they are big and rarely change): a restored version keeps the current ones.
 *
 * File names are `v-<savedAt millis>-<kind>.json`, so the list can be read and pruned from the
 * names alone.
 */
object ProjectHistory {
    const val FOLDER = "history"
    // Kept from the app's old name (Beat Composer) so existing projects still open.
    const val FORMAT = "beat-composer-version"
    const val VERSION = 1

    /** Automatic versions newer than these are all kept. */
    const val KEEP_RECENT = 10
    /** Past the recent ones, one automatic version per day is kept for this many days... */
    const val DAILY_DAYS = 30
    /** ...and one per week after that. */
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val WEEK_MS = 7 * DAY_MS

    const val LABEL_MAX = 60

    private val NAME = Regex("""v-(\d{1,19})-([a-z-]+)\.json""")

    fun fileName(savedAt: Long, kind: VersionKind): String = "v-$savedAt-${kind.id}.json"

    /** The time and kind of a version file, or null for any other file. */
    fun parseFileName(name: String): VersionInfo? {
        val m = NAME.matchEntire(name) ?: return null
        val savedAt = m.groupValues[1].toLongOrNull() ?: return null
        val kind = VersionKind.fromId(m.groupValues[2]) ?: return null
        return VersionInfo(name, savedAt, kind)
    }

    /** A name typed by the user: one line, trimmed, at most [LABEL_MAX] characters; blank is no name. */
    fun cleanLabel(label: String?): String? =
        label?.replace(Regex("\\s+"), " ")?.trim()?.take(LABEL_MAX)?.trim()?.takeIf { it.isNotEmpty() }

    fun encode(savedAt: Long, kind: VersionKind, label: String?, settings: ProjectSettings, chart: BeatstarChart): String =
        Json.write(
            linkedMapOf(
                "format" to FORMAT,
                "version" to VERSION,
                "savedAt" to savedAt,
                "kind" to kind.id,
                "label" to cleanLabel(label),
                "settings" to Json.parse(SongProject.encodeSettings(settings)),
                "chart" to Json.parse(SongProject.encodeChart(chart)),
            ),
        )

    /** Reads a version file; [fileName] gives the time and kind when the file itself does not. */
    fun decode(fileName: String, text: String): ProjectVersion {
        val o = Json.parse(text) as? Map<*, *> ?: throw IllegalArgumentException("$fileName is not a JSON object")
        if (o["format"] != FORMAT) throw IllegalArgumentException("$fileName is not a project version")
        val fromName = parseFileName(fileName)
        val savedAt = (o["savedAt"] as? Double)?.toLong() ?: fromName?.savedAt
            ?: throw IllegalArgumentException("$fileName has no time")
        val kind = VersionKind.fromId(o["kind"] as? String) ?: fromName?.kind ?: VersionKind.Auto
        val settings = o["settings"] as? Map<*, *> ?: throw IllegalArgumentException("$fileName has no settings")
        val chart = o["chart"] as? Map<*, *> ?: throw IllegalArgumentException("$fileName has no chart")
        return ProjectVersion(
            info = VersionInfo(fileName, savedAt, kind),
            label = cleanLabel(o["label"] as? String),
            settings = SongProject.decodeSettings(Json.write(settings)),
            chart = SongProject.decodeChart(Json.write(chart)),
        )
    }

    /**
     * True when [version] holds the same song as [settings] and [chart]. Where the editor was
     * (position, zoom, tool...) does not count: moving around is not a new version.
     */
    fun sameContent(version: ProjectVersion, settings: ProjectSettings, chart: BeatstarChart): Boolean =
        version.chart == chart && version.settings.copy(editor = EditorState()) == settings.copy(editor = EditorState())

    /**
     * The automatic versions to delete, so the history stays small: the newest [KEEP_RECENT] stay,
     * then the newest of each day for [DAILY_DAYS] days, then the newest of each week. Named
     * versions always stay. [zoneOffsetMs] places day boundaries at local midnight.
     */
    fun toPrune(versions: List<VersionInfo>, now: Long, zoneOffsetMs: Long = 0): List<VersionInfo> {
        val automatic = versions.filter { it.kind.automatic }.sortedByDescending { it.savedAt }
        val keep = HashSet<VersionInfo>()
        automatic.take(KEEP_RECENT).forEach { keep += it }
        val seenBuckets = HashSet<Pair<Boolean, Long>>()
        for (v in automatic) {
            val local = v.savedAt + zoneOffsetMs
            val daily = now - v.savedAt < DAILY_DAYS * DAY_MS
            val bucket = daily to Math.floorDiv(local, if (daily) DAY_MS else WEEK_MS)
            // Newest first, so the first one seen in a day (or week) is the one that stays.
            if (seenBuckets.add(bucket)) keep += v
        }
        return automatic.filter { it !in keep }
    }

    /**
     * The settings after restoring [version] over a project whose settings are now [current]: the
     * song (title, artist, tempo, difficulty...) comes from the version; the music and cover files,
     * the song id (the game's song it updates), the export choice and where the editor is stay as now.
     */
    fun restoredSettings(version: ProjectSettings, current: ProjectSettings): ProjectSettings = version.copy(
        music = current.music,
        artwork = current.artwork,
        songId = current.songId ?: version.songId,
        useDefaultTimelines = current.useDefaultTimelines,
        tempoConfirmed = current.tempoConfirmed || version.tempoConfirmed,
        editor = current.editor,
    )
}
