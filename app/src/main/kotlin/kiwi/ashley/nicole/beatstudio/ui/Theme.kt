package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's colours: a night-time rhythm game look, with a deep violet backdrop, glassy lanes,
 * bright white tiles with a coloured glow and neon pink and cyan accents.
 */
object Palette {
    // Backdrop: a vertical gradient from violet at the top to near black at the bottom.
    val backgroundTop = Color(0xFF3A1170)
    val backgroundMid = Color(0xFF1C0B3E)
    val background = Color(0xFF0C0620)
    val surface = Color(0xFF221545)
    val surfaceHigh = Color(0xFF2E1D5A)
    val onSurface = Color(0xFFF4EFFF)
    val onSurfaceMuted = Color(0xFFB8ACD9)
    val outline = Color(0xFF5B4A8C)
    /** Selected chips and segmented buttons. */
    val selected = Color(0xFF6A35C9)

    // Track
    val laneA = Color(0x1AFFFFFF)
    val laneB = Color(0x0DFFFFFF)
    val laneLine = Color(0x40D9CCFF)
    /** The glowing edges at the left and right of the track. */
    val trackEdge = Color(0xFFB77BFF)

    // Notes
    val tile = Color(0xFFFFFFFF)
    val tileShade = Color(0xFFD8CCFF)
    val tileEdge = Color(0xFFFFFFFF)
    val tileGlow = Color(0xFFA56BFF)
    /** The mark in the middle of a tap tile, and swipe arrows drawn on a tile. */
    val tileMark = Color(0xFF5A2BB8)
    val hold = Color(0xFF8C6BFF)
    val rail = Color(0xFFFFFFFF)
    val railGlow = Color(0xFF7FDBFF)
    val railCore = Color(0xFFCFF3FF)
    val swipe = Color(0xFFFFC94D)

    // Accents
    val accent = Color(0xFFFF5FC8)
    val accentAlt = Color(0xFF5CE1FF)

    // Hit line and judgements
    val hitLine = Color(0xFFFFFFFF)
    val perfectBand = Color(0x5566D9FF)
    val perfectGlow = Color(0xFF66D9FF)
    val perfectPlus = Color(0xFFFFE066)
    val perfect = Color(0xFF5CE1FF)
    val great = Color(0xFFFFB347)
    val miss = Color(0xFFFF4D6D)

    /** The full-screen backdrop behind every page. */
    val backdrop: Brush = Brush.verticalGradient(
        0f to backgroundTop,
        0.45f to backgroundMid,
        1f to background,
    )

    /** PERFECT+ is written in a shimmering gold to pink gradient. */
    val perfectPlusText: Brush = Brush.linearGradient(listOf(Color(0xFFFFF3A0), perfectPlus, Color(0xFFFF9AD5)))
}

private val Display = FontFamily.SansSerif

/** Heavy, slightly italic headings and bold labels, like a game's menus. */
private val AppTypography: Typography = Typography().let { t ->
    fun TextStyle.heavy(weight: FontWeight, italic: Boolean = false, spacing: Float = 0f) =
        copy(fontFamily = Display, fontWeight = weight, fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal, letterSpacing = spacing.sp)
    t.copy(
        displayLarge = t.displayLarge.heavy(FontWeight.Black, italic = true),
        displayMedium = t.displayMedium.heavy(FontWeight.Black, italic = true),
        displaySmall = t.displaySmall.heavy(FontWeight.Black, italic = true),
        headlineLarge = t.headlineLarge.heavy(FontWeight.Black, italic = true),
        headlineMedium = t.headlineMedium.heavy(FontWeight.Black, italic = true),
        headlineSmall = t.headlineSmall.heavy(FontWeight.ExtraBold, italic = true),
        titleLarge = t.titleLarge.heavy(FontWeight.ExtraBold),
        titleMedium = t.titleMedium.heavy(FontWeight.Bold),
        titleSmall = t.titleSmall.heavy(FontWeight.Bold),
        bodyLarge = t.bodyLarge.copy(fontFamily = Display),
        bodyMedium = t.bodyMedium.copy(fontFamily = Display),
        bodySmall = t.bodySmall.copy(fontFamily = Display, color = Palette.onSurfaceMuted),
        labelLarge = t.labelLarge.heavy(FontWeight.Bold, spacing = 0.6f),
        labelMedium = t.labelMedium.heavy(FontWeight.Bold, spacing = 0.6f),
        labelSmall = t.labelSmall.heavy(FontWeight.Bold, spacing = 0.6f),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun BeatComposerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.accent,
            onPrimary = Palette.background,
            primaryContainer = Palette.surfaceHigh,
            onPrimaryContainer = Palette.onSurface,
            secondary = Palette.accentAlt,
            onSecondary = Palette.background,
            // Selected chips and segmented buttons, and the empty part of sliders.
            secondaryContainer = Palette.selected,
            onSecondaryContainer = Palette.onSurface,
            tertiary = Palette.perfectPlus,
            background = Palette.background,
            onBackground = Palette.onSurface,
            surface = Palette.surface,
            onSurface = Palette.onSurface,
            surfaceVariant = Palette.surfaceHigh,
            onSurfaceVariant = Palette.onSurfaceMuted,
            surfaceContainerLowest = Palette.background,
            surfaceContainerLow = Palette.backgroundMid,
            surfaceContainer = Palette.surface,
            surfaceContainerHigh = Palette.surfaceHigh,
            surfaceContainerHighest = Palette.surfaceHigh,
            outline = Palette.outline,
            outlineVariant = Palette.outline.copy(alpha = 0.5f),
            error = Palette.miss,
        ),
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
