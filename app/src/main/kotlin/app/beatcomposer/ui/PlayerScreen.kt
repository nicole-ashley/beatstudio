package app.beatcomposer.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.dp
import app.beatcomposer.core.compose.BeatSnap
import app.beatcomposer.core.compose.EditTool
import app.beatcomposer.core.model.Note
import app.beatcomposer.core.model.NoteSize
import app.beatcomposer.core.model.Swipe
import kotlinx.coroutines.delay
import app.beatcomposer.core.play.Judgement
import app.beatcomposer.player.PlayMode
import app.beatcomposer.player.PlayerViewModel
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(vm: PlayerViewModel, onBack: () -> Unit) {
    val playfield = vm.playfield ?: return
    var showSettings by remember { mutableStateOf(false) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let(vm::saveChart)
    }
    val composeInput = remember(vm) {
        object : ComposeInput {
            override fun down(pointer: Long, laneX: Double, position: Double) = vm.recordDown(pointer, laneX)
            override fun move(pointer: Long, laneX: Double) = vm.recordMove(pointer, laneX)
            override fun swipe(pointer: Long, direction: Swipe) = vm.recordSwipe(pointer, direction)
            override fun up(pointer: Long) = vm.recordUp(pointer)
        }
    }
    val editInput = remember(vm) {
        object : EditInput {
            override fun down(laneX: Double, position: Double) = vm.editDown(laneX, position)
            override fun drag(laneX: Double, position: Double) = vm.editDrag(laneX, position)
            override fun flick(direction: Swipe) = vm.editFlick(direction)
            override fun up() = vm.editUp()
            override fun cancel() = vm.editCancel()
            override fun scroll(units: Double) = vm.scrollBy(units)
            override fun zoom(factor: Double) = vm.zoomBy(factor)
        }
    }
    val recording = vm.mode == PlayMode.Record
    val live = vm.isLiveRecording
    val editing = vm.isEditing
    LaunchedEffect(vm.message) {
        if (vm.message != null) {
            delay(2500)
            vm.message = null
        }
    }

    BackHandler { onBack() }
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { vm.onFrame() }
    }

    Column(Modifier.fillMaxSize().background(Palette.background)) {
        // Header
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text(vm.loaded?.title ?: vm.loaded?.sourceName ?: "", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    "Stage ${playfield.stageAt(vm.songSeconds) + 1} of ${playfield.chart.sections.size.coerceAtLeast(1)}  ·  ${formatTime(vm.songSeconds)} / ${formatTime(vm.lengthSeconds)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(onClick = { saveLauncher.launch(vm.saveName) }) { Text("Save") }
            TextButton(onClick = { showSettings = !showSettings }) { Text(if (showSettings) "Close" else "Settings") }
        }

        if (showSettings) SettingsPanel(vm)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            PlayfieldCanvas(
                playfield = playfield,
                session = vm.session,
                songSeconds = vm.songSeconds,
                frame = vm.frame,
                acceptInput = vm.mode == PlayMode.Play,
                now = vm::now,
                modifier = Modifier.fillMaxSize(),
                composeInput = if (live) composeInput else null,
                grid = if (live || editing) vm.snap else null,
                pressedLanes = if (live) vm.pressedLanes else emptySet(),
                reversed = live,
                previewNotes = if (live) vm.previewNotes() else emptyList(),
                editor = if (editing) vm.editor else null,
                editInput = if (editing) editInput else null,
            )
            vm.message?.let { msg ->
                Text(
                    msg,
                    Modifier.align(Alignment.TopCenter).padding(8.dp).background(Palette.surface).padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            // Recorded touches that are often late land one grid step late after snapping.
            // Drawn over the track so the lanes never move when it appears.
            val late = vm.measuredLatenessMs
            if (recording && late != null && kotlin.math.abs(late) >= 20) {
                Row(
                    Modifier.align(Alignment.TopCenter).padding(top = 44.dp, start = 8.dp, end = 8.dp)
                        .background(Palette.surface, RoundedCornerShape(8.dp)).padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Your taps are about ${kotlin.math.abs(late)} ms " + (if (late > 0) "late" else "early") + " on the beat",
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.great,
                    )
                    TextButton(onClick = vm::applyMeasuredLateness) { Text("Correct") }
                }
            }
            if (recording && vm.editVersion >= 0) {
                Text(
                    when {
                        live -> "Tap, hold, slide or swipe along the music"
                        vm.isPlaying -> "Playing from here: pause to go back"
                        else -> editHint(vm.editTool)
                    },
                    Modifier.align(Alignment.BottomCenter).padding(8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (vm.mode == PlayMode.Play) vm.session?.let { s ->
                if (vm.frame >= 0) {
                    val c = s.counts
                    Column(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalAlignment = Alignment.End) {
                        Text("Combo ${s.combo}", style = MaterialTheme.typography.titleMedium)
                        Text("${(s.accuracy * 100).roundToInt()}%  ·  max ${s.maxCombo}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "P+ ${c[Judgement.PerfectPlus]}  P ${c[Judgement.Perfect]}  G ${c[Judgement.Great]}  M ${c[Judgement.Miss]}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        // Transport
        Slider(
            value = vm.songSeconds.toFloat().coerceIn(0f, vm.lengthSeconds.toFloat().coerceAtLeast(1f)),
            onValueChange = { vm.seekTo(it.toDouble()) },
            valueRange = 0f..vm.lengthSeconds.toFloat().coerceAtLeast(1f),
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = vm::restart) { Icon(Icons.Filled.Replay, "Restart") }
            IconButton(onClick = vm::togglePlay) {
                Icon(if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (vm.isPlaying) "Pause" else "Play")
            }
            FilterChip(selected = vm.mode == PlayMode.Watch, onClick = { vm.mode = PlayMode.Watch }, label = { Text("Watch") })
            FilterChip(selected = vm.mode == PlayMode.Play, onClick = { vm.mode = PlayMode.Play; vm.restartJudging() }, label = { Text("Play") })
            FilterChip(selected = recording, onClick = { vm.mode = PlayMode.Record }, label = { Text("Record") })
        }
        if (recording) {
            val draft = vm.draft
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Reading editVersion refreshes this row after every edit.
                val canUndo = vm.editVersion >= 0 && draft?.canUndo == true
                IconButton(onClick = vm::undo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                IconButton(onClick = vm::redo, enabled = draft?.canRedo == true) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                Text(
                    "${playfield.chart.notes.size} notes" + if (draft?.isDirty == true) " · not saved" else "",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                Text("Snap ${vm.snap.label}", style = MaterialTheme.typography.bodySmall)
            }
            // Fixed height, so the track never moves when the controls change.
            Column(Modifier.fillMaxWidth().height(EDITOR_CONTROLS_HEIGHT)) {
                if (editing) EditorControls(vm)
            }
        }
    }
}

private fun editHint(tool: EditTool): String = when (tool) {
    EditTool.Select -> "Touch a note to select it, drag to move it. Two fingers scroll and zoom"
    EditTool.Tap -> "Touch to add a tap, flick to make it a swipe"
    EditTool.Hold -> "Press and drag up to draw a hold"
    EditTool.Rail -> "Touch each point of the rail, then Done"
    EditTool.Erase -> "Touch a note to delete it"
}

private val Swipe.arrow: String
    get() = when (this) {
        Swipe.Up -> "↑"
        Swipe.Down -> "↓"
        Swipe.Left -> "←"
        Swipe.Right -> "→"
        Swipe.UpLeft -> "↖"
        Swipe.UpRight -> "↗"
        Swipe.DownRight -> "↘"
        Swipe.DownLeft -> "↙"
    }

private val EDITOR_CONTROLS_HEIGHT = 136.dp

/** The manual editor's tools, the rail tool's buttons and the selected note's settings. */
@Composable
private fun EditorControls(vm: PlayerViewModel) {
    val editor = vm.editor ?: return
    // Reading editVersion refreshes these controls after every editor change.
    val version = vm.editVersion
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (tool in EditTool.entries) {
            FilterChip(selected = vm.editTool == tool, onClick = { vm.selectTool(tool) }, label = { Text(tool.name) })
        }
        TextButton(onClick = vm::previewFromHere) { Text("Play from here") }
    }
    val railPoints = if (version >= 0) editor.railPoints else emptyList()
    if (vm.editTool == EditTool.Rail && railPoints.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${railPoints.size} points", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = vm::cancelRail) { Text("Cancel") }
            TextButton(onClick = vm::finishRail, enabled = railPoints.size >= 2) { Text("Done") }
        }
    }
    val selected = editor.selected ?: return
    SelectionPanel(vm, selected, editor.selectedPoint)
}

@Composable
private fun SelectionPanel(vm: PlayerViewModel, note: Note, selectedPoint: Int?) {
    Column(Modifier.fillMaxWidth().background(Palette.surface).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(if (note is Note.Tap) "Swipe" else "End swipe", style = MaterialTheme.typography.labelMedium)
            FilterChip(selected = note.swipe == null, onClick = { vm.setSwipe(null) }, label = { Text("None") })
            for (s in Swipe.entries) {
                FilterChip(selected = note.swipe == s, onClick = { vm.setSwipe(s) }, label = { Text(s.arrow) })
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onClick = vm::deleteSelected) { Text("Delete note") }
            if (note is Note.Rail) {
                Text(
                    selectedPoint?.let { "Point ${it + 1} of ${note.points.size}" } ?: "Touch a point",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = vm::addPointAfterSelected, enabled = selectedPoint != null) { Text("Add point") }
                TextButton(onClick = vm::deleteSelectedPoint, enabled = selectedPoint != null && note.points.size > 2) { Text("Delete point") }
            }
            Text("Size", style = MaterialTheme.typography.labelMedium)
            FilterChip(selected = note.size == null, onClick = { vm.setSize(null) }, label = { Text("Normal") })
            FilterChip(selected = note.size == NoteSize.SameAsPrevious, onClick = { vm.setSize(NoteSize.SameAsPrevious) }, label = { Text("/1 as previous") })
            FilterChip(selected = note.size == NoteSize.SameAsNext, onClick = { vm.setSize(NoteSize.SameAsNext) }, label = { Text("/2 as next") })
        }
    }
}

@Composable
private fun SettingsPanel(vm: PlayerViewModel) {
    Column(
        Modifier.fillMaxWidth().heightIn(max = 380.dp).background(Palette.surface).verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Tempo: ${vm.bpmText} BPM. Tap tempo: tap on the beat while the music plays", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Counts on touch down: a normal button clicks on release, which is late and uneven.
            Box(
                Modifier
                    .size(width = 88.dp, height = 44.dp)
                    .background(Palette.accent, RoundedCornerShape(22.dp))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown()
                            vm.tempoTap()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Text("Tap", color = Palette.background, style = MaterialTheme.typography.labelLarge) }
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
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = vm::applyTempoEstimate, enabled = estimate != null) { Text("Apply") }
            TextButton(onClick = vm::resetTempoTaps, enabled = vm.tempoTapCount > 0) { Text("Reset") }
        }
        Text("Keep tapping until the drift is small (under 30 ms). Apply sets the BPM and the audio offset. Notes already recorded stay where they are in the song.", style = MaterialTheme.typography.bodySmall)
        Text("Music speed", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (r in listOf(0.5, 0.75, 1.0)) {
                FilterChip(selected = vm.rate == r, onClick = { vm.changeRate(r) }, label = { Text("${(r * 100).roundToInt()}%") })
            }
        }
        Text("Recording: snap to", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (s in BeatSnap.entries) {
                FilterChip(selected = vm.snap == s, onClick = { vm.changeSnap(s) }, label = { Text(s.label) })
            }
        }
        Text("Tap delay: ${vm.tapLatencyMs} ms (raise it if recorded notes land late)", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.changeTapLatency(vm.tapLatencyMs - 10) }) { Text("−10") }
            Slider(
                value = vm.tapLatencyMs.toFloat(),
                onValueChange = { vm.changeTapLatency(it.roundToInt()) },
                valueRange = -200f..300f,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { vm.changeTapLatency(vm.tapLatencyMs + 10) }) { Text("+10") }
        }
        Text("Sounds", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = vm.metronome, onClick = { vm.metronome = !vm.metronome }, label = { Text("Metronome") })
            FilterChip(selected = vm.hitSounds, onClick = { vm.hitSounds = !vm.hitSounds }, label = { Text("Hit sounds") })
        }
        Text("Audio offset: ${vm.audioOffsetMs} ms (positive if the notes come too early)", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.changeAudioOffset(vm.audioOffsetMs - 10) }) { Text("−10") }
            Slider(
                value = vm.audioOffsetMs.toFloat(),
                onValueChange = { vm.changeAudioOffset(it.roundToInt()) },
                valueRange = -500f..500f,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { vm.changeAudioOffset(vm.audioOffsetMs + 10) }) { Text("+10") }
        }
        Text("Scroll time: ${"%.1f".format(vm.scrollScale)} s at speed 1.0", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = vm.scrollScale.toFloat(),
            onValueChange = { vm.changeScrollScale(it.toDouble()) },
            valueRange = 1f..5f,
            modifier = Modifier.width(320.dp),
        )
    }
}

private fun formatTime(seconds: Double): String {
    val s = seconds.coerceAtLeast(0.0).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}
