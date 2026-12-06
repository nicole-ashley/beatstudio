package kiwi.ashley.nicole.beatstudio.ui

import kiwi.ashley.nicole.beatstudio.platform.toDocRef
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.R
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.moonscraper.RailMode
import kiwi.ashley.nicole.beatstudio.player.LoadedChart
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.project.ProjectEntry

/** The guided load flow: what to open, then (for a chart file or a new chart) the music. */
enum class LoadStep {
    /** "What do you want to open?" */
    Choose,

    /** "Do you have the song's music?" after a chart file or a new chart. */
    Music,

    /** A song folder: waiting for its audio.bundle to be converted. */
    Preparing,
}

@Composable
fun LoadScreen(
    vm: PlayerViewModel,
    step: LoadStep,
    /** A chart file opened or a new chart started: ask about the music. */
    onAskMusic: () -> Unit,
    /** A song folder or a project opened: wait for its music, then continue. */
    onFolderOpened: () -> Unit,
    /** Go on to the tempo page (if the tempo is missing) or the editor. */
    onContinue: () -> Unit,
    /** Back to the first question. */
    onBack: () -> Unit,
    /** Start a project from a YouTube search (a projects folder is chosen by then). */
    onSearchYouTube: () -> Unit,
    /** The About page (version and licences). */
    onAbout: () -> Unit,
) {
    when (step) {
        LoadStep.Choose -> ChooseStep(vm, onAskMusic, onFolderOpened, onContinue, onSearchYouTube, onAbout)
        LoadStep.Music -> MusicStep(vm, onContinue, onBack)
        LoadStep.Preparing -> PreparingStep(vm, onContinue, onBack)
    }
}

@Composable
private fun StepColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) { content() }
}

@Composable
private fun ChooseStep(
    vm: PlayerViewModel,
    onAskMusic: () -> Unit,
    onFolderOpened: () -> Unit,
    onContinue: () -> Unit,
    onSearchYouTube: () -> Unit,
    onAbout: () -> Unit,
) {
    val pickChart = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.openChart(uri.toDocRef(), onAskMusic)
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.openSongFolder(uri.toDocRef(), onFolderOpened)
    }
    // Like a song folder: wait for the music (and its tags), then the tempo page.
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            vm.newChartFromAudio(uri.toDocRef())
            onFolderOpened()
        }
    }
    var startAsk by remember { mutableStateOf(false) }
    // Every song is a project: starting one without a projects folder asks for the folder first.
    var pendingStart by remember { mutableStateOf<(() -> Unit)?>(null) }
    val pickProjectsFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val start = pendingStart
        pendingStart = null
        if (uri != null) {
            vm.chooseProjectsFolder(uri.toDocRef())
            start?.invoke()
        }
    }
    fun withProjectsFolder(action: () -> Unit) {
        if (vm.hasProjectsFolder) action() else {
            pendingStart = action
            pickProjectsFolder.launch(null)
        }
    }
    val pickProject = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.openProject(uri.toDocRef(), direct = true, onOpened = onFolderOpened)
    }
    LaunchedEffect(vm.projectsFolderName) { vm.refreshProjects() }

    StepColumn {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)

        Text("Continue a project", style = MaterialTheme.typography.titleLarge)
        if (!vm.hasProjectsFolder) {
            Choice(
                title = "Choose a projects folder",
                detail = "Each song is a project: its chart, music, cover and settings in one folder, saved by itself, " +
                    "so you can stop and come back later. Pick (or create) a folder for all your projects.",
                primary = true,
                onClick = { pickProjectsFolder.launch(null) },
            )
        } else {
            val list = vm.projectList
            val last = vm.lastProject
            if (list.isEmpty()) {
                Text(
                    if (vm.projectListLoading) "Reading the projects..." else "No projects yet in ${vm.projectsFolderName}. Start one below.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            // The last project first, then the others, last saved first.
            val ordered = listOfNotNull(last) + list.filter { it != last }
            for (p in ordered.filter { vm.showHiddenProjects || !it.hidden }) {
                ProjectCard(p, primary = p == last && !p.hidden, onHide = { vm.setProjectHidden(p, !p.hidden) }) {
                    vm.openProject(p.uri, onOpened = onFolderOpened)
                }
            }
            val hiddenCount = list.count { it.hidden }
            if (hiddenCount > 0) {
                TextButton(onClick = vm::toggleHiddenProjects) {
                    Text(if (vm.showHiddenProjects) "Hide hidden" else "Show hidden ($hiddenCount)")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { pickProject.launch(null) }) { Text("Open a project folder") }
                TextButton(onClick = { pickProjectsFolder.launch(null) }) { Text("Change projects folder") }
            }
        }

        Button(
            onClick = { startAsk = true },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text("Start a new project") }

        vm.error?.let { Text(it, color = Palette.miss) }

        // After the editor's back button: the open chart is still here.
        vm.loaded?.let { loaded ->
            TextButton(onClick = onContinue, enabled = vm.canStart) {
                Text("Back to ${vm.song.title ?: loaded.sourceName}")
            }
        }

        TextButton(onClick = onAbout) { Text("About") }
    }

    if (startAsk) {
        fun start(action: () -> Unit) {
            startAsk = false
            withProjectsFolder(action)
        }
        StartDialog(
            onYouTube = { start(onSearchYouTube) },
            onAudio = { start { pickAudio.launch(arrayOf("*/*")) } },
            onChart = { start { pickChart.launch(arrayOf("*/*")) } },
            onFolder = { start { pickFolder.launch(null) } },
            onDismiss = { startAsk = false },
        )
    }
}

