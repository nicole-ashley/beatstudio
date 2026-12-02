package kiwi.ashley.nicole.beatstudio.ui

import kiwi.ashley.nicole.beatstudio.core.plainNumber
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.core.project.ProjectHistory
import kiwi.ashley.nicole.beatstudio.core.project.ProjectVersion
import kiwi.ashley.nicole.beatstudio.core.project.VersionKind
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

/**
 * The project's history: earlier versions kept when it was opened, every few minutes while it
 * changed, and when asked. Restoring one keeps the current version first. Opened from Project settings.
 */
@Composable
fun HistoryScreen(vm: PlayerViewModel, onBack: () -> Unit, onRestored: () -> Unit) {
    BackHandler { onBack() }
    LaunchedEffect(Unit) { vm.refreshVersions() }
    LaunchedEffect(vm.message) {
        if (vm.message != null) {
            delay(2500)
            vm.message = null
        }
    }
    var label by remember { mutableStateOf("") }
    var restoreAsk by remember { mutableStateOf<ProjectVersion?>(null) }
    var deleteAsk by remember { mutableStateOf<ProjectVersion?>(null) }
    val currentNotes = vm.playfield?.let { it.chart.notes.size }

    Column(Modifier.fillMaxSize().background(Palette.background)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("History", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (vm.versionsLoading || vm.restoring) CircularProgressIndicator(Modifier.padding(end = 16.dp).size(16.dp), strokeWidth = 2.dp)
        }
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "A version is kept each time the project opens and every 10 minutes while it changes. " +
                    "Keep one yourself before a big change. The music and the cover are not in the versions.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    label, { label = it.take(ProjectHistory.LABEL_MAX) },
                    label = { Text("Name (optional)") }, singleLine = true, modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { vm.saveVersion(label); label = "" }, enabled = !vm.restoring) { Text("Keep version") }
            }
            vm.message?.let { Text(it, color = Palette.accent, style = MaterialTheme.typography.bodyMedium) }
        }
        if (vm.versions.isEmpty() && !vm.versionsLoading) {
            Text("No versions yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            // A gap under the Name / Keep version row, and room below the last version.
            contentPadding = PaddingValues(top = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(vm.versions, key = { it.info.fileName }) { v ->
                VersionRow(
                    v, currentNotes,
                    enabled = !vm.restoring,
                    onRestore = { restoreAsk = v },
                    onDelete = { deleteAsk = v },
                )
            }
        }
    }

    restoreAsk?.let { v ->
        AlertDialog(
            onDismissRequest = { restoreAsk = null },
            title = { Text("Go back to this version?") },
            text = {
                Text(
                    "The chart, tempo and song details of ${formatWhen(v.info.savedAt)} replace the ones now. " +
                        "The project as it is now is kept in the history first, so you can come back to it.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    restoreAsk = null
                    vm.restoreVersion(v, onRestored)
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { restoreAsk = null }) { Text("Cancel") } },
        )
    }
    deleteAsk?.let { v ->
        AlertDialog(
            onDismissRequest = { deleteAsk = null },
            title = { Text("Delete this version?") },
            text = { Text("The version of ${formatWhen(v.info.savedAt)} is deleted for good.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteAsk = null
                    vm.deleteVersion(v)
                }) { Text("Delete", color = Palette.miss) }
            },
            dismissButton = { TextButton(onClick = { deleteAsk = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun VersionRow(v: ProjectVersion, currentNotes: Int?, enabled: Boolean, onRestore: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Palette.surface).padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                v.label ?: kindName(v.info.kind),
                style = MaterialTheme.typography.bodyLarge,
                color = if (v.info.kind == VersionKind.Named) Palette.accent else Color.Unspecified,
            )
            val kind = if (v.label != null) kindName(v.info.kind) + " · " else ""
            Text(kind + formatWhen(v.info.savedAt), style = MaterialTheme.typography.bodySmall)
            Text(summary(v, currentNotes), style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = onRestore, enabled = enabled) { Text("Restore") }
        IconButton(onClick = onDelete, enabled = enabled) { Icon(Icons.Filled.Delete, "Delete") }
    }
}

private fun kindName(kind: VersionKind) = when (kind) {
    VersionKind.Opened -> "When the project was opened"
    VersionKind.Auto -> "Kept by itself"
    VersionKind.Named -> "Kept by you"
    VersionKind.BeforeRestore -> "Before a restore"
}

/** "42 notes (12 fewer than now) · 3 stages · 128 BPM, 2 tempo changes". */
private fun summary(v: ProjectVersion, currentNotes: Int?): String {
    val notes = v.chart.notes.size
    val diff = currentNotes?.let { notes - it } ?: 0
    val compared = when {
        currentNotes == null || diff == 0 -> ""
        diff > 0 -> " ($diff more than now)"
        else -> " (${-diff} fewer than now)"
    }
    val s = v.settings
    val bpm = plainNumber(s.bpm, maxDecimals = 2)
    val changes = when (s.tempoChanges.size) {
        0 -> ""
        1 -> ", 1 tempo change"
        else -> ", ${s.tempoChanges.size} tempo changes"
    }
    return "$notes notes$compared · ${v.chart.sections.size} stages · $bpm BPM$changes"
}

private fun formatWhen(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
