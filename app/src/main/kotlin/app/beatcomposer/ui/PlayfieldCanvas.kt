package app.beatcomposer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import app.beatcomposer.core.model.Effects
import app.beatcomposer.core.model.Note
import app.beatcomposer.core.model.Swipe
import app.beatcomposer.core.play.Judgement
import app.beatcomposer.core.play.PlaySession
import app.beatcomposer.core.play.Playfield
import app.beatcomposer.core.play.classifySwipe
import kotlin.math.sqrt

/** Fraction of the height where the hit line sits. */
private const val HIT_LINE = 0.82f

/**
 * Draws the play field and, in play mode, turns touches into session input.
 * [frame] only exists to make the canvas redraw every frame.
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
) {
    val textMeasurer = rememberTextMeasurer()
    val anchors = remember(session) { HashMap<PointerId, Offset>() }

    val input = if (acceptInput && session != null) {
        Modifier.pointerInput(session, playfield) {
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
                                classifySwipe(d.x, d.y, swipeDistance)?.let { dir ->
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
    } else Modifier

    Canvas(modifier.then(input)) {
        if (frame < 0) return@Canvas // read the frame counter so every frame redraws
        val laneCount = playfield.laneCount
        val laneW = size.width / laneCount
        val hitY = size.height * HIT_LINE
        fun laneX(lane: Double) = ((lane - 0.5) * laneW).toFloat()
        fun yOf(beat: Double) = (hitY - playfield.positionOfBeat(beat, songSeconds) * hitY).toFloat()

        // Lanes
        for (i in 0 until laneCount) {
            drawRect(if (i % 2 == 0) Palette.laneA else Palette.laneB, Offset(i * laneW, 0f), Size(laneW, size.height))
            if (i > 0) drawLine(Palette.laneLine, Offset(i * laneW, 0f), Offset(i * laneW, size.height), 2f)
        }

        // Lane flashes for notes just reached (watch mode) or just hit (play mode).
        val recentWindow = 0.15
        for (note in playfield.visibleNotes(songSeconds, behindSeconds = recentWindow)) {
            val start = playfield.timing.secondsAt(note.startBeat)
            if (songSeconds - start in 0.0..recentWindow) {
                val alpha = (1 - (songSeconds - start) / recentWindow).toFloat() * 0.35f
                drawRect(Palette.accent.copy(alpha = alpha), Offset((note.lane - 1) * laneW, 0f), Size(laneW, size.height))
            }
        }

        // Perfect band and hit line
        val beatNow = playfield.timing.beatAt(songSeconds)
        val bandH = size.height * 0.06f * playfield.perfectSizes.at(beatNow).toFloat()
        drawRect(Palette.perfectBand, Offset(0f, hitY - bandH / 2), Size(size.width, bandH))
        drawLine(Palette.hitLine.copy(alpha = 0.8f), Offset(0f, hitY), Offset(size.width, hitY), 3f)

        // Notes, far ones first so near ones draw on top.
        val tileW = laneW * 0.88f
        val tileH = tileW * 1.08f
        val visible = playfield.visibleNotes(songSeconds)
        for (note in visible.asReversed()) {
            val index = session?.noteIndex(note) ?: -1
            val done = session != null && index >= 0 && session.isDone(index)
            if (acceptInput && done) continue
            if (!acceptInput && songSeconds > playfield.timing.secondsAt(note.endBeat) + 0.05) continue
            val held = session != null && index >= 0 && session.isHeld(index)
            when (note) {
                is Note.Tap -> drawTile(laneX(note.lane.toDouble()), yOf(note.beat), tileW, tileH, note.swipe)
                is Note.Hold -> {
                    val x = laneX(note.lane.toDouble())
                    val yStart = if (held || (!acceptInput && beatNow >= note.startBeat)) hitY else yOf(note.startBeat)
                    val yEnd = yOf(note.endBeat)
                    drawRoundRect(
                        Palette.hold.copy(alpha = if (held) 0.95f else 0.75f),
                        Offset(x - tileW * 0.2f, yEnd), Size(tileW * 0.4f, (yStart - yEnd).coerceAtLeast(0f)),
                        CornerRadius(tileW * 0.08f),
                    )
                    drawGlowLine(Offset(x, yEnd), Offset(x, yStart), tileW * 0.025f)
                    drawTile(x, yStart, tileW, tileH, null)
                    note.swipe?.let { drawArrow(Offset(x, yEnd), tileH * 0.55f, it) }
                }
                is Note.Rail -> drawRail(note, ::laneX, ::yOf, laneW, tileW, tileH, beatNow, hitY)
            }
        }

        // Effect names (the game shows visual effects; we only label them).
        playfield.chart.effects.lastOrNull { e -> val s = playfield.timing.secondsAt(e.beat); songSeconds - s in 0.0..0.8 }?.let { e ->
            val label = e.effectIds.joinToString(" + ") { Effects.name(it) ?: "#$it" }
            drawText(textMeasurer, label, Offset(16f, 16f), TextStyle(color = Color.Black.copy(alpha = 0.7f), fontSize = 12.sp))
        }

        // Last judgement
        session?.events?.lastOrNull()?.takeIf { songSeconds - it.songSeconds in 0.0..0.6 }?.let { ev ->
            val (text, color) = when (ev.judgement) {
                Judgement.PerfectPlus -> "PERFECT+" to Palette.perfectPlus
                Judgement.Perfect -> "PERFECT" to Palette.perfect
                Judgement.Great -> "GREAT" to Palette.great
                Judgement.Miss -> "MISS" to Palette.miss
            }
            val style = TextStyle(color = color, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            val layout = textMeasurer.measure(text, style)
            drawText(layout, topLeft = Offset((size.width - layout.size.width) / 2, size.height * 0.35f))
        }
    }
}

/**
 * A note tile like the game's: a glossy black block with a lighter bevelled edge underneath
 * for depth, and a glowing bar (tap) or arrow (swipe) on top. [cy] is the hit point: the
 * middle of the top face.
 */
