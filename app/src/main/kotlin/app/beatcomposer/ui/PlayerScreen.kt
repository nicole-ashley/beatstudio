package app.beatcomposer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.dp
import app.beatcomposer.core.play.Judgement
import app.beatcomposer.player.PlayMode
import app.beatcomposer.player.PlayerViewModel
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(vm: PlayerViewModel, onBack: () -> Unit) {
    val playfield = vm.playfield ?: return
    var showSettings by remember { mutableStateOf(false) }

    BackHandler { onBack() }
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { vm.onFrame() }
    }

    Column(Modifier.fillMaxSize().background(Palette.background)) {
        // Header
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text(vm.loaded?.title ?: vm.loaded?.sourceName ?: "", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    "Stage ${playfield.stageAt(vm.songSeconds) + 1} of ${playfield.chart.sections.size}  ·  ${formatTime(vm.songSeconds)} / ${formatTime(playfield.lengthSeconds)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(onClick = { showSettings = !showSettings }) { Text(if (showSettings) "Close" else "Settings") }
        }

        if (showSettings) SettingsPanel(vm)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            PlayfieldCanvas(
                playfield = playfield,
                session = vm.session,
                songSeconds = vm.songSeconds,
                frame = vm.frame,
                acceptInput = vm.mode == PlayMode.Play,
                now = vm::now,
                modifier = Modifier.fillMaxSize(),
            )
            if (vm.mode == PlayMode.Play) vm.session?.let { s ->
                if (vm.frame >= 0) {
                    val c = s.counts
                    Column(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalAlignment = Alignment.End) {
                        Text("Combo ${s.combo}", style = MaterialTheme.typography.titleMedium)
                        Text("${(s.accuracy * 100).roundToInt()}%  ·  max ${s.maxCombo}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "P+ ${c[Judgement.PerfectPlus]}  P ${c[Judgement.Perfect]}  G ${c[Judgement.Great]}  M ${c[Judgement.Miss]}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        // Transport
        Slider(
            value = vm.songSeconds.toFloat().coerceIn(0f, playfield.lengthSeconds.toFloat().coerceAtLeast(1f)),
            onValueChange = { vm.seekTo(it.toDouble()) },
            valueRange = 0f..playfield.lengthSeconds.toFloat().coerceAtLeast(1f),
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = vm::restart) { Icon(Icons.Filled.Replay, "Restart") }
            IconButton(onClick = vm::togglePlay) {
                Icon(if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (vm.isPlaying) "Pause" else "Play")
            }
            FilterChip(selected = vm.mode == PlayMode.Watch, onClick = { vm.mode = PlayMode.Watch }, label = { Text("Watch") })
            FilterChip(selected = vm.mode == PlayMode.Play, onClick = { vm.mode = PlayMode.Play; vm.seekTo(vm.songSeconds) }, label = { Text("Play") })
        }
    }
}

@Composable
private fun SettingsPanel(vm: PlayerViewModel) {
    Column(Modifier.fillMaxWidth().background(Palette.surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Music speed", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (r in listOf(0.5, 0.75, 1.0)) {
                FilterChip(selected = vm.rate == r, onClick = { vm.changeRate(r) }, label = { Text("${(r * 100).roundToInt()}%") })
            }
        }
        Text("Sounds", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = vm.metronome, onClick = { vm.metronome = !vm.metronome }, label = { Text("Metronome") })
            FilterChip(selected = vm.hitSounds, onClick = { vm.hitSounds = !vm.hitSounds }, label = { Text("Hit sounds") })
        }
        Text("Audio offset: ${vm.audioOffsetMs} ms (positive if the notes come too early)", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.changeAudioOffset(vm.audioOffsetMs - 10) }) { Text("−10") }
            Slider(
                value = vm.audioOffsetMs.toFloat(),
                onValueChange = { vm.changeAudioOffset(it.roundToInt()) },
                valueRange = -500f..500f,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { vm.changeAudioOffset(vm.audioOffsetMs + 10) }) { Text("+10") }
        }
        Text("Scroll time: ${"%.1f".format(vm.scrollScale)} s at speed 1.0", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = vm.scrollScale.toFloat(),
            onValueChange = { vm.changeScrollScale(it.toDouble()) },
            valueRange = 1f..5f,
            modifier = Modifier.width(320.dp),
        )
    }
}

private fun formatTime(seconds: Double): String {
    val s = seconds.coerceAtLeast(0.0).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}
