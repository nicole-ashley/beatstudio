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
import androidx.compose.foundation.Canvas
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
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
 * The colour editor: every colour of the song's config.json, grouped by where it shows in the game,
 * with a preview of the song select and of the game background.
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
    // The streak level shown in the play area preview.
    var previewLevel by remember { mutableStateOf(0) }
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
            Text("Start from", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { generating = true }) { Text("A colour") }
                vm.artworkUri?.let { cover ->
                    OutlinedButton(onClick = {
                        scope.launch {
                            val base = withContext(Dispatchers.IO) { coverColour(context, cover) }
                            if (base != null) vm.changeColours(SongColours.fromBase(base)) else vm.message = "Could not read the cover"
                        }
                    }) { Text("The cover") }
                }
                OutlinedButton(onClick = { pickConfig.launch(arrayOf("application/json", "*/*")) }) { Text("A config.json") }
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

            // Our own grouping, by where each colour shows up in the game (config.json keys in comments).
            // The song list, previewed with the same card as the export page.
            SectionCard("Menu") {
                SongPreviewCard(
                    title = vm.loaded?.title?.takeUnless { it == "New chart" } ?: "Song title",
                    artist = vm.loaded?.artist ?: "Artist",
                    difficulty = vm.songDifficulty,
                    deluxe = vm.deluxe,
                    cover = vm.artworkUri,
                    facts = "",
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)),
                    colours = c,
                )
                GradientGroup("Background", c.gradient, linear = false, onPick = { i, title -> // ColorGradient
                    picking = ColourPick("Menu $title", c.gradient[i].colour, false) { v -> set(c.copy(gradient = c.gradient.withColour(i, v!!))) }
                }, onCount = { set(c.copy(gradient = c.gradient.resized(it))) })
            }

            // The play area, with the colours of one streak level.
            val levelCount = vm.songDifficulty.multiplierLevels
            val shownStreaks = c.forLevels(maxOf(levelCount, c.streaks.size)).streaks
            SectionCard("While playing") {
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    Text("Streak", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    (0 until levelCount).forEach { i ->
                        TextButton(onClick = { previewLevel = i }) {
                            Text("${i + 1}", color = if (i == previewLevel.coerceAtMost(levelCount - 1)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                PlayAreaPreview(c, shownStreaks[previewLevel.coerceAtMost(levelCount - 1)])
                GradientGroup("Background", c.gradientInGame, linear = true, onPick = { i, title -> // ColorGradientInGame
                    picking = ColourPick("While playing $title", c.gradientInGame[i].colour, false) { v -> set(c.copy(gradientInGame = c.gradientInGame.withColour(i, v!!))) }
                }, onCount = { set(c.copy(gradientInGame = c.gradientInGame.resized(it))) })
            }

            SectionCard("Song disc") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Swatch("Main", c.base, Modifier.weight(1f)) { picking = ColourPick("Disc: main", it, false) { v -> set(c.copy(base = v!!)) } } // BaseColor
                    Swatch("Shade", c.dark, Modifier.weight(1f)) { picking = ColourPick("Disc: shade", it, false) { v -> set(c.copy(dark = v!!)) } } // DarkColor
                    Spacer(Modifier.weight(1f))
                }
            }

            // StreakConfig: one entry per multiplier level of the difficulty (Normal 3, Hard 4, Extreme 5).
            // Levels beyond the difficulty's are kept, so changing the difficulty loses nothing.
            val levels = vm.songDifficulty.multiplierLevels
            val allStreaks = c.forLevels(maxOf(levels, c.streaks.size)).streaks
            SectionCard("Streak levels", note = "${vm.songDifficulty.name} has $levels multiplier levels.") {
                allStreaks.take(levels).forEachIndexed { i, s ->
                    val level = "Level ${i + 1}"
                    fun put(n: StreakColours) = set(c.copy(streaks = allStreaks.toMutableList().also { it[i] = n }))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GroupTitle(level, Modifier.weight(1f))
                        Text("White perfect text", style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.size(6.dp))
                        Switch(checked = s.invertPerfectBar, onCheckedChange = { put(s.copy(invertPerfectBar = it)) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Swatch("Note inside", s.glow, Modifier.weight(1f)) { picking = ColourPick("$level: inside of notes", it, false) { v -> put(s.copy(glow = v!!)) } }
                        Swatch("Perfect bar", s.perfectBar, Modifier.weight(1f)) { picking = ColourPick("$level: perfect bar", it, false) { v -> put(s.copy(perfectBar = v!!)) } }
                        Swatch("Side sparkles", s.vfx, Modifier.weight(1f)) { picking = ColourPick("$level: sparkles at the track sides", it, false) { v -> put(s.copy(vfx = v!!)) } }
                    }
                }
            }

            SectionCard("Details", note = "Lane glow and effects are optional: None keeps the game's own.") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Swatch("Stage marker edge", c.checkpointOutline, Modifier.weight(1f)) { picking = ColourPick("Stage marker edge", it, false) { v -> set(c.copy(checkpointOutline = v!!)) } } // CheckpointOutlineColour
                    Swatch("Lane glow", c.trackIntensityGlow, Modifier.weight(1f)) { picking = ColourPick("Lane glow", it, true) { v -> set(c.copy(trackIntensityGlow = v)) } } // TrackIntensityGlow
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Swatch("Effects", c.vfx, Modifier.weight(1f)) { picking = ColourPick("Effects", it, true) { v -> set(c.copy(vfx = v)) } } // VFXColor
                    Swatch("Effects, second", c.vfxAlternative, Modifier.weight(1f)) { picking = ColourPick("Effects, second colour", it, true) { v -> set(c.copy(vfxAlternative = v)) } } // VFXAlternativeColor
                }
            }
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

/**
 * A sketch of the play area: the in-game background, three lanes with notes (inside colour of
 * [streak]), the perfect bar, sparkles at the track sides, the lane glow and stage marker edge.
 */
@Composable
private fun PlayAreaPreview(c: SongColours, streak: StreakColours) {
    Box(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(12.dp)).background(gameBackground(c))) {
        Canvas(Modifier.matchParentSize()) {
            val trackW = size.width * 0.62f
            val left = (size.width - trackW) / 2
            val laneW = trackW / 3
            val barY = size.height * 0.78f
            // Lanes, and the lane glow along the track edges when it is set.
            for (i in 0 until 3) drawRect(Color.White.copy(alpha = if (i % 2 == 0) 0.10f else 0.05f), Offset(left + i * laneW, 0f), Size(laneW, size.height))
            val edge = c.trackIntensityGlow?.let(::rgb) ?: Color.White.copy(alpha = 0.5f)
            drawLine(edge, Offset(left, 0f), Offset(left, size.height), strokeWidth = 3.dp.toPx())
            drawLine(edge, Offset(left + trackW, 0f), Offset(left + trackW, size.height), strokeWidth = 3.dp.toPx())
            // A stage marker across the track.
            val markerY = size.height * 0.22f
            drawLine(rgb(c.checkpointOutline), Offset(left, markerY), Offset(left + trackW, markerY), strokeWidth = 2.dp.toPx())
            // Notes: white tiles with the streak's inside colour.
            val tileH = laneW * 0.42f
            listOf(0 to 0.35f, 2 to 0.5f, 1 to 0.64f).forEach { (lane, y) ->
                val tl = Offset(left + lane * laneW + laneW * 0.1f, size.height * y)
                val ts = Size(laneW * 0.8f, tileH)
                drawRoundRect(Color.White, tl, ts, CornerRadius(6.dp.toPx()))
                drawRoundRect(rgb(streak.glow), tl + Offset(ts.width * 0.2f, ts.height * 0.25f), Size(ts.width * 0.6f, ts.height * 0.5f), CornerRadius(4.dp.toPx()))
            }
            // The perfect bar.
            drawRect(rgb(streak.perfectBar), Offset(left, barY - 9.dp.toPx()), Size(trackW, 18.dp.toPx()))
            // Sparkles at the track sides.
            listOf(0.15f, 0.4f, 0.6f, 0.85f).forEachIndexed { i, y ->
                val r = (if (i % 2 == 0) 3f else 2f).dp.toPx()
                drawCircle(rgb(streak.vfx), r, Offset(left - 10.dp.toPx(), size.height * y))
                drawCircle(rgb(streak.vfx), r, Offset(left + trackW + 10.dp.toPx(), size.height * (1 - y)))
            }
        }
        Text(
            "PERFECT",
            color = if (streak.invertPerfectBar) Color.White else Color.Black.copy(alpha = 0.75f),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(BiasAlignment(0f, 0.56f)),
        )
    }
}

/** A top-level group of the editor: a card with a title (and an optional note). */
@Composable
private fun SectionCard(title: String, note: String? = null, content: @Composable () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            content()
        }
    }
}

