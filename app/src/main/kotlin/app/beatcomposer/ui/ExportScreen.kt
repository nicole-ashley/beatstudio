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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.beatcomposer.export.AudioSource
import app.beatcomposer.export.ExportViewModel

@Composable
fun ExportScreen(
    vm: ExportViewModel,
    /** Suggested name for [onSaveChart]. */
    chartFileName: String,
    /** Writes the chart alone as a Moonscraper .chart file (with its tempo changes). */
    onSaveChart: (android.net.Uri) -> Unit,
    /** The result of the last .chart save, if any. */
    chartNotice: String?,
    onBack: () -> Unit,
) {
    val input = vm.input ?: return
    BackHandler { onBack() }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::pickAudioFile) }
    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::pickPicture) }
    val pickSongs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::pickSongsFolder) }
    val saveChart = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let(onSaveChart) }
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

            Text("1. Song", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(vm.title, { vm.title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(vm.artist, { vm.artist = it }, label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    vm.idText, { vm.idText = it }, label = { Text("Song id") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = vm::newId) { Text("New id") }
            }
            Text("Each song needs its own id. Export the same song again with the same id to update it.", style = MaterialTheme.typography.bodySmall)
            // Difficulty and Deluxe are set in Project settings, for the editor and Test too.
            Text(
                "${vm.difficulty.name}" + (if (vm.deluxe) ", Deluxe" else "") + ". Change it in the editor's Project settings.",
                style = MaterialTheme.typography.bodyMedium,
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
            Text(
                "Beatstar audio (an audio.bundle or a Wwise Vorbis .wem) is reused as it is. Other music (MP3, OGG...) " +
                    "is written as a PCM .wem: this is a test, the game may refuse it or play no sound.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { saveWem.launch(vm.wemName) }, enabled = !vm.busy) { Text("Save the .wem only") }

            Text("3. Cover", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { pickPicture.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) {
                    Text(vm.pictureName ?: "Choose a picture", maxLines = 1)
                }
                if (vm.picture != null) TextButton(onClick = { vm.pickPicture(null) }) { Text("None") }
            }
            Text(
                "Any picture (PNG, JPEG...): it is cropped to a square and resized to 512 x 512. " +
                    "Without one, the cover shows the title and artist.",
                style = MaterialTheme.typography.bodySmall,
            )

            Text("4. Songs folder", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { pickSongs.launch(null) }) { Text(vm.songsFolderName ?: "Choose beatstar/songs") }
            Text("Pick the folder beatstar/songs on the phone's storage. The app remembers it.", style = MaterialTheme.typography.bodySmall)

            vm.error?.let { Text(it, color = Palette.miss) }
            vm.status?.let { Text(it, color = if (vm.busy) Palette.great else Palette.perfectPlus) }
            vm.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }

            Button(onClick = vm::export, enabled = vm.canExport, modifier = Modifier.fillMaxWidth()) {
                Text(if (vm.busy) "Exporting..." else "Export")
            }

            Text("Other tools", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { saveChart.launch(chartFileName) }, modifier = Modifier.fillMaxWidth()) {
                Text("Save the chart only (.chart)")
            }
            chartNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.perfectPlus) }
            Text(
                "A Moonscraper .chart file with the tempo, for Moonscraper and other chart tools. The project keeps saving by itself either way.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun AudioOption(vm: ExportViewModel, source: AudioSource, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = vm.audioSource == source, onClick = { vm.audioSource = source })
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatNumber(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(v)
