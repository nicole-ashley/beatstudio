package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.core.compose.ChartStats
import kiwi.ashley.nicole.beatstudio.core.compose.NoteCounts
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TimingLevel
import kiwi.ashley.nicole.beatstudio.core.play.TimingFinding
import kiwi.ashley.nicole.beatstudio.core.play.TimingNote
import kotlin.math.roundToInt
import kiwi.ashley.nicole.beatstudio.core.play.TimingReport

/**
 * The colour of a density: blue when it is comfortable for the difficulty, orange from three
 * quarters of [limit], red above it (where the "too dense" check fires).
 */
internal fun densityColor(notesPerSecond: Double, limit: Double): Color = when {
    notesPerSecond > limit -> Palette.miss
    notesPerSecond > limit * 0.75 -> Palette.great
    else -> Palette.accentAlt
}

/** The top of the density scale: a bit above the limit, or the chart's peak if it is higher. */
private fun densityScale(stats: ChartStats, limit: Double): Double = maxOf(limit * 1.25, stats.peakNotesPerSecond, 1.0)

/**
 * The chart's density drawn over the scrub bar: a line that rises where there are more notes per
 * second, coloured by [densityColor], and a short tick at each stage end. [lengthSeconds] is the
 * slider's full range, so it lines up with the waveform.
 */
@Composable
internal fun DensityBackdrop(stats: ChartStats, lengthSeconds: Double, limit: Double, modifier: Modifier = Modifier) {
    if (stats.counts.total == 0 || lengthSeconds <= 0.0) return
    Canvas(modifier.padding(horizontal = 10.dp)) { // the slider's track starts half a thumb in
        val step = 3.dp.toPx()
        val points = (size.width / step).toInt().coerceAtLeast(1)
        val curve = stats.densityCurve(0.0, lengthSeconds, points)
        val scale = densityScale(stats, limit)
        // The line sits in the lower part of the bar, under the thumb's centre.
        val bottom = size.height * 0.92f
        val top = size.height * 0.15f
        fun y(v: Double) = (bottom - (v / scale).coerceIn(0.0, 1.0) * (bottom - top)).toFloat()
        val stroke = 1.5.dp.toPx()
        for (i in 1 until curve.size) {
            if (curve[i - 1] == 0.0 && curve[i] == 0.0) continue
            drawLine(
                densityColor(maxOf(curve[i - 1], curve[i]), limit).copy(alpha = 0.85f),
                Offset((i - 0.5f) * step, y(curve[i - 1])),
                Offset((i + 0.5f) * step, y(curve[i])),
                strokeWidth = stroke,
            )
        }
        // Stage ends.
        for (stage in stats.stages.dropLast(1)) {
            val x = (stage.endSeconds / lengthSeconds * size.width).toFloat()
            if (x in 0f..size.width) {
                drawLine(Palette.rail.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, size.height * 0.25f), strokeWidth = 1.dp.toPx())
            }
        }
    }
}

/** How far off taps were, as the notes' fault: taps late on a note mean it comes too early. */
internal fun timingOffsetText(offset: Double): String =
    "${kotlin.math.abs(offset * 1000).roundToInt()} ms " + if (offset > 0) "early" else "late"

/** What the taps say about the passage or note at the hit line. */
internal fun timingHere(f: TimingFinding): String {
    val taps = if (f.taps == 1) "1 tap" else "${f.taps} taps"
    return when {
        f is TimingNote -> "This note: ${timingOffsetText(f.offset)} ($taps)"
        f.level == TimingLevel.Ok -> "This passage: timing OK ($taps)"
        else -> "This passage: notes ${timingOffsetText(f.offset)} ($taps)"
    }
}

/** The colour of a tap timing level: red for the worst passages, orange for those that need attention. */
internal fun timingColour(level: TimingLevel): Color = when (level) {
    TimingLevel.Worst -> Palette.miss
    TimingLevel.Attention -> Palette.great
    TimingLevel.Ok -> Palette.perfect
}

/**
 * The tap timing of each passage (see [TimingReport]) over the scrub bar: a coloured band under
 * the stretch of song it covers, and a tick at each single note that stands out. [lengthSeconds] is the slider's full range, as for [DensityBackdrop].
 */
@Composable
internal fun TimingBackdrop(report: TimingReport, timing: SongTiming, lengthSeconds: Double, modifier: Modifier = Modifier) {
    if (lengthSeconds <= 0.0) return
    Canvas(modifier.padding(horizontal = 10.dp)) { // the slider's track starts half a thumb in
        val height = 4.dp.toPx()
        val top = size.height * 0.92f - height
        for (p in report.passages) {
            val x0 = (timing.secondsAt(p.startBeat) / lengthSeconds * size.width).toFloat().coerceIn(0f, size.width)
            val x1 = (timing.secondsAt(p.endBeat) / lengthSeconds * size.width).toFloat().coerceIn(0f, size.width)
            val alpha = if (p.level == TimingLevel.Ok) 0.45f else 0.95f
            drawRect(timingColour(p.level).copy(alpha = alpha), Offset(x0, top), Size(maxOf(x1 - x0, 2.dp.toPx()), height))
        }
        // Single notes that stand out: a tick rising from the band.
        val tick = 2.dp.toPx()
        for (n in report.notes) {
            val x = (timing.secondsAt(n.beat) / lengthSeconds * size.width).toFloat().coerceIn(0f, size.width)
            drawRect(timingColour(n.level), Offset(x - tick / 2, top - height * 2), Size(tick, height * 3))
        }
    }
}

