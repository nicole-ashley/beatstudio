package kiwi.ashley.nicole.beatstudio.ui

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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.core.audio.Waveform
import kiwi.ashley.nicole.beatstudio.core.play.Cues
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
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
                Text(vm.loaded?.title ?: vm.loaded?.sourceName ?: "", style = MaterialTheme.typography.bodySmall, maxLines = 1)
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
            if (vm.outputDevice.bluetooth && !vm.audioDelaySet) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Audio delay not calibrated for ${vm.outputDevice.name}.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCalibrate) { Text("Calibrate") }
                }
            }
            if (vm.needsTempo) {
                Text(
                    "This chart has no tempo yet (${vm.bpmText} BPM is only a placeholder). Find it here: the tempo " +
                        "places the beat grid on the music, so notes snap to the beat.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.great,
                )
            }

            // 1. Detection from the music (the main way), done by itself for a chart without tempo.
            LaunchedEffect(vm.waveform) { vm.autoDetectTempo() }
            if (hasMusic) {
                StepTitle("1. Find the tempo in the music")
                Text(
                    "The app listens to the whole song for its steady beat and sets the BPM and the offset. It works best " +
                        "on songs with a clear, steady beat. Check the result with the beat view and the metronome.",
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
            if (hasMusic) {
                Text(
                    "Press the button on every beat of the music (it starts playing on the first tap). Tap where the beat " +
                        "is steady, for 20 taps or more." + if (timing.hasChanges) " The result goes to the tempo playing now." else "",
                    style = MaterialTheme.typography.bodySmall,
                )
                // Like the result, above the button so the tapping finger does not cover it.
                Text(
                    "From the 4th tap, the BPM and (for the first tempo) the offset follow your taps live: watch the grid " +
                        "lines settle on the music. Keep tapping until the drift is small (under 30 ms). A pause of more " +
                        "than 2 seconds starts a new series; Undo taps puts the tempo back as it was before tapping.",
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
                    "There is no music, so there is nothing to tap along to: type the BPM you want below. " +
                        "The metronome plays it.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            // 2. Check and fine-tune
            StepTitle(if (hasMusic) "3. Check and fine-tune" else "2. Check and fine-tune")
            Text(
                "Play and watch the beat view: the lines should sit on the loud hits. If they drift away over time, " +
                    "change the BPM a little. If they are always a bit early or late, change the offset. The beat view " +
                    "is exact; the metronome can be off because of the phone (see Music delay below).",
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
                    "Finds the loud hits in the waveform and moves the offset so the grid lines sit on them " +
                        "(by less than half a beat). Set the BPM first. Tapping already does this when the hits are close to your taps.",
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
                "The offset is where beat 0 is in the music. If the clicks come before the music's beats, raise it; " +
                    "if they come after, lower it.",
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
                "The metronome's loud click and the thick grid lines mark the first beat of each bar. If the loud " +
                    "click is not on the song's strong beat (the \"1\" of \"1, 2, 3, 4\"), move it by one beat " +
                    "with ◀ ▶. It changes neither the tempo nor the notes.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (hasMusic) {
                Text("Music delay: ${vm.musicDelayMs} ms", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { vm.changeMusicDelay(vm.musicDelayMs - 10) }) { Text("−10") }
                    Slider(
                        value = vm.musicDelayMs.toFloat(),
                        onValueChange = { vm.changeMusicDelay(it.roundToInt()) },
                        valueRange = -200f..500f,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { vm.changeMusicDelay(vm.musicDelayMs + 10) }) { Text("+10") }
                }
                Text(
                    "The phone takes a moment to play the music (longer with Bluetooth). Play and watch the white line " +
                        "in the beat view: raise this delay if the loud hits pass it before you hear them, lower it if " +
                        "after. It is kept for next time and does not change the chart.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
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
                "Clicks are timed to come out of the speaker on the beat, so this is normally 0. If on your phone " +
                    "they still sound after the lines pass the white line, raise it; if before, lower it. Kept for next time.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { pickInfo.launch(arrayOf("application/json", "*/*")) }) { Text("Read the BPM from an info.json") }

            // 3. Tempo changes
            StepTitle(if (hasMusic) "4. Tempo changes" else "3. Tempo changes")
            Text(
                "If the song speeds up or slows down, pause on the first beat of the new tempo and add a change there. " +
                    "Then tap or type its BPM while it plays. A change sits on a whole beat; ◀ ▶ move it by one beat.",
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
                    "Beatstar uses one BPM per song: the export keeps every note at its time in the song.",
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
                    "On their beats: for a chart made for this song (the notes follow the grid). At their time: for notes " +
                        "recorded before the tempo was right (they stay where they are in the music).",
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

/** A big tap button (tap tempo, audio delay calibration). Counts on touch down: a normal button clicks on release, which is late and uneven. */
@Composable
internal fun TapButton(taps: Int, onTap: () -> Unit) {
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

private fun formatBpm(v: Double): String {
    val rounded = Math.round(v * 1000) / 1000.0
    return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
}

internal fun formatClock(seconds: Double): String {
    val tenths = Math.round(seconds.coerceAtLeast(0.0) * 10)
    return "%d:%02d.%d".format(tenths / 600, tenths / 10 % 60, tenths % 10)
}
