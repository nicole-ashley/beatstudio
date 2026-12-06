package kiwi.ashley.nicole.beatstudio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kotlin.math.roundToInt

/** A delay in ms with fine buttons on each side of a slider ([lower] and [higher] label them). */
@Composable
internal fun DelaySlider(
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    step: Int = 10,
    lower: String = "−$step",
    higher: String = "+$step",
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange(value - step) }) { Text(lower) }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onChange(value + step) }) { Text(higher) }
    }
}

/** The audio delay of the output in use, with the way to the calibration (editor settings, tempo page). */
@Composable
internal fun AudioDelaySetting(vm: PlayerViewModel, onCalibrate: () -> Unit) {
    Text("Audio delay (${vm.outputDevice.name}): ${vm.audioDelayMs} ms", style = MaterialTheme.typography.labelLarge)
    DelaySlider(vm.audioDelayMs, PlayerViewModel.AUDIO_DELAY_RANGE, vm::changeAudioDelay)
    OutlinedButton(onClick = onCalibrate, modifier = Modifier.fillMaxWidth()) { Text("Calibrate") }
    FilterChip(
        selected = vm.showSyncDiagnostics,
        onClick = { vm.changeShowSyncDiagnostics(!vm.showSyncDiagnostics) },
        label = { Text("Sync diagnostics") },
    )
}

/**
 * Audio delay calibration: a 120 BPM metronome clicks and vibrates; move the vibration sooner or
 * later until both come together (a longer delay plays the click earlier, so the vibration
 * comes later after it). Kept for the output device in use as it changes.
 */
@Composable
fun AudioDelayScreen(vm: PlayerViewModel, onDone: () -> Unit) {
    BackHandler { onDone() }
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        vm.enterCalibration()
        onDispose {
            vm.leaveCalibration()
            view.keepScreenOn = false
        }
    }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { vm.onCalibrationFrame() }
    }

    Column(Modifier.fillMaxSize().background(Palette.backdrop)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Audio delay calibration", style = MaterialTheme.typography.titleMedium)
                Text(vm.outputDevice.name, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            TextButton(onClick = onDone) { Text("Done") }
        }

        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Headphones and speakers play sound a little late, Bluetooth most. The app makes up " +
                    "for it with this delay, kept for each output. Move the vibration until it comes " +
                    "with each click.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth(),
            )
            BeatLights(vm.calibrationBeat)
            Text("${vm.audioDelayMs} ms", style = MaterialTheme.typography.displaySmall)
            DelaySlider(vm.audioDelayMs, PlayerViewModel.AUDIO_DELAY_RANGE, vm::changeAudioDelay, step = 5, lower = "Vibrate sooner", higher = "Vibrate later")
        }
    }
}

/** Four lights, one per beat of the bar; the one playing now is lit, the first of the bar in the accent colour. */
@Composable
private fun BeatLights(beat: Int) {
    val lit = if (beat >= 0) Math.floorMod(beat, PlayerViewModel.BEATS_PER_BAR) else -1
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        for (i in 0 until PlayerViewModel.BEATS_PER_BAR) {
            val on = if (i == 0) Palette.accent else Palette.onSurface
            Box(Modifier.size(20.dp).background(if (i == lit) on else Palette.surface, CircleShape))
        }
    }
}
