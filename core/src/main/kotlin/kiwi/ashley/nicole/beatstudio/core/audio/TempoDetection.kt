package kiwi.ashley.nicole.beatstudio.core.audio

import kiwi.ashley.nicole.beatstudio.core.compose.TapTempo
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * Turns the beats a beat tracker heard in a song (their song times) into a tempo map: the first
 * BPM, the offset of beat 0 and a tempo change wherever the music changes tempo and keeps it.
 *
 * 1. The BPM between each two beats, brought into [minBpm]..[maxBpm] by doubling or halving
 *    (a tracker sometimes follows half or double time), then smoothed by a running median.
 * 2. Sections: a new one starts when the smoothed BPM stays away from the current section's for
 *    [MIN_RUN] beats. Short sections join a neighbour, and neighbours with nearly the same tempo
 *    (or double or half of it) join.
 * 3. Each section's BPM and phase are fitted through its beats like tap tempo ([TapTempo]).
 * 4. A beat tracker takes a few seconds to follow a change, so each change is put on the whole
 *    beat of the tempo before it where the two grids best match the song's attacks ([Waveform]).
 *    Without a waveform it goes on the beat that best matches the new section's phase.
 */
object TempoDetection {
    /** A tempo map found in the music and how well the beats fit it (0..1). */
    data class Detected(val timing: SongTiming, val strength: Double)

    fun fromBeats(beats: DoubleArray, waveform: Waveform? = null, minBpm: Double = 70.0, maxBpm: Double = 180.0): Detected? {
        val b = beats.sorted().distinct().toDoubleArray()
        if (b.size < MIN_BEATS) return null
        val fold = { bpm: Double -> fold(bpm, minBpm, maxBpm) }
        var sections = split(b, fold)
        var fits = sections.map { fit(b, it, fold) ?: return null }
        // Join neighbours with nearly the same tempo, then fit again.
        var i = 1
        while (i < sections.size) {
            if (sameTempo(fits[i - 1].bpm, fits[i].bpm)) {
                val joined = sections[i - 1].first..sections[i].last
                val fit = fit(b, joined, fold) ?: return null
                sections = sections.take(i - 1) + listOf(joined) + sections.drop(i + 1)
                fits = fits.take(i - 1) + fit + fits.drop(i + 1)
                i = maxOf(1, i - 1)
            } else {
                i++
            }
        }

        val first = fits[0]
        val firstEnd = if (sections.size > 1) b[sections[1].first] else Double.MAX_VALUE
        val offset = waveform?.let { BeatAlign.offsetNear(it, first.bpm, first.offset, toSeconds = minOf(it.seconds, firstEnd)) }
            ?: first.offset
        var timing = SongTiming(first.bpm, Math.round(offset * 1000) / 1000.0)
        for (k in 1 until sections.size) {
            timing = addChange(timing, b[sections[k].first], fits[k], waveform)
        }
        return Detected(timing, strength(b, timing))
    }

    /** A section's tempo: the rounded BPM and the phase of its beats for it, in (-beat / 2, beat / 2]. */
    private class Fit(val bpm: Double, val offset: Double)

    /** Beat index ranges of [b] with a steady tempo each, short ones joined to a neighbour. */
    private fun split(b: DoubleArray, fold: (Double) -> Double): List<IntRange> {
        val n = b.size - 1
        val bpm = DoubleArray(n) { fold(60.0 / (b[it + 1] - b[it])) }
        val smooth = DoubleArray(n) { median(bpm, it - SMOOTH, it + SMOOTH) }
        val starts = mutableListOf(0)
        var run = 0
        for (i in 0 until n) {
            val start = starts.last()
            val ref = if (i - run > start) median(smooth, start, i - run - 1) else smooth[i]
            run = if (!sameTempo(ref, smooth[i], SPLIT_TOLERANCE)) run + 1 else 0
            if (run >= MIN_RUN) {
                starts += i - run + 1
                run = 0
            }
        }
        // Sections shorter than MIN_SECTION join the neighbour with the closer tempo.
        while (starts.size > 1) {
            val ranges = starts.indices.map { starts[it] until (starts.getOrNull(it + 1) ?: b.size) }
            val shortest = ranges.indices.minBy { ranges[it].count() }
            if (ranges[shortest].count() >= MIN_SECTION) break
            val tempo = { r: IntRange -> median(smooth, r.first, minOf(r.last, n - 1)) }
            val here = tempo(ranges[shortest])
            val joinPrevious = when (shortest) {
                0 -> false
                ranges.size - 1 -> true
                else -> abs(tempo(ranges[shortest - 1]) - here) <= abs(tempo(ranges[shortest + 1]) - here)
            }
            starts.removeAt(if (joinPrevious) shortest else shortest + 1)
        }
        return starts.indices.map { starts[it] until (starts.getOrNull(it + 1) ?: b.size) }
    }

