package kiwi.ashley.nicole.beatstudio.core.project

import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange

/** Where the editor was, so a project opens again as it was left. All optional. */
data class EditorState(
    /** Song time the editor was at, in seconds. */
    val positionSeconds: Double = 0.0,
    /** PlayMode name in the app (Edit, Test, Record). */
    val mode: String? = null,
    /** BeatSnap name. */
    val snap: String? = null,
    /** EditTool name. */
    val tool: String? = null,
    val editScale: Double? = null,
    val scrollScale: Double? = null,
    /** Music speed, 0.5 to 1.0. */
    val rate: Double? = null,
    val metronome: Boolean? = null,
    val hitSounds: Boolean? = null,
    val tapLatencyMs: Int? = null,
)

/** A file kept in the project folder: its name there, and the name it had when it was picked. */
data class ProjectFile(val file: String, val originalName: String? = null)

/**
 * Everything about a song that its chart cannot store, kept in `project.json` next to the chart,
 * the music and the cover. Audio settings of the phone (music delay, click timing) are not here:
 * they belong to the phone and its headphones, not to the song.
 */
data class ProjectSettings(
    val title: String? = null,
    val artist: String? = null,
    /** First BPM, from beat 0. */
    val bpm: Double = 120.0,
    /** Audio time of beat 0, in seconds. */
    val offsetSeconds: Double = 0.0,
    /** Tempo changes after beat 0; the chart's beats follow them. */
    val tempoChanges: List<TempoChange> = emptyList(),
    /** False until the tempo page was finished once: opening the project goes to the tempo page first. */
    val tempoConfirmed: Boolean = true,
    /** The whole beat (0 to 3) the bars start on. */
    val barStartBeat: Int = 0,
    val difficulty: Difficulty? = null,
    val deluxe: Boolean? = null,
    /** The music, copied into the project folder. */
    val music: ProjectFile? = null,
    /** The cover picture, copied into the project folder. */
    val artwork: ProjectFile? = null,
    /** The song id used for the last export, so the next export updates the same song. */
    val songId: Int? = null,
    /** The export's "use the default speeds and perfect sizes" choice. */
    val useDefaultTimelines: Boolean? = null,
    /** The song's colours (the song folder's `config.json`), or null for the game's defaults. */
    val colours: SongColours? = null,
    val editor: EditorState = EditorState(),
) {
    val timing: SongTiming get() = SongTiming(bpm, offsetSeconds, tempoChanges)
}

/**
 * A song project: a folder with
 * - [SETTINGS] (`project.json`): [ProjectSettings], readable and editable by hand;
 * - [CHART] (`chart.json`): the whole chart as JSON, with exact beats. The game's encoding stores
 *   beats as 32-bit floats and Moonscraper rounds them to ticks; both would move notes a little on
 *   every save, so the project keeps its own copy;
 * - the music and the cover, under the names [ProjectSettings.music] and [ProjectSettings.artwork].
 */
object SongProject {
    const val SETTINGS = "project.json"
    const val CHART = "chart.json"
    const val FORMAT = "beatstudio-project"
    const val VERSION = 1

    /** File name for the music copy: `music` plus the picked file's extension. */
    fun musicFileName(originalName: String?): String = "music" + extensionOf(originalName)

    /** File name for the cover copy: `artwork` plus the picked file's extension. */
    fun artworkFileName(originalName: String?): String = "artwork" + extensionOf(originalName)

    private fun extensionOf(name: String?): String {
        val ext = name?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return if (ext.isNotEmpty() && ext.length <= 8 && ext.all { it.isLetterOrDigit() }) ".$ext" else ""
    }

    /** A folder name for a new project, from the song title; [taken] names get " 2", " 3"... */
    fun folderName(title: String?, taken: Set<String>): String {
        val base = title?.trim().orEmpty()
            .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_")
            .trim('.', ' ')
            .take(60)
            .ifEmpty { "Untitled song" }
        val lower = taken.map { it.lowercase() }.toSet()
        if (base.lowercase() !in lower) return base
        var n = 2
        while ("$base $n".lowercase() in lower) n++
        return "$base $n"
    }

    fun encodeChart(chart: BeatstarChart): String = Json.write(chartToMap(chart))

    /** The chart as JSON values (what [encodeChart] writes), for files that hold it inside another object. */
    fun chartToMap(chart: BeatstarChart): Map<String, Any?> =
        linkedMapOf(
            "id" to chart.id,
            "interactionsId" to chart.interactionsId,
            "sections" to chart.sections,
            "speeds" to chart.speeds.map(::multiplierMap),
            "perfectSizes" to chart.perfectSizes.map(::multiplierMap),
            "effects" to chart.effects.map { linkedMapOf("beat" to it.beat, "ids" to it.effectIds) },
            "notes" to chart.notes.map(::noteMap),
        )

