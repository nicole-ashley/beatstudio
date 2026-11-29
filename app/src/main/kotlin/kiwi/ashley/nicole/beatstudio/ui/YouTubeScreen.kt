package kiwi.ashley.nicole.beatstudio.ui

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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.online.DownloadedVideo
import kiwi.ashley.nicole.beatstudio.online.VideoResult
import kiwi.ashley.nicole.beatstudio.online.YouTubeViewModel

/**
 * Start a project from a YouTube search: pick a video, and its audio becomes the music and its
 * thumbnail the cover.
 */
@Composable
fun YouTubeScreen(vm: YouTubeViewModel, onDownloaded: (DownloadedVideo) -> Unit, onBack: () -> Unit) {
    BackHandler {
        if (vm.downloading != null) vm.cancelDownload() else onBack()
    }
    val focus = LocalFocusManager.current
    val busy = vm.downloading != null

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Search YouTube", style = MaterialTheme.typography.titleMedium)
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !vm.songs, onClick = { vm.changeSongs(false) }, enabled = !busy, label = { Text("Videos") })
                FilterChip(selected = vm.songs, onClick = { vm.changeSongs(true) }, enabled = !busy, label = { Text("Songs") })
            }
            Text(
                "Pick a video: its audio becomes the music and its thumbnail the cover. " +
                    "Songs searches YouTube Music, with square album covers.",
                style = MaterialTheme.typography.bodySmall,
            )
            vm.downloading?.let { DownloadCard(it, vm.progress, vm::cancelDownload) }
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
                ResultRow(vm, video, square = vm.songs, enabled = !busy) {
                    vm.download(video, onDownloaded)
                }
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
}

@Composable
private fun DownloadCard(video: VideoResult, progress: Float, onCancel: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Downloading ${video.name}", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (progress in 0f..1f && progress > 0f) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}

@Composable
private fun ResultRow(vm: YouTubeViewModel, video: VideoResult, square: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Palette.surface, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val url = video.thumbnailUrl
        val image by produceState(url?.let(vm::cachedThumbnail), url) {
            if (value == null && url != null) value = vm.thumbnail(url)
        }
        val size = if (square) Modifier.size(64.dp) else Modifier.size(width = 112.dp, height = 63.dp)
        Box(size.clip(RoundedCornerShape(8.dp)).background(Palette.surfaceHigh)) {
            image?.let {
                Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(video.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val details = listOfNotNull(video.channel, video.durationSeconds.takeIf { it > 0 }?.let(::duration))
            if (details.isNotEmpty()) {
                Text(details.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = Palette.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun duration(seconds: Long): String =
    if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
