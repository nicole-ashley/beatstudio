package kiwi.ashley.nicole.beatstudio.ui

import kotlin.concurrent.Volatile
import kiwi.ashley.nicole.beatstudio.platform.Pixels
import kiwi.ashley.nicole.beatstudio.platform.Images
import kiwi.ashley.nicole.beatstudio.core.degrees
import kotlin.math.roundToLong
import kotlin.math.roundToInt
import kiwi.ashley.nicole.beatstudio.core.fixed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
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
import kiwi.ashley.nicole.beatstudio.core.play.TimingLevel
import kiwi.ashley.nicole.beatstudio.core.play.TimingNote
import kiwi.ashley.nicole.beatstudio.core.play.TimingPassage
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

/** In Test, a drag this many lane widths long is a swipe. */
private const val PLAY_SWIPE_LANES = 0.2f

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
 * [songTime], [frame], [pressedLanes] and [previewNotes] change every frame: they are read only while
 * drawing, so a new frame redraws the canvas without recomposing it. [frame] only exists to make the
 * canvas redraw when state that Compose does not see has changed.
 * In record mode, [composeInput] gets the touches, [grid] draws the beat grid and
 * [pressedLanes] lights the lanes with a finger down.
 * The track always runs the same way, as in the game: notes come down from the top to the hit line.
 * With [showPassed], notes that went past the hit line stay drawn below it, whole, so what was
 * just recorded stays visible for a moment (record mode).
 * With [editor], the paused field shows the manual editor: every note (also below the hit
 * line), the selection, the note being drawn or moved, and the rail tool's points.
 * [editInput] gets its touches. [issues] are marked in red.
 * [timing] marks each passage along the left edge in its tap timing colour (see [timingColour]),
 * and [timingNotes] outlines each note that stands out in its colour.
 */
