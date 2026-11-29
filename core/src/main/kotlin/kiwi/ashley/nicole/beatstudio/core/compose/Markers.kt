package kiwi.ashley.nicole.beatstudio.core.compose

import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.play.MultiplierTimeline
import kotlin.math.abs
import kotlin.math.roundToLong

/** The kinds of timeline markers the editor shows as lines across the track. */
enum class MarkerKind { Stage, Speed, Perfect, Effect }

/**
 * A line on the editor's track: a stage end, a speed or perfect-size change, or an effect.
 * [isStart] marks the speed or perfect size that applies from the start of the song (it has no
 * beat in the chart, so it is drawn at beat 0 and cannot be moved or deleted).
 */
data class Marker(val kind: MarkerKind, val beat: Double, val isStart: Boolean = false)

/** Every marker of the chart, sorted by beat. */
fun BeatstarChart.markers(): List<Marker> = buildList {
    sections.forEach { add(Marker(MarkerKind.Stage, it)) }
    speeds.forEach { add(Marker(MarkerKind.Speed, it.beat ?: 0.0, isStart = it.beat == null)) }
    perfectSizes.forEach { add(Marker(MarkerKind.Perfect, it.beat ?: 0.0, isStart = it.beat == null)) }
    effects.forEach { add(Marker(MarkerKind.Effect, it.beat)) }
}.sortedWith(compareBy({ it.beat }, { it.kind }))

private const val SAME_BEAT = 1e-6

private fun same(a: Double?, b: Double) = a != null && abs(a - b) < SAME_BEAT

/** The multiplier of a speed or perfect-size marker, or null for other markers. */
fun BeatstarChart.multiplierOf(marker: Marker): Double? {
    val list = when (marker.kind) {
        MarkerKind.Speed -> speeds
        MarkerKind.Perfect -> perfectSizes
        else -> return null
    }
    return list.firstOrNull { if (marker.isStart) it.beat == null else same(it.beat, marker.beat) }?.multiplier
}

/** The effect ids of an effect marker, or an empty list. */
fun BeatstarChart.effectsOf(marker: Marker): List<Int> =
    if (marker.kind != MarkerKind.Effect) emptyList()
    else effects.firstOrNull { same(it.beat, marker.beat) }?.effectIds.orEmpty()

/** Index (1-based) of the stage that a stage-end marker ends. */
fun BeatstarChart.stageNumberOf(marker: Marker): Int = sections.sorted().indexOfFirst { same(it, marker.beat) } + 1

/** Default multipliers when a chart has no speed or perfect-size list (as in [kiwi.ashley.nicole.beatstudio.core.play.Playfield]). */
private const val DEFAULT_SPEED = 0.8
private const val DEFAULT_PERFECT = 1.0

private fun ChartDraft.setList(kind: MarkerKind, list: List<TimedMultiplier>) =
    if (kind == MarkerKind.Speed) setTimelines(speeds = list) else setTimelines(perfectSizes = list)

/** Beatstar charts have between 1 and this many stages. */
const val MAX_STAGES = 5

/** Why a new stage end cannot go at a beat, or null when it can. */
enum class StageRefusal { Full, Taken, AtStart }

/**
 * Why no stage end can be added at [beat]: the chart already has [MAX_STAGES] stages, a stage
 * already ends there, or it is at the start.
 */
fun BeatstarChart.stageRefusal(beat: Double): StageRefusal? = when {
    beat <= 0 -> StageRefusal.AtStart
    sections.any { same(it, beat) } -> StageRefusal.Taken
    sections.size >= MAX_STAGES -> StageRefusal.Full
    else -> null
}

/**
 * Adds a marker of [kind] at [beat] in one undo step and returns it, or null when there can be
 * none there (a sixth stage, or a marker of that kind already on that beat). A new speed or
 * perfect-size change starts with the [ChartDraft.difficulty]'s default for the stage at that
 * beat (as the converter's tables); a new effect is the first effect in the list.
 */
