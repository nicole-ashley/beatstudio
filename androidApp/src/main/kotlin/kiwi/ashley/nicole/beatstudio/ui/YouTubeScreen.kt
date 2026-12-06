package kiwi.ashley.nicole.beatstudio.ui

import kiwi.ashley.nicole.beatstudio.platform.toImageBitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kiwi.ashley.nicole.beatstudio.platform.DownloadedVideo
import kiwi.ashley.nicole.beatstudio.platform.VideoResult
import kiwi.ashley.nicole.beatstudio.online.YouTubeViewModel

/**
 * Start a project from a YouTube Music search: tap a song to hear a preview, confirm it, and its
 * audio becomes the music and its cover the project's cover.
 */
@Composable
fun YouTubeScreen(vm: YouTubeViewModel, onDownloaded: (DownloadedVideo) -> Unit, onBack: () -> Unit) {
    val leave = {
        vm.stopPreview()
        onBack()
    }
    BackHandler {
        if (vm.downloading != null) vm.cancelDownload() else leave()
    }
    // Leaving the page (or the app) stops the preview.
    DisposableEffect(Unit) { onDispose { vm.stopPreview() } }
    val focus = LocalFocusManager.current
    val busy = vm.downloading != null

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Search YouTube Music", style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = vm.query,
                onValueChange = { vm.query = it },
                label = { Text("Song or artist") },
                singleLine = true,
                enabled = !busy,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focus.clearFocus()
                    vm.search()
                }),
                trailingIcon = {
                    IconButton(onClick = { focus.clearFocus(); vm.search() }, enabled = !busy) { Icon(Icons.Filled.Search, "Search") }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Tap a song to preview it.",
                style = MaterialTheme.typography.bodySmall,
            )
            vm.error?.let { Text(it, color = Palette.miss, style = MaterialTheme.typography.bodyMedium) }
            if (vm.searching) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Searching...")
                }
            }
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(vm.results, key = { it.url }) { video ->
                val isSelected = vm.selected == video
                ResultRow(
                    vm, video,
                    selected = isSelected,
                    playing = isSelected && vm.previewing,
                    loading = isSelected && vm.previewLoading,
                    enabled = !busy,
                    onTap = { vm.tap(video) },
                    onUse = { vm.download(video, onDownloaded) },
                )
            }
            if (vm.hasMore) {
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (vm.loadingMore) CircularProgressIndicator(Modifier.padding(8.dp).size(20.dp), strokeWidth = 2.dp)
                        else TextButton(onClick = vm::loadMore) { Text("More results") }
                    }
                }
            }
        }
    }
    vm.downloading?.let { DownloadDialog(it, vm.progress, vm::cancelDownload) }
}

/** The download, over the page: it cannot be dismissed, only cancelled. */
@Composable
private fun DownloadDialog(video: VideoResult, progress: Float, onCancel: () -> Unit) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(shape = RoundedCornerShape(24.dp), color = Palette.surfaceHigh) {
            Column(Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Downloading", style = MaterialTheme.typography.titleLarge)
                Text(video.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (progress > 0f && progress <= 1f) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (progress > 0f && progress <= 1f) "${(progress * 100).toInt()}%" else "",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCancel) { Text("Cancel") }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(
    vm: YouTubeViewModel,
    video: VideoResult,
    selected: Boolean,
    playing: Boolean,
    loading: Boolean,
    enabled: Boolean,
    onTap: () -> Unit,
    onUse: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (selected) Palette.accent.copy(alpha = 0.18f) else Palette.surface, RoundedCornerShape(12.dp)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onTap)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val url = video.thumbnailUrl
            val cached = remember(url) { url?.let(vm::cachedThumbnail)?.toImageBitmap() }
            val image by produceState(cached, url) {
                if (value == null && url != null) value = vm.thumbnail(url)?.toImageBitmap()
            }
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(Palette.surfaceHigh), contentAlignment = Alignment.Center) {
                image?.let {
                    Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                // Over the selected cover: what a tap does now.
                if (selected) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                        when {
                            loading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
                            playing -> Icon(Icons.Filled.Stop, "Stop the preview", tint = Color.White)
                            else -> Icon(Icons.Filled.PlayArrow, "Play a preview", tint = Color.White)
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(video.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val details = listOfNotNull(video.channel, video.durationSeconds.takeIf { it > 0 }?.let(::duration))
                if (details.isNotEmpty()) {
                    Text(
                        details.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall,
                        color = Palette.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (selected) {
            Button(
                onClick = onUse,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
            ) { Text("Use this song") }
        }
    }
}

private fun duration(seconds: Long): String =
    if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
