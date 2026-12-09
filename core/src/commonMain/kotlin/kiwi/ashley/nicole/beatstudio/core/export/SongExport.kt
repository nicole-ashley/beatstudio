package kiwi.ashley.nicole.beatstudio.core.export

import kotlin.math.roundToLong
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.bundle.TextAssetBundleSpec
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.project.Json
import kiwi.ashley.nicole.beatstudio.core.plainNumber
import kotlin.math.floor
import kotlin.random.Random

/** Song details read from a mod song folder's info.json (written by [SongExport.infoJson] or other tools). */
data class SongInfo(
    val title: String?,
    val artist: String?,
    val bpm: Double?,
    val difficulty: Int?,
    /** The offset our export moved the notes by (not written by other tools), in seconds. */
    val offset: Double? = null,
    val maxScore: Int? = null,
    val type: String? = null,
) {
    /** The details info.json gives (the rest is read separately: tempo, offset, max score). */
    val settings: SongSettings
        get() = SongSettings(title, artist, difficulty?.let(Difficulty::fromId), type?.let { it == SongDetails.TYPE_DELUXE })

    companion object {
        /** Reads info.json. Missing or odd fields are null; numbers written as text are accepted. */
        fun parse(text: String): SongInfo {
            val o = Json.parse(text) as? Map<*, *> ?: throw IllegalArgumentException("info.json is not a JSON object")
            fun string(key: String): String? = when (val v = o[key]) {
                is String -> v.ifBlank { null }
                null -> null
                else -> plainNumber((v as? Double) ?: return null)
            }
            fun number(key: String): Double? = when (val v = o[key]) {
                is Double -> v
                is String -> v.trim().toDoubleOrNull()
                else -> null
            }?.takeUnless { it.isNaN() || it.isInfinite() }
            return SongInfo(
                title = string("title"),
                artist = string("artist"),
                bpm = number("bpm"),
                difficulty = number("difficulty")?.toInt(),
                offset = number("offset"),
                maxScore = number("maxScore")?.toInt()?.takeIf { it > 0 },
                type = string("type"),
            )
        }
    }
}

/** Song details written to info.json. */
data class SongDetails(
    val title: String,
    val artist: String,
    /** The song id in the game. Each custom song needs its own; the converter picks 2000 to 9999. */
    val id: Int,
    val difficulty: Difficulty,
    /** `Regular`, or `Promode` for a Deluxe chart (the converter's Deluxe box writes that). */
    val type: String = TYPE_REGULAR,
) {
    val isDeluxe: Boolean get() = type == TYPE_DELUXE

    companion object {
        const val TYPE_REGULAR = "Regular"
        const val TYPE_DELUXE = "Promode"

        fun randomId(random: Random = Random.Default): Int = random.nextInt(2000, 10000)
    }
}

/** The files of a mod song folder, by file name. */
class SongFolder(val files: Map<String, ByteArray>, val warnings: List<String>)

class ExportException(message: String) : RuntimeException(message)

/**
 * Builds a mod song folder (`/sdcard/beatstar/songs/<folder>/`): info.json, chart.bundle,
 * audio.bundle and artwork.bundle. The Beatstar and Beatclone mod builds read the same folder.
 */
object SongExport {
    /**
     * Beatstar starts the music at beat 0. Our charts can have an audio offset (the audio time of
     * beat 0), so every position moves by that offset, in beats, to keep each note on its music.
     */
    fun alignToAudio(chart: BeatstarChart, bpm: Double, offsetSeconds: Double): BeatstarChart {
        if (offsetSeconds == 0.0) return chart
        val shift = offsetSeconds * bpm / 60.0
        fun p(point: NotePoint) = point.copy(beat = point.beat + shift)
        return chart.copy(
            notes = chart.notes.map { n ->
                when (n) {
                    is Note.Tap -> n.copy(beat = n.beat + shift)
                    is Note.Hold -> n.copy(start = p(n.start), end = p(n.end))
                    is Note.Rail -> n.copy(points = n.points.map(::p))
                }
            },
            sections = chart.sections.map { it + shift },
            speeds = chart.speeds.map { m -> m.copy(beat = m.beat?.plus(shift)) },
            perfectSizes = chart.perfectSizes.map { m -> m.copy(beat = m.beat?.plus(shift)) },
            effects = chart.effects.map { it.copy(beat = it.beat + shift) },
        )
    }

    /**
     * How to put an [offsetSeconds] into the audio instead of the notes, for audio we write
     * ourselves: notes move by a whole number of beats (so they stay on the grid) and the music
     * gets less than a beat of silence in front. Returns (beats to move the notes, seconds of
     * silence). After that, beat 0 is the start of the audio and the offset is 0.
     */
    fun wholeBeatAlignment(bpm: Double, offsetSeconds: Double): Pair<Int, Double> {
        val beat = 60.0 / bpm
        val beats = kotlin.math.ceil(offsetSeconds / beat - 1e-9).toInt()
        return beats to maxOf(0.0, beats * beat - offsetSeconds)
    }