/** How to start a new project, in a popup over the first page. */
@Composable
private fun StartDialog(
    onYouTube: () -> Unit,
    onAudio: () -> Unit,
    onChart: () -> Unit,
    onFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start a new project") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(
                    title = "From YouTube Music",
                    detail = "Search for a song, and use the audio and cover.",
                    onClick = onYouTube,
                )
                Choice(
                    title = "From a local audio file",
                    detail = "Use an audio file from your phone.",
                    onClick = onAudio,
                )
                Choice(
                    title = "From an existing chart",
                    detail = "A .chart or chart.bundle. Pick the music next.",
                    onClick = onChart,
                )
                Choice(
                    title = "From a mod song folder",
                    detail = "A folder with chart.bundle, info.json and audio.bundle.",
                    onClick = onFolder,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A project in the projects folder, with a menu to hide it (or show it again). */
@Composable
private fun ProjectCard(p: ProjectEntry, primary: Boolean, onHide: () -> Unit, onClick: () -> Unit) {
    val saved = remember(p.lastSaved) {
        if (p.lastSaved > 0) DateUtils.getRelativeTimeSpanString(p.lastSaved, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() else null
    }
    Choice(
        title = p.title ?: p.folderName,
        detail = listOfNotNull(p.artist, saved?.let { "saved $it" }).joinToString("  ·  ").ifEmpty { p.folderName },
        primary = primary,
        modifier = if (p.hidden) Modifier.alpha(0.5f) else Modifier,
        onClick = onClick,
    ) {
        var menu by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(if (p.hidden) "Unhide" else "Hide") },
                    onClick = {
                        menu = false
                        onHide()
                    },
                )
            }
        }
    }
}

/** One answer to the first question: a big tappable card, with an optional button at its end. */
@Composable
private fun Choice(
    title: String,
    detail: String,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(if (primary) Palette.accent.copy(alpha = 0.18f) else Palette.surface, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = if (trailing != null) 4.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (primary) Palette.accent else Color.Unspecified)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        trailing?.invoke()
    }
}

