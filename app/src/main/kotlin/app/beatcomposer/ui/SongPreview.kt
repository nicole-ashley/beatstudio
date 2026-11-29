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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import app.beatcomposer.core.export.SongColours
import app.beatcomposer.core.model.Difficulty

/** The background colour until the project has its own (see the colour settings). */
val DEFAULT_SONG_COLOUR = Color(0xFFC62032)

/** The song's menu gradient (centre to edge), as the song select shows it behind the cover. */
fun songBackground(colours: SongColours?): Brush {
    val stops = colours?.gradient?.sortedBy { it.time }?.map { it.time.toFloat() to Color(0xFF000000.toInt() or it.colour) }
    if (stops == null || stops.size < 2) {
        return Brush.radialGradient(listOf(lerp(DEFAULT_SONG_COLOUR, Color.White, 0.18f), DEFAULT_SONG_COLOUR, lerp(DEFAULT_SONG_COLOUR, Color.Black, 0.35f)))
    }
    return Brush.radialGradient(*stops.toTypedArray())
}

/** How the game's song select draws each difficulty's badge: colour, text colour and icon. */
private class DifficultyLook(val badge: Color, val text: Color, val icon: ImageVector?)

private fun Difficulty.look(): DifficultyLook = when (this) {
    Difficulty.Normal -> DifficultyLook(Color(0xFF14243A), Color.White, null)
    Difficulty.Hard -> DifficultyLook(Color(0xFFF08A1A), Color(0xFF8A3300), Icons.Filled.LocalFireDepartment)
    Difficulty.Extreme -> DifficultyLook(Color(0xFFC8141E), Color(0xFFFF8A8A), Icons.Filled.LocalFireDepartment)
}

/** The cover disc, and the box around it that leaves room for the Deluxe frame and the badge. */
private val DISC = 192.dp
private val BOX = 212.dp

private val GOLD = listOf(Color(0xFFFFF1B8), Color(0xFFE8B64A), Color(0xFFB8801E), Color(0xFFF6D77A), Color(0xFFFFF1B8))

/**
 * The song as the game's song select shows it, edge to edge: title, artist, the round cover with the
 * difficulty badge on its rim (the game's ring of ticks only shows while the music plays), the gold Deluxe frame, and a line
 * of chart facts underneath, on the song's background gradient ([colours], or the default red).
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
    colours: SongColours? = null,
) {
    val background = songBackground(colours)
    Box(modifier.fillMaxWidth().background(background)) {
        // Faint circles spreading out from the cover, as behind the game's song select.
        Canvas(Modifier.matchParentSize()) {
            val c = Offset(size.width / 2, size.height * 0.55f)
            var r = 120.dp.toPx()
            while (r < size.maxDimension) {
                drawCircle(Color.White.copy(alpha = 0.05f), r, c, style = Stroke(1.5.dp.toPx()))
                r += 26.dp.toPx()
            }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                title.ifBlank { "No title" }.uppercase(),
                color = Color.White, fontSize = 20.sp, letterSpacing = 2.5.sp, fontWeight = FontWeight.Light,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (artist.isNotBlank()) {
                Text(artist, color = Color.White, fontSize = 14.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.padding(top = 6.dp).size(BOX), contentAlignment = Alignment.Center) {
                val discSize = DISC
                if (deluxe) {
                    Box(Modifier.size(discSize + 10.dp).shadow(14.dp, CircleShape, ambientColor = GOLD[1], spotColor = GOLD[1]).clip(CircleShape).background(Brush.sweepGradient(GOLD)))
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
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp)
                                .background(Brush.verticalGradient(listOf(Color(0xFFF6D77A), Color(0xFFE2AE48)))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("DELUXE", color = Color(0xFF7A3A12), fontSize = 13.sp, letterSpacing = 5.sp, modifier = Modifier.padding(bottom = 6.dp))
                        }
                    }
                }
                // The badge sits on the top of the rim.
                DifficultyBadge(difficulty, Modifier.align(Alignment.TopCenter).padding(top = (BOX - discSize) / 2 - 10.dp))
            }
            if (facts.isNotEmpty()) Text(facts, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun DifficultyBadge(difficulty: Difficulty, modifier: Modifier) {
    val look = difficulty.look()
    val icon = look.icon
    Row(
        modifier.height(20.dp).clip(RoundedCornerShape(10.dp)).background(look.badge)
            .padding(start = if (icon != null) 3.dp else 16.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(15.dp).clip(CircleShape).background(Color(0xFF1A0A00)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = look.badge, modifier = Modifier.size(11.dp))
            }
        }
        Text(difficulty.name.uppercase(), color = look.text, fontSize = 11.sp, letterSpacing = 1.sp)
    }
}
