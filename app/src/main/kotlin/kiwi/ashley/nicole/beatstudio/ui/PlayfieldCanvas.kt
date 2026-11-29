package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kiwi.ashley.nicole.beatstudio.core.compose.BeatSnap
import kiwi.ashley.nicole.beatstudio.core.compose.ChartEditor
import kiwi.ashley.nicole.beatstudio.core.compose.ChartIssue
import kiwi.ashley.nicole.beatstudio.core.compose.Marker
import kiwi.ashley.nicole.beatstudio.core.compose.MarkerKind
import kiwi.ashley.nicole.beatstudio.core.compose.effectsOf
import kiwi.ashley.nicole.beatstudio.core.compose.markers
import kiwi.ashley.nicole.beatstudio.core.compose.multiplierOf
import kiwi.ashley.nicole.beatstudio.core.compose.stageNumberOf
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Effects
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.play.Cues
import kiwi.ashley.nicole.beatstudio.core.play.Judgement
import kiwi.ashley.nicole.beatstudio.core.play.PlaySession
import kiwi.ashley.nicole.beatstudio.core.play.Playfield
import kiwi.ashley.nicole.beatstudio.core.play.classifySwipe
import kiwi.ashley.nicole.beatstudio.core.audio.Waveform
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/** Where the hit line sits by default, as a fraction of the track's uncovered height (between the insets). */
const val HIT_LINE = 0.82f

/**
 * The hit line's y and the length of one track unit (hit line to the top of the uncovered
 * area), in pixels, for a track of [height] with UI drawn over [topInset] and [bottomInset].
 */
private fun trackGeometry(height: Float, topInset: Float, bottomInset: Float, hitLine: Float): Pair<Float, Float> {
    val open = (height - topInset - bottomInset).coerceAtLeast(height * 0.2f)
    val hitY = topInset + open * hitLine
    return hitY to (hitY - topInset).coerceAtLeast(1f)
}

/** A move counts as a swipe only if it covers the swipe distance within this time. */
private const val FLICK_MS = 120L

/** Touches in record mode, in lane and track coordinates (see [PlayfieldCanvas]). */
interface ComposeInput {
    fun down(pointer: Long, laneX: Double, position: Double)
    fun move(pointer: Long, laneX: Double)
    fun swipe(pointer: Long, direction: Swipe)
    fun up(pointer: Long)
}

/**
 * Touches in the manual editor, in lane and track coordinates (see [PlayfieldCanvas]).
 *
 * A finger that lifts without moving is a [tap]; one that stays down is a [longPress]. When [press] returns true the editor takes
 * the drag ([drag], then [release]); otherwise dragging one finger scrolls ([scroll], in track
 * units the finger moved down). Two fingers pinch to zoom ([zoom] above 1 shows more of the song).
 */
interface EditInput {
    fun press(laneX: Double, position: Double): Boolean
    fun drag(laneX: Double, position: Double)
    fun release()
    fun tap(laneX: Double, position: Double)
    /** The finger stayed down without moving: after this, the touch does nothing more. */
    fun longPress(laneX: Double, position: Double)
    /** A second finger came down: drop the drag the editor took. */
    fun cancel()
    fun scroll(units: Double)
    fun zoom(factor: Double)
}

/**
 * Draws the play field and, in play mode, turns touches into session input.
 * [frame] only exists to make the canvas redraw every frame.
 * In record mode, [composeInput] gets the touches, [grid] draws the beat grid and
 * [pressedLanes] lights the lanes with a finger down.
 * The track always runs the same way, as in the game: notes come down from the top to the hit line.
 * With [showPassed], notes that went past the hit line stay drawn below it, whole, so what was
 * just recorded stays visible for a moment (record mode).
 * With [editor], the paused field shows the manual editor: every note (also below the hit
 * line), the selection, the note being drawn or moved, and the rail tool's points.
 * [editInput] gets its touches. [issues] are marked in red.
 */