@Composable
fun PlayfieldCanvas(
    playfield: Playfield,
    session: PlaySession?,
    songTime: () -> Double,
    frame: () -> Int,
    acceptInput: Boolean,
    now: () -> Double,
    modifier: Modifier = Modifier,
    composeInput: ComposeInput? = null,
    grid: BeatSnap? = null,
    /** The whole beat the bars start on (thicker grid lines). */
    barStart: Int = 0,
    pressedLanes: () -> Set<Int> = { emptySet() },
    showPassed: Boolean = false,
    /** Diagonal swipes are Deluxe only; otherwise flicks snap to the four straight directions. */
    allowDiagonals: Boolean = true,
    /** Drawn along the track behind the notes (the editor), to see where the music is loud. */
    waveform: Waveform? = null,
    /** Notes still being recorded (finger down), drawn on top. */
    previewNotes: () -> List<Note> = { emptyList() },
    editor: ChartEditor? = null,
    editInput: EditInput? = null,
    /** Chart problems, marked in red (the editor). */
    issues: List<ChartIssue> = emptyList(),
    /** Pixels at the top and bottom covered by see-through UI; the track keeps going under them. */
    topInset: Float = 0f,
    bottomInset: Float = 0f,
    /** Where the hit line sits, as a fraction of the uncovered height between the insets. */
    hitLine: Float = HIT_LINE,
    /** Draw the stage and other marker lines even without the editor (Edit mode while playing). */
    showMarkers: Boolean = false,
    /** How the taps in Test landed on each passage. */
    timing: List<TimingPassage> = emptyList(),
    /** Single notes whose taps in Test stand out from the notes around them. */
    timingNotes: List<TimingNote> = emptyList(),
) {
    // Room for every marker label on screen, so labels are not laid out again every frame.
    val textMeasurer = rememberTextMeasurer(cacheSize = 32)
    // The touch handlers outlive a recomposition, so they read the latest layout through these.
    val trackLayout by rememberUpdatedState(Triple(topInset, bottomInset, hitLine))
    val anchors = remember(session) { HashMap<PointerId, Offset>() }
    // Recent positions of each finger in record mode: (uptime ms, position), for flick detection.
    val trails = remember { HashMap<PointerId, ArrayDeque<Pair<Long, Offset>>>() }

    val input = if (acceptInput && session != null) {
        Modifier.pointerInput(session, playfield) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val laneWidth = size.width.toFloat() / playfield.laneCount
                    // Short, so a quick flick counts; the session decides if it points the right way.
                    val swipeDistance = laneWidth * PLAY_SWIPE_LANES
                    for (change in event.changes) {
                        val id = change.id
                        val laneX = change.position.x / laneWidth + 0.5
                        val t = now()
                        /** Sends the drag since the last swipe as a swipe once it is long enough. */
                        fun flick() {
                            val d = change.position - (anchors[id] ?: change.position)
                            if (d.getDistance() >= swipeDistance) {
                                session.swipe(id.value, d.x, d.y, t)
                                anchors[id] = change.position
                            }
                        }
                        when {
                            change.changedToDown() -> {
                                anchors[id] = change.position
                                session.pointerDown(id.value, laneX, t)
                            }
                            change.changedToUp() -> {
                                // A fast flick can cover most of its distance in the lift itself.
                                if (change.positionChanged()) {
                                    session.pointerMove(id.value, laneX, t)
                                    flick()
                                }
                                anchors.remove(id)
                                session.pointerUp(id.value, t)
                            }
                            change.positionChanged() -> {
                                session.pointerMove(id.value, laneX, t)
                                flick()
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
                                // A fast flick can cover most of its distance in the lift itself.
                                val trail = trails.remove(id)
                                if (trail != null && change.positionChanged()) {
                                    composeInput.move(id.value, laneX)
                                    while (trail.size > 1 && change.uptimeMillis - trail.first().first > FLICK_MS) trail.removeFirst()
                                    val d = change.position - trail.first().second
                                    classifySwipe(d.x, d.y, swipeDistance, allowDiagonals)?.let { composeInput.swipe(id.value, it) }
                                }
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

    // The song's waveform as pictures, made once per waveform.
    // Drawn in the background the first time (the track shows without it meanwhile), then kept.
    val images = LocalPlatform.current.images
    val waveImage by produceState(WaveformImage.cached(waveform), waveform) {
        if (value == null && waveform != null) value = withContext(Dispatchers.Default) { WaveformImage.of(waveform, images) }
    }

    // What each note's ends must make room for (see [TileRoom]). The notes being recorded or edited
    // change without recomposing, so it is looked up while drawing.
    val tileRoomCache = remember { TileRoom() }
    val tiles = remember { TileSprites() }
    // Marker lines and labels, and the chart note each single-note timing outline goes around:
    // worked out once per chart, not every frame.
    val allMarkers = remember(playfield.chart) { playfield.chart.markers() }
    val timingNoteOf = remember(playfield.chart, timingNotes) {
        val byStart = playfield.chart.notes.groupBy { it.lane to it.startBeat }
        timingNotes.mapNotNull { n -> byStart[n.lane to n.beat]?.first()?.let { n to it } }
    }

    val edge = Palette.trackEdge
    val edgeBrush = remember(edge) { Brush.verticalGradient(0f to edge.copy(alpha = 0f), 0.4f to edge, 1f to edge.copy(alpha = 0.6f)) }

    // Clipped: holds and rails reaching past the track must not draw over the header and controls.
    Canvas(modifier.clipToBounds().then(input)) {
        if (frame() < 0) return@Canvas // read the frame counter so every frame redraws
        val songSeconds = songTime()
        val preview = previewNotes()
        val tileRoom = tileRoomCache.of(playfield.chart.notes, preview, editor?.previews, editor?.hidden, playfield.laneCount)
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
            drawRect(LANE_BRUSHES[i % 2], Offset(i * laneW, 0f), Size(laneW, size.height))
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
            drawLine(edgeBrush, Offset(x, 0f), Offset(x, size.height), 3f)
        }

        // The music's waveform along the track, centred, behind the grid and notes.
        if (waveform != null) {
            val from = maxOf(0.0, songSeconds - behind)
            val to = playfield.horizonSeconds(songSeconds, ahead)
            if (to > from) {
                // Drawn from a picture of the whole song's waveform made once, stretched piece by piece:
                // positions are linear in time between speed changes (and the current time).
                val cuts = (listOf(from, to, songSeconds) + playfield.speedChangeSeconds).filter { it in from..to }.distinct().sorted()
                val maxHalf = size.width * 0.45f
                val tint = ColorFilter.tint(Palette.accentAlt)
                for (i in 1 until cuts.size) {
                    val a = cuts[i - 1]; val b = cuts[i]
                    waveImage?.draw(this, a, b, yBottom = (hitY - playfield.positionOf(a, songSeconds) * unit).toFloat(),
                        yTop = (hitY - playfield.positionOf(b, songSeconds) * unit).toFloat(),
                        left = size.width / 2 - maxHalf, width = maxHalf * 2, tint = tint, alpha = 0.14f)
                }
            }
        }

        // Lanes with a finger down (record mode).
        val pressed = pressedLanes()
        if (pressed.isNotEmpty()) {
            val pressedBrush = Brush.verticalGradient(0f to Color.Transparent, 1f to Palette.accentAlt.copy(alpha = 0.3f), startY = 0f, endY = hitY)
            for (lane in pressed) drawRect(pressedBrush, Offset((lane - 1) * laneW, 0f), Size(laneW, size.height))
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
                val whole = kotlin.math.abs(beat - beat.roundToLong()) < 1e-6
                val bar = whole && Cues.isBarStart(beat.roundToLong(), barStart = barStart)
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
        val tileW = laneW * TILE_WIDTH
        val tileH = laneW * 0.55f
        // Taps are tall like the game's, but shrink (down to tileH) when another note in the lane is
        // close. Holds and rails reach as far past their head and tail.
        val tallH = laneW * 0.95f
        val visible = playfield.visibleNotes(songSeconds, behindSeconds = behind, aheadUnits = ahead)
        val hidden = editor?.hidden.orEmpty()
        val edited = editor?.previews.orEmpty()
        // Editor: marker lines under the notes (labels come after them).
        val markers = if (editor != null || showMarkers) allMarkers else emptyList()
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
        /**
         * How far a tile reaches past a note's end at [beat] (a tap: half its height), clear of the
         * [obstacles] around it: half a tall tap at most, [least] tile heights at least. An end shares
         * the room with another end facing it, and keeps clear of a rail slanting through the lane.
         */
        fun reach(beat: Double, obstacles: List<Obstacle>, least: Float = END_REACH): Float {
            val y = yOf(beat)
            var room = Float.MAX_VALUE
            for (o in obstacles) {
                val (edge, other) = when {
                    beat < o.start -> o.start to o.startReach
                    beat > o.end -> o.end to o.endReach
                    else -> { room = 0f; break }
                }
                val gap = abs(y - yOf(edge))
                room = minOf(room, if (other == null) gap else minOf(gap / 2, gap - other * tileH))
            }
            return (room - laneW * 0.04f).coerceIn(tileH * least, tallH / 2)
        }
        fun tapHeight(tap: Note.Tap): Float = 2 * reach(tap.beat, tileRoom[tap]?.head.orEmpty())
        fun headReach(n: Note): Float = reach(n.startBeat, tileRoom[n]?.head.orEmpty())
        fun tailReach(n: Note): Float = reach(n.endBeat, tileRoom[n]?.tail.orEmpty(), leastTailReach(n))
        /** The height of a note's tile (a hold or rail: its head) as drawn, for outlines around it. */
        fun drawnHeight(n: Note): Float = if (n is Note.Tap) tapHeight(n) else 2 * headReach(n)
        /** An outline around a note's tile as drawn (a hold or rail: its head): selection, issues, timing. */
        fun outline(n: Note, colour: Color = Palette.accent) =
            drawOutline(laneX(n.lane.toDouble()), yOf(n.startBeat), tileW, drawnHeight(n), tileH, colour)
        // A straight column of light where a note is held (in the colour of its press), or where a tap
        // was just hit (fading): solid below the hit line, fading out from the line to the top. It stays
        // straight for rails too, moving sideways with them.
        val glowW = tileW + maxOf(2f, tileH * 0.05f) * 6
        fun glowSpan(from: Float, to: Float, c: Color, alpha: Float = 1f) {
            val left = from.coerceIn(0f, size.width)
            val width = to.coerceIn(0f, size.width) - left
            if (width <= 0f) return
            drawRect(c.copy(alpha = alpha), Offset(left, hitY), Size(width, size.height - hitY))
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, c.copy(alpha = alpha)), startY = 0f, endY = hitY),
                Offset(left, 0f), Size(width, hitY),
            )
        }
        fun touchGlow(x: Float, c: Color, alpha: Float = 1f) = glowSpan(x - glowW / 2, x + glowW / 2, c, alpha)
        session?.events?.let { events ->
            val tapGlow = 0.25
            for (k in events.indices.reversed()) {
                val ev = events[k]
                val age = songSeconds - ev.songSeconds
                if (age > tapGlow) break
                if (age < 0 || ev.judgement == Judgement.Miss || session.note(ev.noteIndex) !is Note.Tap) continue
                touchGlow(laneX(ev.lane.toDouble()), judgementColour(ev.judgement), (1 - age / tapGlow).toFloat())
            }
        }
        for (note in visible.asReversed() + preview + edited) {
            if (note in hidden) continue
            val index = session?.noteIndex(note) ?: -1
            // Held: the glow is in the press's colour where the note crosses the line. Off a rail, it turns
            // red and widens from the rail's far side out to the finger, no further than the middle of
            // the outer lanes (holds never go red).
            val touch = if (index >= 0 && note !is Note.Tap) session?.heldTouch(index, songSeconds) else null
            val heldColour = touch?.let { heldAccuracy(session, index) }
            if (touch != null && heldColour != null) {
                val x = laneX(touch.lane)
                if (touch.onNote) {
                    touchGlow(x, heldColour)
                } else {
                    val finger = laneX(touch.finger.coerceIn(1.0, laneCount.toDouble()))
                    glowSpan(minOf(x - glowW / 2, finger), maxOf(x + glowW / 2, finger), Palette.miss)
                }
            }
            val playing = session != null && acceptInput
            // A tap that was hit stays a moment: white (like a held rail), fading out below the hit line.
            val hitTap = playing && note is Note.Tap && index >= 0 && session.wasHit(index)
            val done = session != null && index >= 0 && session.isDone(index)
            if (acceptInput && done && !hitTap) continue
            if (!acceptInput && !keepPassed && songSeconds > playfield.timing.secondsAt(note.endBeat) + 0.05) continue
            fun rail(rail: Note.Rail, holdHead: Boolean) = drawRail(
                rail, ::laneX, ::yOf, tileW, tileH, headReach(note), tailReach(note),
                if (keepPassed) Double.NEGATIVE_INFINITY else beatNow, hitY,
                heldColour, playing = playing, holdHead = holdHead,
            )
            when (note) {
                is Note.Tap -> {
                    val age = songSeconds - playfield.timing.secondsAt(note.beat)
                    val alpha = if (hitTap) (1 - age / HIT_TAP_FADE_SECONDS).toFloat().coerceIn(0f, 1f) else 1f
                    if (alpha > 0f) tiles.draw(this, laneX(note.lane.toDouble()), yOf(note.beat), tileW, tapHeight(note), note.swipe, tileH, hitTap, alpha)
                }
                // A hold looks like a rail that stays in one lane.
                is Note.Hold -> rail(Note.Rail(listOf(note.start, NotePoint(note.endBeat, note.lane)), note.lane, note.swipe), holdHead = true)
                is Note.Rail -> rail(note, holdHead = false)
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
            outline(note, Palette.miss)
        }

        // Tap timing: a bar along the left edge in each passage's colour (what it says shows in the
        // panel when the hit line is in it).
        val barW = 4.dp.toPx()
        for (p in timing) {
            val y0 = yOf(p.startBeat)
            val y1 = yOf(p.endBeat)
            if (maxOf(y0, y1) < 0f || minOf(y0, y1) > size.height) continue
            val alpha = if (p.level == TimingLevel.Ok) 0.6f else 0.95f
            drawRect(timingColour(p.level).copy(alpha = alpha), Offset(0f, y1), Size(barW, y0 - y1))
        }
        // Single notes that stand out: an outline in their colour (only while the note is on the track).
        for ((n, note) in timingNoteOf) {
            if (!keepPassed && n.beat < beatNow - 1e-6) continue
            val y = yOf(n.beat)
            if (y < -tileH || y > size.height + tileH) continue
            outline(note, timingColour(n.level))
        }

        // Editor: the selection, the hold tool's start and the rail tool's points.
        if (editor != null) {
            fun pointOffset(p: NotePoint) = Offset(laneX(p.lane.toDouble()), yOf(p.beat))
            val selected = editor.selected?.takeIf { it !in hidden }
            if (editor.multiSelect) {
                for (n in editor.selection) {
                    if (n in hidden) continue
                    outline(n)
                }
            }
            when (selected) {
                is Note.Tap -> outline(selected)
                is Note.Hold -> {
                    outline(selected)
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
                // The game shows a Great as early or late.
                Judgement.Great -> (if (ev.early) "EARLY" else "LATE") to Palette.great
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
    MarkerKind.Speed -> "Speed ${fixed(chart.multiplierOf(m) ?: 0.0, 2)}"
    MarkerKind.Perfect -> "Perfect ${fixed(chart.multiplierOf(m) ?: 0.0, 2)}"
    MarkerKind.Effect -> chart.effectsOf(m).joinToString(" + ") { Effects.name(it) ?: "#$it" }
}

/** Red outline around a tile with a problem. */
/** Outline around a tile [w] by [h], centred on ([cx], [cy]); [base] is a plain tap's height. */
private fun DrawScope.drawOutline(cx: Float, cy: Float, w: Float, h: Float, base: Float, colour: Color) {
    val pad = base * 0.15f
    drawRoundRect(
        colour, Offset(cx - w / 2 - pad, cy - h / 2 - pad), Size(w + pad * 2, h + pad * 2),
        CornerRadius(base * 0.25f), style = Stroke(width = 5f),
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
 * the arrow keep their size when the tile is taller. [pressed]: white, with a black line or arrow and
 * no glow, like a held rail.
 */
private fun DrawScope.drawTile(cx: Float, cy: Float, w: Float, h: Float, swipe: Swipe?, base: Float = h, pressed: Boolean = false) {
    val topLeft = Offset(cx - w / 2, cy - h / 2)
    val corner = base * 0.16f
    // A soft shadow under the tile, then the bevelled edge and the dark body.
    drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(topLeft.x, topLeft.y + base * 0.05f), Size(w, h), CornerRadius(corner))
    drawRoundRect(
        if (pressed) SolidColor(PRESSED_EDGE) else Brush.verticalGradient(TILE_EDGE, startY = topLeft.y, endY = topLeft.y + h),
        topLeft, Size(w, h), CornerRadius(corner),
    )
    val inset = maxOf(2f, base * 0.05f)
    drawRoundRect(
        if (pressed) SolidColor(PRESSED_BODY) else Brush.verticalGradient(TILE_BODY, startY = topLeft.y, endY = topLeft.y + h),
        Offset(topLeft.x + inset, topLeft.y + inset), Size(w - inset * 2, h - inset * 2.4f), CornerRadius(corner * 0.8f),
    )
    val ink = if (pressed) PRESSED_INK else Color.White
    val glow = if (pressed) null else Palette.tileGlow
    if (swipe == null) drawNoteLine(Offset(cx, cy), w * 0.3f, base, ink, glow)
    else drawArrow(Offset(cx, cy), base * 0.34f, swipe, ink, glow = glow)
}

/**
 * Tap tiles drawn once into pictures ([drawTile]), then placed with one image draw per note each
 * frame instead of a dozen shapes, gradients and strokes. Kept by size (height to the pixel), swipe
 * and glow colour; the least recently used go first.
 */
private class TileSprites {
    private data class Key(val w: Float, val h: Int, val base: Float, val swipe: Swipe?, val glow: Color, val pressed: Boolean)

    /** The sprites drawn last, most recently used last. */
    private val sprites = LinkedHashMap<Key, ImageBitmap>()

    /** Draws a tap tile as [drawTile] does, centred on ([cx], [cy]). */
    fun draw(scope: DrawScope, cx: Float, cy: Float, w: Float, h: Float, swipe: Swipe?, base: Float, pressed: Boolean = false, alpha: Float = 1f) {
        val key = Key(w, h.roundToInt(), base, swipe, Palette.tileGlow, pressed)
        val sprite = sprites.remove(key)?.also { sprites[key] = it } ?: render(scope, key).also {
            sprites[key] = it
            if (sprites.size > MAX_SPRITES) sprites.remove(sprites.keys.first())
        }
        // Whole pixels, so the tile stays as sharp as when it was drawn.
        val left = (cx - sprite.width / 2f).roundToInt().toFloat()
        val top = (cy - sprite.height / 2f).roundToInt().toFloat()
        scope.translate(left, top) { drawImage(sprite, alpha = alpha) }
    }

    private fun render(scope: DrawScope, key: Key): ImageBitmap {
        // Room around the tile for its shadow and glow.
        val pad = ceil(key.base * 0.25f).toInt()
        val width = ceil(key.w).toInt() + pad * 2
        val height = key.h + pad * 2
        val image = ImageBitmap(width, height)
        CanvasDrawScope().draw(scope, scope.layoutDirection, androidx.compose.ui.graphics.Canvas(image), Size(width.toFloat(), height.toFloat())) {
            drawTile(width / 2f, height / 2f, key.w, key.h.toFloat(), key.swipe, key.base, key.pressed)
        }
        return image
    }

    private companion object {
        /** Enough for every tap height and swipe on screen at once (each picture is at most a few hundred KB). */
        const val MAX_SPRITES = 32
    }
}

/**
 * The soft glow of a note's white line: a few wider, fading strokes of [path] in [colour], kept close
 * to the line as in the game. One path per note, so the glow does not pile up where strokes meet.
 */
private fun DrawScope.drawGlow(path: Path, thick: Float, base: Float, colour: Color) {
    for (i in 4 downTo 1) {
        drawPath(path, colour.copy(alpha = 0.17f), style = Stroke(thick + base * 0.04f * i, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The glowing white line across a tap tile, or at the head of a hold. */
private fun DrawScope.drawNoteLine(c: Offset, half: Float, base: Float, color: Color, glow: Color?) {
    val thick = base * 0.1f
    if (glow != null) drawGlow(Path().apply { moveTo(c.x - half, c.y); lineTo(c.x + half, c.y) }, thick, base, glow)
    drawLine(color, Offset(c.x - half, c.y), Offset(c.x + half, c.y), thick, StrokeCap.Round)
}

/**
 * A swipe arrow as the game draws it: a thick shaft ending in the corner of a right-angled head whose
 * arms are about half the arrow's length, with rounded ends and corners. [half] is half its length.
 */
private fun DrawScope.drawArrow(center: Offset, half: Float, swipe: Swipe, color: Color = Palette.swipe, widthScale: Float = 1f, glow: Color? = null) {
    val len = sqrt((swipe.dx * swipe.dx + swipe.dy * swipe.dy).toFloat())
    val ux = swipe.dx / len
    val uy = swipe.dy / len
    val stroke = half * 0.36f * widthScale
    // Round caps and joins reach half a stroke past the path: pull both ends in so the arrow stays centred.
    val reach = half - stroke / 2
    val tip = Offset(center.x + ux * reach, center.y + uy * reach)
    val tail = Offset(center.x - ux * reach, center.y - uy * reach)
    // Arrow head: two arms at ±135° from the direction.
    val arm = half * 0.95f
    val c = -0.7071f
    val s = 0.7071f
    val left = Offset(tip.x + (ux * c - uy * s) * arm, tip.y + (ux * s + uy * c) * arm)
    val right = Offset(tip.x + (ux * c + uy * s) * arm, tip.y + (-ux * s + uy * c) * arm)
    // One path with round ends and corners, so the glow (stroked from the same path) lines up with it.
    val arrow = Path().apply {
        moveTo(tail.x, tail.y); lineTo(tip.x, tip.y)
        moveTo(left.x, left.y); lineTo(tip.x, tip.y); lineTo(right.x, right.y)
    }
    if (glow != null) drawGlow(arrow, stroke, half * 2.6f, glow)
    drawPath(arrow, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/**
 * A song's waveform drawn once into pictures (time runs up, one row per waveform bucket, split in
 * chunks a phone can hold as textures), so the track only stretches parts of them each frame.
 */
private class WaveformImage private constructor(private val waveform: Waveform, images: Images) {
    private val chunks: List<ImageBitmap> = build(images)

    private fun build(images: Images): List<ImageBitmap> {
        val w = waveform
        val peaks = w.peaks
        val list = ArrayList<ImageBitmap>()
        var start = 0
        while (start < peaks.size) {
            val rows = minOf(CHUNK_ROWS, peaks.size - start)
            val argb = IntArray(WIDTH * CHUNK_ROWS)
            for (r in 0 until rows) {
                val half = (peaks[start + r].coerceIn(0f, 1f) * WIDTH / 2)
                // Later times higher up: row 0 of the chunk is its last bucket.
                val row = (CHUNK_ROWS - 1 - r) * WIDTH
                for (x in 0 until WIDTH) {
                    if (abs(x + 0.5f - WIDTH / 2f) <= half) argb[row + x] = -1
                }
            }
            list += images.bitmap(Pixels(WIDTH, CHUNK_ROWS, argb))
            start += CHUNK_ROWS
        }
        return list
    }

    /** Draws song time [from]..[to] between [yBottom] (at [from]) and [yTop] (at [to]). */
    fun draw(scope: DrawScope, from: Double, to: Double, yBottom: Float, yTop: Float, left: Float, width: Float, tint: ColorFilter, alpha: Float) {
        val w = waveform
        val bps = w.bucketsPerSecond
        val r0 = (from * bps).coerceAtLeast(0.0)
        val r1 = minOf(to * bps, w.peaks.size.toDouble())
        if (r1 <= r0) return
        fun y(r: Double) = (yBottom + (yTop - yBottom) * ((r / bps - from) / (to - from))).toFloat()
        var c = (r0 / CHUNK_ROWS).toInt()
        while (c < chunks.size && c * CHUNK_ROWS < r1) {
            val c0 = c * CHUNK_ROWS.toDouble()
            val a = maxOf(r0, c0); val b = minOf(r1, c0 + CHUNK_ROWS)
            if (b > a) {
                // Source rows (flipped in the chunk) and where they land.
                val srcTop = (CHUNK_ROWS - (b - c0)).toInt()
                val srcBottom = kotlin.math.ceil(CHUNK_ROWS - (a - c0)).toInt()
                val dstTop = y(c0 + CHUNK_ROWS - srcTop)
                val dstBottom = y(c0 + CHUNK_ROWS - srcBottom)
                val h = srcBottom - srcTop
                if (h > 0 && dstBottom - dstTop >= 0.5f) {
                    scope.drawImage(
                        chunks[c],
                        srcOffset = IntOffset(0, srcTop),
                        srcSize = IntSize(WIDTH, h),
                        dstOffset = IntOffset(left.toInt(), dstTop.toInt()),
                        dstSize = IntSize(width.toInt(), (dstBottom - dstTop).toInt().coerceAtLeast(1)),
                        alpha = alpha,
                        colorFilter = tint,
                        // Crisp bars, as when they were drawn one by one (smoothing blurred them).
                        filterQuality = FilterQuality.None,
                    )
                }
            }
            c++
        }
    }

    companion object {
        private const val WIDTH = 256
        private const val CHUNK_ROWS = 2048

        /** The song's pictures, kept while it is open, so coming back to the editor does not draw them again. */
        @Volatile
        private var last: WaveformImage? = null

        /** The pictures of [waveform] when they are made already, else null. */
        fun cached(waveform: Waveform?): WaveformImage? = last?.takeIf { waveform != null && it.waveform === waveform }

        /** Makes the pictures of [waveform] (slow: call off the main thread) and keeps them. */
        fun of(waveform: Waveform, images: Images): WaveformImage = cached(waveform) ?: WaveformImage(waveform, images).also { last = it }
    }
}

/** A tile's bevelled edge and dark body, top to bottom. */
private val TILE_EDGE = listOf(Color(0xFF8A96A0), Color(0xFF3C464E))
private val TILE_BODY = listOf(Color(0xFF232E31), Color(0xFF151C1E))
/** How long a hit tap takes to fade out after its time (within the 0.3 s drawn past the hit line). */
private const val HIT_TAP_FADE_SECONDS = 0.25
/** A pressed tile (tap, hold or rail): light edge, white body, black line. */
private val PRESSED_EDGE = Color(0xFFC9CED6)
private val PRESSED_BODY = Color.White
private val PRESSED_INK = Color.Black

/** A tap tile's width, as a fraction of the lane width. Holds and rails are as wide. */
private const val TILE_WIDTH = 0.74f

/** The glassy lanes, alternating, fading out towards the top (they span the full height drawn). */
private val LANE_BRUSHES = listOf(Palette.laneA, Palette.laneB).map { fill ->
    Brush.verticalGradient(0f to fill.copy(alpha = 0f), 0.35f to fill, 1f to fill)
}

/**
 * Something a tile end must keep clear of: a tap (one beat) or a stretch of a hold or rail that
 * passes close enough to the lane to touch it, belonging to [note]. Where a side of it is a note's
 * own end (a tap, a hold or rail's head or tail), [startReach] / [endReach] is the least that end
 * reaches past it, in tile heights ([END_REACH] or more): the room between is shared. Null: a
 * stretch's side where a rail just slants into or out of the lane, which does not give way.
 */
private class Obstacle(val start: Double, val end: Double, val startReach: Float?, val endReach: Float?, val note: Note)

/**
 * What a note's ends must make room for: for a tap, the obstacles on both sides; for a hold or rail,
 * those below its head ([head]) and above its tail ([tail]). See [tileEnds].
 */
private class EndRoom(val head: List<Obstacle>, val tail: List<Obstacle>)

/** The least a tile reaches past a note's end (half a tap's normal height), in tile heights. */
private const val END_REACH = 0.5f

/** The least a hold or rail's tail reaches past its end when it carries a swipe arrow, in tile heights. */
private const val SWIPE_TAIL_REACH = 0.8f

/** The least [note]'s tail reaches past its end, in tile heights. */
private fun leastTailReach(note: Note): Float = if (note !is Note.Tap && note.swipe != null) SWIPE_TAIL_REACH else END_REACH

/**
 * What each note's ends must make room for, from the whole chart (not only the notes on screen, so
 * a tile keeps its height as notes scroll in and out): [tileEnds], worked out again only when the
 * notes change (while recording or dragging a note, that can be every frame).
 */
private class TileRoom {
    private var chart: List<Note>? = null
    private var preview: List<Note> = emptyList()
    private var edited: List<Note>? = null
    private var hidden: Set<Note>? = null
    private var laneCount = 0
    private var room: Map<Note, EndRoom> = emptyMap()

    fun of(chart: List<Note>, preview: List<Note>, edited: List<Note>?, hidden: Set<Note>?, laneCount: Int): Map<Note, EndRoom> {
        if (chart !== this.chart || preview != this.preview || edited != this.edited || hidden != this.hidden || laneCount != this.laneCount) {
            this.chart = chart
            this.preview = preview
            this.edited = edited
            this.hidden = hidden
            this.laneCount = laneCount
            room = tileEnds((chart + preview + edited.orEmpty()).filter { hidden == null || it !in hidden }, laneCount)
        }
        return room
    }
}

/**
 * For each note's ends (a tap's tile; a hold or rail's head and tail), the nearest taps and the
 * nearest stretches of other holds and rails in that lane on the side the end reaches towards, and
 * any stretch it sits in.
 */
private fun tileEnds(notes: List<Note>, laneCount: Int): Map<Note, EndRoom> {
    // Two tiles touch when their centres are less than a tile's width apart, in lanes.
    val touch = TILE_WIDTH.toDouble()
    // Lanes are numbered from 1.
    val spans = Array(laneCount + 1) { ArrayList<Obstacle>() }
    val taps = Array(laneCount + 1) { ArrayList<Obstacle>() }
    for (n in notes) {
        val points = when (n) {
            is Note.Rail -> n.points
            is Note.Hold -> listOf(n.start, NotePoint(n.endBeat, n.lane))
            is Note.Tap -> {
                taps.getOrNull(n.lane)?.add(Obstacle(n.beat, n.beat, END_REACH, END_REACH, n))
                continue
            }
        }
        val last = points.size - 1
        for (i in 1..last) {
            val a = points[i - 1]; val b = points[i]
            val l0 = a.lane.toDouble(); val dl = b.lane - l0
            for (lane in 1..laneCount) {
                val (t0, t1) = if (dl == 0.0) {
                    if (abs(l0 - lane) < touch) 0.0 to 1.0 else 1.0 to 0.0
                } else {
                    val u = (lane - touch - l0) / dl; val v = (lane + touch - l0) / dl
                    minOf(u, v).coerceAtLeast(0.0) to maxOf(u, v).coerceAtMost(1.0)
                }
                if (t0 >= t1) continue
                // The note's own head or tail, where this stretch starts at the first point or ends at the last.
                val startReach = if (i == 1 && t0 == 0.0) END_REACH else null
                val endReach = if (i == last && t1 == 1.0) leastTailReach(n) else null
                spans[lane] += Obstacle(a.beat + (b.beat - a.beat) * t0, a.beat + (b.beat - a.beat) * t1, startReach, endReach, n)
            }
        }
    }
    // Sorted once per lane, so each end finds its neighbours by bisection (this runs every frame while
    // a hold is recorded or a note dragged).
    val byStart = spans.map { s -> s.sortedBy { it.start } }
    val byEnd = spans.map { s -> s.sortedBy { it.end } }
    val longest = spans.map { s -> s.maxOfOrNull { it.end - it.start } ?: 0.0 }
    val sortedTaps = taps.map { t -> t.sortedBy { it.start } }

    /** What an end of [self] at [beat] in [lane] must keep clear of, [below] it and/or [above] it. */
    fun around(self: Note, lane: Int, beat: Double, below: Boolean, above: Boolean): List<Obstacle> {
        if (lane !in 1..laneCount) return emptyList()
        val list = ArrayList<Obstacle>(4)
        val laneTaps = sortedTaps[lane]
        val starts = byStart[lane]
        val ends = byEnd[lane]
        if (below) {
            var j = firstIndex(laneTaps) { it.start > beat } - 1
            while (j >= 0 && laneTaps[j].note === self) j--
            laneTaps.getOrNull(j)?.let { list += it }
            j = firstIndex(ends) { it.end >= beat } - 1
            while (j >= 0 && ends[j].note === self) j--
            ends.getOrNull(j)?.let { list += it }
        }
        if (above) {
            var j = firstIndex(laneTaps) { it.start >= beat }
            while (j < laneTaps.size && laneTaps[j].note === self) j++
            laneTaps.getOrNull(j)?.let { list += it }
            j = firstIndex(starts) { it.start > beat }
            while (j < starts.size && starts[j].note === self) j++
            starts.getOrNull(j)?.let { list += it }
        }
        // Any stretch the end sits in.
        val after = firstIndex(starts) { it.start > beat }
        for (j in firstIndex(starts) { it.start >= beat - longest[lane] } until after) {
            val o = starts[j]
            if (o.end >= beat && o.note !== self) list += o
        }
        return list
    }

    val result = HashMap<Note, EndRoom>()
    for (n in notes) {
        result[n] = when (n) {
            is Note.Tap -> around(n, n.lane, n.beat, below = true, above = true).let { EndRoom(it, it) }
            is Note.Hold -> EndRoom(
                around(n, n.lane, n.startBeat, below = true, above = false),
                around(n, n.lane, n.endBeat, below = false, above = true),
            )
            is Note.Rail -> EndRoom(
                around(n, n.lane, n.startBeat, below = true, above = false),
                around(n, n.points.last().lane, n.endBeat, below = false, above = true),
            )
        }
    }
    return result
}

/** The first index of the sorted [list] where [atOrAfter] holds (it must be false, then true), or its size. */
private inline fun <T> firstIndex(list: List<T>, atOrAfter: (T) -> Boolean): Int {
    var lo = 0
    var hi = list.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (atOrAfter(list[mid])) hi = mid else lo = mid + 1
    }
    return lo
}

/** The shortest distance from [p] to the polyline [points]. */
private fun distanceToPolyline(p: Offset, points: List<Offset>): Float {
    var best = Float.MAX_VALUE
    for (i in 1 until points.size) {
        val a = points[i - 1]; val b = points[i]
        val ab = b - a
        val len2 = ab.x * ab.x + ab.y * ab.y
        val t = if (len2 == 0f) 0f else (((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / len2).coerceIn(0f, 1f)
        best = minOf(best, (p - (a + ab * t)).getDistance())
    }
    return best
}

/**
 * Continues a path running along a horizontal cut (in the x direction [travel]) past a tile corner
 * at ([cx], [cy]), where (sx, sy) point from the corner into the tile. When [rounded], it leaves out
 * the wedge outside a quarter circle of radius [r] in the corner: the same shape as a rounded
 * rectangle's corner, cut out of the area the path encloses.
 */
private fun Path.cornerAlongCut(cx: Float, cy: Float, sx: Float, sy: Float, r: Float, travel: Float, rounded: Boolean) {
    if (!rounded) return
    val centre = Offset(cx + sx * r, cy + sy * r)
    val oval = androidx.compose.ui.geometry.Rect(centre, r)
    // Where the quarter circle meets the cut, and where it meets the tile's side.
    val onCut = Offset(cx + sx * r, cy)
    val onSide = Offset(cx, cy + sy * r)
    fun angle(p: Offset) = degrees(kotlin.math.atan2((p.y - centre.y).toDouble(), (p.x - centre.x).toDouble())).toFloat()
    fun arc(from: Offset, to: Offset) {
        var sweep = angle(to) - angle(from)
        if (sweep > 180f) sweep -= 360f
        if (sweep < -180f) sweep += 360f
        arcTo(oval, angle(from), sweep, forceMoveTo = false)
    }
    if (sx == travel) {
        // The wedge lies ahead: down (or up) the tile's side, round the arc, back onto the cut.
        lineTo(cx, cy)
        lineTo(onSide.x, onSide.y)
        arc(onSide, onCut)
    } else {
        // The wedge lies behind the corner: round the arc onto the side, then out to the corner.
        lineTo(onCut.x, onCut.y)
        arc(onCut, onSide)
        lineTo(cx, cy)
    }
}

/** [points] without points closer than half a pixel to the one before. */
private fun distinct(points: List<Offset>): List<Offset> =
    points.fold(mutableListOf()) { out, p -> if (out.isEmpty() || (p - out.last()).getDistance() > 0.5f) out += p; out }

/**
 * A path through [points] whose corners are rounded with the radius that [radius] gives for each
 * point's index (shortened where the segments are short). Open paths keep their end points.
 */
private fun roundedPath(points: List<Offset>, closed: Boolean, radius: (Int) -> Float): Path {
    val n = points.size
    val path = Path()
    if (n < 2) return path
    fun corner(i: Int): Pair<Offset, Offset> {
        val p = points[i]; val a = points[(i - 1 + n) % n]; val c = points[(i + 1) % n]
        val inLen = (p - a).getDistance(); val outLen = (c - p).getDistance()
        val r = minOf(radius(i), inLen / 2, outLen / 2)
        return (p + (a - p) * (r / inLen)) to (p + (c - p) * (r / outLen))
    }
    if (closed) {
        val (start, _) = corner(0)
        path.moveTo(start.x, start.y)
        for (i in 0 until n) {
            val (from, to) = corner(i)
            path.lineTo(from.x, from.y)
            path.quadraticTo(points[i].x, points[i].y, to.x, to.y)
        }
        path.close()
    } else {
        path.moveTo(points[0].x, points[0].y)
        for (i in 1 until n - 1) {
            val (from, to) = corner(i)
            path.lineTo(from.x, from.y)
            path.quadraticTo(points[i].x, points[i].y, to.x, to.y)
        }
        path.lineTo(points.last().x, points.last().y)
    }
    return path
}

/** The accuracy colour of a hold or rail's press while it is held (Perfect+, Perfect or Great), else null. */
private fun heldAccuracy(session: PlaySession?, index: Int): Color? =
    (if (index >= 0) session?.heldJudgement(index) else null)?.let(::judgementColour)

/** The colour a hit or held note glows in. */
private fun judgementColour(j: Judgement): Color = when (j) {
    Judgement.PerfectPlus -> Palette.perfectPlusGlow
    Judgement.Perfect -> Palette.perfect
    Judgement.Great -> Palette.great
    Judgement.Miss -> Palette.miss
}

private fun DrawScope.drawRail(
    note: Note.Rail,
    laneX: (Double) -> Float,
    yOf: (Double) -> Float,
    tileW: Float,
    tileH: Float,
    // How far the tile reaches below the head and above the tail (as far as a tap's would).
    below: Float,
    above: Float,
    beatNow: Double,
    hitY: Float,
    // While playing: the colour of the held glow, non-null while the rail is held (the glow itself is drawn first).
    heldColour: Color? = null,
    // A hold (a rail that stays in its lane) starts with a line across instead of a dot.
    holdHead: Boolean = false,
    // True while playing (a rail only turns white when it is held); false: it turns white at the hit line.
    playing: Boolean = false,
) {
    // Once the rail reaches the hit line, start drawing from the current position on the line,
    // without its head (dot or line across).
    val started = beatNow > note.startBeat
    // As in the game: a long dark tile with a light bevelled edge along the rail, a white line
    // glowing in the note colour down its middle and a glowing dot at the head. Once pressed it
    // turns white, with a black line and dot.
    val head = if (started) Offset(laneX(note.laneAt(beatNow)), hitY) else Offset(laneX(note.lane.toDouble()), yOf(note.startBeat))
    val tail = Offset(laneX(note.points.last().lane.toDouble()), yOf(note.endBeat))
    val pressed = if (playing) heldColour != null else started
    // The rail's centre line: straight between its points, as in the game, with small rounded bends.
    val centre = distinct(
        buildList {
            add(head)
            for (p in note.points) {
                if (started && p.beat <= beatNow) continue
                if (p.beat == note.startBeat) continue
                add(Offset(laneX(p.lane.toDouble()), yOf(p.beat)))
            }
        },
    )
    // The tile, bottom to top: [below] the head (towards the hit line), along the rail, and [above]
    // the tail. It keeps the tile's width throughout.
    val inset = maxOf(2f, tileH * 0.05f)
    val bend = tileW * 0.22f
    val glow = Palette.tileGlow
    // The tile: the rail's centre line stroked as wide as a tile, so it keeps its width along slants,
    // with round outer bends and sharp inner ones. Its ends run straight up and down past the head and
    // tail and are cut flat there, at [below] under the head and [above] over the tail.
    val outline = distinct(listOf(Offset(head.x, head.y + below + tileW)) + centre + Offset(tail.x, tail.y - above - tileW))
    val outlinePath = Path().apply {
        moveTo(outline[0].x, outline[0].y)
        for (p in outline.drop(1)) lineTo(p.x, p.y)
    }
    val corner = tileH * 0.16f
    fun tilePart(width: Float, below: Float, above: Float, color: Color, dy: Float = 0f, radius: Float = corner) {
        // Cut flat at both ends, with rounded corners like a tap's: everything between the two cuts,
        // less a small wedge outside a quarter circle at each of the four end corners. The outline is
        // traced directly (no path operations: this runs for every rail, every frame).
        val top = tail.y - above + dy
        val bottom = head.y + below + dy
        val r = radius.coerceAtMost((bottom - top) / 4).coerceAtLeast(0f)
        /** Whether the corner at (cx, cy) is rounded; (sx, sy) point from it into the tile. */
        fun rounded(cx: Float, cy: Float, sx: Float, sy: Float): Boolean {
            // No corner where the rail carries on sideways past the cut (a slant leaving the end):
            // rounding there would notch it.
            if (r <= 0f) return false
            return distanceToPolyline(Offset(cx - sx * 2f, cy + sy * r - dy), outline) >= width / 2
        }
        val ends = Path()
        ends.moveTo(0f, top)
        // Along the top cut, left to right, then down and back along the bottom cut, right to left.
        ends.cornerAlongCut(tail.x - width / 2, top, 1f, 1f, r, travel = 1f, rounded(tail.x - width / 2, top, 1f, 1f))
        ends.cornerAlongCut(tail.x + width / 2, top, -1f, 1f, r, travel = 1f, rounded(tail.x + width / 2, top, -1f, 1f))
        ends.lineTo(size.width, top)
        ends.lineTo(size.width, bottom)
        ends.cornerAlongCut(head.x + width / 2, bottom, -1f, -1f, r, travel = -1f, rounded(head.x + width / 2, bottom, -1f, -1f))
        ends.cornerAlongCut(head.x - width / 2, bottom, 1f, -1f, r, travel = -1f, rounded(head.x - width / 2, bottom, 1f, -1f))
        ends.lineTo(0f, bottom)
        ends.close()
        clipPath(ends) {
            translate(top = dy) {
                drawPath(outlinePath, color, style = Stroke(width, cap = StrokeCap.Butt, join = StrokeJoin.Round))
            }
        }
    }
    tilePart(tileW, below, above, Color.Black.copy(alpha = 0.35f), dy = tileH * 0.05f)
    tilePart(tileW, below, above, if (pressed) PRESSED_EDGE else Color(0xFF6A7680))
    tilePart(tileW - inset * 2, below - inset * 1.4f, above - inset, if (pressed) PRESSED_BODY else Color(0xFF1B2426), radius = corner * 0.8f)
    // The line along the rail: as thick as a tap's line. Its head (a line across for a hold, a dot
    // for a rail) is part of the same path, so the glow does not pile up where they meet.
    val thick = tileH * 0.1f
    val ink = if (pressed) PRESSED_INK else Color.White
    val centrePath = roundedPath(centre, closed = false) { bend * 0.6f }
    val dot = tileH * 0.13f
    if (!pressed) {
        val glowPath = Path().apply {
            addPath(centrePath)
            if (started) {
                // No head once it is cut off at the hit line.
            } else if (holdHead) {
                moveTo(head.x - tileW * 0.3f, head.y); lineTo(head.x + tileW * 0.3f, head.y)
            } else {
                val r = maxOf(dot - thick / 2, 0.5f)
                addOval(androidx.compose.ui.geometry.Rect(head, r))
            }
        }
        drawGlow(glowPath, thick, tileH, glow)
    }
    drawPath(centrePath, ink, style = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
    if (!started) {
        if (holdHead) drawLine(ink, Offset(head.x - tileW * 0.3f, head.y), Offset(head.x + tileW * 0.3f, head.y), thick, StrokeCap.Round)
        else drawCircle(ink, dot, head)
    }
    note.swipe?.let {
        drawArrow(Offset(tail.x, tail.y - tileH * 0.4f), tileH * 0.34f, it, ink, glow = if (pressed) null else glow)
    }
}
