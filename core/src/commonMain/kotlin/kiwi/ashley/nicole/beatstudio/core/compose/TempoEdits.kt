package kiwi.ashley.nicole.beatstudio.core.compose

import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kotlin.math.roundToLong

/**
 * Edits of a song's tempo map (the first BPM, the offset and the tempo changes).
 *
 * A tempo change sits in the music, so when an earlier tempo is edited the later changes keep
 * their song time. They stay on a whole beat counted from the start of the segment before them
 * (the number of beats in a segment is kept), so the grid stays aligned with the music.
 */
object TempoEdits {
    /**
     * Sets the tempo of segment [index] ([SongTiming.segments]). For the first segment
     * [offsetSeconds] can move beat 0 as well (from tap tempo); later segments start where
     * their change is.
     */
    fun setBpm(timing: SongTiming, index: Int, bpm: Double, offsetSeconds: Double = timing.offsetSeconds): SongTiming {
        require(bpm > 0) { "BPM must be positive" }
        val segments = timing.segments
        require(index in segments.indices) { "No tempo segment $index" }
        val fixed = segments.take(index + 1).toMutableList()
        fixed[index] = fixed[index].copy(bpm = bpm)
        return rebuild(timing, fixed, offsetSeconds, segments.drop(index + 1))
    }

    /**
     * Adds a tempo change at song time [seconds], on the nearest whole beat of the segment
     * playing there. It starts with that segment's tempo; set its own with [setBpm].
     * Returns [timing] unchanged when the nearest beat already starts a segment.
     */
    fun addChange(timing: SongTiming, seconds: Double): SongTiming {
        val i = timing.segmentIndexAt(seconds)
        val segment = timing.segments[i]
        val beats = (timing.beatAt(seconds) - segment.beat).roundToLong().coerceAtLeast(1)
        val beat = segment.beat + beats
        if (timing.segments.any { kotlin.math.abs(it.beat - beat) < 1e-6 }) return timing
        return timing.copy(changes = timing.changes + TempoChange(beat, segment.bpm))
    }

    /** Removes the tempo change that starts segment [index] (1 or more). Later changes keep their song time. */
    fun removeChange(timing: SongTiming, index: Int): SongTiming {
        val segments = timing.segments
        require(index in 1 until segments.size) { "No tempo change $index" }
        return rebuild(timing, segments.take(index), timing.offsetSeconds, segments.drop(index + 1))
    }

    /**
     * Moves the tempo change that starts segment [index] by [beats] whole beats of the segment
     * before it. It stays after the previous change; later changes keep their song time.
     */
    fun moveChange(timing: SongTiming, index: Int, beats: Int): SongTiming {
        val segments = timing.segments
        require(index in 1 until segments.size) { "No tempo change $index" }
        val previous = segments[index - 1]
        val count = (segments[index].beat - previous.beat).roundToLong().coerceAtLeast(1) + beats
        if (count < 1) return timing
        val moved = segments[index].copy(beat = previous.beat + count)
        // The change after it must stay at least one beat later.
        val next = segments.getOrNull(index + 1)
        if (next != null) {
            val nextSeconds = timing.segmentStartSeconds(index + 1)
            val probe = SongTiming(timing.bpm, timing.offsetSeconds, (segments.take(index) + moved).drop(1))
            if (probe.secondsAt(moved.beat) >= nextSeconds - 1e-6) return timing
        }
        return rebuild(timing, segments.take(index) + moved, timing.offsetSeconds, segments.drop(index + 1))
    }

    /**
     * A timing made of [fixed] (segments by beat, the first at beat 0) and then [later]
     * segments of [old], each kept at its old song time on a whole beat of the segment before.
     */
    private fun rebuild(old: SongTiming, fixed: List<TempoChange>, offsetSeconds: Double, later: List<TempoChange>): SongTiming {
        val segments = fixed.toMutableList()
        for (segment in later) {
            val seconds = old.secondsAt(segment.beat)
            val sofar = SongTiming(segments[0].bpm, offsetSeconds, segments.drop(1))
            val previous = segments.last()
            // Changes that now fall before the previous one are dropped.
            if (seconds <= sofar.secondsAt(previous.beat) + 1e-6) continue
            val beats = (sofar.beatAt(seconds) - previous.beat).roundToLong().coerceAtLeast(1)
            segments += TempoChange(previous.beat + beats, segment.bpm)
        }
        return SongTiming(segments[0].bpm, offsetSeconds, segments.drop(1))
    }
}