    /** [seconds] of silence as a whole number of frames at [sampleRate]. */
    fun padFrames(seconds: Double, sampleRate: Int): Int = (seconds * sampleRate).roundToLong().toInt().coerceAtLeast(0)

    /** [pcm] (16-bit, [channels]) with [seconds] of silence in front. */
    fun padPcm(pcm: ByteArray, channels: Int, sampleRate: Int, seconds: Double): ByteArray {
        val frames = padFrames(seconds, sampleRate)
        if (frames == 0) return pcm
        return ByteArray(frames * channels * 2) + pcm
    }

    /**
     * The chart with the converter's default speeds and perfect sizes for [difficulty]: one entry
     * per stage, stage 1 from the start, each later stage from the end of the one before. A chart
     * with no stage ends is one stage.
     */
    fun withDefaultTimelines(chart: BeatstarChart, difficulty: Difficulty): BeatstarChart {
        fun table(values: List<Double>) = (0 until chart.sections.size.coerceAtLeast(1)).map { i ->
            TimedMultiplier(if (i == 0) null else chart.sections[i - 1], values[i.coerceAtMost(values.lastIndex)])
        }
        return chart.copy(speeds = table(difficulty.defaultSpeeds), perfectSizes = table(difficulty.defaultPerfectSizes))
    }

    /** The difficulty whose default tables the chart uses, or null if its speeds or perfect sizes were set by hand. */
    fun defaultTimelinesOf(chart: BeatstarChart): Difficulty? = Difficulty.entries.firstOrNull { d ->
        val defaults = withDefaultTimelines(chart, d)
        close(defaults.speeds, chart.speeds) && close(defaults.perfectSizes, chart.perfectSizes)
    }

    private fun close(a: List<TimedMultiplier>, b: List<TimedMultiplier>) = a.size == b.size && a.zip(b).all { (x, y) ->
        kotlin.math.abs(x.multiplier - y.multiplier) < 1e-4 &&
            ((x.beat == null && y.beat == null) || (x.beat != null && y.beat != null && kotlin.math.abs(x.beat - y.beat) < 1e-3))
    }

    /**
     * The chart with a stage end for the end of the song. The game ends the song at the last
     * stage end; its own charts put it on the last note. A last stage end placed on or after the
     * last note is kept, as is a chart that already has [MAX_STAGES]. Otherwise a stage end goes
     * on the end of the last note, so the song ends there instead of the game waiting.
     */
    fun withSongEnd(chart: BeatstarChart): BeatstarChart {
        if (chart.notes.isEmpty() || chart.sections.size >= MAX_STAGES) return chart
        val end = chart.lastBeat
        if (chart.sections.any { it >= end - EPS }) return chart
        return chart.copy(sections = chart.sections.sorted() + end)
    }

    /**
     * Whether the chart only plays as a Deluxe (`Promode`) chart: it has diagonal swipes or rails.
     * The game refuses to start a `Regular` chart that holds a rail (error 948377998 in game 36).
     */
    fun needsDeluxe(chart: BeatstarChart): Boolean =
        chart.notes.any { it is Note.Rail || it.swipe?.isDiagonal == true }

    /** Problems that stop the export. */
    fun errors(chart: BeatstarChart): List<String> = buildList {
        if (chart.notes.isEmpty()) add("The chart has no notes.")
        if (chart.sections.isEmpty()) add("The chart has no stages (sections).")
        if (chart.sections.size > MAX_STAGES) add("The chart has ${chart.sections.size} stages; Beatstar allows at most $MAX_STAGES.")
        val first = chart.notes.minOfOrNull { it.startBeat }
        if (first != null && first < 0) add("Some notes start before the music (the audio offset is negative). Move them later or change the offset.")
    }

    /**
     * Highest score, for the star thresholds: a value per note that grows with the note count (the
     * steps depend on the difficulty), plus 50 per beat line a hold or rail crosses. A hold that ends
     * with a swipe counts as one more note. Holds with an end swipe, and rails, lose one crossed beat.
     * This follows the community converter's rule.
     */
    fun maxScore(chart: BeatstarChart, difficulty: Difficulty): Int {
        val holdSwipes = chart.notes.count { it !is Note.Tap && it.swipe != null }
        val count = chart.notes.size + holdSwipes
        fun valueOf(index: Int): Int = when {
            index <= 10 -> 250
            index <= 25 -> 500
            else -> when (difficulty) {
                Difficulty.Normal -> 750
                Difficulty.Hard -> if (index <= 50) 750 else 1000
                Difficulty.Extreme -> when {
                    index <= 50 -> 750
                    index <= 100 -> 1000
                    else -> 1250
                }
            }
        }
        var score = (1..count).sumOf { valueOf(it) }
        for (n in chart.notes) score += holdBeats(n) * 50
        return score
    }

    /**
     * Beat lines a hold or rail crosses that score 50 each in [maxScore] (0 for a tap). Holds
     * with an end swipe, and rails, lose one.
     */
    fun holdBeats(n: Note): Int {
        if (n is Note.Tap) return 0
        var crossed = (floor(n.endBeat + EPS) - floor(n.startBeat + EPS)).toInt()
        if (crossed > 0 && (n is Note.Rail || n.swipe != null)) crossed--
        return crossed
    }