@Composable
private fun MusicStep(vm: PlayerViewModel, onContinue: () -> Unit, onBack: () -> Unit) {
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.openAudio(it.toDocRef()) } }
    BackHandler { onBack() }

    StepColumn {
        vm.loaded?.let { ChartSummary(vm, it) }

        Text("Do you have the song's music?", style = MaterialTheme.typography.titleLarge)
        Text(
            "MP3, OGG, FLAC..., or Beatstar audio: an audio.bundle, a game cache __data file or a .wem " +
                "(converted on the phone).",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(onClick = { pickAudio.launch(arrayOf("*/*")) }, enabled = !vm.audioConverting, modifier = Modifier.fillMaxWidth()) {
            Text(
                when {
                    vm.audioConverting -> "Converting ${vm.audioName ?: "audio"}..."
                    vm.audioName != null -> "Music: ${vm.audioName} (change)"
                    else -> "Choose an audio file"
                },
            )
        }
        vm.error?.let { Text(it, color = Palette.miss) }

        Text(
            if (vm.needsTempo) "Next: find the song's tempo, so the beat grid lines up with the music."
            else "Next: the editor.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(onClick = onContinue, enabled = vm.canStart && vm.audioName != null, modifier = Modifier.fillMaxWidth()) {
            Text("Continue")
        }
        OutlinedButton(
            onClick = {
                vm.skipAudio()
                onContinue()
            },
            enabled = vm.canStart,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Continue without music") }
        Text("Without music, the metronome helps you follow the beat.", style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onBack) { Text("Back") }
    }
}

@Composable
private fun PreparingStep(vm: PlayerViewModel, onContinue: () -> Unit, onBack: () -> Unit) {
    BackHandler { onBack() }
    StepColumn {
        vm.loaded?.let { ChartSummary(vm, it) }
        if (vm.audioConverting) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator()
                Text("Preparing the music...")
            }
        } else {
            // Only shown when the folder's audio could not be read (otherwise this step moves on by itself).
            vm.error?.let { Text(it, color = Palette.miss) }
            Button(onClick = onContinue, enabled = vm.canStart, modifier = Modifier.fillMaxWidth()) { Text("Continue") }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

/** What was opened: counts, conversion warnings, and the rail reading for .chart files. */
@Composable
private fun ChartSummary(vm: PlayerViewModel, loaded: LoadedChart) {
    val c = loaded.chart
    if (c.notes.isEmpty() && loaded.issues.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(vm.song.title ?: loaded.sourceName, style = MaterialTheme.typography.titleMedium)
            vm.song.artist?.let { Text(it) }
            Text(
                "${c.notes.size} notes: ${c.notes.count { it is Note.Tap }} taps, " +
                    "${c.notes.count { it is Note.Hold }} holds, ${c.notes.count { it is Note.Rail }} rails, " +
                    "${c.notes.count { it.swipe != null }} swipes",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "${c.sections.size} stages, ${c.speeds.size} speed and ${c.perfectSizes.size} perfect-size changes, ${c.effects.size} effects",
                style = MaterialTheme.typography.bodySmall,
            )
            if (loaded.bpm != null) {
                Text(
                    "Tempo: ${vm.bpmText} BPM" + if (loaded.tempoChanges.isNotEmpty()) " + ${loaded.tempoChanges.size} tempo changes" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            loaded.issues.forEach { issue ->
                Text(
                    (if (issue.isError) "Error" else "Warning") + (issue.tick?.let { " at tick $it" } ?: "") + ": " + issue.message,
                    color = if (issue.isError) Palette.miss else Palette.great,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (loaded.sourceName.endsWith(".chart")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Rails:", style = MaterialTheme.typography.bodySmall)
                    FilterChip(selected = vm.railMode == RailMode.StartLane, onClick = { vm.changeRailMode(RailMode.StartLane) }, label = { Text("Current") })
                    FilterChip(selected = vm.railMode == RailMode.Legacy, onClick = { vm.changeRailMode(RailMode.Legacy) }, label = { Text("Legacy") })
                }
            }
        }
    }
}
