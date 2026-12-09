package kiwi.ashley.nicole.beatstudio.core.moonscraper

import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.Effects
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange

/** How `h<a>><b>` rail events pick their hold. */
enum class RailMode {
    /** `a` is the lane the hold started in (the Moonscraper note's lane). The converter's default. */
    StartLane,

    /** `a` is the lane the rail is in at that moment (its last point). The older system. */
    Legacy,
}

data class ConversionOptions(
    val railMode: RailMode = RailMode.StartLane,
    /** When set, a chart with no speed or perfect-size events gets the default ones for this difficulty. */
    val defaultsFor: Difficulty? = Difficulty.Normal,
    val trackName: String = MoonscraperChart.EXPERT_SINGLE,
    val id: Int = BeatstarChart.CUSTOM_ID,
    val interactionsId: String = BeatstarChart.CUSTOM_INTERACTIONS_ID,
    /**
     * Keep BPM changes: beats stay musical beats (tick / resolution) and the changes are returned in
     * [ConversionResult.tempoChanges]. Off, they are flattened to the first BPM, as the game needs.
     */
    val keepTempoChanges: Boolean = false,
)

data class ConversionIssue(val tick: Long?, val message: String, val isError: Boolean)

data class ConversionResult(
    val chart: BeatstarChart,
    /** The song BPM for info.json (the first tempo marker). */
    val bpm: Double,
    val issues: List<ConversionIssue>,
    /** BPM changes after beat 0, only with [ConversionOptions.keepTempoChanges]. */
    val tempoChanges: List<TempoChange> = emptyList(),
    /** False when the file has no BPM marker and [bpm] is only the default. */
    val hasTempo: Boolean = true,
) {
    val errors: List<ConversionIssue> get() = issues.filter { it.isError }
    val warnings: List<ConversionIssue> get() = issues.filterNot { it.isError }
}

/**
 * Converts a Moonscraper chart into a Beatstar chart.
 *
 * Mapping (community conventions):
 * - `[ExpertSingle]` frets 0, 1, 2 are lanes 1, 2, 3 (frets 3 and 4 give lanes 4 and 5). Length > 0 makes a hold.
 * - `[Events]` "section" events are stage ends; other global events are effects by name.
 * - Local events (red flags) hold comma-separated tokens:
 *   `u1` / `dl2` swipe, `/1` `/2` size, `/s1` … `/e` size range, `s050` speed 0.50, `p075` perfect size 0.75,
 *   `h1>2` rail point, `n2+192` extra note (lane 2, 192 ticks long).
 */
object MoonscraperConverter {
    private val SWIPE_TOKEN = Regex("^(ul|ur|dl|dr|u|d|l|r)(\\d)$")
    private val RAIL_TOKEN = Regex("^h(\\d)>(\\d)$")
    private val NOTE_TOKEN = Regex("^n(\\d)(?:\\+(\\d+))?$")
    private val MULTIPLIER_TOKEN = Regex("^([sp])(\\d+)$")
    private val SIZE_TOKEN = Regex("^/(\\d)$")
    private val SIZE_RANGE_START = Regex("^/s(\\d)$")
    private val SIZE_RANGE_END = Regex("^/e\\d?$")

    private class WorkNote(val tick: Long, val lane: Int, val length: Long) {
        var swipe: Swipe? = null
        var size: NoteSize? = null
        val railPoints = mutableListOf<Pair<Long, Int>>() // (tick, lane)
        val isHold get() = length > 0
        val endTick get() = tick + length
        fun covers(t: Long) = t in tick..endTick
        fun currentLane() = railPoints.lastOrNull()?.second ?: lane

        /** Lane at [t], counting rail points placed so far. */
        fun laneAt(t: Long): Int = railPoints.lastOrNull { it.first <= t }?.second ?: lane
    }

    private class Timed(val tick: Long, val value: Double)

    fun convert(text: String, options: ConversionOptions = ConversionOptions()): ConversionResult =
        convert(MoonscraperChart.parse(text), options)

