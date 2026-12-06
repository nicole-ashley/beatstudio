package kiwi.ashley.nicole.beatstudio.core.audio

import kotlin.math.roundToLong
import kiwi.ashley.nicole.beatstudio.core.compose.TapTempo
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor

/**
 * Finds a song's tempo map in its [Waveform]: the first BPM, the offset of beat 0 and a tempo
 * change wherever the music changes tempo and keeps it. All tempos come from
 * [BeatAlign.detectTempo]:
 * 1. The whole song's tempo. Without a change, that is the result.
 * 2. The local tempo of windows of [WINDOW_SECONDS], every [STEP_SECONDS], brought to the octave
 *    of the whole song's (double or half time is the same tempo).
 * 3. Sections: a new one starts when [MIN_RUN] windows in a row are more than [SPLIT_TOLERANCE]
 *    away from the current section's tempo. Each section's tempo is found again over its own time;
 *    sections shorter than [MIN_SECTION_SECONDS] or with nearly the same tempo as the one before
 *    join it.
 * 4. Each change goes on the whole beat of the tempo before it, near the window estimate, where
 *    the old grid best fits the attacks before it and the new grid the attacks after it.
 */
object TempoDetection {
    /** A tempo map found in the music and how clear its beat is (0..1, see [BeatAlign.Detected]). */
    data class Detected(val timing: SongTiming, val strength: Double)

    fun detect(waveform: Waveform, minBpm: Double = 70.0, maxBpm: Double = 180.0): Detected? {
        val whole = BeatAlign.detectTempo(waveform, minBpm, maxBpm) ?: return null
        val sections = sections(waveform, whole.bpm, minBpm, maxBpm)
        if (sections.size < 2) {
            val bpm = TapTempo.roundBpm(whole.bpm)
            val offset = BeatAlign.offsetNear(waveform, bpm, whole.offsetSeconds) ?: whole.offsetSeconds
            return Detected(SongTiming(bpm, (offset * 1000).roundToLong() / 1000.0), whole.strength)
        }
        val first = sections[0]
        val offset = BeatAlign.offsetNear(waveform, first.bpm, first.offset, toSeconds = sections[1].from) ?: first.offset
        var timing = SongTiming(first.bpm, (offset * 1000).roundToLong() / 1000.0)
        for (k in 1 until sections.size) timing = addChange(timing, sections[k], waveform)
        return Detected(timing, sections.minOf { it.strength })
    }

    /** A section of steady tempo from [from] seconds: its rounded BPM, its phase for it in (-beat / 2, beat / 2], how clear. */
    private class Section(val from: Double, val bpm: Double, val offset: Double, val strength: Double)

    /** The sections of steady tempo; fewer than two when the tempo does not change. */
    private fun sections(waveform: Waveform, wholeBpm: Double, minBpm: Double, maxBpm: Double): List<Section> {
        val end = waveform.seconds
        // Local tempo of each window (NaN without a clear beat), in the whole song's octave.
        val starts = generateSequence(0.0) { it + STEP_SECONDS }.takeWhile { it + WINDOW_SECONDS <= end }.toList()
        val local = starts.map { from ->
            val bpm = BeatAlign.detectTempo(waveform, minBpm, maxBpm, from, from + WINDOW_SECONDS)?.bpm ?: Double.NaN
            octaveNear(bpm, wholeBpm)
        }
        // Section boundaries (seconds) where the local tempo moves away and stays away.
        val bounds = mutableListOf(0.0)
        var sectionStart = 0
        var run = 0
        for (i in local.indices) {
            if (local[i].isNaN()) continue
            val known = (sectionStart until i - run).map { local[it] }.filter { !it.isNaN() }
            val ref = if (known.isEmpty()) local[i] else known.sorted()[known.size / 2]
            run = if (abs(local[i] / ref - 1) > SPLIT_TOLERANCE) run + 1 else 0
            if (run >= MIN_RUN) {
                val first = i - run + 1
                // The change is somewhere in the first window that hears it: guess its middle.
                bounds += starts[first] + WINDOW_SECONDS / 2
                sectionStart = first
                run = 0
            }
        }
        if (bounds.size < 2) return emptyList()
        // Each section's tempo over its own time; short or same-tempo sections join the one before.
        val sections = ArrayList<Section>()
        for (k in bounds.indices) {
            val from = bounds[k]
            val to = bounds.getOrNull(k + 1) ?: end
            val section = section(waveform, wholeBpm, minBpm, maxBpm, from, to)
            val previous = sections.lastOrNull()
            if (previous == null) {
                // The first one is found again below, once its end is known.
                sections += section ?: Section(0.0, TapTempo.roundBpm(wholeBpm), 0.0, 0.0)
            } else if (section != null && abs(section.bpm / previous.bpm - 1) > CHANGE_TOLERANCE) {
                sections += section
            }
        }
        if (sections.size < 2) return emptyList()
        val first = section(waveform, wholeBpm, minBpm, maxBpm, 0.0, sections[1].from) ?: return emptyList()
        if (abs(first.bpm / sections[1].bpm - 1) <= CHANGE_TOLERANCE) return emptyList()
        sections[0] = first
        return sections
    }