@Composable
fun PlayfieldCanvas(
    playfield: Playfield,
    session: PlaySession?,
    songSeconds: Double,
    frame: Int,
    acceptInput: Boolean,
    now: () -> Double,
    modifier: Modifier = Modifier,
    composeInput: ComposeInput? = null,
    grid: BeatSnap? = null,
    /** The whole beat the bars start on (thicker grid lines). */
    barStart: Int = 0,
    pressedLanes: Set<Int> = emptySet(),
    showPassed: Boolean = false,
    /** Diagonal swipes are Deluxe only; otherwise flicks snap to the four straight directions. */
    allowDiagonals: Boolean = true,
    /** Drawn along the track behind the notes (the editor), to see where the music is loud. */
    waveform: Waveform? = null,
    /** Notes still being recorded (finger down), drawn on top. */
    previewNotes: List<Note> = emptyList(),
    editor: ChartEditor? = null,
    editInput: EditInput? = null,
    /** Chart problems, marked in red (the editor). */
    issues: List<ChartIssue> = emptyList(),
    /** Pixels at the top and bottom covered by see-through UI; the track keeps going under them. */
    topInset: Float = 0f,
    bottomInset: Float = 0f,
    /** Where the hit line sits, as a fraction of the uncovered height between the insets. */
    hitLine: Float = HIT_LINE,
) {
    val textMeasurer = rememberTextMeasurer()
    // The touch handlers outlive a recomposition, so they read the latest layout through these.
    val trackLayout by rememberUpdatedState(Triple(topInset, bottomInset, hitLine))
    val anchors = remember(session) { HashMap<PointerId, Offset>() }
    // Recent positions of each finger in record mode: (uptime ms, position), for flick detection.
    val trails = remember { HashMap<PointerId, ArrayDeque<Pair<Long, Offset>>>() }

    val input = if (acceptInput && session != null) {
        Modifier.pointerInput(session, playfield, allowDiagonals) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val laneWidth = size.width.toFloat() / playfield.laneCount
                    val swipeDistance = laneWidth * 0.35f
                    for (change in event.changes) {
                        val id = change.id
                        val laneX = change.position.x / laneWidth + 0.5
                        val t = now()
                        when {
                            change.changedToDown() -> {
                                anchors[id] = change.position
                                session.pointerDown(id.value, laneX, t)
                            }
                            change.changedToUp() -> {
                                anchors.remove(id)
                                session.pointerUp(id.value, t)
                            }
                            change.positionChanged() -> {
                                session.pointerMove(id.value, laneX, t)
                                val anchor = anchors[id] ?: change.position
                                val d = change.position - anchor
                                classifySwipe(d.x, d.y, swipeDistance, allowDiagonals)?.let { dir ->
                                    session.swipe(id.value, dir, t)
                                    anchors[id] = change.position
                                }
                            }
                        }
                        change.consume()
                    }
                }
            }
        }
    } else if (composeInput != null) {
        Modifier.pointerInput(composeInput, playfield.laneCount, allowDiagonals) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val laneWidth = size.width.toFloat() / playfield.laneCount
                    // A swipe is a quick flick; a slower slide across lanes makes a rail.
                    val swipeDistance = laneWidth * 0.5f
                    val (hitY, unit) = trackGeometry(size.height.toFloat(), trackLayout.first, trackLayout.second, trackLayout.third)
                    for (change in event.changes) {
                        val id = change.id
                        val laneX = (change.position.x / laneWidth + 0.5).toDouble()
                        when {
                            change.changedToDown() -> {
                                trails[id] = ArrayDeque<Pair<Long, Offset>>().apply { addLast(change.uptimeMillis to change.position) }
                                val position = (hitY - change.position.y) / unit
                                composeInput.down(id.value, laneX, position.toDouble())
                            }
                            change.changedToUp() -> {
                                trails.remove(id)
                                composeInput.up(id.value)
                            }
                            change.positionChanged() -> {
                                val trail = trails[id]
                                if (trail != null) {
                                    composeInput.move(id.value, laneX)
                                    trail.addLast(change.uptimeMillis to change.position)
                                    while (trail.size > 1 && change.uptimeMillis - trail.first().first > FLICK_MS) trail.removeFirst()
                                    val d = change.position - trail.first().second
                                    classifySwipe(d.x, d.y, swipeDistance, allowDiagonals)?.let { dir ->
                                        // A flick: a swipe if the finger lifts soon, else a rail step.
                                        composeInput.swipe(id.value, dir)
                                        trail.clear()
                                        trail.addLast(change.uptimeMillis to change.position)
                                    }
                                }
                            }
                        }
                        change.consume()
                    }
                }
            }
        }
    } else if (editInput != null) {
        Modifier.pointerInput(editInput, playfield.laneCount) {
            val laneCount = playfield.laneCount
            awaitEachGesture {
                val laneWidth = size.width.toFloat() / laneCount
                val (hitY, unit) = trackGeometry(size.height.toFloat(), trackLayout.first, trackLayout.second, trackLayout.third)
                val slop = viewConfiguration.touchSlop
                fun laneX(p: Offset) = (p.x / laneWidth + 0.5).toDouble()
                fun position(p: Offset) = ((hitY - p.y) / unit).toDouble()
                val first = awaitFirstDown()
                first.consume()
                val taken = editInput.press(laneX(first.position), position(first.position))
                var moved = false
                var lastY = first.position.y
                var twoFingers = false
                var lastPair: Pair<PointerId, PointerId>? = null
                var lastCentre = Offset.Zero
                var lastDistance = 0f
                var longPressed = false
                val longPressAt = first.uptimeMillis + viewConfiguration.longPressTimeoutMillis
                var lastTime = first.uptimeMillis
                while (true) {
                    val waitForLongPress = !moved && !longPressed && !twoFingers
                    val event = if (waitForLongPress) {
                        withTimeoutOrNull((longPressAt - lastTime).coerceAtLeast(1L)) { awaitPointerEvent() }
                    } else {
                        awaitPointerEvent()
                    }
                    if (event == null) {
                        longPressed = true
                        if (taken) editInput.cancel()
                        editInput.longPress(laneX(first.position), position(first.position))
                        continue
                    }
                    lastTime = event.changes.maxOf { it.uptimeMillis }
                    val down = event.changes.filter { it.pressed }
                    if (down.isEmpty()) {
                        if (!twoFingers && !longPressed) {
                            if (taken) editInput.release()
                            else if (!moved) editInput.tap(laneX(first.position), position(first.position))
                        }
                        event.changes.forEach { it.consume() }
                        break
                    }
                    if (!twoFingers && down.size >= 2) {
                        twoFingers = true
                        if (taken) editInput.cancel()
                    }
                    if (twoFingers) {
                        if (down.size >= 2) {
                            val a = down[0]
                            val b = down[1]
                            val centre = (a.position + b.position) / 2f
                            val distance = (a.position - b.position).getDistance()
                            val pair = a.id to b.id
                            if (pair == lastPair) {
                                editInput.scroll(((centre.y - lastCentre.y) / unit).toDouble())
                                if (distance > 0f && lastDistance > 0f) editInput.zoom((lastDistance / distance).toDouble())
                            }
                            lastPair = pair
                            lastCentre = centre
                            lastDistance = distance
                        } else {
                            lastPair = null // one finger left: wait for the gesture to end
                        }
                    } else if (!longPressed) {
                        val change = event.changes.firstOrNull { it.id == first.id }
                        if (change != null && change.pressed && change.positionChanged()) {
                            if (!moved && (change.position - first.position).getDistance() > slop) {
                                moved = true
                                lastY = change.position.y
                            }
                            if (taken) {
                                editInput.drag(laneX(change.position), position(change.position))
                            } else if (moved) {
                                // The track follows the finger.
                                editInput.scroll(((change.position.y - lastY) / unit).toDouble())
                                lastY = change.position.y
                            }
                        }
                    }
                    event.changes.forEach { it.consume() }
                }
            }
        }
    } else Modifier

    // Clipped: holds and rails reaching past the track must not draw over the header and controls.
    Canvas(modifier.clipToBounds().then(input)) {
        if (frame < 0) return@Canvas // read the frame counter so every frame redraws
        val laneCount = playfield.laneCount
        val laneW = size.width / laneCount
        val (hitY, unit) = trackGeometry(size.height, topInset, bottomInset, hitLine)
        // Track units from the hit line to the top and bottom edges of the screen.
        val unitsAbove = (hitY / unit).toDouble()
        val unitsBelow = ((size.height - hitY) / unit).toDouble()
        fun laneX(lane: Double) = ((lane - 0.5) * laneW).toFloat()
        fun yOf(beat: Double) = (hitY - playfield.positionOfBeat(beat, songSeconds) * unit).toFloat()
        val editing = editor != null
        // Passed notes stay drawn (whole) below the hit line in the editor and while recording.
        val keepPassed = editing || showPassed
        // How far back to draw: just past the hit line, or the whole area below it.
        val approach = playfield.approachSeconds(songSeconds)
        val behind = if (keepPassed) approach * unitsBelow + 0.3 else 0.3
        // How far ahead to draw: up to the top of the screen, where the future comes from.
        val ahead = unitsAbove

        // Backdrop, then glassy lanes that fade out towards the top, where the notes come from.
        drawRect(Palette.backdrop)
        for (i in 0 until laneCount) {
            val fill = if (i % 2 == 0) Palette.laneA else Palette.laneB
            drawRect(
                Brush.verticalGradient(0f to fill.copy(alpha = 0f), 0.35f to fill, 1f to fill, startY = 0f, endY = size.height),
                Offset(i * laneW, 0f), Size(laneW, size.height),
            )
            if (i > 0) {
                val x = i * laneW
                // A soft glow around a thin divider.
                drawLine(Palette.laneLine.copy(alpha = 0.12f), Offset(x, 0f), Offset(x, size.height), 10f)
                drawLine(Palette.laneLine, Offset(x, 0f), Offset(x, size.height), 2f)
            }
        }
        // Neon edges along both sides of the track.
        for (x in listOf(1.5f, size.width - 1.5f)) {
            drawLine(Palette.trackEdge.copy(alpha = 0.18f), Offset(x, 0f), Offset(x, size.height), 14f)
            drawLine(
                Brush.verticalGradient(0f to Palette.trackEdge.copy(alpha = 0f), 0.4f to Palette.trackEdge, 1f to Palette.trackEdge.copy(alpha = 0.6f)),
                Offset(x, 0f), Offset(x, size.height), 3f,
            )
        }

        // The music's waveform along the track, centred, behind the grid and notes.
        if (waveform != null) {
            val from = maxOf(0.0, songSeconds - behind)
            val to = playfield.horizonSeconds(songSeconds, ahead)
            if (to > from) {
                val samples = 400
                val dt = (to - from) / samples
                val maxHalf = size.width * 0.45f
                val mid = size.width / 2
                val bar = maxOf(2f, size.height / samples)
                for (i in 0 until samples) {
                    val t = from + i * dt
                    val half = waveform.peakBetween(t, t + dt) * maxHalf
                    if (half < 1f) continue
                    val y = (hitY - playfield.positionOf(t + dt / 2, songSeconds) * unit).toFloat()
                    drawLine(Palette.accentAlt.copy(alpha = 0.14f), Offset(mid - half, y), Offset(mid + half, y), bar)
                }
            }
        }

        // Lanes with a finger down (record mode).
        for (lane in pressedLanes) {
            drawRect(
                Brush.verticalGradient(0f to Color.Transparent, 1f to Palette.accentAlt.copy(alpha = 0.3f), startY = 0f, endY = hitY),
                Offset((lane - 1) * laneW, 0f), Size(laneW, size.height),
            )
        }

        // Beat grid (record mode): bar lines, beat lines and fainter grid steps.
        if (grid != null && grid.isVisible) {
            val step = grid.stepBeats
            val fromBeat = floor(playfield.timing.beatAt(songSeconds - behind) / step) * step
            val toBeat = playfield.timing.beatAt(playfield.horizonSeconds(songSeconds, ahead))
            val count = ceil((toBeat - fromBeat) / step).toInt().coerceIn(0, 400)
            for (i in 0..count) {
                val beat = fromBeat + i * step
                if (beat < 0) continue
                val y = yOf(beat)
                val whole = kotlin.math.abs(beat - Math.round(beat)) < 1e-6
                val bar = whole && Cues.isBarStart(Math.round(beat), barStart = barStart)
                val (alpha, width) = when {
                    bar -> 0.55f to 3f
                    whole -> 0.35f to 2f
                    else -> 0.15f to 1.5f
                }
                drawLine(Palette.hitLine.copy(alpha = alpha), Offset(0f, y), Offset(size.width, y), width)
            }
        }

        // Lane flashes for notes just reached (watch mode) or just hit (play mode).
        val recentWindow = 0.15
        for (note in playfield.visibleNotes(songSeconds, behindSeconds = recentWindow)) {
            val start = playfield.timing.secondsAt(note.startBeat)
            if (songSeconds - start in 0.0..recentWindow) {
                val fade = (1 - (songSeconds - start) / recentWindow).toFloat()
                // A beam of light rising from the hit line, and a burst where the note was hit.
                val left = (note.lane - 1) * laneW
                drawRect(
                    Brush.verticalGradient(0f to Color.Transparent, 1f to Palette.accentAlt.copy(alpha = 0.45f * fade), startY = hitY - size.height * 0.45f, endY = hitY),
                    Offset(left, hitY - size.height * 0.45f), Size(laneW, size.height * 0.45f),
                )
                val centre = Offset(left + laneW / 2, hitY)
                val radius = laneW * (0.35f + 0.35f * (1 - fade))
                drawCircle(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.7f * fade), Palette.accentAlt.copy(alpha = 0.35f * fade), Color.Transparent), centre, radius),
                    radius, centre,
                )
            }
        }

        // Perfect band and hit line
        val beatNow = playfield.timing.beatAt(songSeconds)
        val bandH = size.height * 0.06f * playfield.perfectSizes.at(beatNow).toFloat()
        // The perfect band: a glow that is brightest at the hit line, with faint edges at its limits.
        drawRect(
            Brush.verticalGradient(
                0f to Palette.perfectBand.copy(alpha = 0.12f), 0.5f to Palette.perfectBand, 1f to Palette.perfectBand.copy(alpha = 0.12f),
                startY = hitY - bandH / 2, endY = hitY + bandH / 2,
            ),
            Offset(0f, hitY - bandH / 2), Size(size.width, bandH),
        )
        for (edge in listOf(hitY - bandH / 2, hitY + bandH / 2)) {
            drawLine(Palette.perfectGlow.copy(alpha = 0.35f), Offset(0f, edge), Offset(size.width, edge), 1.5f)
        }
        // The hit line: a wide soft glow under a bright core.
        drawLine(Palette.perfectGlow.copy(alpha = 0.18f), Offset(0f, hitY), Offset(size.width, hitY), 22f)
        drawLine(Palette.perfectGlow.copy(alpha = 0.45f), Offset(0f, hitY), Offset(size.width, hitY), 9f)
        drawLine(Palette.hitLine, Offset(0f, hitY), Offset(size.width, hitY), 3f)

        // Notes, far ones first so near ones draw on top.
        val tileW = laneW * 0.84f
        val tileH = laneW * 0.55f
        // Taps are tall like the game's, but shrink (down to tileH) when another note in the lane is close.
        val tallH = laneW * 0.95f
        val visible = playfield.visibleNotes(songSeconds, behindSeconds = behind, aheadUnits = ahead)
        val hidden = editor?.hidden.orEmpty()
        val edited = editor?.previews.orEmpty()
        // Editor: marker lines under the notes (labels come after them).
        val markers = if (editor != null) playfield.chart.markers() else emptyList()
        fun markerBeat(m: Marker) = if (editor != null && m == editor.selectedMarker) editor.markerDragBeat ?: m.beat else m.beat
        for (m in markers) {
            val y = yOf(markerBeat(m))
            if (y < -20f || y > size.height + 20f) continue
            val selectedLine = m == editor?.selectedMarker
            drawLine(markerColor(m.kind).copy(alpha = if (selectedLine) 1f else 0.7f), Offset(0f, y), Offset(size.width, y), if (selectedLine) 6f else 3f)
        }
        editor?.pendingMarkerBeat?.let { b ->
            val y = yOf(b)
            drawLine(Color.White, Offset(0f, y), Offset(size.width, y), 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f)))
        }
        // A range being marked: its start, and a band from there to the hit line.
        editor?.rangeStart?.let { b ->
            val y = yOf(b)
            val top = minOf(y, hitY).coerceAtLeast(0f)
            val bottom = maxOf(y, hitY).coerceAtMost(size.height)
            if (bottom > top) drawRect(Palette.accent.copy(alpha = 0.12f), Offset(0f, top), Size(size.width, bottom - top))
            drawLine(Palette.accent, Offset(0f, y), Offset(size.width, y), 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f)))
        }
        val laneNotes = (visible + previewNotes + edited).filter { it !in hidden }.groupBy { it.lane }
        fun tapHeight(tap: Note.Tap): Float {
            val y = yOf(tap.beat)
            var room = Float.MAX_VALUE
            for (o in laneNotes[tap.lane].orEmpty()) {
                if (o === tap) continue
                room = minOf(
                    room,
                    if (o is Note.Tap) abs(yOf(o.beat) - y)
                    // A hold or rail reaches a little below its head: leave that room too.
                    else 2 * (minOf(abs(yOf(o.startBeat) - y), abs(yOf(o.endBeat) - y)) - tileH * 0.45f),
                )
            }
            return (room - laneW * 0.08f).coerceIn(tileH, tallH)
        }
        for (note in visible.asReversed() + previewNotes + edited) {
            if (note in hidden) continue
            val index = session?.noteIndex(note) ?: -1
            val done = session != null && index >= 0 && session.isDone(index)
            if (acceptInput && done) continue
            if (!acceptInput && !keepPassed && songSeconds > playfield.timing.secondsAt(note.endBeat) + 0.05) continue
            when (note) {
                is Note.Tap -> drawTile(laneX(note.lane.toDouble()), yOf(note.beat), tileW, tapHeight(note), note.swipe, tileH)
                // A hold looks like a rail that stays in one lane.
                is Note.Hold -> drawRail(
                    Note.Rail(listOf(note.start, NotePoint(note.endBeat, note.lane)), note.lane, note.swipe),
                    ::laneX, ::yOf, laneW, tileW, tileH, if (keepPassed) Double.NEGATIVE_INFINITY else beatNow, hitY,
                    heldAccuracy(session, index), playing = session != null && acceptInput, holdHead = true,
                )
                // Passed notes kept (editor, record), rails are drawn whole (never clipped at the hit line).
                is Note.Rail -> drawRail(
                    note, ::laneX, ::yOf, laneW, tileW, tileH, if (keepPassed) Double.NEGATIVE_INFINITY else beatNow, hitY,
                    heldAccuracy(session, index), playing = session != null && acceptInput,
                )
            }
        }

        // Chart problems: a red outline on the note, and a red line over the time that is too short.
        for (issue in issues) {
            val y0 = yOf(issue.beat)
            val y1 = yOf(issue.endBeat)
            if (maxOf(y0, y1) < -tileH || minOf(y0, y1) > size.height + tileH) continue
            val note = issue.note
            if (note != null && note in hidden) continue // being moved
            if (note == null) {
                // A stretch of the song (too dense): a bar along the right edge.
                drawLine(Palette.miss, Offset(size.width - 5f, y0), Offset(size.width - 5f, y1), 10f, StrokeCap.Round)
                continue
            }
            val x = laneX(note.lane.toDouble())
            if (y1 != y0) drawLine(Palette.miss.copy(alpha = 0.8f), Offset(x, y0), Offset(x, y1), 6f, StrokeCap.Round)
            drawIssue(x, yOf(note.startBeat), tileW, tileH)
        }

        // Editor: the selection, the hold tool's start and the rail tool's points.
        if (editor != null) {
            fun pointOffset(p: NotePoint) = Offset(laneX(p.lane.toDouble()), yOf(p.beat))
            val selected = editor.selected?.takeIf { it !in hidden }
            if (editor.multiSelect) {
                for (n in editor.selection) {
                    if (n in hidden) continue
                    val head = when (n) {
                        is Note.Tap -> 1f
                        else -> 0.6f
                    }
                    drawSelection(laneX(n.lane.toDouble()), yOf(n.startBeat), tileW * head, tileH * head)
                }
            }
            when (selected) {
                is Note.Tap -> drawSelection(laneX(selected.lane.toDouble()), yOf(selected.beat), tileW, tileH)
                is Note.Hold -> {
                    drawSelection(laneX(selected.lane.toDouble()), yOf(selected.startBeat), tileW * 0.6f, tileH * 0.6f)
                    drawHandle(pointOffset(selected.end), laneW * 0.1f, filled = true)
                }
                is Note.Rail -> selected.points.forEachIndexed { i, p ->
                    drawHandle(pointOffset(p), laneW * if (i == editor.selectedPoint) 0.13f else 0.09f, filled = i == editor.selectedPoint)
                }
                null -> Unit
            }
            editor.holdStart?.let { drawHandle(pointOffset(it), laneW * 0.12f, filled = true) }
            val railPoints = editor.railPoints
            if (railPoints.isNotEmpty()) {
                val path = Path()
                railPoints.forEachIndexed { i, p ->
                    val o = pointOffset(p)
                    if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                drawPath(path, Palette.rail.copy(alpha = 0.5f), style = Stroke(width = laneW * 0.3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                for (p in railPoints) drawHandle(pointOffset(p), laneW * 0.1f, filled = true)
            }
            // Marker labels at the left, side by side when several share a beat.
            var lastBeat = Double.NaN
            var x = 8f
            for (m in markers) {
                val beat = markerBeat(m)
                val y = yOf(beat)
                if (y < -20f || y > size.height + 20f) continue
                if (beat != lastBeat) x = 8f
                lastBeat = beat
                val selectedLine = m == editor.selectedMarker
                val layout = textMeasurer.measure(
                    markerLabel(playfield.chart, m),
                    TextStyle(color = Palette.background, fontSize = 11.sp, fontWeight = if (selectedLine) FontWeight.Bold else FontWeight.Normal),
                )
                val w = layout.size.width + 12f
                val h = layout.size.height + 4f
                drawRoundRect(markerColor(m.kind), Offset(x, y - h - 2f), Size(w, h), CornerRadius(h / 3))
                drawText(layout, topLeft = Offset(x + 6f, y - h))
                x += w + 6f
            }
        }

        // Effect names (the game shows visual effects; we only label them).
        playfield.chart.effects.lastOrNull { e -> val s = playfield.timing.secondsAt(e.beat); songSeconds - s in 0.0..0.8 }?.let { e ->
            val label = e.effectIds.joinToString(" + ") { Effects.name(it) ?: "#$it" }
            drawText(textMeasurer, label, Offset(16f, 16f), TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp))
        }

        // Last judgement
        session?.events?.lastOrNull()?.takeIf { songSeconds - it.songSeconds in 0.0..0.6 }?.let { ev ->
            val (text, color) = when (ev.judgement) {
                Judgement.PerfectPlus -> "PERFECT+" to Palette.perfectPlus
                Judgement.Perfect -> "PERFECT" to Palette.perfect
                Judgement.Great -> "GREAT" to Palette.great
                Judgement.Miss -> "MISS" to Palette.miss
            }
            // Heavy italic letters with a coloured glow, popping in slightly larger and settling.
            val glow = Shadow(color = color.copy(alpha = 0.9f), blurRadius = 18f)
            val base = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, letterSpacing = 1.5.sp, shadow = glow)
            val style = if (ev.judgement == Judgement.PerfectPlus) base.copy(brush = Palette.perfectPlusText) else base.copy(color = color)
            val layout = textMeasurer.measure(text, style)
            val age = ((songSeconds - ev.songSeconds) / 0.12).coerceIn(0.0, 1.0).toFloat()
            val pop = 1.25f - 0.25f * age
            val topLeft = Offset((size.width - layout.size.width) / 2, size.height * 0.35f)
            val pivot = topLeft + Offset(layout.size.width / 2f, layout.size.height / 2f)
            scale(pop, pivot) { drawText(layout, topLeft = topLeft) }
        }
    }
}

