package app.beatcomposer.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.ui.graphics.Brush
import app.beatcomposer.core.export.ColourStop
import app.beatcomposer.core.export.StreakColours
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

/** Project settings: the song's colours in one line; Edit opens the colour editor. */
@Composable
fun ColourSettings(vm: PlayerViewModel, onOpenColours: () -> Unit) {
    val colours = vm.songColours
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(songBackground(colours)).border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape))
        Text(if (colours == null) "Colours: game default" else "Colours", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onOpenColours) { Text("Edit") }
    }
}

/**
 * The colour editor: every colour of the song's config.json, in the same groups as the community
 * config editor, with a preview of the song select and of the game background.
 */
@Composable
fun ColourEditorScreen(vm: PlayerViewModel, onBack: () -> Unit) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickConfig = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val colours = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }?.let(SongColours::parseConfig)
            }.getOrNull()
            if (colours != null) vm.changeColours(colours) else vm.message = "No colours found in that file"
        }
    }
    // The colour being picked: a title, its current value, whether it may be empty, and where it goes.
    var picking by remember { mutableStateOf<ColourPick?>(null) }
    var generating by remember { mutableStateOf(false) }
    val c = vm.songColours

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Song colours", style = MaterialTheme.typography.titleMedium)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Previews: the song select (menu gradient) and the background while playing.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PreviewBox("Menu", songBackground(c), Modifier.weight(1f))
                PreviewBox("In game", gameBackground(c), Modifier.weight(1f))
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { generating = true }) { Text("From a colour") }
                vm.artworkUri?.let { cover ->
                    OutlinedButton(onClick = {
                        scope.launch {
                            val base = withContext(Dispatchers.IO) { coverColour(context, cover) }
                            if (base != null) vm.changeColours(SongColours.fromBase(base)) else vm.message = "Could not read the cover"
                        }
                    }) { Text("From cover") }
                }
                OutlinedButton(onClick = { pickConfig.launch(arrayOf("application/json", "*/*")) }) { Text("Import config.json") }
                if (c != null) OutlinedButton(onClick = { vm.changeColours(null) }) { Text("Game default") }
            }
            if (c == null) {
                Text(
                    "The song uses the game's default colours, and the export writes no config.json. " +
                        "Start from a colour, the cover or a config.json to set your own.",
                    style = MaterialTheme.typography.bodySmall,
                )
                return@Column
            }
            fun set(new: SongColours) = vm.changeColours(new)

            // Our own grouping, by where each colour shows up in the game (config.json keys in brackets).
            Section("Backgrounds")
            GradientSection("Song list", c.gradient, onPick = { i, title -> // ColorGradient
                picking = ColourPick(title, c.gradient[i].colour, false) { v -> set(c.copy(gradient = c.gradient.withColour(i, v!!))) }
            }, onCount = { set(c.copy(gradient = c.gradient.resized(it))) })
            GradientSection("While playing", c.gradientInGame, onPick = { i, title -> // ColorGradientInGame
                picking = ColourPick(title, c.gradientInGame[i].colour, false) { v -> set(c.copy(gradientInGame = c.gradientInGame.withColour(i, v!!))) }
            }, onCount = { set(c.copy(gradientInGame = c.gradientInGame.resized(it))) })

            Section("Song disc")
            ColourRow("Main", c.base) { picking = ColourPick("Disc: main", it, false) { v -> set(c.copy(base = v!!)) } } // BaseColor
            ColourRow("Shade", c.dark) { picking = ColourPick("Disc: shade", it, false) { v -> set(c.copy(dark = v!!)) } } // DarkColor

            Section("Streak levels") // StreakConfig
            c.streaks.forEachIndexed { i, s ->
                val level = "Level ${i + 1}"
                Text(level, style = MaterialTheme.typography.labelLarge)
                fun put(n: StreakColours) = set(c.copy(streaks = c.streaks.toMutableList().also { it[i] = n }))
                ColourRow("Glow around notes", s.glow) { picking = ColourPick("$level: glow around notes", it, false) { v -> put(s.copy(glow = v!!)) } }
                ColourRow("Perfect line", s.perfectBar) { picking = ColourPick("$level: perfect line", it, false) { v -> put(s.copy(perfectBar = v!!)) } }
                ColourRow("Effects", s.vfx) { picking = ColourPick("$level: effects", it, false) { v -> put(s.copy(vfx = v!!)) } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Flip the perfect line", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = s.invertPerfectBar, onCheckedChange = { put(s.copy(invertPerfectBar = it)) })
                }
            }

            Section("Details")
            ColourRow("Stage marker edge", c.checkpointOutline) { picking = ColourPick("Stage marker edge", it, false) { v -> set(c.copy(checkpointOutline = v!!)) } } // CheckpointOutlineColour
            ColourRow("Lane glow", c.trackIntensityGlow) { picking = ColourPick("Lane glow", it, true) { v -> set(c.copy(trackIntensityGlow = v)) } } // TrackIntensityGlow
            ColourRow("Effects", c.vfx) { picking = ColourPick("Effects", it, true) { v -> set(c.copy(vfx = v)) } } // VFXColor
            ColourRow("Effects, second colour", c.vfxAlternative) { picking = ColourPick("Effects, second colour", it, true) { v -> set(c.copy(vfxAlternative = v)) } } // VFXAlternativeColor
            Spacer(Modifier.height(24.dp))
        }
    }
    picking?.let { p ->
        ColourPickerDialog(p.title, p.initial ?: c?.base ?: PRESETS.first(), allowNone = p.optional, onDone = { v -> p.apply(v); picking = null }, onDismiss = { picking = null })
    }
    if (generating) {
        ColourPickerDialog(
            "Make every colour from",
            c?.base ?: PRESETS.first(),
            allowNone = false,
            note = "This replaces all the song's colours.",
            onDone = { v -> vm.changeColours(SongColours.fromBase(v!!)); generating = false },
            onDismiss = { generating = false },
        )
    }
}

