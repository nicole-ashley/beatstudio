package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.core.update.AppRelease
import kiwi.ashley.nicole.beatstudio.core.update.ReleaseChannel
import kiwi.ashley.nicole.beatstudio.update.AppUpdater
import kiwi.ashley.nicole.beatstudio.update.UpdateState

/** The About page's updates: the release channel, where the update stands, and its action. */
@Composable
internal fun UpdateSection(updater: AppUpdater) {
    LaunchedEffect(updater) { updater.checkIfIdle() }
    UpdateSection(updater.channel, updater.state, updater::changeChannel, onCheck = { updater.check() }, onInstall = updater::install)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdateSection(
    channel: ReleaseChannel,
    s: UpdateState,
    onChannel: (ReleaseChannel) -> Unit,
    onCheck: () -> Unit,
    onInstall: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Updates", style = MaterialTheme.typography.titleMedium)
        val channels = ReleaseChannel.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            channels.forEachIndexed { i, c ->
                SegmentedButton(
                    selected = channel == c,
                    onClick = { onChannel(c) },
                    shape = SegmentedButtonDefaults.itemShape(i, channels.size),
                ) { Text(c.name) }
            }
        }
        // Every state fills the same three slots (one line of text, the progress bar, the button),
        // so the page does not move when the state changes. The page checks when it opens, so the
        // status line is empty only for that moment.
        val status = when (s) {
            UpdateState.Idle -> ""
            UpdateState.Checking -> "Checking"
            UpdateState.UpToDate -> "Up to date"
            is UpdateState.Available -> "Version ${s.release.version} is available"
            is UpdateState.Downloading -> "Downloading ${s.release.version}"
            is UpdateState.Installing -> "Installing ${s.release.version}"
            is UpdateState.Failed -> s.message
        }
        Text(
            status,
            style = MaterialTheme.typography.bodyMedium,
            color = if (s is UpdateState.Failed) MaterialTheme.colorScheme.error else Color.Unspecified,
            minLines = 1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val progress = (s as? UpdateState.Downloading)?.progress
        val busy = s is UpdateState.Checking || s is UpdateState.Downloading || s is UpdateState.Installing
        val barModifier = Modifier.fillMaxWidth().alpha(if (busy) 1f else 0f)
        if (progress != null) {
            LinearProgressIndicator(progress = { progress }, modifier = barModifier)
        } else {
            LinearProgressIndicator(barModifier)
        }
        // The release being offered, downloaded or installed.
        val release = when (s) {
            is UpdateState.Available -> s.release
            is UpdateState.Downloading -> s.release
            is UpdateState.Installing -> s.release
            else -> null
        }
        TextButton(
            onClick = if (release != null) onInstall else onCheck,
            enabled = !busy,
        ) { Text(if (release != null) "Download and install" else "Check for updates") }
        // Below the button, so the controls above stay where they are.
        if (release != null) ReleaseNotes(release)
    }
}

/** A release's notes, when it has any. */
@Composable
private fun ReleaseNotes(release: AppRelease) {
    if (release.notes.isNotEmpty()) Text(release.notes, style = MaterialTheme.typography.bodySmall)
}

/** The startup check found a newer version: install it (progress on the About page) or not now. */
@Composable
internal fun UpdateNotice(updater: AppUpdater, onInstall: () -> Unit) {
    val release = updater.notice ?: return
    UpdateDialog(
        release,
        onInstall = {
            updater.install()
            onInstall()
        },
        onLater = updater::dismissNotice,
    )
}

@Composable
internal fun UpdateDialog(release: AppRelease, onInstall: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Update available") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Version ${release.version}", style = MaterialTheme.typography.bodyMedium)
                ReleaseNotes(release)
            }
        },
        confirmButton = {
            TextButton(onClick = onInstall) { Text("Install") }
        },
        dismissButton = { TextButton(onClick = onLater) { Text("Later") } },
    )
}
