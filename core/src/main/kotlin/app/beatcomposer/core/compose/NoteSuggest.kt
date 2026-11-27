package app.beatcomposer.core.compose

import app.beatcomposer.core.audio.Waveform
import app.beatcomposer.core.model.Difficulty
import app.beatcomposer.core.model.Note
import app.beatcomposer.core.play.SongTiming
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Suggests taps on the strong hits of the music, found in its [Waveform], so a chart can be
 * started quickly and then fixed by hand. Suggestions keep to the grid, avoid the notes already
 * there, and stay within the [CheckLimits] of the difficulty, so they do not raise [ChartCheck]
 * issues by themselves.
 */
object NoteSuggest {
    /** A sudden rise in loudness at [seconds]; [strength] is how big the rise is (0..1). */
    data class Onset(val seconds: Double, val strength: Double)

    /** How many hits to keep: [Fewer] only the strongest ones. */
    enum class Sensitivity(val threshold: Double) { Fewer(2.2), Normal(1.5), More(1.0) }

    /** Half the width of the window, in seconds, that a hit must stand out from. */
    private const val LOCAL_SECONDS = 0.6

    /** A rise smaller than this (of the loudest moment) is never a hit. */
    private const val MIN_RISE = 0.04

    /**
     * The hits in [waveform]: slices where the loudness rises more than the slices next to them,
     * and clearly more than usual around them (by [sensitivity] standard deviations).
     */
    fun onsets(waveform: Waveform, sensitivity: Sensitivity = Sensitivity.Normal): List<Onset> {
        val p = waveform.peaks
        val bps = waveform.bucketsPerSecond
        if (p.size < 3) return emptyList()
        val rise = DoubleArray(p.size)
        for (i in 1 until p.size) rise[i] = maxOf(0.0, (p[i] - p[i - 1]).toDouble())
        // Running sums for the local mean and deviation.
        val sum = DoubleArray(p.size + 1)
        val sq = DoubleArray(p.size + 1)
        for (i in rise.indices) {
            sum[i + 1] = sum[i] + rise[i]
            sq[i + 1] = sq[i] + rise[i] * rise[i]
        }
        val half = (LOCAL_SECONDS * bps).toInt().coerceAtLeast(2)
        val out = ArrayList<Onset>()
        for (i in 1 until p.size) {
            val r = rise[i]
            if (r < MIN_RISE) continue
            // A local peak (ties go to the first slice).
            if (r < rise[i - 1] || (i + 1 < p.size && r <= rise[i + 1])) continue
            if (i >= 2 && r <= rise[i - 2]) continue
            val from = maxOf(0, i - half)
            val to = minOf(p.size, i + half + 1)
            val n = (to - from).toDouble()
            val mean = (sum[to] - sum[from]) / n
            val sd = sqrt(maxOf(0.0, (sq[to] - sq[from]) / n - mean * mean))
            if (r < mean + sensitivity.threshold * sd) continue
            // The attack is somewhere in slice i: count it at its middle, like BeatAlign.
            out += Onset((i + 0.5) / bps, r)
        }
        return out
    }