/** A colour field being edited; [apply] gets null for "none" (only when [optional]). */
private class ColourPick(val title: String, val initial: Int?, val optional: Boolean, val apply: (Int?) -> Unit)

private fun List<ColourStop>.withColour(i: Int, colour: Int) = toMutableList().also { it[i] = it[i].copy(colour = colour) }

/** The same colours spread evenly over 0..1, with one more (a copy of the last) or one fewer. */
private fun List<ColourStop>.resized(count: Int): List<ColourStop> {
    val colours = map { it.colour }.toMutableList()
    while (colours.size < count) colours += colours.lastOrNull() ?: 0x808080
    while (colours.size > count) colours.removeAt(colours.size - 1)
    return colours.mapIndexed { i, c -> ColourStop(c, if (count == 1) 0.0 else i.toDouble() / (count - 1)) }
}

/** The gradient behind the notes while playing (the in-game gradient, top to bottom). */
private fun gameBackground(colours: SongColours?): Brush {
    val stops = colours?.gradientInGame?.sortedBy { it.time }?.map { it.time.toFloat() to rgb(it.colour) }
    if (stops == null || stops.size < 2) return Brush.verticalGradient(listOf(Color(0xFF1B2A3A), Color(0xFF0E1620)))
    return Brush.verticalGradient(*stops.toTypedArray())
}

@Composable
private fun PreviewBox(label: String, brush: Brush, modifier: Modifier) {
    Box(modifier.height(120.dp).clip(RoundedCornerShape(12.dp)).background(brush), contentAlignment = Alignment.BottomStart) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(8.dp))
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(4.dp))
    Text(title, style = MaterialTheme.typography.titleSmall)
}

/** The gradient runs from the centre out: name its colours that way. */
private fun bandName(i: Int, count: Int) = when (i) {
    0 -> "Centre"
    count - 1 -> "Edge"
    else -> if (count == 3) "Middle" else "Middle ${i}"
}

@Composable
private fun GradientSection(title: String, stops: List<ColourStop>, onPick: (Int, String) -> Unit, onCount: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = { onCount(stops.size - 1) }, enabled = stops.size > 2) { Text("−") }
        TextButton(onClick = { onCount(stops.size + 1) }, enabled = stops.size < 8) { Text("+") }
    }
    stops.forEachIndexed { i, s -> ColourRow(bandName(i, stops.size), s.colour) { onPick(i, "$title: ${bandName(i, stops.size).lowercase()}") } }
}

/** One colour field: its name, a swatch and its hex code; tap to change it. */
@Composable
private fun ColourRow(label: String, colour: Int?, onClick: (Int?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onClick(colour) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val swatch = Modifier.size(26.dp).clip(CircleShape)
        if (colour != null) Box(swatch.background(rgb(colour))) else Box(swatch.border(1.dp, Color.Gray, CircleShape))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(colour?.let { "#" + SongColours.hex(it) } ?: "none", style = MaterialTheme.typography.bodySmall)
    }
}

/** Picks one colour: presets, hue/strength/brightness and a hex code; "None" when [allowNone]. */
@Composable
private fun ColourPickerDialog(
    title: String,
    initial: Int,
    allowNone: Boolean,
    note: String? = null,
    onDone: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(0xFF000000.toInt() or initial, it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }
    val colour = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)) and 0xFFFFFF
    var hexText by remember { mutableStateOf(SongColours.hex(initial)) }
    fun set(c: Int) {
        val f = FloatArray(3)
        android.graphics.Color.colorToHSV(0xFF000000.toInt() or c, f)
        hue = f[0]; sat = f[1]; value = f[2]
        hexText = SongColours.hex(c)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).background(rgb(colour)))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (p in PRESETS) Box(Modifier.size(28.dp).clip(CircleShape).background(rgb(p)).clickable { set(p) })
                }
                Text("Hue", style = MaterialTheme.typography.labelMedium)
                Slider(value = hue, onValueChange = { hue = it; hexText = SongColours.hex(android.graphics.Color.HSVToColor(floatArrayOf(it, sat, value))) }, valueRange = 0f..360f)
                Text("Strength", style = MaterialTheme.typography.labelMedium)
                Slider(value = sat, onValueChange = { sat = it; hexText = SongColours.hex(android.graphics.Color.HSVToColor(floatArrayOf(hue, it, value))) }, valueRange = 0f..1f)
                Text("Brightness", style = MaterialTheme.typography.labelMedium)
                Slider(value = value, onValueChange = { value = it; hexText = SongColours.hex(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, it))) }, valueRange = 0f..1f)
                OutlinedTextField(
                    hexText,
                    { t -> hexText = t.trim().removePrefix("#").take(6); SongColours.colour(hexText)?.let(::set) },
                    label = { Text("Hex") },
                    singleLine = true,
                    isError = SongColours.colour(hexText) == null,
                )
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(colour) }) { Text("OK") } },
        dismissButton = {
            Row {
                if (allowNone) TextButton(onClick = { onDone(null) }) { Text("None") }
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