    private fun multiplierMap(m: TimedMultiplier) = linkedMapOf("beat" to m.beat, "multiplier" to m.multiplier)

    private fun pointMap(p: NotePoint) = linkedMapOf("beat" to p.beat, "lane" to p.lane)

    private fun noteMap(n: Note): Map<String, Any?> = linkedMapOf<String, Any?>().apply {
        when (n) {
            is Note.Tap -> { put("type", "tap"); put("beat", n.beat); put("lane", n.lane) }
            is Note.Hold -> {
                put("type", "hold")
                put("points", listOf(pointMap(n.start), pointMap(n.end)))
                if (n.lane != n.start.lane) put("lane", n.lane)
            }
            is Note.Rail -> {
                put("type", "rail")
                put("points", n.points.map(::pointMap))
                if (n.lane != n.points.first().lane) put("lane", n.lane)
            }
        }
        put("swipe", n.swipe?.name)
        put("size", n.size?.name)
    }

    fun decodeChart(text: String): BeatstarChart =
        chartFromMap(Json.parse(text) as? Map<*, *> ?: throw IllegalArgumentException("chart.json is not a JSON object"))

    /** Reads a chart from parsed JSON values (see [chartToMap]). */
    fun chartFromMap(o: Map<*, *>): BeatstarChart {
        fun multipliers(key: String) = (o[key] as? List<*>).orEmpty().map { m ->
            m as? Map<*, *> ?: throw IllegalArgumentException("Bad $key entry")
            TimedMultiplier(m.double("beat"), m.double("multiplier") ?: throw IllegalArgumentException("$key entry without multiplier"))
        }
        return BeatstarChart(
            id = o.double("id")?.toInt() ?: BeatstarChart.CUSTOM_ID,
            interactionsId = o["interactionsId"] as? String ?: BeatstarChart.CUSTOM_INTERACTIONS_ID,
            notes = (o["notes"] as? List<*>).orEmpty().mapIndexed { i, n -> decodeNote(n as? Map<*, *> ?: throw IllegalArgumentException("Bad note $i"), i) },
            sections = (o["sections"] as? List<*>).orEmpty().map { it as? Double ?: throw IllegalArgumentException("Bad stage end") },
            perfectSizes = multipliers("perfectSizes"),
            speeds = multipliers("speeds"),
            effects = (o["effects"] as? List<*>).orEmpty().map { e ->
                e as? Map<*, *> ?: throw IllegalArgumentException("Bad effect")
                EffectEvent(
                    e.double("beat") ?: throw IllegalArgumentException("Effect without beat"),
                    (e["ids"] as? List<*>).orEmpty().map { (it as Double).toInt() },
                )
            },
        )
    }

    private fun decodeNote(m: Map<*, *>, index: Int): Note {
        fun bad(): Nothing = throw IllegalArgumentException("Bad note $index")
        val swipe = m.string("swipe")?.let { name -> Swipe.entries.firstOrNull { it.name == name } ?: bad() }
        val size = m.string("size")?.let { name -> NoteSize.entries.firstOrNull { it.name == name } ?: bad() }
        val lane = m.double("lane")?.toInt()
        val points = (m["points"] as? List<*>).orEmpty().map { p ->
            p as? Map<*, *> ?: bad()
            NotePoint(p.double("beat") ?: bad(), p.double("lane")?.toInt() ?: bad())
        }
        return when (m["type"]) {
            "tap" -> Note.Tap(m.double("beat") ?: bad(), lane ?: bad(), swipe, size)
            "hold" -> if (points.size == 2) Note.Hold(points[0], points[1], lane ?: points[0].lane, swipe, size) else bad()
            "rail" -> if (points.size >= 2) Note.Rail(points, lane ?: points[0].lane, swipe, size) else bad()
            else -> bad()
        }
    }

    fun encodeSettings(s: ProjectSettings): String = Json.write(settingsToMap(s))