fun ChartDraft.addMarker(kind: MarkerKind, beat: Double): Marker? {
    val b = base
    if (beat < 0) return null
    when (kind) {
        MarkerKind.Stage -> {
            if (b.stageRefusal(beat) != null) return null
            setTimelines(sections = b.sections + beat)
        }
        MarkerKind.Speed, MarkerKind.Perfect -> {
            val list = if (kind == MarkerKind.Speed) b.speeds else b.perfectSizes
            val default = if (kind == MarkerKind.Speed) DEFAULT_SPEED else DEFAULT_PERFECT
            if (list.any { same(it.beat ?: 0.0, beat) }) return null
            val table = if (kind == MarkerKind.Speed) difficulty.defaultSpeeds else difficulty.defaultPerfectSizes
            val stage = b.sections.count { it <= beat + SAME_BEAT }
            val value = table.getOrNull(stage) ?: table.lastOrNull() ?: MultiplierTimeline(list, default).at(beat)
            // The start entry of an empty list keeps the value in force (the first stage's default).
            val startValue = if (list.isEmpty()) table.firstOrNull() ?: value else value
            // An empty list first gets the entry that applies from the start.
            val start = if (list.isEmpty()) listOf(TimedMultiplier(null, startValue)) else emptyList()
            if (list.isEmpty() && beat <= 0) {
                setList(kind, start)
                return Marker(kind, 0.0, isStart = true)
            }
            setList(kind, list + start + TimedMultiplier(beat, value))
            return Marker(kind, beat)
        }
        MarkerKind.Effect -> {
            if (b.effects.any { same(it.beat, beat) }) return null
            setTimelines(effects = b.effects + EffectEvent(beat, listOf(1)))
        }
    }
    return Marker(kind, beat)
}

/**
 * Moves [marker] to [beat] in one undo step and returns it at its new place. A stage end moves
 * the speed and perfect-size changes on the same beat with it, since they usually go together.
 * Returns the marker unchanged when it cannot move there (a start entry, an occupied beat, or
 * before beat 0).
 */
fun ChartDraft.moveMarker(marker: Marker, beat: Double): Marker {
    val b = base
    if (marker.isStart || beat < 0 || same(marker.beat, beat)) return marker
    fun moveEntries(list: List<TimedMultiplier>) =
        list.map { if (same(it.beat, marker.beat)) it.copy(beat = beat) else it }
    when (marker.kind) {
        MarkerKind.Stage -> {
            if (beat <= 0 || b.sections.any { same(it, beat) }) return marker
            val clash = { l: List<TimedMultiplier> -> l.any { same(it.beat, beat) } }
            setTimelines(
                sections = b.sections.map { if (same(it, marker.beat)) beat else it },
                speeds = if (clash(b.speeds)) b.speeds else moveEntries(b.speeds),
                perfectSizes = if (clash(b.perfectSizes)) b.perfectSizes else moveEntries(b.perfectSizes),
            )
        }
        MarkerKind.Speed -> {
            if (b.speeds.any { same(it.beat ?: 0.0, beat) }) return marker
            setTimelines(speeds = moveEntries(b.speeds))
        }
        MarkerKind.Perfect -> {
            if (b.perfectSizes.any { same(it.beat ?: 0.0, beat) }) return marker
            setTimelines(perfectSizes = moveEntries(b.perfectSizes))
        }
        MarkerKind.Effect -> {
            if (b.effects.any { same(it.beat, beat) }) return marker
            setTimelines(effects = b.effects.map { if (same(it.beat, marker.beat)) it.copy(beat = beat) else it })
        }
    }
    return marker.copy(beat = beat)
}

/** Sets the multiplier of a speed or perfect-size marker (kept in 0.05..3, rounded to 0.01). */
fun ChartDraft.setMultiplier(marker: Marker, value: Double): Boolean {
    val v = (value.coerceIn(0.05, 3.0) * 100).roundToLong() / 100.0
    fun update(list: List<TimedMultiplier>) =
        list.map { if (if (marker.isStart) it.beat == null else same(it.beat, marker.beat)) it.copy(multiplier = v) else it }
    val before = base
    when (marker.kind) {
        MarkerKind.Speed -> setTimelines(speeds = update(base.speeds))
        MarkerKind.Perfect -> setTimelines(perfectSizes = update(base.perfectSizes))
        else -> return false
    }
    return base != before
}

/** Sets the effects fired by an effect marker. An empty list is refused (delete the marker instead). */
fun ChartDraft.setEffects(marker: Marker, ids: List<Int>): Boolean {
    if (marker.kind != MarkerKind.Effect || ids.isEmpty()) return false
    val before = base
    setTimelines(effects = base.effects.map { if (same(it.beat, marker.beat)) it.copy(effectIds = ids) else it })
    return base != before
}

/**
 * Deletes [marker] in one undo step. The start entries cannot be deleted. Deleting every stage
 * end leaves one stage; the export then ends it after the last note ([SongExport.withFinalStage]).
 */
fun ChartDraft.removeMarker(marker: Marker): Boolean {
    val b = base
    if (marker.isStart) return false
    when (marker.kind) {
        MarkerKind.Stage -> {
            setTimelines(sections = b.sections.filterNot { same(it, marker.beat) })
        }
        MarkerKind.Speed -> setTimelines(speeds = b.speeds.filterNot { same(it.beat, marker.beat) })
        MarkerKind.Perfect -> setTimelines(perfectSizes = b.perfectSizes.filterNot { same(it.beat, marker.beat) })
        MarkerKind.Effect -> setTimelines(effects = b.effects.filterNot { same(it.beat, marker.beat) })
    }
    return base != b
}