private fun markerColor(kind: MarkerKind): Color = when (kind) {
    MarkerKind.Stage -> Color(0xFFF2F2F7)
    MarkerKind.Speed -> Color(0xFF6BE38A)
    MarkerKind.Perfect -> Color(0xFFFFC35A)
    MarkerKind.Effect -> Color(0xFF5AA0FF)
}

private fun markerLabel(chart: BeatstarChart, m: Marker): String = when (m.kind) {
    MarkerKind.Stage -> "End of stage ${chart.stageNumberOf(m)}"
    MarkerKind.Speed -> "Speed ${"%.2f".format(chart.multiplierOf(m) ?: 0.0)}"
    MarkerKind.Perfect -> "Perfect ${"%.2f".format(chart.multiplierOf(m) ?: 0.0)}"
    MarkerKind.Effect -> chart.effectsOf(m).joinToString(" + ") { Effects.name(it) ?: "#$it" }
}

/** Red outline around a tile with a problem. */
private fun DrawScope.drawIssue(cx: Float, cy: Float, w: Float, h: Float) {
    val pad = h * 0.08f
    drawRoundRect(
        Palette.miss, Offset(cx - w / 2 - pad, cy - h / 2 - pad), Size(w + pad * 2, h + pad * 2),
        CornerRadius(h * 0.22f), style = Stroke(width = 6f),
    )
}