    /** The settings as JSON values (what [encodeSettings] writes). */
    fun settingsToMap(s: ProjectSettings): Map<String, Any?> =
        linkedMapOf(
            "format" to FORMAT,
            "version" to VERSION,
            "title" to s.title,
            "artist" to s.artist,
            "bpm" to s.bpm,
            "offsetSeconds" to s.offsetSeconds,
            "tempoChanges" to s.tempoChanges.map { linkedMapOf("beat" to it.beat, "bpm" to it.bpm) },
            "tempoConfirmed" to s.tempoConfirmed,
            "barStartBeat" to s.barStartBeat,
            "difficulty" to s.difficulty?.name,
            "deluxe" to s.deluxe,
            "music" to s.music?.let(::fileMap),
            "artwork" to s.artwork?.let(::fileMap),
            "songId" to s.songId,
            "useDefaultTimelines" to s.useDefaultTimelines,
            "colours" to s.colours?.toMap(),
            "editor" to with(s.editor) {
                linkedMapOf(
                    "positionSeconds" to positionSeconds,
                    "mode" to mode,
                    "snap" to snap,
                    "tool" to tool,
                    "editScale" to editScale,
                    "scrollScale" to scrollScale,
                    "rate" to rate,
                    "metronome" to metronome,
                    "hitSounds" to hitSounds,
                    "tapLatencyMs" to tapLatencyMs,
                )
            },
        )

    private fun fileMap(f: ProjectFile) = linkedMapOf("file" to f.file, "originalName" to f.originalName)

    /**
     * Reads `project.json`. Missing or unknown fields are ignored (a value that makes no sense
     * falls back to its default), so older and newer app versions can open each other's projects.
     */
    fun decodeSettings(text: String): ProjectSettings =
        settingsFromMap(Json.parse(text) as? Map<*, *> ?: throw IllegalArgumentException("project.json is not a JSON object"))

    /** Reads settings from parsed JSON values (see [settingsToMap]). */
    fun settingsFromMap(o: Map<*, *>): ProjectSettings {
        if (o["format"] != null && !ProjectMigration.isFormat(o["format"], FORMAT)) throw IllegalArgumentException("Not a Beatstudio project")
        val defaults = ProjectSettings()
        val e = o["editor"] as? Map<*, *> ?: emptyMap<String, Any?>()
        return ProjectSettings(
            title = o.string("title"),
            artist = o.string("artist"),
            bpm = o.double("bpm")?.takeIf { it > 0 } ?: defaults.bpm,
            offsetSeconds = o.double("offsetSeconds") ?: 0.0,
            tempoChanges = (o["tempoChanges"] as? List<*>).orEmpty().mapNotNull { c ->
                val m = c as? Map<*, *> ?: return@mapNotNull null
                val beat = m.double("beat") ?: return@mapNotNull null
                val bpm = m.double("bpm")?.takeIf { it > 0 } ?: return@mapNotNull null
                TempoChange(beat, bpm)
            },
            tempoConfirmed = o.bool("tempoConfirmed") ?: true,
            barStartBeat = o.double("barStartBeat")?.toInt()?.let { Math.floorMod(it, 4) } ?: 0,
            difficulty = o.string("difficulty")?.let { name -> Difficulty.entries.firstOrNull { it.name == name } },
            deluxe = o.bool("deluxe"),
            music = o.file("music"),
            artwork = o.file("artwork"),
            songId = o.double("songId")?.toInt()?.takeIf { it > 0 },
            useDefaultTimelines = o.bool("useDefaultTimelines"),
            colours = (o["colours"] as? Map<*, *>)?.let(SongColours::fromMap),
            editor = EditorState(
                positionSeconds = e.double("positionSeconds")?.coerceAtLeast(0.0) ?: 0.0,
                mode = e.string("mode"),
                snap = e.string("snap"),
                tool = e.string("tool"),
                editScale = e.double("editScale"),
                scrollScale = e.double("scrollScale"),
                rate = e.double("rate"),
                metronome = e.bool("metronome"),
                hitSounds = e.bool("hitSounds"),
                tapLatencyMs = e.double("tapLatencyMs")?.toInt(),
            ),
        )
    }

    private fun Map<*, *>.string(key: String) = (this[key] as? String)?.takeIf { it.isNotBlank() }
    private fun Map<*, *>.double(key: String) = (this[key] as? Double)?.takeUnless { it.isNaN() || it.isInfinite() }
    private fun Map<*, *>.bool(key: String) = this[key] as? Boolean
    private fun Map<*, *>.file(key: String): ProjectFile? {
        val m = this[key] as? Map<*, *> ?: return null
        val name = m.string("file") ?: return null
        // Only a plain file name inside the project folder.
        if (name.contains('/') || name.contains('\\') || name == "." || name == "..") return null
        return ProjectFile(name, m.string("originalName"))
    }
}