    /**
     * The tempo of the section between [from] and [to] seconds, or null when too short or without a
     * clear beat. A boundary is only a guess (within [SEARCH_SECONDS]), so the music that close to
     * one is left out, except at the song's start and end.
     */
    private fun section(waveform: Waveform, wholeBpm: Double, minBpm: Double, maxBpm: Double, from: Double, to: Double): Section? {
        val a = if (from > 0) from + SEARCH_SECONDS else from
        val b = if (to < waveform.seconds) to - SEARCH_SECONDS else to
        if (b - a < MIN_SECTION_SECONDS) return null
        val found = BeatAlign.detectTempo(waveform, minBpm, maxBpm, a, b) ?: return null
        val bpm = TapTempo.roundBpm(octaveNear(found.bpm, wholeBpm))
        // The phase for the rounded BPM (detectTempo's is for its own BPM).
        return Section(from, bpm, BeatAlign.phase(waveform, bpm, a, b) ?: found.offsetSeconds, found.strength)
    }

    /**
     * [timing] with a change to [section]'s tempo on a whole beat of the tempo before, up to
     * [SEARCH_SECONDS] from the estimate, where the old grid best fits the attacks before it and
     * the new one the attacks after it.
     */
    private fun addChange(timing: SongTiming, section: Section, waveform: Waveform): SongTiming {
        val beat = 60.0 / timing.segments.last().bpm
        val lo = maxOf(section.from - SEARCH_SECONDS, timing.segmentStartSeconds(timing.segments.size - 1) + beat)
        val hi = section.from + SEARCH_SECONDS
        val from = ceil(timing.beatAt(lo) - 1e-9).toLong()
        val to = floor(timing.beatAt(hi) + 1e-9).toLong()
        if (to < from) return timing
        val newBeat = 60.0 / section.bpm
        val best = (from..to).maxBy { k ->
            val at = timing.secondsAt(k.toDouble())
            var score = 0.0
            BeatAlign.forEachAttack(waveform, lo - SCORE_SECONDS, hi + SCORE_SECONDS) { t, w ->
                score += w * cos(2 * PI * (t - at) / if (t < at) beat else newBeat)
            }
            score
        }
        return timing.copy(changes = timing.changes + TempoChange(best.toDouble(), section.bpm))
    }

    /** [bpm] doubled or halved to be closest to [target] (NaN stays NaN). */
    private fun octaveNear(bpm: Double, target: Double): Double {
        if (bpm.isNaN()) return bpm
        var x = bpm
        while (x / target > 1.5) x /= 2
        while (target / x > 1.5) x *= 2
        return x
    }

    /** Length of the windows for the local tempo. */
    private const val WINDOW_SECONDS = 12.0
    /** Time between windows. */
    private const val STEP_SECONDS = 3.0
    /** Windows in a row at another tempo that start a new section. */
    private const val MIN_RUN = 3
    /** A local tempo this much (a share) away from the section's is another tempo. */
    private const val SPLIT_TOLERANCE = 0.025
    /** Neighbour sections' tempos must differ by more than this (a share) to make a change. */
    private const val CHANGE_TOLERANCE = 0.015
    /** Shortest music to find a section's tempo in, in seconds (without the parts near its boundaries). */
    private const val MIN_SECTION_SECONDS = 10.0
    /** How far from the estimate a change can go. */
    private const val SEARCH_SECONDS = 6.0
    /** Attacks this far around the search range decide where a change goes. */
    private const val SCORE_SECONDS = 6.0
}
