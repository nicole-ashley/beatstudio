package app.beatcomposer.ui

import android.net.Uri
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import app.beatcomposer.core.model.Difficulty
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The background colour until the project has its own (see the colour settings). */
val DEFAULT_SONG_COLOUR = Color(0xFFC62032)

/** How the game's song select draws each difficulty's badge: colour, text colour and icon. */
private class DifficultyLook(val badge: Color, val text: Color, val icon: ImageVector?)

private fun Difficulty.look(): DifficultyLook = when (this) {
    Difficulty.Normal -> DifficultyLook(Color(0xFF14243A), Color.White, null)
    Difficulty.Hard -> DifficultyLook(Color(0xFFF08A1A), Color(0xFF8A3300), Icons.Filled.LocalFireDepartment)
    Difficulty.Extreme -> DifficultyLook(Color(0xFFC8141E), Color(0xFFFF8A8A), Icons.Filled.LocalFireDepartment)
}

private val GOLD = listOf(Color(0xFFFFF1B8), Color(0xFFE8B64A), Color(0xFFB8801E), Color(0xFFF6D77A), Color(0xFFFFF1B8))

/**
 * The song as the game's song select shows it, edge to edge: title, artist, the round cover in a
 * ring of level-meter ticks with the difficulty badge on its rim, the gold Deluxe frame, and a line
 * of chart facts underneath. [colour] is the song's background colour.
 */
@Composable
fun SongPreviewCard(
    title: String,
    artist: String,
    difficulty: Difficulty,
    deluxe: Boolean,
    cover: Uri?,
    facts: String,
    modifier: Modifier = Modifier,
    colour: Color = DEFAULT_SONG_COLOUR,
) {
    val centre = lerp(colour, Color.White, 0.18f)
    val edge = lerp(colour, Color.Black, 0.35f)
    val tick = lerp(colour, Color.White, 0.45f)
    // Tick lengths: fixed for a given title, so the ring does not change on every redraw.
    val levels = remember(title) {
        val rnd = java.util.Random(title.hashCode().toLong())
        FloatArray(120) { 0.25f + 0.75f * rnd.nextFloat() * rnd.nextFloat() }
    }
    Box(modifier.fillMaxWidth().background(Brush.radialGradient(listOf(centre, colour, edge)))) {
        // Faint circles spreading out from the cover, as behind the game's song select.
        Canvas(Modifier.matchParentSize()) {
            val c = Offset(size.width / 2, size.height * 0.55f)
            var r = 140.dp.toPx()
            while (r < size.maxDimension) {
                drawCircle(Color.White.copy(alpha = 0.05f), r, c, style = Stroke(1.5.dp.toPx()))
                r += 26.dp.toPx()
            }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                title.ifBlank { "No title" }.uppercase(),
                color = Color.White, fontSize = 24.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Light,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (artist.isNotBlank()) {
                Text(artist, color = Color.White, fontSize = 15.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.padding(top = 10.dp).size(284.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2, size.height / 2)
                    val inner = 120.dp.toPx()
                    val longest = 20.dp.toPx()
                    for (i in levels.indices) {
                        val a = 2 * PI * i / levels.size - PI / 2
                        val dx = cos(a).toFloat()
                        val dy = sin(a).toFloat()
                        val outer = inner + longest * levels[i]
                        drawLine(tick, Offset(c.x + dx * inner, c.y + dy * inner), Offset(c.x + dx * outer, c.y + dy * outer), strokeWidth = 1.6.dp.toPx())
                    }
                }
                val discSize = 232.dp
                if (deluxe) {
                    Box(Modifier.size(discSize + 12.dp).shadow(14.dp, CircleShape, ambientColor = GOLD[1], spotColor = GOLD[1]).clip(CircleShape).background(Brush.sweepGradient(GOLD)))
                }
                val disc = Modifier.size(discSize).then(if (deluxe) Modifier else Modifier.shadow(8.dp, CircleShape)).clip(CircleShape)
                Box(disc) {
                    if (cover != null) {
                        CoverPreview(cover, Modifier.fillMaxSize())
                    } else {
                        // Without a cover the game draws the title and artist; a plain disc stands in here.
                        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF1F2A44), Color(0xFF3B5B8C), Color(0xFFF0A64A)))))
                    }
                    if (deluxe) {
                        // The gold band across the bottom of the disc.
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(44.dp)
                                .background(Brush.verticalGradient(listOf(Color(0xFFF6D77A), Color(0xFFE2AE48)))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("DELUXE", color = Color(0xFF7A3A12), fontSize = 17.sp, letterSpacing = 6.sp, modifier = Modifier.padding(bottom = 8.dp))
                        }
                    }
                }
                // The badge sits on the top of the rim.
                DifficultyBadge(difficulty, Modifier.align(Alignment.TopCenter).padding(top = (284.dp - discSize) / 2 - 14.dp))
            }
            Text(facts, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun DifficultyBadge(difficulty: Difficulty, modifier: Modifier) {
    val look = difficulty.look()
    val icon = look.icon
    Row(
        modifier.height(28.dp).clip(RoundedCornerShape(14.dp)).background(look.badge)
            .padding(start = if (icon != null) 4.dp else 22.dp, end = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Color(0xFF1A0A00)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = look.badge, modifier = Modifier.size(15.dp))
            }
        }
        Text(difficulty.name.uppercase(), color = look.text, fontSize = 14.sp, letterSpacing = 1.5.sp)
    }
}