    /**
     * Taps for the hits of [waveform] between [fromBeat] and [toBeat], snapped to [snap], that
     * fit around [existing] notes. Stronger hits are kept first; lanes go to the lane that has
     * been free the longest, so notes do not pile up in one lane.
     */
    fun suggest(
        waveform: Waveform,
        timing: SongTiming,
        existing: List<Note>,
        snap: BeatSnap,
        difficulty: Difficulty,
        sensitivity: Sensitivity = Sensitivity.Normal,
        laneCount: Int = 3,
        fromBeat: Double = 0.0,
        toBeat: Double = Double.MAX_VALUE,
        limits: CheckLimits = CheckLimits.of(difficulty),
    ): List<Note.Tap> {
        fun sec(beat: Double) = timing.secondsAt(beat)
        val step = snap.stepBeats

        // Hits on the grid, the strongest per grid beat.
        val byBeat = HashMap<Long, Pair<Double, Double>>()
        for (o in onsets(waveform, sensitivity)) {
            val beat = snap.snap(timing.beatAt(o.seconds))
            if (beat < 0 || beat < fromBeat - 1e-9 || beat >= toBeat) continue
            val key = Math.round(beat * snap.perBeat)
            val old = byBeat[key]
            if (old == null || o.strength > old.second) byBeat[key] = beat to o.strength
        }
        // Not where a note already starts, or inside a hold or rail.
        val candidates = byBeat.values
            .filter { (beat, _) -> existing.none { n -> beat > n.startBeat - step / 2 && beat < n.endBeat + step / 2 } }
            .sortedByDescending { it.second }

        // Strongest first, keeping the density and the spacing of the difficulty.
        val window = limits.densityWindowSeconds
        // ChartCheck flags a window of notes starting at a note when count / window > max.
        val maxInWindow = (limits.maxNotesPerSecond * window).toInt().coerceAtLeast(1)
        // Every note start (existing and kept), sorted, for the density.
        val all = ArrayList(existing.map { sec(it.startBeat) }.sorted())
        // Two suggestions keep at least this gap (they may end up in the same lane).
        val spacing = limits.minLaneGapSeconds
        val kept = ArrayList<Double>() // seconds, sorted
        val keptBeats = ArrayList<Double>()
        fun lowerBound(list: List<Double>, x: Double): Int {
            var lo = 0
            var hi = list.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (list[mid] < x) lo = mid + 1 else hi = mid
            }
            return lo
        }
        fun countIn(from: Double, to: Double) = lowerBound(all, to) - lowerBound(all, from)
        for ((beat, _) in candidates) {
            val t = sec(beat)
            val k = lowerBound(kept, t)
            if (k < kept.size && kept[k] - t < spacing) continue
            if (k > 0 && t - kept[k - 1] < spacing) continue
            // Every window that would hold t starts at a note in (t - window, t], or at t.
            var fits = countIn(t, t + window) + 1 <= maxInWindow
            var s0 = lowerBound(all, t - window)
            while (fits && s0 < all.size && all[s0] <= t) {
                val from = all[s0]
                if (from > t - window) fits = countIn(from, from + window) + 1 <= maxInWindow
                s0++
            }
            if (!fits) continue
            kept.add(k, t)
            keptBeats.add(k, beat)
            all.add(lowerBound(all, t), t)
        }

        // Lanes, in time order: the lane free the longest, where the gap is long enough.
        val lastEnd = DoubleArray(laneCount + 1) { Double.NEGATIVE_INFINITY }
        val result = ArrayList<Note.Tap>()
        val notes = existing.sortedBy { it.startBeat }
        var e = 0
        val laneOrder = centreFirst(laneCount)
        for ((idx, beat) in keptBeats.withIndex()) {
            val t = kept[idx]
            while (e < notes.size && notes[e].startBeat <= beat) {
                val n = notes[e++]
                val end = sec(n.endBeat)
                val lane = if (n is Note.Rail) n.points.last().lane else n.lane
                if (lane in 1..laneCount) lastEnd[lane] = maxOf(lastEnd[lane], end)
            }
            // Holds still held, and notes coming up soon, rule out their lane.
            val busy = HashSet<Int>()
            var held = 0
            for (n in notes) {
                if (n.startBeat > beat + step) break
                if (n.startBeat < beat && n.endBeat > beat) {
                    held++
                    busy += n.lane
                    if (n is Note.Rail) busy += Math.round(n.laneAt(beat)).toInt()
                }
            }
            if (held >= 2) continue
            for (n in notes) {
                if (n.startBeat <= beat) continue
                if (sec(n.startBeat) - t >= limits.minSwipeAfterHoldSeconds) break
                busy += n.lane
            }
            val lane = laneOrder
                .filter { it !in busy && t - lastEnd[it] >= limits.minLaneGapSeconds }
                .minByOrNull { lastEnd[it] }
                ?: continue
            lastEnd[lane] = t
            result += Note.Tap(beat, lane)
        }
        return result
    }

    /** Lanes from the centre out (2, 1, 3 for three lanes), so ties go to the centre. */
    private fun centreFirst(laneCount: Int): List<Int> =
        (1..laneCount).sortedBy { abs(it - (laneCount + 1) / 2.0) }
}
