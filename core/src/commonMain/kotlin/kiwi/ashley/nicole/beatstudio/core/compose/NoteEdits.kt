package kiwi.ashley.nicole.beatstudio.core.compose

import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe

/** Every lane the note touches: its lane, and for rails every point's lane. */
val Note.lanes: List<Int>
    get() = when (this) {
        is Note.Rail -> points.map { it.lane } + lane
        else -> listOf(lane)
    }

/** The same note with [swipe] (for holds and rails, the swipe at the end). */
fun Note.withSwipe(swipe: Swipe?): Note = when (this) {
    is Note.Tap -> copy(swipe = swipe)
    is Note.Hold -> copy(swipe = swipe)
    is Note.Rail -> copy(swipe = swipe)
}

fun Note.withSize(size: NoteSize?): Note = when (this) {
    is Note.Tap -> copy(size = size)
    is Note.Hold -> copy(size = size)
    is Note.Rail -> copy(size = size)
}

/**
 * The note moved by [dBeats] and [dLanes], keeping its shape. The move is limited so the note
 * stays on the field: it never starts before beat 0 and every lane stays in `1..laneCount`.
 */
fun Note.shifted(dBeats: Double, dLanes: Int, laneCount: Int): Note {
    val used = lanes
    val dl = dLanes.coerceIn(1 - used.min(), laneCount - used.max())
    val db = maxOf(dBeats, -startBeat)
    fun point(p: NotePoint) = NotePoint(p.beat + db, p.lane + dl)
    return when (this) {
        is Note.Tap -> copy(beat = beat + db, lane = lane + dl)
        is Note.Hold -> copy(start = point(start), end = point(end), lane = lane + dl)
        is Note.Rail -> copy(points = points.map(::point), lane = lane + dl)
    }
}

/**
 * The hold with its end moved to [endBeat], at least [minLength] after the start.
 */
fun Note.Hold.withEnd(endBeat: Double, minLength: Double): Note.Hold =
    copy(end = NotePoint(maxOf(endBeat, start.beat + minLength), end.lane))

/**
 * The rail with point [index] moved to [to]. The point stays between its neighbours in time
 * (it may share a beat with one, which makes an instant step), and in `1..laneCount`.
 * Returns the rail unchanged if the move would leave it with no length.
 */
fun Note.Rail.withPointMoved(index: Int, to: NotePoint, laneCount: Int): Note.Rail {
    val low = points.getOrNull(index - 1)?.beat ?: 0.0
    val high = points.getOrNull(index + 1)?.beat ?: Double.POSITIVE_INFINITY
    val moved = NotePoint(to.beat.coerceIn(low, high), to.lane.coerceIn(1, laneCount))
    val newPoints = points.toMutableList().also { it[index] = moved }
    if (newPoints.last().beat <= newPoints.first().beat) return this
    return copy(points = newPoints, lane = newPoints.first().lane)
}

/** The rail without point [index], or null when it has only two points (a rail needs two). */
fun Note.Rail.withoutPoint(index: Int): Note.Rail? {
    if (points.size <= 2 || index !in points.indices) return null
    val newPoints = points.toMutableList().also { it.removeAt(index) }
    if (newPoints.last().beat <= newPoints.first().beat) return null
    return copy(points = newPoints, lane = newPoints.first().lane)
}

/**
 * The rail with a new point after point [index], in the same lane: halfway to the next point
 * (on the [snap] grid when one fits), or [step] beats after the end when [index] is the last point.
 * Returns null when there is no room for a new point.
 */
fun Note.Rail.withPointAfter(index: Int, snap: BeatSnap): Note.Rail? {
    if (index !in points.indices) return null
    val p = points[index]
    val beat = if (index == points.lastIndex) {
        p.beat + 1.0
    } else {
        val next = points[index + 1].beat
        val mid = snap.snap((p.beat + next) / 2)
        when {
            mid > p.beat && mid < next -> mid
            next - p.beat > 1e-9 -> (p.beat + next) / 2
            else -> return null
        }
    }
    val newPoints = points.toMutableList().also { it.add(index + 1, NotePoint(beat, p.lane)) }
    return copy(points = newPoints)
}

/**
 * Builds a note from the points placed with the rail tool, sorted by beat. Points in only one
 * lane make a hold. Returns null for fewer than two points or no length.
 */
fun noteFromPoints(points: List<NotePoint>): Note? {
    if (points.size < 2) return null
    val sorted = points.sortedBy { it.beat }
    val first = sorted.first()
    val last = sorted.last()
    if (last.beat <= first.beat) return null
    return if (sorted.all { it.lane == first.lane }) {
        Note.Hold(first, NotePoint(last.beat, first.lane))
    } else {
        Note.Rail(sorted, first.lane)
    }
}

/**
 * The notes moved together by [dBeats] and [dLanes], keeping their shapes and their places
 * relative to each other. The move is limited so every note stays on the field.
 */
fun List<Note>.shiftedGroup(dBeats: Double, dLanes: Int, laneCount: Int): List<Note> {
    if (isEmpty()) return this
    val used = flatMap { it.lanes }
    val dl = dLanes.coerceIn(1 - used.min(), laneCount - used.max())
    val db = maxOf(dBeats, -minOf { it.startBeat })
    return map { it.shifted(db, dl, laneCount) }
}

private fun Swipe.mirrored(): Swipe = when (this) {
    Swipe.Left -> Swipe.Right
    Swipe.Right -> Swipe.Left
    Swipe.UpLeft -> Swipe.UpRight
    Swipe.UpRight -> Swipe.UpLeft
    Swipe.DownLeft -> Swipe.DownRight
    Swipe.DownRight -> Swipe.DownLeft
    Swipe.Up, Swipe.Down -> this
}

/** The note flipped left to right: lanes and sideways swipes are mirrored. */
fun Note.mirrored(laneCount: Int): Note {
    fun lane(l: Int) = laneCount + 1 - l
    fun point(p: NotePoint) = p.copy(lane = lane(p.lane))
    val swipe = swipe?.mirrored()
    return when (this) {
        is Note.Tap -> copy(lane = lane(lane), swipe = swipe)
        is Note.Hold -> copy(start = point(start), end = point(end), lane = lane(lane), swipe = swipe)
        is Note.Rail -> copy(points = points.map(::point), lane = lane(lane), swipe = swipe)
    }
}