/** Outline around a selected tile. */
private fun DrawScope.drawSelection(cx: Float, cy: Float, w: Float, h: Float) {
    val pad = h * 0.15f
    drawRoundRect(
        Palette.accent, Offset(cx - w / 2 - pad, cy - h / 2 - pad), Size(w + pad * 2, h + pad * 2),
        CornerRadius(h * 0.25f), style = Stroke(width = 5f),
    )
}

/** A draggable point: a hold end or a rail point. */
private fun DrawScope.drawHandle(center: Offset, radius: Float, filled: Boolean) {
    if (filled) drawCircle(Palette.accent, radius, center)
    drawCircle(Palette.accent, radius, center, style = Stroke(width = 4f))
    drawCircle(Color.White, radius * 0.35f, center)
}

/**
 * A note tile as the game draws it: a dark pad with a light bevelled edge, and in the middle a white
 * line (or a swipe arrow) glowing in the note colour. [base] is the normal tile height: the line and
 * the arrow keep their size when the tile is taller.
 */
private fun DrawScope.drawTile(cx: Float, cy: Float, w: Float, h: Float, swipe: Swipe?, base: Float = h) {
    val topLeft = Offset(cx - w / 2, cy - h / 2)
    val corner = base * 0.16f
    // A soft shadow under the tile, then the bevelled edge and the dark body.
    drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(topLeft.x, topLeft.y + base * 0.05f), Size(w, h), CornerRadius(corner))
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFF8A96A0), Color(0xFF3C464E)), startY = topLeft.y, endY = topLeft.y + h),
        topLeft, Size(w, h), CornerRadius(corner),
    )
    val inset = maxOf(2f, base * 0.05f)
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFF232E31), Color(0xFF151C1E)), startY = topLeft.y, endY = topLeft.y + h),
        Offset(topLeft.x + inset, topLeft.y + inset), Size(w - inset * 2, h - inset * 2.4f), CornerRadius(corner * 0.8f),
    )
    if (swipe == null) drawNoteLine(Offset(cx, cy), w * 0.3f, base, Color.White, Palette.tileGlow)
    else drawArrow(Offset(cx, cy), base * 0.3f, swipe, Color.White, glow = Palette.tileGlow)
}

