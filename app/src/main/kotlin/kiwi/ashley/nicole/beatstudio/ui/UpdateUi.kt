package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.core.update.ReleaseChannel
import kiwi.ashley.nicole.beatstudio.update.AppUpdater
import kiwi.ashley.nicole.beatstudio.update.UpdateState

/** The About page's updates: the release channel, where the update stands, and its action. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdateSection(updater: AppUpdater) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Updates", style = MaterialTheme.typography.titleMedium)
        val channels = ReleaseChannel.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            channels.forEachIndexed { i, c ->
                SegmentedButton(
                    selected = updater.channel == c,
                    onClick = { updater.changeChannel(c) },
                    shape = SegmentedButtonDefaults.itemShape(i, channels.size),
                ) { Text(c.name) }
            }
        }
        when (val s = updater.state) {
            UpdateState.Idle -> TextButton(onClick = { updater.check() }) { Text("Check for updates") }
            UpdateState.Checking -> {
                Text("Checking", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            UpdateState.UpToDate -> {
                Text("Up to date", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { updater.check() }) { Text("Check again") }
            }
            is UpdateState.Available -> {
                Text("Version ${s.release.version} is available", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { updater.install() }) { Text("Download and install") }
            }
            is UpdateState.Downloading -> {
                Text("Downloading ${s.release.version}", style = MaterialTheme.typography.bodyMedium)
                val progress = s.progress
                if (progress != null) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            is UpdateState.Installing -> Text("Installing ${s.release.version}", style = MaterialTheme.typography.bodyMedium)
            is UpdateState.Failed -> {
                Text(s.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { updater.check() }) { Text("Check again") }
            }
        }
    }
}

/** The startup check found a newer version: install it (on the About page) or not now. */
@Composable
internal fun UpdateNotice(updater: AppUpdater, onInstall: () -> Unit) {
    val release = updater.notice ?: return
    AlertDialog(
        onDismissRequest = { updater.dismissNotice() },
        title = { Text("Update available") },
        text = { Text("Version ${release.version}", style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = {
                updater.install()
                onInstall()
            }) { Text("Install") }
        },
        dismissButton = { TextButton(onClick = { updater.dismissNotice() }) { Text("Later") } },
    )
}
