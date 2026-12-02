package kiwi.ashley.nicole.beatstudio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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

/** The audio delay of the output in use, set by hand or by calibration (editor settings). */
@Composable
internal fun AudioDelaySetting(vm: PlayerViewModel, onCalibrate: () -> Unit) {
    val range = PlayerViewModel.AUDIO_DELAY_RANGE
    Text("Audio delay (${vm.outputDevice.name}): ${vm.audioDelayMs} ms", style = MaterialTheme.typography.labelLarge)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { vm.changeAudioDelay(vm.audioDelayMs - 10) }) { Text("−10") }
        Slider(
            value = vm.audioDelayMs.toFloat(),
            onValueChange = { vm.changeAudioDelay(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { vm.changeAudioDelay(vm.audioDelayMs + 10) }) { Text("+10") }
    }
    OutlinedButton(onClick = onCalibrate, modifier = Modifier.fillMaxWidth()) { Text("Calibrate") }
}

/**
 * Audio delay calibration: tap along a 120 BPM metronome (click and vibration) until the taps
 * line up with it. The delay is the average over the last bar of taps, kept for the output device.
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
    val measured = vm.calibratedDelayMs

    Column(Modifier.fillMaxSize().background(Palette.backdrop)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Audio delay calibration", style = MaterialTheme.typography.titleMedium)
                Text(vm.outputDevice.name, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            TextButton(
                onClick = {
                    vm.saveCalibration()
                    onDone()
                },
                enabled = measured != null,
            ) { Text("Save") }
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Tap on every beat until your taps line up with the clicks and vibrations.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth(),
            )
            BeatLights(vm.calibrationBeat)
            Text(measured?.let { "$it ms" } ?: "–", style = MaterialTheme.typography.displaySmall)
            Text("Last 4 taps", style = MaterialTheme.typography.labelMedium)
            Text(
                if (vm.audioDelaySet) "Saved: ${vm.audioDelayMs} ms" else "Not calibrated",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.weight(1f))
            TapButton(vm.calibrationTapCount, onTap = vm::calibrationTap)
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