/** The glowing white line across a tap tile, or at the head of a hold. */
private fun DrawScope.drawNoteLine(c: Offset, half: Float, base: Float, color: Color, glow: Color?) {
    val thick = base * 0.1f
    if (glow != null) {
        for (i in 4 downTo 1) drawLine(glow.copy(alpha = 0.16f), Offset(c.x - half, c.y), Offset(c.x + half, c.y), thick + base * 0.07f * i, StrokeCap.Round)
    }
    drawLine(color, Offset(c.x - half, c.y), Offset(c.x + half, c.y), thick, StrokeCap.Round)
}

/**
 * A swipe arrow, as one path (shaft and head) so its glow does not pile up where the strokes meet.
 * [glow]: a soft halo of a few wider, fading strokes under it.
 */
private fun DrawScope.drawArrow(center: Offset, half: Float, swipe: Swipe, color: Color = Palette.swipe, widthScale: Float = 1f, glow: Color? = null) {
    val len = sqrt((swipe.dx * swipe.dx + swipe.dy * swipe.dy).toFloat())
    val ux = swipe.dx / len
    val uy = swipe.dy / len
    val tip = Offset(center.x + ux * half, center.y + uy * half)
    val tail = Offset(center.x - ux * half, center.y - uy * half)
    val stroke = half * 0.32f * widthScale
    // Arrow head: two lines at ±135° from the direction.
    val head = half * 0.65f
    val c = -0.7071f
    val s = 0.7071f
    val left = Offset(tip.x + (ux * c - uy * s) * head, tip.y + (ux * s + uy * c) * head)
    val right = Offset(tip.x + (ux * c + uy * s) * head, tip.y + (-ux * s + uy * c) * head)
    val path = Path().apply {
        moveTo(tail.x, tail.y); lineTo(tip.x, tip.y)
        moveTo(left.x, left.y); lineTo(tip.x, tip.y); lineTo(right.x, right.y)
    }
    // As in the game: square ends and a sharp point.
    if (glow != null) {
        for (i in 4 downTo 1) drawPath(path, glow.copy(alpha = 0.16f), style = Stroke(stroke + half * 0.16f * i, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Butt, join = StrokeJoin.Miter, miter = 4f))
}

/** Fills [path] with its corners rounded by [radius] (Compose fills have no corner effect). */
private fun DrawScope.fillRounded(path: Path, color: Color, radius: Float) {
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            style = android.graphics.Paint.Style.FILL
            pathEffect = android.graphics.CornerPathEffect(radius)
        }
        canvas.nativeCanvas.drawPath(path.asAndroidPath(), paint)
    }
}

