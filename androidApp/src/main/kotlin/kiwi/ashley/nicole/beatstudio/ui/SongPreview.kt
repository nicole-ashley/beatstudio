package kiwi.ashley.nicole.beatstudio.ui

import kiwi.ashley.nicole.beatstudio.platform.DocRef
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty

/** The background colour until the project has its own (see the colour settings). */
val DEFAULT_SONG_COLOUR = Color(0xFFC62032)

/**
 * The song's menu gradient (centre to edge), as the song select shows it behind the cover. The game
 * spreads it very wide: on a phone only the inner part (centre to about the middle colour) is seen.
 * [center] and [radius] default to the area's centre and half its smaller side.
 */
fun songBackground(colours: SongColours?, center: Offset = Offset.Unspecified, radius: Float = Float.POSITIVE_INFINITY): Brush {
    val stops = colours?.gradient?.sortedBy { it.time }?.map { it.time.toFloat() to Color(0xFF000000.toInt() or it.colour) }
    if (stops == null || stops.size < 2) {
        val d = DEFAULT_SONG_COLOUR
        return Brush.radialGradient(0f to lerp(d, Color.White, 0.18f), 0.5f to d, 1f to lerp(d, Color.Black, 0.35f), center = center, radius = radius)
    }
    return Brush.radialGradient(*stops.toTypedArray(), center = center, radius = radius)
}

/** How far the game's menu gradient reaches, in screen widths from the disc's centre. */
private const val MENU_GRADIENT_WIDTHS = 2.6f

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
    cover: DocRef?,
    facts: String,
    modifier: Modifier = Modifier,
    colours: SongColours? = null,
    fullGradient: Boolean = false,
) {
    // Where the disc is inside the card: the gradient and the rings are centred on it.
    var discCentre by remember { mutableStateOf<Offset?>(null) }
    var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(
        modifier.fillMaxWidth()
            .onGloballyPositioned { cardCoords = it }
            .drawBehind {
                val c = discCentre ?: Offset(size.width / 2, size.height * 0.55f)
                // The game spreads the gradient wider than a phone screen; [fullGradient] squeezes it so
                // the edge colour is reached at the farthest corner and the whole gradient shows.
                val radius = if (fullGradient) maxOf(c.x, size.width - c.x).let { x -> kotlin.math.hypot(x, maxOf(c.y, size.height - c.y)) }
                else size.width * MENU_GRADIENT_WIDTHS
                drawRect(songBackground(colours, c, radius))
                // Soft wide bands spreading out from the cover, as behind the game's song select.
                val discR = DISC.toPx() / 2
                drawCircle(Color.White.copy(alpha = 0.10f), discR + 16.dp.toPx(), c, style = Stroke(22.dp.toPx()))
                var r = discR + 44.dp.toPx()
                var i = 0
                while (r < size.maxDimension) {
                    drawCircle(if (i % 2 == 0) Color.White.copy(alpha = 0.045f) else Color.Black.copy(alpha = 0.035f), r, c, style = Stroke(12.dp.toPx()))
                    r += 14.dp.toPx()
                    i++
                }
            },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                title.ifBlank { "No title" }.uppercase(),
                color = Color.White, fontSize = 20.sp, letterSpacing = 2.5.sp, fontWeight = FontWeight.Light,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (artist.isNotBlank()) {
                Text(artist, color = Color.White, fontSize = 14.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.padding(top = 6.dp).size(BOX).onGloballyPositioned { box ->
                    val card = cardCoords ?: return@onGloballyPositioned
                    if (card.isAttached && box.isAttached) discCentre = card.localPositionOf(box, Offset(box.size.width / 2f, box.size.height / 2f))
                },
                contentAlignment = Alignment.Center,
            ) {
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
            // The letter spacing also follows the last letter: take it off the end padding to centre the word.
            .padding(start = if (icon != null) 3.dp else 15.dp, end = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(15.dp).clip(CircleShape).background(Color(0xFF1A0A00)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = look.badge, modifier = Modifier.size(11.dp))
            }
        }
        // Without the font's extra top padding, so the capitals sit in the middle of the badge.
        Text(
            difficulty.name.uppercase(),
            color = look.text,
            style = TextStyle(
                fontSize = 11.sp,
                letterSpacing = 1.sp,
                lineHeight = 11.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            ),
        )
    }
}