private fun DrawScope.drawTile(cx: Float, cy: Float, w: Float, h: Float, swipe: Swipe?) {
    val depth = h * 0.09f
    val faceH = h - depth
    val radius = CornerRadius(w * 0.12f)
    val left = cx - w / 2
    val faceTop = cy - faceH / 2
    // Side (visible below the face), then the face on top of it.
    drawRoundRect(
        Brush.verticalGradient(listOf(Palette.tileSide, Palette.tileSideDark), startY = cy, endY = faceTop + h),
        Offset(left, faceTop + depth), Size(w, faceH), radius,
    )
    drawRoundRect(
        Brush.verticalGradient(listOf(Palette.tileTop, Palette.tile, Palette.tile), startY = faceTop, endY = faceTop + faceH),
        Offset(left, faceTop), Size(w, faceH), radius,
    )
    // Rim highlight around the face.
    drawRoundRect(Color.White.copy(alpha = 0.18f), Offset(left, faceTop), Size(w, faceH), radius, style = Stroke(width = w * 0.015f))
    if (swipe == null) {
        drawGlowLine(Offset(cx - w * 0.3f, cy), Offset(cx + w * 0.3f, cy), faceH * 0.05f)
    } else {
        drawArrow(Offset(cx, cy), faceH * 0.3f, swipe)
    }
}

/** A white line with a soft blue halo, like the glowing marks on the game's tiles. */
private fun DrawScope.drawGlowLine(from: Offset, to: Offset, width: Float) {
    drawLine(Palette.glowHalo.copy(alpha = 0.25f), from, to, width * 4.5f, StrokeCap.Round)
    drawLine(Palette.glowHalo, from, to, width * 2.4f, StrokeCap.Round)
    drawLine(Palette.glow, from, to, width, StrokeCap.Round)
}

private fun DrawScope.drawArrow(center: Offset, half: Float, swipe: Swipe) {
    val len = sqrt((swipe.dx * swipe.dx + swipe.dy * swipe.dy).toFloat())
    val ux = swipe.dx / len
    val uy = swipe.dy / len
    val tip = Offset(center.x + ux * half, center.y + uy * half)
    val tail = Offset(center.x - ux * half, center.y - uy * half)
    val stroke = half * 0.24f
    // Arrow head: two lines at ±135° from the direction.
    val head = half * 0.7f
    val c = -0.7071f
    val s = 0.7071f
    val left = Offset(tip.x + (ux * c - uy * s) * head, tip.y + (ux * s + uy * c) * head)
    val right = Offset(tip.x + (ux * c + uy * s) * head, tip.y + (-ux * s + uy * c) * head)
    drawGlowLine(tail, tip, stroke)
    drawGlowLine(tip, left, stroke)
    drawGlowLine(tip, right, stroke)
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
) {
    val path = Path()
    // Once the rail reaches the hit line, start drawing from the current position on the line.
    val started = beatNow > note.startBeat
    if (started) path.moveTo(laneX(note.laneAt(beatNow)), hitY) else path.moveTo(laneX(note.points[0].lane.toDouble()), yOf(note.points[0].beat))
    for (p in note.points) {
        if (started && p.beat <= beatNow) continue
        path.lineTo(laneX(p.lane.toDouble()), yOf(p.beat))
    }
    drawPath(path, Palette.railCore.copy(alpha = 0.25f), style = Stroke(width = laneW * 0.46f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, Palette.rail, style = Stroke(width = laneW * 0.42f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, Palette.railCore, style = Stroke(width = laneW * 0.06f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    val head = if (started) Offset(laneX(note.laneAt(beatNow)), hitY) else Offset(laneX(note.lane.toDouble()), yOf(note.startBeat))
    drawCircle(Palette.railCore, radius = laneW * 0.07f, center = head)
    note.swipe?.let { drawArrow(Offset(laneX(note.points.last().lane.toDouble()), yOf(note.endBeat)), tileH * 0.55f, it) }
    if (!started) drawTile(head.x, head.y, tileW * 0.6f, tileH * 0.6f, null)
}