/**
 * The polyline with each inner corner replaced by a curve (a quadratic Bézier from [radius] before the
 * corner to [radius] after it, shortened on short segments), sampled into points.
 */
private fun smoothBends(points: List<Offset>, radius: Float): List<Offset> {
    if (points.size < 3) return points
    val out = mutableListOf(points[0])
    for (i in 1 until points.lastIndex) {
        val a = points[i - 1]; val b = points[i]; val c = points[i + 1]
        val inLen = (b - a).getDistance(); val outLen = (c - b).getDistance()
        val r = minOf(radius, inLen / 2, outLen / 2)
        if (r < 1f) { out += b; continue }
        val p0 = b + (a - b) * (r / inLen)
        val p2 = b + (c - b) * (r / outLen)
        for (k in 0..8) {
            val t = k / 8f
            val u = 1 - t
            out += p0 * (u * u) + b * (2 * u * t) + p2 * (t * t)
        }
    }
    out += points.last()
    return out
}

/**
 * A rail's tile: the tile's width swept along [points] (bottom to top) and kept horizontal, as the
 * game draws it, so it does not get wider where the rail slants. [bottomIn] and [topIn] pull the ends in.
 */
private fun sweptTile(points: List<Offset>, half: Float, bottomIn: Float = 0f, topIn: Float = 0f): Path {
    val pts = points.toMutableList()
    pts[0] = pts[0].copy(y = pts[0].y - bottomIn)
    pts[pts.lastIndex] = pts.last().copy(y = pts.last().y + topIn)
    return Path().apply {
        moveTo(pts[0].x - half, pts[0].y)
        for (p in pts.drop(1)) lineTo(p.x - half, p.y)
        for (p in pts.asReversed()) lineTo(p.x + half, p.y)
        close()
    }
}

