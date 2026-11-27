package app.beatcomposer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val background = Color(0xFF101018)
    val surface = Color(0xFF1B1B26)
    val laneA = Color(0xFFC4C7CF)
    val laneB = Color(0xFFD3D5DB)
    val laneLine = Color(0xFF8E919B)
    val tile = Color(0xFF0B0B12)
    val tileTop = Color(0xFF34363E)
    val tileSide = Color(0xFF8A8D96)
    val tileSideDark = Color(0xFF3C3E45)
    val glow = Color(0xFFE6FBFF)
    val glowHalo = Color(0x6687E8FF)
    val accent = Color(0xFF39D0C8)
    val hold = Color(0xFF15161C)
    val rail = Color(0xFFE8E8F0)
    val railCore = Color(0xFF15151F)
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
