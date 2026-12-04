package kiwi.ashley.nicole.beatstudio.ui

import kiwi.ashley.nicole.beatstudio.core.plainNumber
import androidx.compose.ui.graphics.graphicsLayer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.core.audio.Waveform
import kiwi.ashley.nicole.beatstudio.core.play.Cues
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.player.TempoSource
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The guided tempo page: listen, tap the tempo, check it against the music with the metronome
 * and the beat view, fine-tune it, and manage tempo changes. Opens after loading when the tempo
 * or the offset is missing, and from the editor's settings. The player is already started.
 */
@Composable
fun TempoScreen(
    vm: PlayerViewModel,
    /** Opened from the editor's settings (Done goes back there) rather than from the load flow. */
    fromSettings: Boolean,
    onDone: () -> Unit,
    onBack: () -> Unit,
    onCalibrate: () -> Unit,
) {
    val playfield = vm.playfield ?: return
    val timing = playfield.timing
    val pickInfo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::openInfo) }

    BackHandler { onBack() }
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { vm.onFrame() }
    }
    LaunchedEffect(vm.message) {
        if (vm.message != null) {
            delay(2500)
            vm.message = null
        }
    }
    val hasMusic = vm.audioUri != null
    val segmentIndex = vm.tempoSegmentIndex
    val segment = timing.segments[segmentIndex.coerceIn(timing.segments.indices)]

    Column(Modifier.fillMaxSize().background(Palette.backdrop)) {
        // Header
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Tempo", style = MaterialTheme.typography.titleMedium)
                Text(vm.song.title ?: vm.loaded?.sourceName ?: "", style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            TextButton(onClick = onDone) { Text(if (fromSettings) "Done" else "Continue") }
        }

        // Always visible: the music and where we are in it.
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WaveformLoading(vm, Modifier.padding(start = 4.dp))
            Box(Modifier.fillMaxWidth().height(56.dp)) {
                val range = vm.lengthSeconds.toFloat().coerceAtLeast(1f)
                val changeSeconds = (1 until timing.segments.size).map { timing.segmentStartSeconds(it) }
                vm.waveform?.let { WaveformBackdrop(it, range.toDouble(), Modifier.matchParentSize().graphicsLayer(), markers = changeSeconds) }
                Slider(
                    value = vm.songSeconds.toFloat().coerceIn(0f, range),
                    onValueChange = { vm.scrubTo(it.toDouble()) },
                    onValueChangeFinished = vm::endScrub,
                    valueRange = 0f..range,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            BeatView(vm.waveform, timing, vm.songSeconds, vm.barStartBeat, Modifier.fillMaxWidth().height(88.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = vm::restart) { Icon(Icons.Filled.Replay, "Restart") }
                IconButton(onClick = vm::togglePlay) {
                    Icon(if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (vm.isPlaying) "Pause" else "Play")
                }
                Text(beatLabel(timing, vm.songSeconds, vm.barStartBeat), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                FilterChip(selected = vm.metronomeOn, onClick = vm::toggleMetronome, label = { Text("Metronome") })
            }
            vm.message?.let { Text(it, color = Palette.accent, style = MaterialTheme.typography.bodyMedium) }
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (vm.needsTempo && vm.tempoSource != TempoSource.Typed) {
                Text(
                    when (vm.tempoSource) {
                        TempoSource.Placeholder ->
                            "No tempo yet (${vm.bpmText} BPM is a placeholder)."
                        TempoSource.Detected ->
                            "${vm.bpmText} BPM detected: may not be correct."
                        TempoSource.Tapped ->
                            "${vm.bpmText} BPM from taps: may not be correct."
                        TempoSource.Typed -> ""
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.great,
                )
            }

            // 1. Detection from the music (the main way), done by itself for a chart without tempo.
            LaunchedEffect(vm.waveform) { vm.autoDetectTempo() }
            if (hasMusic) {
                StepTitle("1. Find the tempo in the music")
                Text(
                    "Sets the BPM, offset and tempo changes. Needs a clear beat.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(
                    onClick = vm::detectTempo,
                    enabled = vm.waveform != null && !vm.detectingTempo,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when {
                            vm.detectingTempo -> "Listening..."
                            vm.waveform == null -> "Waiting for the waveform..."
                            else -> "Find the tempo"
                        },
                    )
                }
                vm.detectedTempo?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }

            // 2. Tap tempo
            StepTitle(if (hasMusic) "2. Or tap the tempo" else "1. Tempo")
            // Taps follow what is heard, so an uncalibrated wireless delay puts them late.
            if (vm.outputDevice.bluetooth && !vm.audioDelaySet) {
                Text(
                    buildAnnotatedString {
                        append("You're connected to a wireless audio device: make sure you've ")
                        withLink(LinkAnnotation.Clickable("calibrate", TextLinkStyles(SpanStyle(color = Palette.accent, textDecoration = TextDecoration.Underline))) { onCalibrate() }) {
                            append("calibrated the audio delay")
                        }
                        append(".")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (hasMusic) {
                Text(
                    "Tap the button on every beat of the music. The music starts on your first tap. Tap where the beat is " +
                        "steady, at least 20 times, until the drift shown is under 30 ms. To start again, stop tapping for " +
                        "2 seconds." + if (timing.hasChanges) " Tap during the tempo you want to set." else "",
                    style = MaterialTheme.typography.bodySmall,
                )
                // The result sits above the button, so the tapping finger does not cover it.
                val estimate = vm.tempoEstimate
                Text(
                    when {
                        // Drift over 3 minutes tells whether the BPM is precise enough for a whole song.
                        estimate != null -> "%.2f ± %.2f BPM, drift %d ms over 3 min (%d taps)".format(
                            estimate.bpm, estimate.bpmError, Math.round(estimate.driftSeconds(180.0) * 1000), estimate.tapCount,
                        )
                        vm.tempoTapCount > 0 -> "${vm.tempoTapCount} taps, keep going"
                        else -> "At least 4 taps"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                TapButton(vm.tempoTapCount, onTap = vm::tempoTap)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::undoTempoTaps, enabled = vm.tempoTapCount > 0) { Text("Undo taps") }
                }
            } else {
                Text(
                    "No music: type the BPM below.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            // 2. Check and fine-tune
            StepTitle(if (hasMusic) "3. Check and fine-tune" else "2. Check and fine-tune")
            Text(
                "The lines should sit on the loud hits. Drifting: change the BPM. Always early or late: change the offset.",
                style = MaterialTheme.typography.bodySmall,
            )
            BpmEditor(
                label = if (segmentIndex == 0) "Tempo from the start" else "Tempo ${segmentIndex + 1} (from ${formatClock(timing.segmentStartSeconds(segmentIndex))})",
                bpm = segment.bpm,
                onChange = { vm.setSegmentBpm(segmentIndex, it) },
            )
            if (vm.waveform != null) {
                OutlinedButton(onClick = vm::alignGridToMusic, modifier = Modifier.fillMaxWidth()) {
                    Text("Put the grid on the music's hits")
                }
                Text(
                    "Moves the offset by less than half a beat. Set the BPM first.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("Audio offset: ${vm.audioOffsetMs} ms", style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.changeAudioOffset(vm.audioOffsetMs - 10) }) { Text("−10") }
                Slider(
                    value = vm.audioOffsetMs.toFloat().coerceIn(-1000f, 1000f),
                    onValueChange = { vm.changeAudioOffset(it.roundToInt()) },
                    valueRange = -1000f..1000f,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.changeAudioOffset(vm.audioOffsetMs + 10) }) { Text("+10") }
            }
            Text(
                "Clicks early: raise. Clicks late: lower.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("First beat of the bar: beat ${vm.barStartBeat + 1}", style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.shiftBarStart(-1) }) { Text("◀") }
                Text(
                    (1..4).joinToString("  ") { b -> if (b - 1 == vm.barStartBeat) "[1]" else "·" },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                TextButton(onClick = { vm.shiftBarStart(1) }) { Text("▶") }
            }
            Text(
                "The loud click and thick lines. Does not change the tempo or notes.",
                style = MaterialTheme.typography.bodySmall,
            )
            AudioDelaySetting(vm, onCalibrate)
            Text("Metronome timing: ${vm.clickLeadMs} ms early", style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.changeClickLead(vm.clickLeadMs - 10) }) { Text("−10") }
                Slider(
                    value = vm.clickLeadMs.toFloat(),
                    onValueChange = { vm.changeClickLead(it.roundToInt()) },
                    valueRange = -150f..150f,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.changeClickLead(vm.clickLeadMs + 10) }) { Text("+10") }
            }
            Text(
                "Normally 0. Clicks after the line: raise. Before: lower.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { pickInfo.launch(arrayOf("application/json", "*/*")) }) { Text("Read the BPM from an info.json") }

            // 3. Tempo changes
            StepTitle(if (hasMusic) "4. Tempo changes" else "3. Tempo changes")
            Text(
                "Pause on the first beat of the new tempo, add a change, then set its BPM.",
                style = MaterialTheme.typography.bodySmall,
            )
            for (i in timing.segments.indices) {
                TempoRow(
                    vm = vm,
                    index = i,
                    bpm = timing.segments[i].bpm,
                    startSeconds = timing.segmentStartSeconds(i),
                    current = i == segmentIndex,
                )
            }
            OutlinedButton(onClick = vm::addTempoChange, modifier = Modifier.fillMaxWidth()) {
                Text("Add a tempo change at ${formatClock(vm.songSeconds)}")
            }
            if (timing.hasChanges) {
                Text(
                    "Beatstar uses one BPM: the export keeps notes at their time.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (playfield.chart.notes.isNotEmpty()) {
                StepTitle("Notes when the tempo changes")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !vm.notesKeepTime, onClick = { vm.notesKeepTime = false }, label = { Text("Stay on their beats") })
                    FilterChip(selected = vm.notesKeepTime, onClick = { vm.notesKeepTime = true }, label = { Text("Stay at their time") })
                }
                Text(
                    "Beats: chart made for this song. Time: notes recorded before the tempo was right.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun StepTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

/** A big tap tempo button. Counts on touch down: a normal button clicks on release, which is late and uneven. */
@Composable
private fun TapButton(taps: Int, onTap: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(72.dp)
            .background(Palette.accent, RoundedCornerShape(36.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    onTap()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(if (taps == 0) "Tap on the beat" else "Tap ($taps)", color = Palette.background, style = MaterialTheme.typography.titleMedium)
    }
}

/** The BPM of one tempo: fine buttons, and a field to type it (applied as you type, after a short pause). */
@Composable
private fun BpmEditor(label: String, bpm: Double, onChange: (Double) -> Unit) {
    var typed by remember { mutableStateOf(formatBpm(bpm)) }
    fun parsed() = typed.replace(',', '.').toDoubleOrNull()?.takeIf { it in 20.0..400.0 }
    // A change from elsewhere (buttons, tap tempo, another tempo) shows in the field.
    LaunchedEffect(bpm) { if (parsed() != bpm) typed = formatBpm(bpm) }
    // Applied live, but only once typing pauses, so "12" on the way to "128" is never used.
    LaunchedEffect(typed) {
        val value = parsed() ?: return@LaunchedEffect
        if (value == bpm) return@LaunchedEffect
        delay(700)
        onChange(value)
    }
    Text("$label: ${formatBpm(bpm)} BPM", style = MaterialTheme.typography.labelLarge)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        TextButton(onClick = { onChange(bpm - 1) }) { Text("−1") }
        TextButton(onClick = { onChange(bpm - 0.1) }) { Text("−0.1") }
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.width(96.dp),
        )
        TextButton(onClick = { onChange(bpm + 0.1) }) { Text("+0.1") }
        TextButton(onClick = { onChange(bpm + 1) }) { Text("+1") }
    }
}

/** One tempo in the list. Tap it to go there; changes can move and be deleted. */
@Composable
private fun TempoRow(vm: PlayerViewModel, index: Int, bpm: Double, startSeconds: Double, current: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (current) Palette.accent.copy(alpha = 0.18f) else Palette.surface, RoundedCornerShape(10.dp))
            .clickable { vm.seekTo(maxOf(0.0, startSeconds)) }
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (if (index == 0) "From the start" else "From ${formatClock(startSeconds)}") + ": ${formatBpm(bpm)} BPM",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(vertical = 12.dp),
        )
        if (index > 0) {
            TextButton(onClick = { vm.moveTempoChange(index, -1) }) { Text("◀") }
            TextButton(onClick = { vm.moveTempoChange(index, 1) }) { Text("▶") }
            TextButton(onClick = { vm.removeTempoChange(index) }) { Text("✕", color = Palette.miss) }
        }
    }
}

/**
 * A close-up of the music around now (1.5 s each side) with the beat grid over it: the lines
 * should sit on the loud hits. Bar lines are brighter, tempo changes orange, now is white.
 */
@Composable
private fun BeatView(waveform: Waveform?, timing: SongTiming, now: Double, barStart: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.background(Palette.surface, RoundedCornerShape(8.dp))) {
        val half = 1.5
        val from = now - half
        val span = 2 * half
        fun x(seconds: Double) = ((seconds - from) / span * size.width).toFloat()
        val mid = size.height / 2
        if (waveform != null) {
            val step = 2.dp.toPx()
            var px = 0f
            while (px < size.width) {
                val a = from + px / size.width * span
                val b = from + (px + step) / size.width * span
                val h = waveform.peakBetween(a, b) * size.height * 0.45f
                if (h > 0.5f) drawLine(Palette.accent.copy(alpha = 0.45f), Offset(px, mid - h), Offset(px, mid + h), strokeWidth = step * 0.7f)
                px += step
            }
        }
        val first = ceil(timing.beatAt(from)).toLong()
        val last = floor(timing.beatAt(from + span)).toLong()
        for (beat in first..last) {
            val bar = Cues.isBarStart(beat, barStart = barStart)
            val px = x(timing.secondsAt(beat.toDouble()))
            drawLine(
                if (bar) Color.White.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.35f),
                Offset(px, 0f),
                Offset(px, size.height),
                strokeWidth = if (bar) 2.dp.toPx() else 1.dp.toPx(),
            )
        }
        for (i in 1 until timing.segments.size) {
            val px = x(timing.segmentStartSeconds(i))
            if (px in 0f..size.width) drawLine(Palette.swipe, Offset(px, 0f), Offset(px, size.height), strokeWidth = 3.dp.toPx())
        }
        drawLine(Palette.hitLine, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 2.dp.toPx())
    }
}

/** "Bar 12, beat 3 · 120 BPM" at the current position. */
private fun beatLabel(timing: SongTiming, seconds: Double, barStart: Int): String {
    val beat = floor(timing.beatAt(seconds)).toLong()
    val bpm = formatBpm(timing.bpmAt(beat.toDouble()))
    if (beat < 0) return "Before beat 1 · $bpm BPM"
    val (bar, beatInBar) = Cues.barAndBeat(beat, barStart = barStart)
    return "Bar $bar, beat $beatInBar · $bpm BPM"
}

private fun formatBpm(v: Double): String = plainNumber(v, maxDecimals = 3)

internal fun formatClock(seconds: Double): String {
    val tenths = Math.round(seconds.coerceAtLeast(0.0) * 10)
    return "%d:%02d.%d".format(tenths / 600, tenths / 10 % 60, tenths % 10)
}
