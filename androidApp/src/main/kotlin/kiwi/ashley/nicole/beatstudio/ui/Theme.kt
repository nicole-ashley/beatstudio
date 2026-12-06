package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's colours: a night-time rhythm game look, with a dark backdrop, glassy lanes, dark
 * notes with a glowing white line (as in the game) and bright accents. The backdrop, surfaces and accents follow
 * the open project's colours ([ThemeColours]); the judgement colours stay the same.
 */
object Palette {
    /** The colours that follow the open project (see [ThemeColours.fromSong]); the app's own look by default. */
    var themed by mutableStateOf(ThemeColours.DEFAULT)

    // Backdrop: a vertical gradient from the top colour to near black at the bottom.
    val backgroundTop get() = themed.backgroundTop
    val backgroundMid get() = themed.backgroundMid
    val background get() = themed.background
    val surface get() = themed.surface
    val surfaceHigh get() = themed.surfaceHigh
    val onSurface = Color(0xFFF4EFFF)
    val onSurfaceMuted get() = themed.onSurfaceMuted
    val outline get() = themed.outline
    /** Selected chips and segmented buttons. */
    val selected get() = themed.selected

    // Track
    val laneA = Color(0x1AFFFFFF)
    val laneB = Color(0x0DFFFFFF)
    val laneLine = Color(0x40D9CCFF)
    /** The glowing edges at the left and right of the track. */
    val trackEdge get() = themed.trackEdge

    // Notes
    val tile = Color(0xFFFFFFFF)
    val tileShade get() = themed.tileShade
    val tileEdge = Color(0xFFFFFFFF)
    val tileGlow get() = themed.tileGlow
    /** The mark in the middle of a tap tile, and swipe arrows drawn on a tile. */
    val tileMark get() = themed.tileMark
    val hold get() = themed.hold
    val rail = Color(0xFFFFFFFF)
    val railGlow = Color(0xFF7FDBFF)
    val railCore = Color(0xFFCFF3FF)
    val swipe = Color(0xFFFFC94D)

    // Accents
    val accent get() = themed.accent
    val accentAlt get() = themed.accentAlt

    // Hit line and judgements
    val hitLine = Color(0xFFFFFFFF)
    val perfectBand = Color(0x5566D9FF)
    val perfectGlow = Color(0xFF66D9FF)
    val perfectPlus = Color(0xFFFFE066)
    /** The glow of a Perfect+ hit or held note: purple-magenta, as in the game. */
    val perfectPlusGlow = Color(0xFFC94DFF)
    val perfect = Color(0xFF5CE1FF)
    val great = Color(0xFFFFB347)
    val miss = Color(0xFFFF4D6D)

    /** The full-screen backdrop behind every page. */
    val backdrop: Brush get() = Brush.verticalGradient(
        0f to backgroundTop,
        0.45f to backgroundMid,
        1f to background,
    )

    /** PERFECT+ is written in a shimmering gold to pink gradient. */
    val perfectPlusText: Brush = Brush.linearGradient(listOf(Color(0xFFFFF3A0), perfectPlus, Color(0xFFFF9AD5)))
}

