package kiwi.ashley.nicole.beatstudio.ui

import kotlinx.coroutines.IO
import kiwi.ashley.nicole.beatstudio.core.grouped
import kiwi.ashley.nicole.beatstudio.core.fixed
import kiwi.ashley.nicole.beatstudio.platform.launch
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.Image
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.Canvas
import androidx.compose.material3.Slider
import androidx.compose.ui.geometry.Offset
import kiwi.ashley.nicole.beatstudio.core.audio.Spread
import kiwi.ashley.nicole.beatstudio.core.audio.Waveform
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.core.compose.BeatSnap
import kiwi.ashley.nicole.beatstudio.core.compose.CheckLimits
import kiwi.ashley.nicole.beatstudio.core.compose.EditTool
import kiwi.ashley.nicole.beatstudio.core.compose.Marker
import kiwi.ashley.nicole.beatstudio.core.compose.MAX_STAGES
import kiwi.ashley.nicole.beatstudio.core.compose.MarkerKind
import kiwi.ashley.nicole.beatstudio.core.compose.StageRefusal
import kiwi.ashley.nicole.beatstudio.core.compose.effectsOf
import kiwi.ashley.nicole.beatstudio.core.compose.multiplierOf
import kiwi.ashley.nicole.beatstudio.core.compose.stageNumberOf
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Effects
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperIssue
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kotlinx.coroutines.delay
import kiwi.ashley.nicole.beatstudio.core.play.Judgement
import kiwi.ashley.nicole.beatstudio.core.play.TimingFinding
import kiwi.ashley.nicole.beatstudio.core.play.TimingLevel
import kiwi.ashley.nicole.beatstudio.core.play.TimingReport
import kiwi.ashley.nicole.beatstudio.player.PlayMode
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.player.SyncReading
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(vm: PlayerViewModel, onBack: () -> Unit, onExport: () -> Unit, onOpenProject: () -> Unit, onOpenSettings: () -> Unit) {
    val playfield = vm.playfield ?: return
    // Export > Chart: a Moonscraper .chart file of the chart and its tempo, for other tools.
    val saveChart = LocalPlatform.current.pickers.rememberCreateFile("application/octet-stream") { uri ->
        uri?.let { vm.saveChart(it) }
    }
    var showExportMenu by remember { mutableStateOf(false) }
    // Notes a .chart would not keep; while set, a warning shows before the file is picked.
    var chartWarning by remember { mutableStateOf<List<Pair<Double, MoonscraperIssue>>?>(null) }
    chartWarning?.let { issues ->
        MoonscraperWarningDialog(
            issues,
            onExport = {
                chartWarning = null
                saveChart.launch(vm.saveName)
            },
            onDismiss = { chartWarning = null },
        )
    }
    var showStats by remember { mutableStateOf(false) }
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
            override fun press(laneX: Double, position: Double) = vm.editPress(laneX, position)
            override fun drag(laneX: Double, position: Double) = vm.editDrag(laneX, position)
            override fun release() = vm.editRelease()
            override fun tap(laneX: Double, position: Double) = vm.editTap(laneX, position)
            override fun longPress(laneX: Double, position: Double) = vm.editLongPress(laneX, position)
            override fun cancel() = vm.editCancel()
            override fun scroll(units: Double) = vm.scrollBy(units)
            override fun zoom(factor: Double) = vm.zoomBy(factor)
        }
    }
    // Test and Record, paused: one finger scrolls the track, nothing else, the same way as in Edit.
    val scrollInput = remember(vm) {
        object : EditInput {
            override fun press(laneX: Double, position: Double) = false
            override fun drag(laneX: Double, position: Double) {}
            override fun release() {}
            override fun tap(laneX: Double, position: Double) {}
            override fun longPress(laneX: Double, position: Double) {}
            override fun cancel() {}
            override fun scroll(units: Double) = vm.scrollBy(units)
            override fun zoom(factor: Double) {}
        }
    }
    val recording = vm.mode == PlayMode.Record
    val editMode = vm.mode == PlayMode.Edit
    val live = vm.isLiveRecording
    val editing = vm.isEditing
    LaunchedEffect(vm.message) {
        if (vm.message != null) {
            delay(2500)
            vm.message = null
        }
    }

    BackHandler { onBack() }
    LocalPlatform.current.screen.KeepOn()
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { vm.onFrame() }
    }

    var topInset by remember { mutableStateOf(0f) }
    var bottomInset by remember { mutableStateOf(0f) }

    // The track fills the screen; the header and the controls float over it on see-through panels.
    Box(
        Modifier.fillMaxSize().background(Palette.background).pointerInput(vm) {
            // Every touch keeps the track redrawing for a moment (see PlayerViewModel.keepDrawing).
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    vm.keepDrawing()
                }
            }
        },
    ) {
        // Per-frame reads (song time, frame counter) stay inside these Scoped blocks, so each frame
        // redraws only them and not the whole page. The play field reads them only while it draws.
        Scoped { PlayfieldCanvas(
            playfield = playfield,
            // Judgements (and Miss) only in play mode.
            session = if (vm.mode == PlayMode.Test) vm.session else null,
            songTime = { vm.songSeconds },
            frame = { vm.frame },
            acceptInput = vm.mode == PlayMode.Test && vm.isPlaying,
            now = vm::tapNow,
            // Its own layer: redrawing the track every frame must not redraw the rest of the page.
            modifier = Modifier.fillMaxSize().graphicsLayer(),
            composeInput = if (live) composeInput else null,
            // In Edit the grid, stage lines and passed notes stay while playing, so nothing jumps.
            grid = if (recording || editMode) vm.snap else null,
            barStart = vm.barStartBeat,
            pressedLanes = { if (live) vm.pressedLanes else emptySet() },
            showPassed = recording || editMode,
            showMarkers = editMode,
            allowDiagonals = vm.deluxe,
            waveform = if (editMode) vm.waveform else null,
            previewNotes = { if (live) vm.previewNotes() else emptyList() },
            editor = if (editing) vm.editor else null,
            issues = if (editMode && vm.editVersion >= 0) vm.issues else emptyList(),
            editInput = when {
                editing -> editInput
                !vm.isPlaying -> scrollInput
                else -> null
            },
            topInset = topInset,
            bottomInset = bottomInset,
            // Test and Record: the hit line sits low, just above the controls, as in the game.
            hitLine = if (editMode) HIT_LINE else PLAY_HIT_LINE,
            // Where the taps in Test show notes off the music: there, and in Edit to fix them.
            timing = if (recording) emptyList() else vm.timingReport?.passages.orEmpty(),
            timingNotes = if (recording) emptyList() else vm.timingReport?.notes.orEmpty(),
        ) }
        Column(Modifier.fillMaxSize()) {
            // Header (and settings when open). Only the header row's height counts for the track,
            // so opening the settings does not move the hit line.
            Column(Modifier.fillMaxWidth().background(PANEL).blockTouches()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp).onSizeChanged { topInset = it.height.toFloat() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, "Back") }
                    Column(Modifier.weight(1f)) {
                        Text(vm.song.title ?: vm.loaded?.sourceName ?: "", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Scoped {
                            Text(
                                "Stage ${playfield.stageAt(vm.songSeconds) + 1} of ${playfield.chart.sections.size.coerceAtLeast(1)}  ·  ${minutesText(vm.songSeconds)} / ${minutesText(vm.lengthSeconds)}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Box {
                        TextButton(onClick = { showExportMenu = true }) { Text("Export") }
                        DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Beatstar (mod song folder)") },
                                onClick = {
                                    showExportMenu = false
                                    onExport()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Moonscraper .chart") },
                                onClick = {
                                    showExportMenu = false
                                    val issues = vm.moonscraperIssues()
                                    if (issues.isEmpty()) {
                                        saveChart.launch(vm.saveName)
                                    } else {
                                        chartWarning = issues
                                    }
                                },
                            )
                        }
                    }
                    TextButton(onClick = onOpenProject) { Text("Project") }
                    IconButton(onClick = onOpenSettings) { Icon(AppIcons.Settings, "Editor settings") }
                }
                // Under the measured row, so an error showing up does not move the hit line.
                vm.projectError?.let {
                    Text(it, Modifier.padding(horizontal = 16.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = Palette.miss, maxLines = 2)
                }
            }

            // The open part of the track: touches go through to it.
            Box(Modifier.weight(1f).fillMaxWidth()) {
                vm.message?.let { msg ->
                    Text(
                        msg,
                        Modifier.align(Alignment.TopCenter).padding(8.dp).background(Palette.surface).padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                // Recorded touches that are often late land one grid step late after snapping.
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
                Scoped { if (vm.frame >= 0) vm.syncReading()?.let { SyncDiagnostics(it, Modifier.align(Alignment.TopStart)) } }
                if (vm.mode == PlayMode.Test) vm.session?.let { s -> Scoped {
                    if (vm.frame >= 0) {
                        Column(
                            Modifier.align(Alignment.TopEnd).padding(8.dp).background(PANEL, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.End,
                        ) {
                            s.score?.let { g ->
                                Text(grouped(g.shown), style = MaterialTheme.typography.titleLarge)
                                Text("x${g.multiplier}  ·  streak ${g.streak}", style = MaterialTheme.typography.bodyMedium, color = Palette.accent)
                            }
                            Text("Combo ${s.combo}  ·  max ${s.maxCombo}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } }
            }

            // Hint, the mode's controls, then the scrub bar and transport at the bottom. Edit has the
            // most controls. Test and Record share one shorter height, so the hit line sits lower,
            // closer to where it is in the game, and does not move between them. Nothing moves
            // within a mode or between edit tools, and the transport row never moves because the
            // panel only grows or shrinks above it.
            val modeAreaHeight = if (editMode) MODE_AREA_HEIGHT else INFO_ROW_HEIGHT
            Column(
                Modifier.fillMaxWidth().background(PANEL).blockTouches().onSizeChanged { bottomInset = it.height.toFloat() },
            ) {
                // Always two lines tall, whatever the hint says; the loading spinner takes its place.
                val loading = vm.waveformLoading || vm.audioConverting
                // The selected note's problem, if it has one, replaces the tool's hint.
                val selectedIssue = vm.editor?.selected?.takeIf { editing && vm.editVersion >= 0 }?.let { vm.issuesOf(it).firstOrNull()?.message }
                // Tap timing (once there are enough taps). Paused in Test: what the taps say about the
                // passage or note at the hit line, the counts, and a jump to the next one to check.
                // Paused in Edit: a passage or note to check at the hit line says how far off it is.
                val timingReport = vm.timingReport?.takeIf { !recording && !loading }
                val testTiming = timingReport?.takeIf { vm.mode == PlayMode.Test && !vm.isPlaying }
                val editTiming = timingReport?.takeIf { editing && selectedIssue == null }
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    if (testTiming != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        val textModifier = Modifier.weight(1f)
                        Scoped {
                            Text(
                                timingSummary(testTiming, testTiming.at(playfield.timing.beatAt(vm.songSeconds))),
                                textModifier,
                                style = MaterialTheme.typography.bodySmall,
                                minLines = 2,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // No taller than the two lines of text, so the panel (and the hit line) does not move.
                        if (testTiming.flagged.isNotEmpty()) {
                            TextButton(
                                onClick = vm::nextTimingPassage,
                                modifier = Modifier.height(32.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) { Text("Next") }
                        }
                    } else Scoped {
                        val here = editTiming?.at(playfield.timing.beatAt(vm.songSeconds))?.takeIf { it.level != TimingLevel.Ok }
                        Text(
                            when {
                                loading -> ""
                                live -> "Tap, hold, slide or swipe along the music"
                                recording && vm.isPlaying -> "Listening: press the red button to record"
                                recording -> "Press the red button to record, or play to listen"
                                vm.mode == PlayMode.Test && vm.isPlaying -> "Tap, hold and swipe the notes as they reach the line"
                                vm.mode == PlayMode.Test -> "Play to start. Drag the track to scroll"
                                vm.isPlaying -> "Listening. Back returns to where you pressed play"
                                here != null -> timingHere(here) + "\n" + editHint(vm.editTool)
                                else -> selectedIssue ?: editHint(vm.editTool)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (selectedIssue != null) Palette.miss else Color.Unspecified,
                            minLines = 2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    WaveformLoading(vm, Modifier.align(Alignment.CenterStart))
                }
                // The mode's own controls, at a fixed height for each mode.
                Column(Modifier.fillMaxWidth().height(modeAreaHeight)) {
                    if (recording || editMode) {
                        val draft = vm.draft
                        Row(
                            Modifier.fillMaxWidth().height(INFO_ROW_HEIGHT).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            // Reading editVersion refreshes this row after every edit.
                            val canUndo = vm.editVersion >= 0 && draft?.canUndo == true
                            IconButton(onClick = vm::undo, enabled = canUndo) { Icon(AppIcons.Undo, "Undo") }
                            IconButton(onClick = vm::redo, enabled = draft?.canRedo == true) { Icon(AppIcons.Redo, "Redo") }
                            Text(
                                "${playfield.chart.notes.size} notes · stats" + when {
                                    vm.projectError != null -> " · not saved"
                                    vm.projectUri != null -> if (vm.projectSaving) " · saving..." else " · saved"
                                    draft?.isDirty == true -> " · not saved"
                                    else -> ""
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (vm.projectError != null) Palette.miss else Color.Unspecified,
                                maxLines = 1,
                                // Tap the note count for the chart's statistics.
                                modifier = Modifier.weight(1f).clickable(enabled = vm.stats != null) { showStats = true }.padding(vertical = 8.dp),
                            )
                            if (editMode && vm.issues.isNotEmpty()) {
                                // Jumps to the next problem and says what it is.
                                val n = vm.issues.size
                                TextButton(onClick = vm::nextIssue) {
                                    Text("⚠ $n issue" + if (n == 1) "" else "s", color = Palette.miss, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                            }
                            Text("Snap ${vm.snap.label}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        val stats = vm.stats
                        if (showStats && stats != null) {
                            ChartStatsDialog(
                                stats,
                                vm.songDifficulty,
                                CheckLimits.of(vm.songDifficulty).maxNotesPerSecond,
                                onDismiss = { showStats = false },
                            )
                        }
                        if (editMode) {
                            // While playing, the controls stay as they are, dimmed and untouchable, so the panel does not change.
                            Column(
                                Modifier.fillMaxWidth().height(EDITOR_CONTROLS_HEIGHT).padding(horizontal = 6.dp, vertical = 2.dp)
                                    .alpha(if (editing) 1f else 0.4f)
                                    .then(if (editing) Modifier else Modifier.blockTouches()),
                            ) {
                                EditorControls(vm)
                            }
                        }
                    } else {
                        TestResults(vm)
                    }
                }
                Box(Modifier.padding(horizontal = 12.dp)) {
                    val range = vm.lengthSeconds.toFloat().coerceAtLeast(1f)
                    vm.waveform?.let { WaveformBackdrop(it, range.toDouble(), Modifier.matchParentSize().graphicsLayer()) }
                    // In Test with enough taps, the tap timing of each passage; otherwise the chart's
                    // density over the waveform, coloured against the difficulty's limit.
                    val timingReport = vm.timingReport?.takeIf { vm.mode == PlayMode.Test }
                    if (timingReport != null) {
                        TimingBackdrop(timingReport, playfield.timing, range.toDouble(), Modifier.matchParentSize().graphicsLayer())
                    } else vm.stats?.takeIf { vm.editVersion >= 0 }?.let {
                        DensityBackdrop(it, range.toDouble(), CheckLimits.of(vm.songDifficulty).maxNotesPerSecond, Modifier.matchParentSize().graphicsLayer())
                    }
                    Scoped {
                        Slider(
                            value = vm.songSeconds.toFloat().coerceIn(0f, range),
                            onValueChange = { vm.scrubTo(it.toDouble()) },
                            onValueChangeFinished = vm::endScrub,
                            valueRange = 0f..range,
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().height(TRANSPORT_ROW_HEIGHT).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Back to where play was pressed, then (pressed again) to the start of the song.
                    IconButton(onClick = vm::back) {
                        if (vm.backGoesToListenStart) Icon(AppIcons.SkipPrevious, "Back to where you pressed play")
                        else Icon(AppIcons.Replay, "Back to the start")
                    }
                    IconButton(onClick = vm::togglePlay) {
                        Icon(if (vm.isPlaying) AppIcons.Pause else AppIcons.PlayArrow, if (vm.isPlaying) "Pause" else "Play")
                    }
                    FilterChip(selected = editMode, onClick = { vm.selectMode(PlayMode.Edit) }, label = { Text("Edit") })
                    FilterChip(selected = vm.mode == PlayMode.Test, onClick = { vm.selectMode(PlayMode.Test) }, label = { Text("Test") })
                    FilterChip(selected = recording, onClick = { vm.selectMode(PlayMode.Record) }, label = { Text("Record") })
                    if (recording) {
                        // Play only listens in record mode; this button records.
                        IconButton(
                            onClick = vm::toggleRecording,
                            modifier = if (live) Modifier.background(RECORD_RED.copy(alpha = 0.25f), RoundedCornerShape(50)) else Modifier,
                        ) {
                            Icon(AppIcons.FiberManualRecord, if (live) "Stop recording" else "Record", tint = RECORD_RED)
                        }
                    }
                }
            }
        }
    }
}

/** Test mode's share of the controls area: how many notes got each judgement. */
@Composable
private fun TestResults(vm: PlayerViewModel) {
    val s = vm.session ?: return
    if (vm.frame < 0) return // reading frame refreshes the counts as the song plays
    val c = s.counts
    // One row as tall as Record's info row, so Test and Record panels match.
    Row(Modifier.fillMaxWidth().height(INFO_ROW_HEIGHT).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        for ((label, j) in listOf("P+" to Judgement.PerfectPlus, "Perfect" to Judgement.Perfect, "Early/Late" to Judgement.Great, "Miss" to Judgement.Miss)) {
            Box(
                Modifier.weight(1f).height(38.dp).padding(2.dp).background(Palette.surface, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$label ${c[j]}",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (j == Judgement.Miss) Palette.miss else Color.Unspecified,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Two lines: what the taps say about [here] (the passage or note at the hit line), or else how many
 * passages are at each level; then the single notes, and the player's offset over the whole song.
 */
private fun timingSummary(r: TimingReport, here: TimingFinding?): String {
    val ms = kotlin.math.abs(r.overall * 1000).roundToInt()
    // Short, to fit two lines beside Next on a phone.
    val first = here?.let(::timingHere)
        ?: "Passages: ${r.count(TimingLevel.Worst)} worst, ${r.count(TimingLevel.Attention)} to check, ${r.count(TimingLevel.Ok)} OK"
    return first + "\n" +
        "Notes: ${r.noteCount(TimingLevel.Worst)} worst, ${r.noteCount(TimingLevel.Attention)} to check · taps $ms ms " +
        (if (r.overall >= 0) "late" else "early")
}

private fun editHint(tool: EditTool): String = when (tool) {
    EditTool.Select -> "Tap a note to select it, drag it to move it, long press to select several. Drag elsewhere to scroll"
    EditTool.Tap -> "Tap to add a tap. Drag a note to move it, elsewhere to scroll"
    EditTool.Hold -> "Tap where the hold starts, then where it ends. Drag a note to move it"
    EditTool.Rail -> "Tap each point of the rail, then Done. Drag the new rail to move it"
    EditTool.Mark -> "Tap a line to edit it, or an empty spot to add a stage end, speed, perfect or effect"
    EditTool.Erase -> "Tap a note to delete it"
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

private val EDITOR_CONTROLS_HEIGHT = 126.dp
private val TRANSPORT_ROW_HEIGHT = 56.dp
private val INFO_ROW_HEIGHT = 48.dp

/** Room for the mode's own controls: the info row and the editor's tools, the tallest mode. */
private val MODE_AREA_HEIGHT = INFO_ROW_HEIGHT + EDITOR_CONTROLS_HEIGHT

/** Test and Record's hit line: lower than the editor's, close to where the game has it. */
private const val PLAY_HIT_LINE = 0.89f

/** Background of the panels floating over the track: the track shows through. */
private val PANEL = Palette.background.copy(alpha = 0.6f)

/** Touches on a floating panel stay there instead of reaching the track below. */
private fun Modifier.blockTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}

/** Why the Stage button is off, or null when there is nothing worth saying. */
private fun hintFor(refusal: StageRefusal): String? = when (refusal) {
    StageRefusal.Full -> "A chart has at most $MAX_STAGES stages. Move or delete a stage end to add another."
    StageRefusal.Taken -> "A stage already ends here."
    StageRefusal.AtStart -> null
}

/** One button of a row of equal buttons that always fits the screen width. */
@Composable
private fun RowScope.Segment(text: String, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .weight(1f)
            .height(38.dp)
            .padding(2.dp)
            .background(if (selected) Palette.accent else Palette.surface, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            color = when {
                selected -> Palette.background
                enabled -> Color.White
                else -> Color.White.copy(alpha = 0.35f)
            },
        )
    }
}

/**
 * The manual editor's tools, then two rows for what the tool has in hand: the rail tool's
 * buttons, a new or selected marker, several selected notes, one selected note's swipe,
 * size and actions, or (nothing selected) section selection and paste. Every row fits the
 * width; nothing scrolls sideways.
 */
@Composable
private fun EditorControls(vm: PlayerViewModel) {
    val editor = vm.editor ?: return
    // Reading editVersion refreshes these controls after every editor change.
    val version = vm.editVersion
    Row(Modifier.fillMaxWidth()) {
        for (tool in EditTool.entries) {
            if (tool == EditTool.Rail && !vm.deluxe) continue // rails are Deluxe only
            Segment(tool.name, selected = vm.editTool == tool) { vm.selectTool(tool) }
        }
    }
    if (version < 0) return
    val chart = vm.playfield?.chart ?: return
    val railPoints = editor.railPoints
    val marker = editor.selectedMarker
    val note = editor.selected
    when {
        vm.editTool == EditTool.Rail && railPoints.isNotEmpty() -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${railPoints.size} points",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            Segment("Cancel", onClick = vm::cancelRail)
            Segment("Done", enabled = railPoints.size >= 2, onClick = vm::finishRail)
        }
        vm.editTool == EditTool.Mark && editor.pendingMarkerBeat != null -> Column(Modifier.fillMaxWidth()) {
            val stageRefusal = editor.pendingStageRefusal
            Row(Modifier.fillMaxWidth()) {
                for (kind in MarkerKind.entries) {
                    Segment(kind.name, enabled = kind != MarkerKind.Stage || stageRefusal == null) { vm.createMarker(kind) }
                }
                Segment("Cancel", onClick = vm::cancelMarker)
            }
            stageRefusal?.let { hintFor(it) }?.let {
                Text(
                    it,
                    Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                )
            }
        }
        vm.editTool == EditTool.Mark && marker != null -> MarkerControls(vm, chart, marker)
        editor.multiSelect && editor.selection.isNotEmpty() -> {
            val size = editor.selection.map { it.size }.distinct().singleOrNull()
            Row(Modifier.fillMaxWidth()) {
                Segment("↓ Step") { vm.nudge(-1, 0) }
                Segment("↑ Step") { vm.nudge(1, 0) }
                Segment("◀ Lane") { vm.nudge(0, -1) }
                Segment("Lane ▶") { vm.nudge(0, 1) }
                Segment("Mirror", onClick = vm::mirror)
            }
            Row(Modifier.fillMaxWidth()) {
                Segment("Copy", onClick = vm::copySelection)
                Segment("Paste", enabled = editor.canPaste, onClick = vm::paste)
                Segment("Normal", selected = size == null) { vm.setSize(null) }
                Segment("/1", selected = size == NoteSize.SameAsPrevious) { vm.setSize(NoteSize.SameAsPrevious) }
                Segment("/2", selected = size == NoteSize.SameAsNext) { vm.setSize(NoteSize.SameAsNext) }
                Segment("Delete", onClick = vm::deleteSelected)
            }
        }
        note != null -> {
            Row(Modifier.fillMaxWidth()) {
                // No swipe, then the 8 directions (diagonals are Deluxe). On holds and rails: the end swipe.
                Segment("–", selected = note.swipe == null) { vm.setSwipe(null) }
                for (s in Swipe.entries) {
                    if (s.isDiagonal && !vm.deluxe && note.swipe != s) continue
                    Segment(s.arrow, selected = note.swipe == s) { vm.setSwipe(s) }
                }
            }
            val point = editor.selectedPoint
            Row(Modifier.fillMaxWidth()) {
                Segment("Normal", selected = note.size == null) { vm.setSize(null) }
                Segment("/1", selected = note.size == NoteSize.SameAsPrevious) { vm.setSize(NoteSize.SameAsPrevious) }
                Segment("/2", selected = note.size == NoteSize.SameAsNext) { vm.setSize(NoteSize.SameAsNext) }
                if (note is Note.Rail) {
                    Segment("+ Point", enabled = point != null, onClick = vm::addPointAfterSelected)
                    Segment("− Point", enabled = point != null && note.points.size > 2, onClick = vm::deleteSelectedPoint)
                }
                Segment("Delete", onClick = vm::deleteSelected)
            }
        }
        vm.editTool == EditTool.Select && editor.rangeStart != null -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Scroll to the end of the section",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(2f).padding(start = 8.dp),
            )
            Segment("Cancel", onClick = vm::cancelRange)
            Segment("Select", onClick = vm::selectRange)
        }
        // A section (a chorus, say): the stage at the hit line, or a range from the hit line.
        vm.editTool == EditTool.Select -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Long press a note to select several",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1.5f).padding(start = 8.dp),
            )
            Segment("Stage", onClick = vm::selectStage)
            Segment("From here", onClick = vm::startRange)
            Segment("Paste", enabled = editor.canPaste, onClick = vm::paste)
        }
    }
}

/** Every effect the game knows, as (id, name). */
private val effectList: List<Pair<Int, String>> = (1..200).mapNotNull { id -> Effects.name(id)?.let { id to it } }

@Composable
private fun MarkerControls(vm: PlayerViewModel, chart: BeatstarChart, marker: Marker) {
    when (marker.kind) {
        MarkerKind.Speed, MarkerKind.Perfect -> {
            Row(Modifier.fillMaxWidth()) {
                Segment("−0.05") { vm.changeMultiplier(-0.05) }
                Segment("−0.01") { vm.changeMultiplier(-0.01) }
                Segment(fixed(chart.multiplierOf(marker) ?: 0.0, 2), selected = true) {}
                Segment("+0.01") { vm.changeMultiplier(0.01) }
                Segment("+0.05") { vm.changeMultiplier(0.05) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (marker.kind == MarkerKind.Speed) "Speed" else "Perfect size") +
                        if (marker.isStart) " from the start" else " change. Drag the line to move it",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(2f).padding(start = 8.dp),
                )
                Segment("Delete", enabled = !marker.isStart, onClick = vm::deleteMarker)
            }
        }
        MarkerKind.Stage -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "End of stage ${chart.stageNumberOf(marker)} of ${chart.sections.size}. Drag the line to move it",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(2f).padding(start = 8.dp),
            )
            Segment("Delete", enabled = chart.sections.size > 1, onClick = vm::deleteMarker)
        }
        MarkerKind.Effect -> {
            val ids = chart.effectsOf(marker)
            var open by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(3f)) {
                    Row(Modifier.fillMaxWidth()) {
                        Segment(ids.joinToString(" + ") { Effects.name(it) ?: "#$it" } + "  ▾") { open = true }
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        for ((id, name) in effectList) {
                            DropdownMenuItem(
                                text = { Text((if (id in ids) "✓ " else "    ") + name) },
                                onClick = { vm.toggleEffect(id) },
                            )
                        }
                    }
                }
                Segment("Delete", onClick = vm::deleteMarker)
            }
            Text(
                "Pick one or more effects. Drag the line to move it",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp),
            )
        }
    }
}

/** Project settings: the song's details and the chart's settings. Opened by Project in the editor. */
@Composable
fun ProjectScreen(vm: PlayerViewModel, onBack: () -> Unit, onOpenTempo: () -> Unit, onOpenHistory: () -> Unit, onOpenColours: () -> Unit) {
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().background(Palette.backdrop)) {
        PageHeader("Project settings", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Song", style = MaterialTheme.typography.titleMedium)
            ProjectSection(vm, onOpenColours)
            Spacer(Modifier.height(8.dp))
            Text("Chart", style = MaterialTheme.typography.titleMedium)
            ProjectSettings(vm, onOpenTempo)
            if (vm.projectUri != null) {
                Spacer(Modifier.height(8.dp))
                Text("History", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Earlier versions of the project, kept when it opens, every few minutes and when you ask: go back to one at any time.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = onOpenHistory, modifier = Modifier.fillMaxWidth()) { Text("Versions") }
            }
        }
    }
}

/** The chart's settings under the song's details: difficulty, Deluxe, default tables and tempo. */
@Composable
private fun ProjectSettings(vm: PlayerViewModel, onOpenTempo: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Song difficulty (default speeds and perfect sizes, Test score, export)", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (d in listOf(Difficulty.Normal, Difficulty.Hard, Difficulty.Extreme)) {
                FilterChip(selected = vm.songDifficulty == d, onClick = { vm.changeSongDifficulty(d) }, label = { Text(d.name) })
            }
            // Deluxe charts can have rails and diagonal swipes.
            FilterChip(selected = vm.deluxe, onClick = { vm.changeDeluxe(!vm.deluxe) }, label = { Text("Deluxe") })
        }
        // Exported charts can take the difficulty's default speeds and perfect sizes for every stage.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = vm.exportsDefaultTimelines, onCheckedChange = vm::changeUseDefaultTimelines)
            Text(
                "Use the default speeds and perfect sizes of ${vm.songDifficulty.name} for each stage",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (vm.exportsDefaultTimelines) {
            val defaults = remember(vm.songDifficulty, vm.loaded) { vm.chartDefaultTimelines }
            val note = when {
                defaults == null -> "The chart's own speeds and perfect sizes will be replaced in the export."
                defaults != vm.songDifficulty ->
                    "The chart uses the ${defaults.name} defaults; the export uses the ${vm.songDifficulty.name} ones."
                else -> null
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
        // Tempo, offset, tap tempo and tempo changes have their own page.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Tempo: ${vm.bpmText} BPM" +
                    (if (vm.tempoChanges.isNotEmpty()) " + ${vm.tempoChanges.size} changes" else "") +
                    ", offset ${vm.audioOffsetMs} ms",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenTempo) { Text("Edit") }
        }
    }
}

/** Editor settings: how the editor plays and records, the same for every song. */
@Composable
fun EditorSettingsScreen(vm: PlayerViewModel, onBack: () -> Unit, onCalibrate: () -> Unit) {
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().background(Palette.backdrop)) {
        PageHeader("Editor settings", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            EditorSettings(vm, onCalibrate)
        }
    }
}

@Composable
private fun EditorSettings(vm: PlayerViewModel, onCalibrate: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
        AudioDelaySetting(vm, onCalibrate)
        FilterChip(selected = vm.syncDiagnostics, onClick = { vm.changeSyncDiagnostics(!vm.syncDiagnostics) }, label = { Text("Sync diagnostics") })
        Text("Tap delay: ${vm.tapDelayMs} ms", style = MaterialTheme.typography.labelLarge)
        DelaySlider(vm.tapDelayMs, PlayerViewModel.TAP_DELAY_RANGE, vm::changeTapDelay)
        // Each cue can be heard, felt, both, or neither.
        Text("Metronome", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = vm.metronome, onClick = { vm.metronome = !vm.metronome }, label = { Text("Sound") })
            FilterChip(selected = vm.vibrateMetronome, onClick = { vm.changeVibrateMetronome(!vm.vibrateMetronome) }, label = { Text("Vibration") })
        }
        Text("Notes", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = vm.hitSounds, onClick = { vm.hitSounds = !vm.hitSounds }, label = { Text("Sound") })
            FilterChip(selected = vm.vibrateNotes, onClick = { vm.changeVibrateNotes(!vm.vibrateNotes) }, label = { Text("Vibration") })
        }
        Text("Scrubbing", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = vm.scrubSound, onClick = { vm.changeScrubSound(!vm.scrubSound) }, label = { Text("Scrub sound") })
        }
        Text("Scroll time: ${fixed(vm.scrollScale, 1)} s at speed 1.0", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = vm.scrollScale.toFloat(),
            onValueChange = { vm.changeScrollScale(it.toDouble()) },
            valueRange = 1f..5f,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Warns that a .chart file would not keep some notes, and lets the export go ahead anyway. */
@Composable
private fun MoonscraperWarningDialog(issues: List<Pair<Double, MoonscraperIssue>>, onExport: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Not all of this chart fits in a .chart") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val count = if (issues.size == 1) "1 note" else "${issues.size} notes"
                Text(
                    "$count may change in a Moonscraper .chart file. Beatstar exports keep them as they are.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                issues.take(MAX_LISTED_ISSUES).forEach { (seconds, issue) ->
                    Text("${minutesText(seconds)}, lane ${issue.note.lane}: ${issue.message}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                }
                if (issues.size > MAX_LISTED_ISSUES) {
                    Text("…and ${issues.size - MAX_LISTED_ISSUES} more", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onExport) { Text("Export anyway") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val MAX_LISTED_ISSUES = 8

/**
 * The song's loudness drawn behind the scrub bar, one thin bar per few pixels, so loud and
 * quiet parts are easy to find. [lengthSeconds] is the slider's full range; [markers] (song
 * times, such as tempo changes) are drawn as orange lines.
 */
@Composable
internal fun WaveformBackdrop(waveform: Waveform, lengthSeconds: Double, modifier: Modifier = Modifier, markers: List<Double> = emptyList()) {
    Canvas(modifier.padding(horizontal = 10.dp)) { // the slider's track starts half a thumb in
        val step = 3.dp.toPx()
        val barWidth = 2.dp.toPx()
        val mid = size.height / 2
        val maxHalf = size.height * 0.45f
        var x = 0f
        while (x < size.width) {
            val from = x / size.width * lengthSeconds
            val to = (x + step) / size.width * lengthSeconds
            val half = waveform.peakBetween(from, to) * maxHalf
            if (half > 0.5f) {
                drawLine(
                    Palette.accent.copy(alpha = 0.35f),
                    Offset(x + barWidth / 2, mid - half),
                    Offset(x + barWidth / 2, mid + half),
                    strokeWidth = barWidth,
                )
            }
            x += step
        }
        // Tempo changes.
        for (m in markers) {
            val mx = (m / lengthSeconds * size.width).toFloat()
            if (mx in 0f..size.width) drawLine(Palette.swipe, Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

/** While the music is converted or its waveform is read: a small spinner and label over the bar. */
@Composable
internal fun WaveformLoading(vm: PlayerViewModel, modifier: Modifier = Modifier) {
    if (!vm.waveformLoading && !vm.audioConverting) return
    // A line of its own above the bar, so it never covers the bar or its thumb.
    Row(
        modifier.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
        Text(
            if (vm.audioConverting) "Converting the music..." else "Reading the waveform...",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

private val RECORD_RED = Color(0xFFE53935)

/** The song's title (the project's name), artist and cover, and where the project is saved. */
@Composable
private fun ProjectSection(vm: PlayerViewModel, onOpenColours: () -> Unit) {
    val pickProjectsFolder = LocalPlatform.current.pickers.rememberOpenFolder { uri ->
        if (uri != null) {
            vm.chooseProjectsFolder(uri)
            vm.ensureProject()
        }
    }
    val pickPicture = LocalPlatform.current.pickers.rememberOpenFile { uri ->
        if (uri != null) vm.changeCover(uri)
    }
    val pickMusic = LocalPlatform.current.pickers.rememberOpenFile { uri ->
        if (uri != null) vm.changeMusic(uri)
    }
    if (vm.projectUri == null) {
        Text("Not saved: choose a projects folder, and the song becomes a project that saves by itself.", style = MaterialTheme.typography.bodySmall, color = Palette.miss)
        OutlinedButton(onClick = { pickProjectsFolder.launch() }) { Text("Choose a projects folder") }
        return
    }
    var title by remember { mutableStateOf(vm.song.title?.takeUnless { it == "New chart" }.orEmpty()) }
    var artist by remember { mutableStateOf(vm.song.artist.orEmpty()) }
    // The folder follows the title once the page closes (not on every key).
    DisposableEffect(Unit) { onDispose { vm.renameProjectFolder() } }
    OutlinedTextField(
        title, { title = it; vm.changeSongDetails(it, artist) },
        label = { Text("Song title (the project's name)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        artist, { artist = it; vm.changeSongDetails(title, it) },
        label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    // The song's unique id in the game: the export writes it, and exporting again with it updates the same song.
    var idText by remember(vm.songId) { mutableStateOf(vm.songId?.toString().orEmpty()) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            idText, { idText = it; vm.changeSongId(it) },
            label = { Text("Song id (unique)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = idText.trim().toIntOrNull()?.takeIf { it > 0 } == null,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = vm::newSongId) { Text("New id") }
    }
    // The cover: a small preview, or a button to choose one.
    val cover = vm.artworkUri
    if (cover == null) {
        OutlinedButton(onClick = { pickPicture.launch(listOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text("Choose a cover picture")
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverPreview(cover, Modifier.size(64.dp))
            Text("Cover", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { pickPicture.launch(listOf("image/*")) }) { Text("Change") }
            TextButton(onClick = { vm.changeCover(null) }) { Text("None") }
        }
    }
    // The music: Wwise audio (a .wem made on a PC) is exported as it is; anything else is converted to PCM.
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (vm.audioConverting) "Music: reading..." else "Music: ${vm.audioName ?: "none"}",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { pickMusic.launch(listOf("audio/*", "application/octet-stream", "*/*")) }, enabled = !vm.audioConverting) {
            Text(if (vm.audioName == null) "Choose" else "Change")
        }
    }
    ColourSettings(vm, onOpenColours)
    vm.projectError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.miss) }
}

/** The covers shown last, decoded at preview size. */
private val coverPreviews = LinkedHashMap<DocRef, ImageBitmap>()
private const val COVER_PREVIEWS = 4

/** A small square preview of the cover picture, decoded in the background at about the size shown. */
@Composable
internal fun CoverPreview(uri: DocRef, modifier: Modifier) {
    val images = LocalPlatform.current.images
    // Kept for the next page that shows the same cover, so it is there at once (most recently shown last).
    val image by produceState(coverPreviews.remove(uri)?.also { coverPreviews[uri] = it }, uri) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { images.decode(uri, minSide = 256)?.let(images::bitmap) }
            value?.let {
                coverPreviews[uri] = it
                if (coverPreviews.size > COVER_PREVIEWS) coverPreviews.remove(coverPreviews.keys.first())
            }
        }
    }
    val shaped = modifier.clip(RoundedCornerShape(8.dp)).background(Palette.surface)
    val img = image
    if (img != null) {
        Image(img, contentDescription = "Cover", contentScale = ContentScale.Crop, modifier = shaped)
    } else {
        Box(shaped)
    }
}

/** Its own recomposition scope: state read inside [content] recomposes only [content]. */
@Composable
private fun Scoped(content: @Composable () -> Unit) = content()

/**
 * Sync diagnostics over the track: the output delay the phone reports and how far the music
 * player's position is from the track, each now and its lowest and highest since the music started.
 */
@Composable
private fun SyncDiagnostics(r: SyncReading, modifier: Modifier) {
    fun ms(v: Double, signed: Boolean) = (if (signed && v > 0) "+" else "") + fixed(v, 1)
    fun line(label: String, s: Spread?, signed: Boolean) =
        "$label: " + (s?.let { "${ms(it.now, signed)} ms (${ms(it.low, signed)} to ${ms(it.high, signed)})" } ?: "–")
    Column(modifier.padding(8.dp).background(PANEL, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
        val style = MaterialTheme.typography.bodySmall
        Text("Sync diagnostics, ${r.seconds} s", style = style)
        Text(line("Output delay", r.outputDelayMs, signed = false), style = style)
        Text(line("Player − track", r.playerOffsetMs, signed = true), style = style)
        Text("Audio delay: ${r.audioDelayMs} ms", style = style)
    }
}