/** The accuracy colour of a hold or rail's press while it is held (Perfect+, Perfect or Great), else null. */
private fun heldAccuracy(session: PlaySession?, index: Int): Color? = when (if (index >= 0) session?.heldJudgement(index) else null) {
    Judgement.PerfectPlus -> Palette.perfectPlus
    Judgement.Perfect -> Palette.perfect
    Judgement.Great -> Palette.great
    else -> null
}

private fun DrawScope.drawRail(
    note: Note.Rail,
    laneX: (Double) -> Float,
    yOf: (Double) -> Float,
    laneW: Float,
    tileW: Float,
    tileH: Float,
    beatNow: Double,
    hitY: Float,
    // While playing: the accuracy colour of the press when the rail is held, else null.
    heldColour: Color? = null,
    // A hold (a rail that stays in its lane) starts with a line across instead of a dot.
    holdHead: Boolean = false,
    // True while playing (a rail only turns white when it is held); false: it turns white at the hit line.
    playing: Boolean = false,
) {
    // Once the rail reaches the hit line, start drawing from the current position on the line.
    val started = beatNow > note.startBeat
    // As in the game: a long dark tile with a light bevelled edge along the rail, a white line
    // glowing in the note colour down its middle and a glowing dot at the head. Once pressed it
    // turns white, with a black line and dot.
    val head = if (started) Offset(laneX(note.laneAt(beatNow)), hitY) else Offset(laneX(note.lane.toDouble()), yOf(note.startBeat))
    val tail = Offset(laneX(note.points.last().lane.toDouble()), yOf(note.endBeat))
    val pressed = if (playing) heldColour != null else started
    // The tile's outline, bottom to top: a little below the head (towards the hit line), along the
    // rail, and past the tail (further when a swipe arrow sits at the top).
    val tailRoom = if (note.swipe != null) tileH * 0.8f else tileH * 0.3f
    // The rail's centre line, with its lane changes rounded into smooth bends as in the game.
    val centre = smoothBends(
        buildList {
            add(head)
            for (p in note.points) {
                if (started && p.beat <= beatNow) continue
                if (p.beat == note.startBeat) continue
                add(Offset(laneX(p.lane.toDouble()), yOf(p.beat)))
            }
        },
        tileH * 0.7f,
    )
    val outline = listOf(Offset(head.x, head.y + tileH * 0.45f)) + centre + Offset(tail.x, tail.y - tailRoom)
    val inset = maxOf(2f, tileH * 0.05f)
    val corner = tileH * 0.16f
    val glow = Palette.tileGlow
    // Held: the lane lights up in the accuracy colour of the press, under the rail and below the hit line.
    heldColour?.let { c ->
        drawRect(Brush.verticalGradient(listOf(c, c.copy(alpha = 0.6f)), startY = hitY, endY = size.height), Offset(head.x - laneW / 2, hitY), Size(laneW, size.height - hitY))
        fillRounded(sweptTile(outline, tileW / 2 + inset * 3, -inset * 3, -inset * 3), c, corner)
    }
    fillRounded(sweptTile(outline.map { it.copy(y = it.y + tileH * 0.05f) }, tileW / 2), Color.Black.copy(alpha = 0.35f), corner)
    fillRounded(sweptTile(outline, tileW / 2), if (pressed) Color(0xFFC9CED6) else Color(0xFF6A7680), corner)
    fillRounded(sweptTile(outline, tileW / 2 - inset, inset * 1.4f, inset), if (pressed) Color.White else Color(0xFF1B2426), corner * 0.8f)
    // The line along the rail: as thick as a tap's line, glowing in the note colour.
    val thick = tileH * 0.1f
    fun line(width: Float) = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val centrePath = Path().apply {
        moveTo(centre[0].x, centre[0].y)
        for (p in centre.drop(1)) lineTo(p.x, p.y)
    }
    if (!pressed) {
        for (i in 4 downTo 1) drawPath(centrePath, glow.copy(alpha = 0.14f), style = line(thick + tileH * 0.07f * i))
    }
    drawPath(centrePath, if (pressed) Color.Black else Color.White, style = line(thick))
    if (holdHead) {
        // A hold starts with a line across, like a tap.
        drawNoteLine(head, tileW * 0.3f, tileH, if (pressed) Color.Black else Color.White, if (pressed) null else glow)
    } else {
        // A rail starts with a glowing dot.
        val dot = tileH * 0.13f
        if (!pressed) drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.8f), Color.Transparent), head, dot * 3f), dot * 3f, head)
        drawCircle(if (pressed) Color.Black else Color.White, dot, head)
    }
    note.swipe?.let {
        drawArrow(Offset(tail.x, tail.y - tileH * 0.4f), tileH * 0.3f, it, if (pressed) Color.Black else Color.White, glow = if (pressed) null else glow)
    }
}
