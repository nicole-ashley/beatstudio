package app.beatcomposer.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.beatcomposer.export.ExportViewModel
import app.beatcomposer.export.GameApp
import app.beatcomposer.export.VorbisEncoder

@Composable
fun ExportScreen(vm: ExportViewModel, onBack: () -> Unit, onEditProject: () -> Unit) {
    val input = vm.input ?: return
    BackHandler { onBack() }
    val pickSongs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::pickSongsFolder) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Export to Beatstar", style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // Title, artist, id, cover, difficulty and Deluxe belong to the project: set them in Project settings.
            SongPreviewCard(
                title = vm.title,
                artist = vm.artist,
                difficulty = vm.difficulty,
                deluxe = vm.deluxe,
                cover = vm.picture,
                colours = input.colours,
                facts = "${input.chart.notes.size} notes · ${input.chart.sections.size} stages · ${formatNumber(input.bpm)} BPM · id ${vm.idText}",
            )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (vm.title.isBlank()) {
                Text("Give the song a title in Project settings first.", style = MaterialTheme.typography.bodySmall, color = Palette.miss)
            }
            TextButton(onClick = onEditProject, modifier = Modifier.align(Alignment.End)) { Text("Edit in Project settings") }
            // Android only lets the app write there once the folder has been picked; the app remembers it.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    vm.songsFolderName?.let { "Songs folder: $it" } ?: "Choose the beatstar/songs folder once to export.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (vm.songsFolderName == null) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { pickSongs.launch(null) }) { Text(if (vm.songsFolderName == null) "Choose" else "Change") }
            }
            if (input.musicUri == null) {
                Text("Load the music in the player first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else if (vm.musicNeedsConversion == true) {
                Text(
                    if (VorbisEncoder.available) {
                        "The music will be converted to Wwise Vorbis at 44.1 kHz, like the community WAV to WEM converter."
                    } else {
                        "The music will be converted to 48 kHz PCM. This works on Android, but is not yet confirmed on iOS. " +
                            "To avoid this, convert the source audio on a PC using Wwise and select it from the project settings."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    // Vorbis plays in the game: only the PCM fallback is a warning.
                    color = if (VorbisEncoder.available) androidx.compose.ui.graphics.Color.Unspecified else MaterialTheme.colorScheme.error,
                )
            }

            vm.error?.let { Text(it, color = Palette.miss) }
            if (!vm.busy) vm.status?.let { Text(it, color = Palette.perfectPlus) }
            vm.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }

            Button(onClick = vm::export, enabled = vm.canExport, modifier = Modifier.fillMaxWidth()) {
                Text(if (vm.busy) "Exporting..." else "Export")
            }
            var choosingGame by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = vm::exportAndPlay, enabled = vm.canExportAndPlay, modifier = Modifier.weight(1f)) {
                    Text("Export & play" + (vm.game?.let { " in ${it.label}" } ?: ""))
                }
                OutlinedButton(onClick = { choosingGame = true }) { Text(if (vm.game == null) "Choose game" else "Change game") }
            }
            Text(
                "If the game was already open, tap Support in its menu to reload the songs.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (choosingGame) GameDialog(vm, onDismiss = { choosingGame = false })
            if (vm.busy) ExportProgressDialog(vm)
        }

        }
    }
}

/** While the export runs: what it is doing and how far it is. It cannot be dismissed. */
@Composable
private fun ExportProgressDialog(vm: ExportViewModel) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text("Exporting") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(vm.status ?: "Preparing...", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { vm.progress }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {},
    )
}

/** Picks the game app: apps named like Beatstar first, or any app when it is not found. */
@Composable
private fun GameDialog(vm: ExportViewModel, onDismiss: () -> Unit) {
    var showAll by remember { mutableStateOf(false) }
    val apps: List<GameApp> = remember(showAll) { if (showAll) vm.allApps() else vm.gameCandidates() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Game app") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (apps.isEmpty()) Text("No app with \"beat\" in its name was found.", style = MaterialTheme.typography.bodyMedium)
                apps.forEach { app ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = vm.game?.packageName == app.packageName, onClick = { vm.pickGame(app); onDismiss() })
                        Column {
                            Text(app.label, style = MaterialTheme.typography.bodyMedium)
                            Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = {
            if (!showAll) TextButton(onClick = { showAll = true }) { Text("Show all apps") }
        },
    )
}

private fun formatNumber(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(v)