    /** The tempo of the beats [range] of [b], fitted like tap tempo. Beats much closer than the others (extra beats) are left out. */
    private fun fit(b: DoubleArray, range: IntRange, fold: (Double) -> Double): Fit? {
        val intervals = (range.first until range.last).map { b[it + 1] - b[it] }.sorted()
        if (intervals.isEmpty()) return null
        val median = intervals[intervals.size / 2]
        val taps = TapTempo(resetAfterSeconds = Double.MAX_VALUE, maxTaps = Int.MAX_VALUE)
        var last = Double.NEGATIVE_INFINITY
        for (i in range) if (b[i] - last >= median * 0.6) {
            taps.tap(b[i])
            last = b[i]
        }
        val estimate = taps.estimate() ?: return null
        val bpm = TapTempo.roundBpm(fold(estimate.bpm))
        return Fit(bpm, taps.offsetFor(bpm))
    }

    /**
     * [timing] with a change to [fit]'s tempo near [heardAt], where the tracker's beats of the new
     * tempo start: on a whole beat of the tempo before, up to [SEARCH_SECONDS] earlier.
     */
    private fun addChange(timing: SongTiming, heardAt: Double, fit: Fit, waveform: Waveform?): SongTiming {
        val last = timing.segments.last()
        val beat = 60.0 / last.bpm
        val lo = maxOf(heardAt - SEARCH_SECONDS, timing.segmentStartSeconds(timing.segments.size - 1) + beat)
        val hi = heardAt + beat
        val from = ceil(timing.beatAt(lo) - 1e-9).toLong()
        val to = floor(timing.beatAt(hi) + 1e-9).toLong()
        if (to < from) return timing
        val newBeat = 60.0 / fit.bpm
        val best = (from..to).maxBy { k ->
            val at = timing.secondsAt(k.toDouble())
            if (waveform != null) {
                // How well the old grid fits the attacks before the change and the new one after it.
                var score = 0.0
                BeatAlign.forEachAttack(waveform, lo - SCORE_SECONDS, hi + SCORE_SECONDS) { t, w ->
                    score += w * cos(2 * PI * (t - at) / if (t < at) beat else newBeat)
                }
                score
            } else {
                // The new section's own phase, then the beat nearest to where it was heard.
                -abs(wrap(at - fit.offset, newBeat)) * 1000 - abs(at - heardAt)
            }
        }
        return timing.copy(changes = timing.changes + TempoChange(best.toDouble(), fit.bpm))
    }

    /** The share of [b] within an eighth of a beat of [timing]'s grid. */
    private fun strength(b: DoubleArray, timing: SongTiming): Double =
        b.count { val x = timing.beatAt(it); abs(x - x.roundToLong()) < 0.125 }.toDouble() / b.size

    /** [x] modulo [period], in (-period / 2, period / 2]. */
    private fun wrap(x: Double, period: Double): Double {
        var d = x % period
        if (d > period / 2) d -= period
        if (d <= -period / 2) d += period
        return d
    }

    private fun fold(bpm: Double, minBpm: Double, maxBpm: Double): Double {
        var x = bpm
        while (x > maxBpm && x / 2 >= minBpm) x /= 2
        while (x < minBpm && x * 2 <= maxBpm) x *= 2
        return x
    }

    /** Tempos within [tolerance] (a share), or one double the other within it. */
    private fun sameTempo(a: Double, b: Double, tolerance: Double = JOIN_TOLERANCE): Boolean {
        val ratio = maxOf(a, b) / minOf(a, b)
        return ratio <= 1 + tolerance || abs(ratio - 2) <= 2 * tolerance
    }

    /** The median of [x] from index [from] to [to] (both included, clamped to its bounds). */
    private fun median(x: DoubleArray, from: Int, to: Int): Double {
        val part = x.copyOfRange(from.coerceAtLeast(0), (to + 1).coerceAtMost(x.size)).sorted()
        return part[part.size / 2]
    }

    /** Fewer beats than this: no tempo. */
    const val MIN_BEATS = 8
    /** Beats on each side of the running median. */
    private const val SMOOTH = 4
    /** Beats in a row at another tempo that start a new section. */
    private const val MIN_RUN = 8
    /** Shortest section, in beats. */
    private const val MIN_SECTION = 16
    /** A tempo this much (a share) away from the section's starts a new one. */
    private const val SPLIT_TOLERANCE = 0.025
    /** Fitted tempos closer than this (a share) are one. */
    private const val JOIN_TOLERANCE = 0.008
    /** How far before the tracker's first beat of a new tempo the change can be. */
    private const val SEARCH_SECONDS = 8.0
    /** Attacks this far around the search range decide where a change goes. */
    private const val SCORE_SECONDS = 6.0
}