/** A larger density graph for the statistics: the limit as a dashed line, stage ends as lines. */
@Composable
private fun DensityGraph(stats: ChartStats, limit: Double, modifier: Modifier = Modifier) {
    val from = stats.stages.firstOrNull()?.startSeconds ?: 0.0
    val to = maxOf(stats.stages.lastOrNull()?.endSeconds ?: 0.0, stats.lastNoteSeconds ?: 0.0)
    if (to <= from) return
    Canvas(modifier) {
        val step = 2.dp.toPx()
        val points = (size.width / step).toInt().coerceAtLeast(1)
        val curve = stats.densityCurve(from, to, points)
        val scale = densityScale(stats, limit)
        fun y(v: Double) = (size.height - (v / scale).coerceIn(0.0, 1.0) * size.height).toFloat()
        for ((i, v) in curve.withIndex()) {
            if (v <= 0.0) continue
            drawLine(
                densityColor(v, limit).copy(alpha = 0.8f),
                Offset((i + 0.5f) * step, size.height),
                Offset((i + 0.5f) * step, y(v)),
                strokeWidth = step * 0.8f,
            )
        }
        drawLine(
            Palette.miss,
            Offset(0f, y(limit)),
            Offset(size.width, y(limit)),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
        )
        for (stage in stats.stages.dropLast(1)) {
            val x = ((stage.endSeconds - from) / (to - from) * size.width).toFloat()
            drawLine(Palette.rail.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
        }
    }
}

/** Notes per stage, note kinds and density, with the limits of [difficulty]. */
@Composable
internal fun ChartStatsDialog(stats: ChartStats, difficulty: Difficulty, limit: Double, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chart statistics") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val c = stats.counts
                Text("${plural(c.total, "note")}: ${kinds(c)}", style = MaterialTheme.typography.bodyMedium)
                if (stats.chords > 0) {
                    Text("${plural(stats.chords, "double note")} (two notes at once)", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "Average %.1f notes per second".format(stats.notesPerSecond),
                    style = MaterialTheme.typography.bodyMedium,
                )
                stats.peakSeconds?.let { at ->
                    Text(
                        "Busiest %.0f s: %.1f notes per second, from %s".format(stats.windowSeconds, stats.peakNotesPerSecond, formatMinutes(at)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = densityColor(stats.peakNotesPerSecond, limit),
                    )
                }
                Text(
                    "${difficulty.name} charts usually stay under %.1f notes per second (dashed line).".format(limit),
                    style = MaterialTheme.typography.bodySmall,
                )
                DensityGraph(stats, limit, Modifier.fillMaxWidth().height(72.dp).padding(vertical = 4.dp))

                StageRow("Stage", "Time", "Notes", "Avg/s", "Peak/s", header = true)
                for (s in stats.stages) {
                    StageRow(
                        "${s.index + 1}",
                        "${formatMinutes(s.startSeconds)}–${formatMinutes(s.endSeconds)}",
                        "${s.counts.total}",
                        "%.1f".format(s.notesPerSecond),
                        "%.1f".format(s.peakNotesPerSecond),
                        peakColor = if (s.counts.total > 0) densityColor(s.peakNotesPerSecond, limit) else null,
                    )
                }
                if (stats.afterLastStage.total > 0) {
                    Text(
                        "${plural(stats.afterLastStage.total, "note")} after the last stage end " + (if (stats.afterLastStage.total == 1) "is" else "are") + " never played.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.miss,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun StageRow(
    stage: String,
    time: String,
    notes: String,
    average: String,
    peak: String,
    header: Boolean = false,
    peakColor: Color? = null,
) {
    val style = if (header) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stage, Modifier.weight(0.7f), style = style)
        Text(time, Modifier.weight(1.8f), style = style)
        Text(notes, Modifier.weight(0.9f), style = style, textAlign = TextAlign.End)
        Text(average, Modifier.weight(0.9f), style = style, textAlign = TextAlign.End)
        Text(peak, Modifier.weight(0.9f), style = style, textAlign = TextAlign.End, color = peakColor ?: Color.Unspecified)
    }
}

private fun kinds(c: NoteCounts): String = listOfNotNull(
    c.taps.takeIf { it > 0 }?.let { plural(it, "tap") },
    c.swipes.takeIf { it > 0 }?.let { plural(it, "swipe") },
    c.holds.takeIf { it > 0 }?.let { plural(it, "hold") },
    c.rails.takeIf { it > 0 }?.let { plural(it, "rail") },
).joinToString(", ").ifEmpty { "none yet" }

private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

private fun formatMinutes(seconds: Double): String {
    val s = seconds.coerceAtLeast(0.0).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}