    /**
     * Lanes the game shows: the highest lane a note starts in, made odd so the track stays centred
     * (at least 3). Rail points outside the track (gimmick `h1>4`) do not add lanes, as in the converter.
     */
    fun laneCount(chart: BeatstarChart): Int {
        val high = chart.notes.maxOfOrNull { it.lane } ?: 0
        return maxOf(3, if (high % 2 == 0) high + 1 else high)
    }

    /**
     * info.json. [offsetSeconds], when not 0, is the offset the notes were moved by (see
     * [alignToAudio]), written as `offset` so an editor can move them back; the game ignores it.
     */
    fun infoJson(details: SongDetails, chart: BeatstarChart, bpm: Double, offsetSeconds: Double = 0.0): String = Json.write(
        linkedMapOf(
            "title" to details.title,
            "artist" to details.artist,
            "id" to details.id,
            "difficulty" to details.difficulty.id,
            "bpm" to bpm,
            "sections" to chart.sections.size,
            "maxScore" to maxScore(chart, details.difficulty),
            "numLanes" to laneCount(chart),
            "type" to details.type,
            "version" to 2,
            "offset" to if (offsetSeconds != 0.0) (offsetSeconds * 1e6).roundToLong() / 1e6 else null,
        ),
    )

    /**
     * Builds the song folder.
     *
     * @param chart the chart, positioned at [bpm] with beat 0 at audio time [offsetSeconds]
     * @param audioBundle the audio.bundle (see [kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank.writeBundle])
     * @param artworkBundle the artwork.bundle, already renamed for this song (see [ArtworkBundle]), or null
     * @param audioAligned the audio was padded with [wholeBeatAlignment]'s silence: the notes move by
     *   whole beats and no offset is left. Otherwise they move by the offset, which info.json keeps.
     */
    fun build(
        chart: BeatstarChart,
        bpm: Double,
        offsetSeconds: Double,
        details: SongDetails,
        audioBundle: ByteArray,
        artworkBundle: ByteArray?,
        chartCabName: String = TextAssetBundleSpec.randomCabName(),
        audioAligned: Boolean = false,
        colours: SongColours? = null,
    ): SongFolder {
        require(bpm > 0) { "BPM must be positive" }
        val shiftSeconds = if (audioAligned) wholeBeatAlignment(bpm, offsetSeconds).first * 60.0 / bpm else offsetSeconds
        val aligned = alignToAudio(withSongEnd(chart), bpm, shiftSeconds).copy(
            id = BeatstarChart.CUSTOM_ID,
            interactionsId = BeatstarChart.CUSTOM_INTERACTIONS_ID,
        )
        val errors = errors(aligned)
        if (errors.isNotEmpty()) throw ExportException(errors.joinToString(" "))
        val warnings = buildList {
            if (aligned.speeds.isEmpty()) add("No speed changes: the game's default speed applies.")
            if (aligned.perfectSizes.isEmpty()) add("No perfect-size changes: the game's default applies.")
            val lanes = aligned.notes.flatMap { n -> if (n is Note.Rail) n.points.map { it.lane } + n.lane else listOf(n.lane) }
            if (lanes.any { it !in 1..3 }) add("Lanes outside 1 to 3 are used (gimmick lanes); the game shows ${laneCount(aligned)} lanes.")
            if (!details.isDeluxe && aligned.notes.any { it.swipe?.isDiagonal == true }) {
                add("The chart has diagonal swipes, which only Deluxe charts have: tick Deluxe.")
            }
            if (!details.isDeluxe && aligned.notes.any { it is Note.Rail }) {
                add("The chart has rails, which the game only plays in Deluxe charts (it stops with an error otherwise): tick Deluxe.")
            }
            if (artworkBundle == null) add("No artwork.bundle: the song has no cover and may not load.")
        }
        val files = linkedMapOf(
            INFO_FILE to infoJson(details, aligned, bpm, if (audioAligned) 0.0 else offsetSeconds).encodeToByteArray(),
            "chart.bundle" to ChartBundle.write(aligned, chartCabName),
            "audio.bundle" to audioBundle,
        )
        artworkBundle?.let { files["artwork.bundle"] = it }
        // One StreakConfig entry per multiplier level of the difficulty.
        // Without colours of its own the song still gets a config.json, with no colours in it.
        files["config.json"] = (
            colours?.forLevels(details.difficulty.multiplierLevels)?.configJson(details.title, details.artist)
                ?: SongColours.plainConfigJson(details.title, details.artist)
            ).encodeToByteArray()
        return SongFolder(files, warnings)
    }

    /** A folder name for the song: letters, digits, `-` and `_` only (the mod turns spaces into `_`). */
    fun folderName(details: SongDetails): String {
        val base = "${details.artist} - ${details.title}".replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_')
        return base.ifEmpty { "song" } + "_" + details.id
    }

    private const val EPS = 1e-6

    /** The most stages a chart can have. */
    const val MAX_STAGES = 5

    /** The file the mod reads first; written last so a song is only seen once it is complete. */
    const val INFO_FILE = "info.json"
}
