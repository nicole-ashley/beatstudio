package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import kiwi.ashley.nicole.beatstudio.player.coverColour
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kiwi.ashley.nicole.beatstudio.core.export.ColourStop
import kiwi.ashley.nicole.beatstudio.core.export.StreakColours
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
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
        fun set(new: SongColours) = vm.changeColours(new)
        // Lazy: only the sections on screen are built when the page opens.
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        if (c != null) OutlinedButton(onClick = { vm.changeColours(null) }) { Text("No colours") }
                    }
                }
            }
            if (c == null) {
                item {
                    Text(
                        "The song has no colours of its own: the game uses its default colours, and the export writes a config.json without colours. " +
                            "Start from a colour, the cover or a config.json to set your own.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                // Our own grouping, by where each colour shows up in the game (config.json keys in comments).
                // The song list, previewed with the same card as the export page.
                item {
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
                            // Reach the edge colour at the corners, so the whole gradient shows.
                            fullGradient = true,
                        )
                        Text(
                            "The results screen after the song uses these colours too, from top to bottom.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        GradientGroup("Background", c.gradient, linear = false, onPick = { i, title -> // ColorGradient
                            picking = ColourPick("Menu $title", c.gradient[i].colour, false) { v -> set(c.copy(gradient = c.gradient.withColour(i, v!!))) }
                        }, onCount = { set(c.copy(gradient = c.gradient.resized(it))) })
                    }
                }

                // The play area, with the colours of one streak level.
                item {
                    val levelCount = vm.songDifficulty.multiplierLevels
                    val shownStreaks = c.forLevels(maxOf(levelCount, c.streaks.size)).streaks
                    SectionCard("While playing") {
                        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                            Text("Multiplier", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            (0 until levelCount).forEach { i ->
                                TextButton(onClick = { previewLevel = i }) {
                                    Text("x${i + 1}", color = if (i == previewLevel.coerceAtMost(levelCount - 1)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        PlayAreaPreview(c, previewLevel.coerceAtMost(levelCount - 1) == levelCount - 1, shownStreaks[previewLevel.coerceAtMost(levelCount - 1)])
                        // BaseColor and DarkColor: the lights that move with the music (the ring around the score
                        // and the meters along the track), blending from one to the other.
                        GroupTitle("Lights that move with the music")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Swatch("Main", c.base, Modifier.weight(1f)) { picking = ColourPick("Music lights: main", it, false) { v -> set(c.copy(base = v!!)) } } // BaseColor
                            Swatch("Second", c.dark, Modifier.weight(1f)) { picking = ColourPick("Music lights: second", it, false) { v -> set(c.copy(dark = v!!)) } } // DarkColor
                            Spacer(Modifier.weight(1f))
                        }
                        // ColorGradientInGame: the background at the top multiplier (pick it above to see it).
                        GradientGroup("Background at the top multiplier", c.gradientInGame, linear = true, onPick = { i, title -> // ColorGradientInGame
                            picking = ColourPick("Top multiplier $title", c.gradientInGame[i].colour, false) { v -> set(c.copy(gradientInGame = c.gradientInGame.withColour(i, v!!))) }
                        }, onCount = { set(c.copy(gradientInGame = c.gradientInGame.resized(it))) })
                    }
                }

                // StreakConfig: one entry per multiplier level of the difficulty (Normal 3, Hard 4, Extreme 5).
                // Levels beyond the difficulty's are kept, so changing the difficulty loses nothing.
                item {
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
                }

                item {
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
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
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

/**
 * A sketch of the play area: the game's dark background, and the song's in-game gradient at the
 * [top] multiplier, the game's silver track (the song's colours do not change it), dark notes whose middle line glows in the
 * streak's note colour, the perfect bar in the streak's colour with its orange outline, the
 * "PERFECT" text, the sparkles at the track sides, and the lights that move with the music.
 */
@Composable
private fun PlayAreaPreview(c: SongColours, top: Boolean, streak: StreakColours) {
    // The game shows its own dark background, until the top multiplier: then the song's in-game
    // gradient replaces it. The track never changes.
    val stops = c.gradientInGame.sortedBy { it.time }.map { it.time.toFloat() to rgb(it.colour) }
    val background = if (!top || stops.size < 2) Brush.verticalGradient(listOf(Color(0xFF2A3342), Color(0xFF161C27)))
    else Brush.verticalGradient(*stops.toTypedArray())
    val perfectText = rememberTextMeasurer()
    Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp)).background(background)) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            // A few darker facets in the background.
            listOf(
                listOf(Offset(0f, 0f), Offset(w * 0.3f, 0f), Offset(0f, h * 0.4f)),
                listOf(Offset(w, h * 0.1f), Offset(w, h * 0.6f), Offset(w * 0.75f, h * 0.3f)),
                listOf(Offset(0f, h * 0.6f), Offset(w * 0.15f, h), Offset(0f, h)),
            ).forEach { pts ->
                drawPath(Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }, Color.Black.copy(alpha = 0.18f))
            }
            // The track, a little narrower at the top (perspective), silver blue and brightest in the middle.
            val topL = w * 0.24f; val topR = w * 0.76f; val botL = w * 0.04f; val botR = w * 0.96f
            val y0 = h * 0.2f
            fun xAt(t: Float, y: Float): Float { val k = (y - y0) / (h - y0); val l = topL + (botL - topL) * k; val r = topR + (botR - topR) * k; return l + (r - l) * t }
            val track = Path().apply { moveTo(topL, y0); lineTo(topR, y0); lineTo(botR, h); lineTo(botL, h); close() }
            drawPath(track, Brush.horizontalGradient(listOf(Color(0xFF8F9AB6), Color(0xFFC9D2EA), Color(0xFF8F9AB6)), startX = botL, endX = botR))
            for (i in 1..2) drawLine(Color.White.copy(alpha = 0.55f), Offset(xAt(i / 3f, y0), y0), Offset(xAt(i / 3f, h), h), strokeWidth = 1.5.dp.toPx())
            // The lights that move with the music: meters along the track sides (main at the top,
            // second at the bottom) and beside the score circle, and the ring around it.
            val main = rgb(c.base); val second = rgb(c.dark)
            var my = y0 + 6.dp.toPx()
            while (my < h) {
                val k = (my - y0) / (h - y0)
                val col = lerp(main, second, k)
                val len = (4 + 3 * kotlin.math.abs(kotlin.math.sin(my / 17f))).dp.toPx()
                drawLine(col, Offset(xAt(0f, my) - 3.dp.toPx() - len, my), Offset(xAt(0f, my) - 3.dp.toPx(), my), strokeWidth = 2.dp.toPx())
                drawLine(col, Offset(xAt(1f, my) + 3.dp.toPx(), my), Offset(xAt(1f, my) + 3.dp.toPx() + len, my), strokeWidth = 2.dp.toPx())
                my += 5.dp.toPx()
            }
            val sc = Offset(w / 2, h * 0.12f); val sr = h * 0.16f
            var dx = sr + 6.dp.toPx()
            while (dx < w / 2) {
                drawCircle(main, 1.3.dp.toPx(), Offset(sc.x - dx, sc.y)); drawCircle(main, 1.3.dp.toPx(), Offset(sc.x + dx, sc.y))
                dx += 4.dp.toPx()
            }
            // The score circle, with the music ring (second at the top, main at the bottom) and its gold edge.
            drawCircle(Brush.verticalGradient(listOf(second, main), startY = sc.y - sr, endY = sc.y + sr), sr + 4.dp.toPx(), sc, style = Stroke(5.dp.toPx()))
            drawCircle(Color(0xFF0E1218), sr, sc)
            drawCircle(Color(0xFFD9A54A), sr, sc, style = Stroke(2.dp.toPx()))
            // Shapes are laid out on the track (u: 0 at its left edge to 1 at its right, and the
            // screen y), then mapped to the screen, so every edge follows the track's perspective.
            fun trackRect(u0: Float, u1: Float, yTop: Float, yBot: Float, ru: Float, ry: Float) = Path().apply {
                val corners = listOf(
                    Triple(u0 + ru, yTop + ry, 180f), Triple(u1 - ru, yTop + ry, 270f),
                    Triple(u1 - ru, yBot - ry, 0f), Triple(u0 + ru, yBot - ry, 90f),
                )
                var first = true
                for ((cu, cy, start) in corners) {
                    for (k in 0..6) {
                        val a = Math.toRadians((start + 15f * k).toDouble())
                        val y = cy + ry * kotlin.math.sin(a).toFloat()
                        val x = xAt(cu + ru * kotlin.math.cos(a).toFloat(), y)
                        if (first) { moveTo(x, y); first = false } else lineTo(x, y)
                    }
                }
                close()
            }
            // The perfect bar: the streak's colour, with an orange outline.
            val barTop = h * 0.7f; val barBot = h * 0.8f
            val bar = trackRect(0.015f, 0.985f, barTop, barBot, 0.012f, 3.dp.toPx())
            drawPath(bar, rgb(streak.perfectBar).copy(alpha = 0.9f))
            drawPath(bar, Color(0xFFF39A1E), style = Stroke(2.dp.toPx()))
            // "- P E R F E C T -", centred in the bar (under the notes). Letter spacing also follows
            // the last letter, so half of it is taken back to centre the visible text.
            val spacing = 7.sp
            val label = perfectText.measure(
                "- PERFECT -",
                TextStyle(
                    color = if (streak.invertPerfectBar) Color.White else lerp(rgb(streak.perfectBar), Color.Black, 0.3f),
                    fontSize = 10.sp,
                    letterSpacing = spacing,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
            )
            val barMid = (barTop + barBot) / 2
            drawText(label, topLeft = Offset(xAt(0.5f, barMid) - (label.size.width - spacing.toPx()) / 2, barMid - label.size.height / 2))
            // Notes: dark tiles with a light bevelled edge, filling their lane with a small gap, and a
            // white line glowing in the streak's note colour.
            listOf(0 to 0.34f, 2 to 0.45f, 0 to 0.58f).forEach { (lane, y) ->
                val u0 = lane / 3f + 0.014f; val u1 = (lane + 1) / 3f - 0.014f
                val ty = h * y
                val th = (xAt(u1, ty) - xAt(u0, ty)) * 0.68f
                drawPath(trackRect(u0, u1, ty, ty + th, 0.02f, 6.dp.toPx()), Color(0xFF6A7680))
                drawPath(trackRect(u0 + 0.009f, u1 - 0.009f, ty + 2.dp.toPx(), ty + th - 3.dp.toPx(), 0.016f, 5.dp.toPx()), Color(0xFF1B2426))
                val t0 = u0; val t1 = u1
                val lineY = ty + th * 0.48f
                val ll = xAt(t0, lineY) + (xAt(t1, lineY) - xAt(t0, lineY)) * 0.2f
                val lr = xAt(t1, lineY) - (xAt(t1, lineY) - xAt(t0, lineY)) * 0.2f
                for (k in 4 downTo 1) {
                    drawLine(rgb(streak.glow).copy(alpha = 0.16f), Offset(ll, lineY), Offset(lr, lineY), strokeWidth = (3 + 3 * k).dp.toPx(), cap = StrokeCap.Round)
                }
                drawLine(Color.White, Offset(ll, lineY), Offset(lr, lineY), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
            // Sparkles at the track sides.
            listOf(0.35f, 0.5f, 0.65f, 0.85f).forEachIndexed { i, y ->
                val r = (if (i % 2 == 0) 2.5f else 1.8f).dp.toPx()
                drawCircle(rgb(streak.vfx), r, Offset(xAt(0f, h * y) - 8.dp.toPx(), h * y))
                drawCircle(rgb(streak.vfx), r, Offset(xAt(1f, h * (1.15f - y)) + 8.dp.toPx(), h * (1.15f - y)))
            }
        }
    }
}

/** A top-level group of the editor: a card with a title (and an optional note). */
@Composable
private fun SectionCard(title: String, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

