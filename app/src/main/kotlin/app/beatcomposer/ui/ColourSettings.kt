package app.beatcomposer.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.beatcomposer.core.export.SongColours
import app.beatcomposer.player.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A few starting points, like the colours of the game's own songs. */
private val PRESETS = listOf(0xC62032, 0xE8890C, 0xF2C230, 0x3FA55B, 0x1F8A8A, 0x1E6FB8, 0x24445A, 0x5B3FA8, 0xB0358C, 0x944F1F, 0x5F6C47, 0x333B48)

private fun rgb(c: Int) = Color(0xFF000000.toInt() or c)

/** Project settings: the song's colours, written to the song folder's config.json by the export. */
@Composable
fun ColourSettings(vm: PlayerViewModel) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    val pickConfig = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val colours = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }?.let(SongColours::parseConfig)
            }.getOrNull()
            if (colours != null) vm.changeColours(colours) else vm.message = "No colours found in that file"
        }
    }
    val colours = vm.songColours
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(songBackground(colours)).border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape))
        Text(
            if (colours == null) "Colours: game default" else "Colours: #${SongColours.hex(colours.base)}",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { editing = true }) { Text("Change") }
    }
    if (editing) {
        ColourDialog(
            vm,
            initial = colours?.base ?: PRESETS.first(),
            onImport = { editing = false; pickConfig.launch(arrayOf("application/json", "*/*")) },
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun ColourDialog(vm: PlayerViewModel, initial: Int, onImport: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(0xFF000000.toInt() or initial, it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }
    val base = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)) and 0xFFFFFF
    fun set(c: Int) {
        val f = FloatArray(3)
        android.graphics.Color.colorToHSV(0xFF000000.toInt() or c, f)
        hue = f[0]; sat = f[1]; value = f[2]
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Song colours") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(12.dp)).background(songBackground(SongColours.fromBase(base))))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in PRESETS) {
                        Box(Modifier.size(30.dp).clip(CircleShape).background(rgb(c)).clickable { set(c) })
                    }
                }
                Text("Hue", style = MaterialTheme.typography.labelMedium)
                Slider(value = hue, onValueChange = { hue = it }, valueRange = 0f..360f)
                Text("Strength", style = MaterialTheme.typography.labelMedium)
                Slider(value = sat, onValueChange = { sat = it }, valueRange = 0f..1f)
                Text("Brightness", style = MaterialTheme.typography.labelMedium)
                Slider(value = value, onValueChange = { value = it }, valueRange = 0.15f..1f)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.artworkUri?.let { cover ->
                        OutlinedButton(onClick = {
                            scope.launch { withContext(Dispatchers.IO) { coverColour(context, cover) }?.let(::set) }
                        }) { Text("From cover") }
                    }
                    OutlinedButton(onClick = onImport) { Text("Import config.json") }
                }
                Text(
                    "The other colours (in game, streaks) are made from this one. For full control, make a config.json " +
                        "with the community config editor and import it.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(onClick = { vm.changeColours(SongColours.fromBase(base)); onDismiss() }) { Text("Use") } },
        dismissButton = {
            Row {
                TextButton(onClick = { vm.changeColours(null); onDismiss() }) { Text("Game default") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** The cover's main colour: the average of its more colourful pixels, from a small copy of it. */
private fun coverColour(context: android.content.Context, uri: Uri): Int? = runCatching {
    val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 16 }) } ?: return null
    var r = 0.0; var g = 0.0; var b = 0.0; var weight = 0.0
    val hsv = FloatArray(3)
    for (y in 0 until bmp.height) for (x in 0 until bmp.width) {
        val p = bmp.getPixel(x, y)
        android.graphics.Color.colorToHSV(p, hsv)
        // Grey, black and white pixels count little.
        val w = (hsv[1] * hsv[2]).toDouble().let { it * it } + 0.01
        r += w * ((p shr 16) and 0xFF); g += w * ((p shr 8) and 0xFF); b += w * (p and 0xFF); weight += w
    }
    bmp.recycle()
    if (weight == 0.0) null else ((r / weight).toInt() shl 16) or ((g / weight).toInt() shl 8) or (b / weight).toInt()
}.getOrNull()
