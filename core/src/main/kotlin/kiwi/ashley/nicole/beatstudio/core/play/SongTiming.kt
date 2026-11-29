package kiwi.ashley.nicole.beatstudio.core.play

import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier

/** From [beat] on, the music plays at [bpm]. */
data class TempoChange(val beat: Double, val bpm: Double)

/**
 * Maps chart beats to song time: [bpm] from beat 0, then each of [changes] from its beat on.
 *
 * Beatstar itself has one BPM per song, so a chart with tempo changes is flattened to [bpm]
 * for the game (see [flatten]). In the app the beats follow the music, so the grid stays on
 * the beat after a change.
 *
 * @param offsetSeconds audio time of beat 0. Positive when the music starts with a gap
 *   before the chart's first beat; use it to fix sync for a given audio file.
 * @param changes tempo changes after beat 0, in any order. Changes at beat 0 or below and
 *   repeats of the same beat are dropped (the first BPM is [bpm]).
 */
data class SongTiming(val bpm: Double, val offsetSeconds: Double = 0.0, val changes: List<TempoChange> = emptyList()) {
    init {
        require(bpm > 0) { "BPM must be positive" }
        require(changes.all { it.bpm > 0 }) { "BPM must be positive" }
    }

    /** The tempo segments in order: the first starts at beat 0 with [bpm]. */
    val segments: List<TempoChange> = buildList {
        add(TempoChange(0.0, bpm))
        for (c in changes.sortedBy { it.beat }) if (c.beat > last().beat + 1e-9) add(c)
    }

    val hasChanges: Boolean get() = segments.size > 1

    // Song time at the start of each segment.
    private val segmentSeconds = DoubleArray(segments.size).also { s ->
        s[0] = offsetSeconds
        for (i in 1 until segments.size) {
            s[i] = s[i - 1] + (segments[i].beat - segments[i - 1].beat) * 60.0 / segments[i - 1].bpm
        }
    }

    private fun segmentAtBeat(beat: Double): Int {
        var i = segments.size - 1
        while (i > 0 && segments[i].beat > beat) i--
        return i
    }

    private fun segmentAtSeconds(seconds: Double): Int {
        var i = segments.size - 1
        while (i > 0 && segmentSeconds[i] > seconds) i--
        return i
    }

    /** Before beat 0 the first BPM applies, after the last change the last one. */
    fun secondsAt(beat: Double): Double {
        val i = segmentAtBeat(beat)
        return segmentSeconds[i] + (beat - segments[i].beat) * 60.0 / segments[i].bpm
    }

    fun beatAt(seconds: Double): Double {
        val i = segmentAtSeconds(seconds)
        return segments[i].beat + (seconds - segmentSeconds[i]) * segments[i].bpm / 60.0
    }

    /** The tempo at [beat]. */
    fun bpmAt(beat: Double): Double = segments[segmentAtBeat(beat)].bpm

    /** Index in [segments] of the tempo playing at song time [seconds]. */
    fun segmentIndexAt(seconds: Double): Int = segmentAtSeconds(seconds)

    /** Song time where segment [index] starts. */
    fun segmentStartSeconds(index: Int): Double = segmentSeconds[index]

    /** The same beat with every tempo change removed: beats of [bpm] from the same offset. */
    fun flatBeat(beat: Double): Double = if (!hasChanges) beat else (secondsAt(beat) - offsetSeconds) * bpm / 60.0

    /** The single-BPM timing the game uses for this song. */
    fun flat(): SongTiming = SongTiming(bpm, offsetSeconds)

    /** [chart] in beats of [flat]: every note keeps its song time. Unchanged without tempo changes. */
    fun flatten(chart: kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart): kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart =
        if (!hasChanges) chart else chart.mapBeats(::flatBeat)
}

/** A step function over beats built from a speed or perfect-size list. */
class MultiplierTimeline(entries: List<TimedMultiplier>, private val default: Double) {
    private val steps: List<Pair<Double, Double>> =
        entries.map { (it.beat ?: 0.0) to it.multiplier }.sortedBy { it.first }

    fun at(beat: Double): Double = steps.lastOrNull { it.first <= beat }?.second ?: steps.firstOrNull()?.second ?: default
}