    fun convert(source: MoonscraperChart, options: ConversionOptions = ConversionOptions()): ConversionResult {
        val issues = mutableListOf<ConversionIssue>()
        fun error(tick: Long?, msg: String) { issues += ConversionIssue(tick, msg, true) }
        fun warn(tick: Long?, msg: String) { issues += ConversionIssue(tick, msg, false) }

        val tempo = TempoMap(source.resolution, source.tempos)
        if (source.tempos.isEmpty()) warn(null, "No BPM marker found; using ${TempoMap.DEFAULT_BPM} BPM")
        val keepTempo = options.keepTempoChanges
        if (tempo.hasTempoChanges && !keepTempo) warn(null, "BPM changes are flattened to the first BPM (${tempo.firstBpm})")
        fun beatOf(tick: Long): Double = if (keepTempo) tick.toDouble() / source.resolution else tempo.beatAt(tick)

        // Global events: sections and effects.
        val sectionTicks = mutableListOf<Long>()
        val effectsByTick = linkedMapOf<Long, MutableList<Int>>()
        for (event in source.globalEvents) {
            val name = event.text.substringBefore(' ').trim()
            if (name.equals("section", ignoreCase = true)) {
                sectionTicks += event.tick
            } else {
                val id = Effects.id(name)
                if (id == null) error(event.tick, "Unknown effect '$name'") else effectsByTick.getOrPut(event.tick) { mutableListOf() } += id
            }
        }
        sectionTicks.sort()
        if (sectionTicks.isEmpty()) error(null, "The chart has no sections. Add at least one in Moonscraper.")
        if (sectionTicks.size > SongExport.MAX_STAGES) error(null, "The chart has ${sectionTicks.size} sections; Beatstar supports at most ${SongExport.MAX_STAGES}.")

        val track = source.tracks[options.trackName]
        if (track == null) error(null, "No [${options.trackName}] track found")
        val notes = mutableListOf<WorkNote>()
        val seen = HashSet<Pair<Long, Int>>()
        for (n in track?.notes.orEmpty()) {
            if (n.fret !in 0..4) continue // 5, 6, 7 are forced / tap / open modifiers
            if (seen.add(n.tick to n.fret + 1)) notes += WorkNote(n.tick, n.fret + 1, n.length)
        }

        val flags = track?.events.orEmpty().map { e -> e.tick to e.text.lowercase().split(',').map { it.trim() }.filter { it.isNotEmpty() } }

        // Extra notes first, so later tokens can target them.
        for ((tick, tokens) in flags) for (token in tokens) {
            NOTE_TOKEN.matchEntire(token)?.let { m ->
                val lane = m.groupValues[1].toInt()
                val length = m.groupValues[2].toLongOrNull() ?: 0L
                if (seen.add(tick to lane)) notes += WorkNote(tick, lane, length)
            }
        }
        notes.sortWith(compareBy({ it.tick }, { it.lane }))

        val speeds = mutableListOf<Timed>()
        val perfects = mutableListOf<Timed>()
        var openRange: Pair<Long, NoteSize>? = null

        fun applySize(from: Long, to: Long, size: NoteSize) {
            notes.filter { it.tick in from..to }.forEach { it.size = size }
        }

        for ((tick, tokens) in flags) for (token in tokens) {
            when {
                NOTE_TOKEN.matches(token) -> Unit
                SIZE_RANGE_END.matches(token) -> {
                    val open = openRange
                    if (open == null) warn(tick, "Size range end '$token' without a start") else applySize(open.first, tick, open.second)
                    openRange = null
                }
                SIZE_RANGE_START.matches(token) -> {
                    val size = NoteSize.fromProto(token.substring(2).toInt())
                    if (size == null) error(tick, "Invalid size in '$token'; sizes must be 1 or 2") else openRange = tick to size
                }
                SIZE_TOKEN.matches(token) -> {
                    val size = NoteSize.fromProto(token.substring(1).toInt())
                    if (size == null) error(tick, "Invalid size in '$token'; sizes must be 1 or 2") else applySize(tick, tick, size)
                }
                MULTIPLIER_TOKEN.matches(token) -> {
                    val m = MULTIPLIER_TOKEN.matchEntire(token)!!
                    val value = m.groupValues[2].toInt() / 100.0
                    (if (m.groupValues[1] == "s") speeds else perfects) += Timed(tick, value)
                }
                RAIL_TOKEN.matches(token) -> {
                    val m = RAIL_TOKEN.matchEntire(token)!!
                    val from = m.groupValues[1].toInt()
                    val to = m.groupValues[2].toInt()
                    val target = notes.firstOrNull { n ->
                        n.isHold && n.covers(tick) && when (options.railMode) {
                            RailMode.StartLane -> n.lane == from
                            RailMode.Legacy -> n.currentLane() == from
                        }
                    }
                    if (target == null) error(tick, "Rail event '$token' has no hold in lane $from to attach to")
                    else target.railPoints += tick to to
                }
                SWIPE_TOKEN.matches(token) -> {
                    val m = SWIPE_TOKEN.matchEntire(token)!!
                    val swipe = Swipe.fromCode(m.groupValues[1])!!
                    val lane = m.groupValues[2].toInt()
                    val target = notes.firstOrNull { it.tick == tick && it.lane == lane }
                        ?: notes.firstOrNull { it.isHold && it.tick < tick && tick <= it.endTick && (it.lane == lane || it.laneAt(tick) == lane) }
                    if (target == null) error(tick, "Swipe '$token' has no note in lane $lane")
                    else target.swipe = swipe
                }
                else -> warn(tick, "Unknown event '$token'")
            }
        }
        openRange?.let { warn(it.first, "Size range started here is never closed") }

        // Build Beatstar notes.
        val beatNotes = notes.map { n ->
            val start = NotePoint(beatOf(n.tick), n.lane)
            when {
                n.railPoints.isNotEmpty() -> {
                    val pts = n.railPoints.sortedBy { it.first }.toMutableList()
                    if (pts.first().first != n.tick) pts.add(0, n.tick to n.lane)
                    if (pts.last().first != n.endTick) pts.add(n.endTick to pts.last().second)
                    Note.Rail(pts.map { (t, l) -> NotePoint(beatOf(t), l) }, n.lane, n.swipe, n.size)
                }
                n.isHold -> Note.Hold(start, NotePoint(beatOf(n.endTick), n.lane), n.lane, n.swipe, n.size)
                else -> Note.Tap(start.beat, n.lane, n.swipe, n.size)
            }
        }.sortedBy { it.startBeat }

        val maxLane = beatNotes.maxOfOrNull { it.lane } ?: 0
        if (maxLane > 3) warn(null, "Lanes above 3 are used; this app is built for 3 lanes")
        if (beatNotes.isEmpty()) error(null, "The chart has no notes")

        val sectionBeats = sectionTicks.map { beatOf(it) }
        fun timeline(events: List<Timed>, defaults: List<Double>?): List<TimedMultiplier> {
            if (events.isNotEmpty()) {
                val sorted = events.sortedBy { it.tick }
                if (sorted.first().tick != 0L) warn(sorted.first().tick, "No speed / perfect event at tick 0: the game default applies until the first one")
                return sorted.map { TimedMultiplier(if (it.tick == 0L) null else beatOf(it.tick), it.value) }
            }
            if (defaults == null || sectionBeats.isEmpty()) return emptyList()
            // Stage 1 starts at 0; stage i + 1 starts at the end of stage i.
            return sectionBeats.indices.map { i ->
                TimedMultiplier(if (i == 0) null else sectionBeats[i - 1], defaults[i.coerceAtMost(defaults.lastIndex)])
            }
        }
        val difficulty = options.defaultsFor
        val chart = BeatstarChart(
            id = options.id,
            interactionsId = options.interactionsId,
            notes = beatNotes,
            sections = sectionBeats,
            perfectSizes = timeline(perfects, difficulty?.defaultPerfectSizes),
            speeds = timeline(speeds, difficulty?.defaultSpeeds),
            effects = effectsByTick.entries.sortedBy { it.key }.map { (tick, ids) -> EffectEvent(beatOf(tick), ids) },
        )
        val changes = if (!keepTempo) emptyList() else source.tempos.sortedBy { it.tick }
            .filter { it.tick > 0 }
            .map { TempoChange(it.tick.toDouble() / source.resolution, it.bpm) }
        return ConversionResult(chart, tempo.firstBpm, issues, changes, hasTempo = source.tempos.isNotEmpty())
    }
}
