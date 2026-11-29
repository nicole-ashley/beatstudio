package kiwi.ashley.nicole.beatstudio.core.model

/**
 * A Beatstar chart, as stored in the chart TextAsset.
 *
 * Every offset is in beats, counted at the song's first (and only) BPM.
 * Lanes are 1-based: 1 = left, 2 = centre, 3 = right.
 */
data class BeatstarChart(
    val id: Int,
    val interactionsId: String,
    val notes: List<Note>,
    /** Stage ends, in beats. Between 1 and 5 entries. */
    val sections: List<Double>,
    val perfectSizes: List<TimedMultiplier>,
    val speeds: List<TimedMultiplier>,
    val effects: List<EffectEvent>,
) {
    /** Beat of the last note end, or 0 if there are no notes. */
    val lastBeat: Double get() = notes.maxOfOrNull { it.endBeat } ?: 0.0

    /** Highest lane used by any note or rail point. */
    val highestLane: Int
        get() = notes.maxOfOrNull { note ->
            when (note) {
                is Note.Rail -> maxOf(note.lane, note.points.maxOf { it.lane })
                else -> note.lane
            }
        } ?: 0

    /** The same chart with every beat (notes, stages, speeds, perfect sizes, effects) passed through [map]. */
    fun mapBeats(map: (Double) -> Double): BeatstarChart = copy(
        notes = notes.map { it.mapBeats(map) },
        sections = sections.map(map),
        speeds = speeds.map { m -> m.copy(beat = m.beat?.let(map)) },
        perfectSizes = perfectSizes.map { m -> m.copy(beat = m.beat?.let(map)) },
        effects = effects.map { it.copy(beat = map(it.beat)) },
    )

    companion object {
        /** Template ids used by community-built custom charts. */
        const val CUSTOM_ID = 508
        const val CUSTOM_INTERACTIONS_ID = "77-1"
    }
}

/** A position on the play field: a beat and a lane. */
data class NotePoint(val beat: Double, val lane: Int)

/** A speed or perfect-size change. [beat] is null for the entry that applies from the start. */
data class TimedMultiplier(val beat: Double?, val multiplier: Double)

/** One or more visual effects that fire at [beat]. Ids are listed in [Effects]. */
data class EffectEvent(val beat: Double, val effectIds: List<Int>)

/** Note size modifier. The meaning comes from the community guide. */
enum class NoteSize(val protoValue: Int) {
    /** Same size as the previous note. */
    SameAsPrevious(1),

    /** Same size as the next note. */
    SameAsNext(2);

    companion object {
        fun fromProto(value: Int): NoteSize? = entries.firstOrNull { it.protoValue == value }
    }
}

sealed interface Note {
    /** The note's lane (for rails: the lane it starts in). */
    val lane: Int
    val swipe: Swipe?
    val size: NoteSize?
    val startBeat: Double
    val endBeat: Double

    /** The same note with every beat passed through [map]. */
    fun mapBeats(map: (Double) -> Double): Note = when (this) {
        is Tap -> copy(beat = map(beat))
        is Hold -> copy(start = start.copy(beat = map(start.beat)), end = end.copy(beat = map(end.beat)))
        is Rail -> copy(points = points.map { it.copy(beat = map(it.beat)) })
    }

    /** A single tap, or a swipe when [swipe] is set. */
    data class Tap(
        val beat: Double,
        override val lane: Int,
        override val swipe: Swipe? = null,
        override val size: NoteSize? = null,
    ) : Note {
        override val startBeat get() = beat
        override val endBeat get() = beat
    }

    /** A straight hold. A [swipe] here is a swipe at the end of the hold. */
    data class Hold(
        val start: NotePoint,
        val end: NotePoint,
        override val lane: Int = start.lane,
        override val swipe: Swipe? = null,
        override val size: NoteSize? = null,
    ) : Note {
        override val startBeat get() = start.beat
        override val endBeat get() = end.beat
    }

    /**
     * A rail (switch) hold: a polyline through [points]. The game draws a straight
     * line between consecutive points; two points in the same lane make a vertical part.
     */
    data class Rail(
        val points: List<NotePoint>,
        override val lane: Int = points.first().lane,
        override val swipe: Swipe? = null,
        override val size: NoteSize? = null,
    ) : Note {
        init {
            require(points.size >= 2) { "A rail needs at least 2 points" }
        }

        override val startBeat get() = points.first().beat
        override val endBeat get() = points.last().beat

        /** The lane position (fractional while sliding) at [beat]. */
        fun laneAt(beat: Double): Double {
            if (beat <= points.first().beat) return points.first().lane.toDouble()
            for (i in 1 until points.size) {
                val a = points[i - 1]
                val b = points[i]
                if (beat <= b.beat) {
                    val span = b.beat - a.beat
                    if (span <= 0.0) return b.lane.toDouble()
                    val t = (beat - a.beat) / span
                    return a.lane + (b.lane - a.lane) * t
                }
            }
            return points.last().lane.toDouble()
        }
    }
}