/** A group inside a [SectionCard]: smaller, in the accent colour. */
@Composable
private fun GroupTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = modifier)
}

/** The gradient runs from the centre (or the top) out: name its colours that way. */
private fun bandName(i: Int, count: Int, linear: Boolean) = when (i) {
    0 -> if (linear) "Top" else "Centre"
    count - 1 -> if (linear) "Bottom" else "Edge"
    else -> if (count == 3) "Middle" else "Middle $i"
}

/** A gradient: a strip showing it, then its colours side by side, with − and + to change how many. */
@Composable
private fun GradientGroup(title: String, stops: List<ColourStop>, linear: Boolean, onPick: (Int, String) -> Unit, onCount: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        GroupTitle(title, Modifier.weight(1f))
        TextButton(onClick = { onCount(stops.size - 1) }, enabled = stops.size > 2) { Text("−") }
        TextButton(onClick = { onCount(stops.size + 1) }, enabled = stops.size < 8) { Text("+") }
    }
    val sorted = stops.sortedBy { it.time }.map { it.time.toFloat() to rgb(it.colour) }.toTypedArray()
    Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(Brush.horizontalGradient(*sorted)))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        stops.forEachIndexed { i, s ->
            val name = bandName(i, stops.size, linear)
            Swatch(name, s.colour, Modifier.width(76.dp)) { onPick(i, "$title: ${name.lowercase()}") }
        }
    }
}

/** A colour as a tile: a big swatch, its name and hex code; tap to change it. */
@Composable
private fun Swatch(label: String, colour: Int?, modifier: Modifier = Modifier, onClick: (Int?) -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).clickable { onClick(colour) }.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val shape = RoundedCornerShape(10.dp)
        val tile = Modifier.fillMaxWidth().height(36.dp).clip(shape)
        if (colour != null) Box(tile.background(rgb(colour)).border(1.dp, Color.White.copy(alpha = 0.25f), shape))
        else Box(tile.border(1.dp, Color.Gray, shape))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Text(colour?.let { "#" + SongColours.hex(it) } ?: "none", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
