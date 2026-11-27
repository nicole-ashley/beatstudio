package app.beatcomposer.core.compose

import app.beatcomposer.core.audio.BandEnvelope
import app.beatcomposer.core.audio.Waveform
import app.beatcomposer.core.model.Difficulty
import app.beatcomposer.core.model.Note
import app.beatcomposer.core.play.SongTiming
import kotlin.math.abs

/**
 * Suggests taps on the strong hits of the music, found in its [Waveform], so a chart can be
 * started quickly and then fixed by hand. Suggestions keep to the grid, avoid the notes already
 * there, and stay within the [CheckLimits] of the difficulty, so they do not raise [ChartCheck]
 * issues by themselves.
 */
object NoteSuggest {
    /**
     * A hit at [seconds]. [strength] is how much it stands out from the music around it (1 is
     * just at the threshold); [band] is the band it is strongest in: 0 low (kick), 1 mid
     * (snare, voice), 2 high (hi-hats, cymbals), or null when the waveform has no bands.
     */
    data class Onset(val seconds: Double, val strength: Double, val band: Int? = null)

    /** How many hits to keep: [Fewer] only the ones that stand out most. */
    enum class Sensitivity(val factor: Double) { Fewer(1.8), Normal(1.4), More(1.15) }

    /**
     * What the hits follow: [Rhythm] the drums (low and high bands: kick, snare crack, hi-hats),
     * [Voice] the start of sung syllables (the mid band, with a slower rise), [All] every band.
     */
    enum class Focus { Rhythm, Voice, All }

    /** Half the width of the window, in seconds, that a hit must stand out from. */
    private const val LOCAL_SECONDS = 0.5

    /** Two hits closer than this are one hit. */
    private const val MIN_HIT_GAP_SECONDS = 0.05

    /**
     * The hits in [waveform]. With its [Waveform.bands], a hit is a sudden rise of energy in any
     * band, on a log scale (so a hit counts as much in a loud, dense part as in a quiet one),
     * clearly above the usual rise around it. Without bands, the rise of the loudness outline is
     * used instead, which finds far fewer hits in loud music.
     */
    fun onsets(waveform: Waveform, sensitivity: Sensitivity = Sensitivity.Normal, focus: Focus = Focus.Rhythm): List<Onset> {
        val bands = waveform.bands
        return if (bands != null && bands.size >= 3) bandOnsets(bands, sensitivity, focus) else peakOnsets(waveform, sensitivity)
    }

    private fun bandOnsets(env: BandEnvelope, sensitivity: Sensitivity, focus: Focus): List<Onset> {
        val n = env.size
        val fps = env.framesPerSecond
        val used = when (focus) {
            Focus.Rhythm -> listOf(0, 2)
            Focus.Voice -> listOf(1)
            Focus.All -> listOf(0, 1, 2)
        }
        // A voice rises more slowly than a drum: measure its rise over 50 ms, and drums over 20 ms.
        val lag = if (focus == Focus.Voice) 5 else 2
        val minGap = if (focus == Focus.Voice) 0.12 else MIN_HIT_GAP_SECONDS
        val perBand = used.map { env.bands[it] }.map { e ->
            // Log energy, with a floor well under the band's usual level so silence stays flat.
            val mean = e.average().coerceAtLeast(1e-12)
            val floor = mean * 1e-3
            val log = DoubleArray(n) { kotlin.math.ln(e[it] + floor) }
            DoubleArray(n) { i -> if (i < lag) 0.0 else maxOf(0.0, log[i] - log[i - lag]) }
        }
        // Each band's rises on a common scale (its mean rise), so the hi-hats are not drowned by the kick.
        val scaled = perBand.map { d ->
            val m = d.average().coerceAtLeast(1e-9)
            DoubleArray(n) { d[it] / m }
        }
        val flux = DoubleArray(n) { i -> scaled.sumOf { it[i] } }
        val sum = DoubleArray(n + 1)
        for (i in 0 until n) sum[i + 1] = sum[i] + flux[i]
        val half = (LOCAL_SECONDS * fps).toInt().coerceAtLeast(2)
        val gap = (minGap * fps).toInt().coerceAtLeast(1)
        // A small part of the song's mean, so long silences do not turn noise into hits.
        val globalFloor = 0.3 * (sum[n] / n.coerceAtLeast(1))
        val out = ArrayList<Onset>()
        for (i in lag until n) {
            val f = flux[i]
            if (f <= 0.0) continue
            // The highest rise within the hit gap (ties go to the first frame).
            var peak = true
            for (k in maxOf(0, i - gap)..minOf(n - 1, i + gap)) {
                if (k < i && flux[k] >= f || k > i && flux[k] > f) { peak = false; break }
            }
            if (!peak) continue
            val from = maxOf(0, i - half)
            val to = minOf(n, i + half + 1)
            val local = (sum[to] - sum[from]) / (to - from)
            val threshold = maxOf(local * sensitivity.factor, globalFloor)
            if (f < threshold) continue
            val band = used[scaled.indices.maxBy { scaled[it][i] }]
            // The attack is near the start of the rise.
            out += Onset((i - lag / 2).toDouble() / fps, f / threshold, band)
        }
        return out
    }

