package app.beatcomposer.ui

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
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
import app.beatcomposer.core.model.Difficulty
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** How the game's song select dresses each difficulty: background, badge, badge text and icon. */
private class DifficultyLook(val background: List<Color>, val badge: Color, val text: Color, val icon: ImageVector?)

private fun Difficulty.look(): DifficultyLook = when (this) {
    Difficulty.Normal -> DifficultyLook(listOf(Color(0xFFF7A21B), Color(0xFFE8890C), Color(0xFFB85F08)), Color(0xFF14243A), Color.White, null)
    Difficulty.Hard -> DifficultyLook(listOf(Color(0xFFE0453F), Color(0xFFB81F2C), Color(0xFF8E1422)), Color(0xFFF08A1A), Color.White, Icons.Filled.LocalFireDepartment)
    Difficulty.Extreme -> DifficultyLook(listOf(Color(0xFF24445A), Color(0xFF1A3346), Color(0xFF0F2131)), Color(0xFFC8141E), Color(0xFFFF8A8A), Icons.Filled.LocalFireDepartment)
}

/**
 * The song as the game's song select shows it: title, artist, the round cover with the difficulty
 * badge on top, Deluxe, and a line of chart facts underneath.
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
) {
    val background = Brush.radialGradient(difficulty.look().background)
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(background).padding(vertical = 20.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            title.ifBlank { "No title" }.uppercase(),
            color = Color.White, fontSize = 22.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (artist.isNotBlank()) {
            Text(artist, color = Color.White.copy(alpha = 0.92f), fontSize = 15.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.padding(top = 22.dp).size(250.dp), contentAlignment = Alignment.Center) {
            // A ring of short ticks around the cover.
            Canvas(Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2, size.height / 2)
                val inner = size.minDimension / 2 - 10.dp.toPx()
                val outer = size.minDimension / 2
                val ticks = 90
                for (i in 0 until ticks) {
                    val a = 2 * PI * i / ticks
                    val dx = cos(a).toFloat()
                    val dy = sin(a).toFloat()
                    drawLine(
                        Color.White.copy(alpha = 0.35f),
                        Offset(center.x + dx * inner, center.y + dy * inner),
                        Offset(center.x + dx * outer, center.y + dy * outer),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
            }
            val disc = Modifier.size(214.dp).shadow(8.dp, CircleShape).clip(CircleShape)
            if (cover != null) {
                CoverPreview(cover, disc)
            } else {
                // Without a cover the game draws the title and artist; a plain disc stands in here.
                Box(disc.background(Brush.linearGradient(listOf(Color(0xFF1F2A44), Color(0xFF3B5B8C), Color(0xFFF0A64A)))))
            }
            DifficultyBadge(difficulty, Modifier.align(Alignment.TopCenter).offset(y = 8.dp))
        }
        if (deluxe) {
            Text(
                "DELUXE",
                color = Color.White, fontSize = 12.sp, letterSpacing = 2.sp,
                modifier = Modifier.padding(top = 12.dp).border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 2.dp),
            )
        }
        Text(facts, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun DifficultyBadge(difficulty: Difficulty, modifier: Modifier) {
    val look = difficulty.look()
    val icon = look.icon
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(look.badge)
            .padding(start = if (icon != null) 6.dp else 18.dp, end = 18.dp, top = 3.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Color(0xFF2A1200)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = look.badge, modifier = Modifier.size(15.dp))
            }
        }
        Text(difficulty.name.uppercase(), color = look.text, fontSize = 13.sp, letterSpacing = 1.5.sp)
    }
}
