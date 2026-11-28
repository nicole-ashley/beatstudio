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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import app.beatcomposer.export.AudioSource
import app.beatcomposer.export.ExportViewModel
import app.beatcomposer.export.GameApp
import app.beatcomposer.export.MusicCodec

@Composable
fun ExportScreen(vm: ExportViewModel, onBack: () -> Unit) {
    val input = vm.input ?: return
    BackHandler { onBack() }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::pickAudioFile) }
    val pickSongs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::pickSongsFolder) }
    val saveWem = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let(vm::saveWem) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Export to Beatstar", style = MaterialTheme.typography.titleMedium)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Writes a mod song folder (info.json, chart.bundle, audio.bundle, artwork.bundle) for the Beatstar and " +
                    "Beatclone mods, which both read /sdcard/beatstar/songs.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "${input.chart.notes.size} notes, ${input.chart.sections.size} stages, ${formatNumber(input.bpm)} BPM" +
                    if (input.offsetSeconds != 0.0) ", audio offset ${Math.round(input.offsetSeconds * 1000)} ms (notes move to match)" else "",
                style = MaterialTheme.typography.bodyMedium,
            )

            // Title, artist, id, cover, difficulty and Deluxe belong to the project: set them in Project settings.
            Text("1. Song", style = MaterialTheme.typography.titleMedium)
            Text(
                (vm.title.ifBlank { "No title" }) + (vm.artist.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                "Song id ${vm.idText} · ${vm.difficulty.name}" + (if (vm.deluxe) ", Deluxe" else "") +
                    " · " + (if (vm.picture != null) "with its cover" else "no cover (the title and artist are drawn instead)"),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                if (vm.title.isBlank()) "Give the song a title in the editor's Project settings first."
                else "Change these in the editor's Project settings. Export again with the same id to update the song in the game.",
                style = MaterialTheme.typography.bodySmall,
                color = if (vm.title.isBlank()) Palette.miss else androidx.compose.ui.graphics.Color.Unspecified,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = vm.useDefaultTimelines, onCheckedChange = { vm.useDefaultTimelines = it })
                Text("Use the default speeds and perfect sizes of ${vm.difficulty.name} for each stage", style = MaterialTheme.typography.bodyMedium)
            }
            val chartDefaults = vm.chartDefaults
            if (vm.useDefaultTimelines) {
                val note = when {
                    chartDefaults == null -> "The chart's own speeds and perfect sizes will be replaced."
                    chartDefaults != vm.difficulty ->
                        "The chart uses the ${chartDefaults.name} defaults; they will be replaced by the ${vm.difficulty.name} ones."
                    else -> null
                }
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }

            Text("2. Audio", style = MaterialTheme.typography.titleMedium)
            AudioOption(vm, AudioSource.Music, "The music in the player" + (input.musicName?.let { " ($it)" } ?: " (none loaded)"))
            AudioOption(vm, AudioSource.WemFile, "A .wem file made with Wwise")
            AudioOption(vm, AudioSource.AudioBundle, "The audio.bundle of another song")
            if (vm.audioSource != AudioSource.Music) {
                OutlinedButton(onClick = { pickAudio.launch(arrayOf("*/*")) }) {
                    Text(vm.audioFileName ?: if (vm.audioSource == AudioSource.WemFile) "Choose a .wem" else "Choose an audio.bundle")
                }
            }
            if (vm.audioSource == AudioSource.Music) {
                Text("Format for other music (converted to 48 kHz):", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    for (codec in MusicCodec.entries) {
                        val enabled = codec != MusicCodec.Opus || vm.opusAvailable
                        FilterChip(
                            selected = vm.musicCodec == codec,
                            onClick = { vm.musicCodec = codec },
                            enabled = enabled,
                            label = { Text(codec.label) },
                        )
                    }
                }
            }
            Text(
                "Beatstar audio (an audio.bundle or a Wwise Vorbis .wem) is reused as it is. Other music (MP3, OGG...) " +
                    "is encoded in the chosen format: ADPCM (Wwise 2019 and later), IMA ADPCM (older Wwise), Opus (Wwise " +
                    "Opus, Android 10 or later) or PCM (no compression, large). These are tests: the game may refuse some.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { saveWem.launch(vm.wemName) }, enabled = !vm.busy) { Text("Save the .wem only") }

            Text("3. Songs folder", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { pickSongs.launch(null) }) { Text(vm.songsFolderName ?: "Choose beatstar/songs") }
            Text("Pick the folder beatstar/songs on the phone's storage. The app remembers it.", style = MaterialTheme.typography.bodySmall)

            Text("4. Game (for Export & play)", style = MaterialTheme.typography.titleMedium)
            var choosingGame by remember { mutableStateOf(false) }
            OutlinedButton(onClick = { choosingGame = true }) { Text(vm.game?.label ?: "Choose the game app") }
            Text(
                "Export & play writes the song, then opens this app. If the game was already open, tap " +
                    "Support in its menu to reload the songs.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (choosingGame) GameDialog(vm, onDismiss = { choosingGame = false })

            vm.error?.let { Text(it, color = Palette.miss) }
            vm.status?.let { Text(it, color = if (vm.busy) Palette.great else Palette.perfectPlus) }
            vm.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }

            Button(onClick = vm::export, enabled = vm.canExport, modifier = Modifier.fillMaxWidth()) {
                Text(if (vm.busy) "Exporting..." else "Export")
            }
            OutlinedButton(onClick = vm::exportAndPlay, enabled = vm.canExportAndPlay, modifier = Modifier.fillMaxWidth()) {
                Text("Export & play" + (vm.game?.let { " in ${it.label}" } ?: ""))
            }

        }
    }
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

@Composable
private fun AudioOption(vm: ExportViewModel, source: AudioSource, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = vm.audioSource == source, onClick = { vm.audioSource = source })
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatNumber(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(v)