    /** Peak-outline fallback (a waveform without bands): local peaks of the loudness rise. */
    private fun peakOnsets(waveform: Waveform, sensitivity: Sensitivity): List<Onset> {
        val p = waveform.peaks
        val bps = waveform.bucketsPerSecond
        if (p.size < 3) return emptyList()
        val rise = DoubleArray(p.size)
        for (i in 1 until p.size) rise[i] = maxOf(0.0, (p[i] - p[i - 1]).toDouble())
        val sum = DoubleArray(p.size + 1)
        for (i in rise.indices) sum[i + 1] = sum[i] + rise[i]
        val half = (LOCAL_SECONDS * bps).toInt().coerceAtLeast(2)
        val out = ArrayList<Onset>()
        for (i in 1 until p.size) {
            val r = rise[i]
            if (r < 0.04) continue
            if (r < rise[i - 1] || (i + 1 < p.size && r <= rise[i + 1])) continue
            if (i >= 2 && r <= rise[i - 2]) continue
            val from = maxOf(0, i - half)
            val to = minOf(p.size, i + half + 1)
            val threshold = (sum[to] - sum[from]) / (to - from) * sensitivity.factor * 1.5
            if (r < threshold) continue
            out += Onset((i + 0.5) / bps, r / threshold.coerceAtLeast(1e-9))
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
        focus: Focus = Focus.Rhythm,
        laneCount: Int = 3,
        fromBeat: Double = 0.0,
        toBeat: Double = Double.MAX_VALUE,
        limits: CheckLimits = CheckLimits.of(difficulty),
    ): List<Note.Tap> {
        fun sec(beat: Double) = timing.secondsAt(beat)
        val step = snap.stepBeats

        // Hits on the grid, the strongest per grid beat.
        val byBeat = HashMap<Long, Pair<Double, Onset>>()
        for (o in onsets(waveform, sensitivity, focus)) {
            val beat = snap.snap(timing.beatAt(o.seconds))
            if (beat < 0 || beat < fromBeat - 1e-9 || beat >= toBeat) continue
            val key = Math.round(beat * snap.perBeat)
            val old = byBeat[key]
            if (old == null || o.strength > old.second.strength) byBeat[key] = beat to o
        }
        // Not where a note already starts, or inside a hold or rail.
        val candidates = byBeat.values
            .filter { (beat, _) -> existing.none { n -> beat > n.startBeat - step / 2 && beat < n.endBeat + step / 2 } }
            .sortedByDescending { it.second.strength }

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
        val keptBands = ArrayList<Int?>()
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
        for ((beat, onset) in candidates) {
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
            keptBands.add(k, onset.band)
            all.add(lowerBound(all, t), t)
        }

        // Lanes, in time order: the drum's lane (kick in the centre, snare and voice left, hi-hats
        // right) when it is free, else the lane free the longest, where the gap is long enough.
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
            val free = laneOrder.filter { it !in busy && t - lastEnd[it] >= limits.minLaneGapSeconds }
            val preferred = if (focus == Focus.Voice || laneCount != 3) null else when (keptBands[idx]) {
                0 -> 2
                1 -> 1
                2 -> 3
                else -> null
            }
            val lane = preferred?.takeIf { it in free } ?: free.minByOrNull { lastEnd[it] } ?: continue
            lastEnd[lane] = t
            result += Note.Tap(beat, lane)
        }
        return result
    }

    /** Lanes from the centre out (2, 1, 3 for three lanes), so ties go to the centre. */
    private fun centreFirst(laneCount: Int): List<Int> =
        (1..laneCount).sortedBy { abs(it - (laneCount + 1) / 2.0) }
}
