package app.beatcomposer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val background = Color(0xFF101018)
    val surface = Color(0xFF1B1B26)
    val laneA = Color(0xFF20202C)
    val laneB = Color(0xFF262633)
    val laneLine = Color(0xFF3A3A4C)
    val tile = Color(0xFF0B0B12)
    val tileEdge = Color(0xFF5C5C78)
    val accent = Color(0xFF39D0C8)
    val hold = Color(0xFF2E8C88)
    val rail = Color(0xFFE8E8F0)
    val railCore = Color(0xFF15151F)
    val swipe = Color(0xFFFFB347)
    val hitLine = Color(0xFFFFFFFF)
    val perfectBand = Color(0x3339D0C8)
    val perfectPlus = Color(0xFF7CF29C)
    val perfect = Color(0xFF39D0C8)
    val great = Color(0xFFFFD166)
    val miss = Color(0xFFFF5C7A)
}

@Composable
fun BeatComposerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.accent,
            background = Palette.background,
            surface = Palette.surface,
        ),
        content = content,
    )
}
