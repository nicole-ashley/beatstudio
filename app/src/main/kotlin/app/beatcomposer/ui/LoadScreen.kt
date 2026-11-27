package app.beatcomposer.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.beatcomposer.core.model.Note
import app.beatcomposer.core.moonscraper.RailMode
import app.beatcomposer.player.PlayerViewModel

@Composable
fun LoadScreen(vm: PlayerViewModel, onStart: () -> Unit, onExport: () -> Unit) {
    val pickChart = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::openChart) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::openSongFolder) }
    val pickInfo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::openInfo) }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.openAudio(it) } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Beat Composer", style = MaterialTheme.typography.headlineMedium)
        Text("Load a chart (or start an empty one) and your song, then play it to test or record notes.", style = MaterialTheme.typography.bodyMedium)

        Text("1. Chart", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { pickChart.launch(arrayOf("*/*")) }) { Text("Open .chart or chart.bundle") }
        }
        OutlinedButton(onClick = { pickFolder.launch(null) }) { Text("Open a mod song folder") }
        OutlinedButton(onClick = vm::newChart) { Text("New empty chart") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Rails:", Modifier.padding(top = 6.dp))
            FilterChip(selected = vm.railMode == RailMode.StartLane, onClick = { vm.changeRailMode(RailMode.StartLane) }, label = { Text("Current") })
            FilterChip(selected = vm.railMode == RailMode.Legacy, onClick = { vm.changeRailMode(RailMode.Legacy) }, label = { Text("Legacy") })
        }

        vm.loaded?.let { loaded ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val c = loaded.chart
                    Text(loaded.title ?: loaded.sourceName, style = MaterialTheme.typography.titleMedium)
                    loaded.artist?.let { Text(it) }
                    Text(
                        "${c.notes.size} notes: ${c.notes.count { it is Note.Tap }} taps, " +
                            "${c.notes.count { it is Note.Hold }} holds, ${c.notes.count { it is Note.Rail }} rails, " +
                            "${c.notes.count { it.swipe != null }} swipes",
                    )
                    Text("${c.sections.size} stages, ${c.speeds.size} speed and ${c.perfectSizes.size} perfect-size changes, ${c.effects.size} effects")
                    loaded.issues.forEach { issue ->
                        Text(
                            (if (issue.isError) "Error" else "Warning") + (issue.tick?.let { " at tick $it" } ?: "") + ": " + issue.message,
                            color = if (issue.isError) Palette.miss else Palette.great,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        Text("2. Tempo", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = vm.bpmText,
                onValueChange = { vm.bpmText = it },
                label = { Text("BPM") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { pickInfo.launch(arrayOf("application/json", "*/*")) }, modifier = Modifier.padding(top = 8.dp)) {
                Text("From info.json")
            }
        }

        Text("3. Music (optional)", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { pickAudio.launch(arrayOf("*/*")) }) {
            Text(
                when {
                    vm.audioConverting -> "Converting ${vm.audioName ?: "audio"}..."
                    vm.audioName != null -> vm.audioName!!
                    else -> "Choose an audio file"
                },
            )
        }
        Text(
            "MP3, OGG, FLAC..., or Beatstar audio: an audio.bundle, a game cache __data file or a .wem " +
                "(converted on the phone). Without audio, the metronome helps you follow the beat.",
            style = MaterialTheme.typography.bodySmall,
        )

        vm.error?.let { Text(it, color = Palette.miss) }

        Button(onClick = onStart, enabled = vm.canStart, modifier = Modifier.fillMaxWidth()) { Text("Load") }
        OutlinedButton(onClick = onExport, enabled = vm.canStart, modifier = Modifier.fillMaxWidth()) { Text("Export to Beatstar") }
    }
}