/** The part of the app's colours that a project's colours can change. Judgement colours stay fixed. */
data class ThemeColours(
    val backgroundTop: Color,
    val backgroundMid: Color,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val onSurfaceMuted: Color,
    val outline: Color,
    val selected: Color,
    val trackEdge: Color,
    val tileShade: Color,
    val tileGlow: Color,
    val tileMark: Color,
    val hold: Color,
    val accent: Color,
    val accentAlt: Color,
) {
    companion object {
        /** The app's own night-time look: violet backdrop, neon pink and cyan accents. */
        val DEFAULT = ThemeColours(
            backgroundTop = Color(0xFF3A1170),
            backgroundMid = Color(0xFF1C0B3E),
            background = Color(0xFF0C0620),
            surface = Color(0xFF221545),
            surfaceHigh = Color(0xFF2E1D5A),
            onSurfaceMuted = Color(0xFFB8ACD9),
            outline = Color(0xFF5B4A8C),
            selected = Color(0xFF6A35C9),
            trackEdge = Color(0xFFB77BFF),
            tileShade = Color(0xFFD8CCFF),
            // The warm glow of the game's notes.
            tileGlow = Color(0xFFFFB878),
            tileMark = Color(0xFF5A2BB8),
            hold = Color(0xFF8C6BFF),
            accent = Color(0xFFFF5FC8),
            accentAlt = Color(0xFF5CE1FF),
        )

        /**
         * The app's colours for a project: the backdrop from the menu gradient (darkened so white
         * text stays readable), surfaces from the main colour, accents from the main colour and the
         * stage marker edge, brightened so they stand out on the dark backdrop. Null: [DEFAULT].
         */
        fun fromSong(c: SongColours?): ThemeColours {
            if (c == null) return DEFAULT
            fun rgb(v: Int) = Color(0xFF000000.toInt() or v)
            // The song select's gradient, centre to edge (the game's play area does not use the song's colours).
            val menu = c.gradient.sortedBy { it.time }.map { rgb(it.colour) }
            val top = menu.getOrNull(menu.size / 2) ?: rgb(c.base)
            val mid = menu.lastOrNull() ?: rgb(c.dark)
            val bottom = menu.lastOrNull() ?: rgb(c.dark)
            val main = rgb(c.base)
            val accent = bright(main, 0.45f)
            val accentAlt = bright(rgb(c.checkpointOutline), 0.55f)
            return ThemeColours(
                backgroundTop = dim(top, 0.45f),
                backgroundMid = dim(mid, 0.7f),
                background = dim(bottom, 0.88f),
                surface = dim(main, 0.72f),
                surfaceHigh = dim(main, 0.6f),
                onSurfaceMuted = lerp(Color.White, main, 0.3f),
                outline = lerp(dim(main, 0.3f), Color.Gray, 0.3f),
                selected = dim(main, 0.25f),
                trackEdge = accent,
                tileShade = lerp(Color.White, main, 0.18f),
                // The game's note glow: the first streak level's note colour, brightened.
                tileGlow = c.streaks.firstOrNull()?.let { bright(rgb(it.glow), 0.5f) } ?: accent,
                tileMark = dim(main, 0.3f),
                hold = bright(rgb(c.dark), 0.4f),
                accent = accent,
                accentAlt = accentAlt,
            )
        }

        private fun dim(c: Color, amount: Float) = lerp(c, Color.Black, amount)

        /** Mixes toward white until the colour is at least [minLuminance] bright. */
        private fun bright(c: Color, minLuminance: Float): Color {
            var t = 0f
            var out = c
            while (out.luminance() < minLuminance && t < 1f) {
                t += 0.05f
                out = lerp(c, Color.White, t)
            }
            return out
        }
    }
}

private val Display = FontFamily.SansSerif

/** Heavy, slightly italic headings and bold labels, like a game's menus. */
private fun appTypography(muted: Color): Typography = Typography().let { t ->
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
        bodySmall = t.bodySmall.copy(fontFamily = Display, color = muted),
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

/** The frame under every page: the backdrop and the default text colour. */
@Composable
fun AppSurface(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize().background(Palette.backdrop), color = Color.Transparent, contentColor = Palette.onSurface, content = content)
}

/** The app's theme; [colours] (the open project's) tint it, null keeps the app's own look. */
@Composable
fun BeatstudioTheme(colours: SongColours? = null, content: @Composable () -> Unit) {
    val themed = remember(colours) { ThemeColours.fromSong(colours) }
    // Pages read Palette directly: it is snapshot state, so they redraw with the new colours.
    SideEffect { Palette.themed = themed }
    val typography = remember(themed.onSurfaceMuted) { appTypography(themed.onSurfaceMuted) }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = themed.accent,
            onPrimary = themed.background,
            primaryContainer = themed.surfaceHigh,
            onPrimaryContainer = Palette.onSurface,
            secondary = themed.accentAlt,
            onSecondary = themed.background,
            // Selected chips and segmented buttons, and the empty part of sliders.
            secondaryContainer = themed.selected,
            onSecondaryContainer = Palette.onSurface,
            tertiary = Palette.perfectPlus,
            background = themed.background,
            onBackground = Palette.onSurface,
            surface = themed.surface,
            onSurface = Palette.onSurface,
            surfaceVariant = themed.surfaceHigh,
            onSurfaceVariant = themed.onSurfaceMuted,
            surfaceContainerLowest = themed.background,
            surfaceContainerLow = themed.backgroundMid,
            surfaceContainer = themed.surface,
            surfaceContainerHigh = themed.surfaceHigh,
            surfaceContainerHighest = themed.surfaceHigh,
            outline = themed.outline,
            outlineVariant = themed.outline.copy(alpha = 0.5f),
            error = Palette.miss,
        ),
        typography = typography,
        shapes = AppShapes,
        content = content,
    )
}
