package com.spartan.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Spartan's palette: morning-mist paper, deep green ink and one teal. The colour on a screen belongs
 * to the sky (Scene.kt); everything here stays quiet so the sun, the next step and what is done are
 * what you see. Teal means one of two things: you can press it, or you have done it.
 *
 * Lists sit straight on the page or on [ColorScheme.surfaceContainer]; white is kept for the one
 * raised card, the next step. TokenContrastTest checks every text and mark pair in all four schemes,
 * and every Material role is set on purpose so none falls back to the baseline purple.
 */
internal val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF0B5D4E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E8DF),
    onPrimaryContainer = Color(0xFF0B2E28),
    secondary = Color(0xFF2F4540),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE1EAE5),
    onSecondaryContainer = Color(0xFF12241F),
    tertiary = Color(0xFF7E5613),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF7E7C8),
    onTertiaryContainer = Color(0xFF2A1A00),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF12241F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF12241F),
    surfaceVariant = Color(0xFFEBF2EE),
    onSurfaceVariant = Color(0xFF47574F),
    surfaceTint = Color(0xFF0B5D4E),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFDCE5E0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F6F3),
    surfaceContainer = Color(0xFFEBF2EE),
    surfaceContainerHigh = Color(0xFFE6EEEA),
    surfaceContainerHighest = Color(0xFFE1EAE5),
    outline = Color(0xFF6E837A),
    outlineVariant = Color(0xFFD3DFD9),
    inverseSurface = Color(0xFF16302A),
    inverseOnSurface = Color(0xFFEAF3EF),
    inversePrimary = Color(0xFF84D5C4),
)

internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF84D5C4),
    onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF1D3A34),
    onPrimaryContainer = Color(0xFFBFEFE3),
    secondary = Color(0xFFB7C4C2),
    onSecondary = Color(0xFF1E2A28),
    secondaryContainer = Color(0xFF26332F),
    onSecondaryContainer = Color(0xFFDCE9E4),
    tertiary = Color(0xFFE7B25A),
    onTertiary = Color(0xFF2A1A00),
    tertiaryContainer = Color(0xFF3E2C08),
    onTertiaryContainer = Color(0xFFFBDDA6),
    background = Color(0xFF0C1312),
    onBackground = Color(0xFFEAF1EF),
    surface = Color(0xFF151E1C),
    onSurface = Color(0xFFEAF1EF),
    surfaceVariant = Color(0xFF1F2A27),
    onSurfaceVariant = Color(0xFFA3B6B0),
    surfaceTint = Color(0xFF84D5C4),
    surfaceBright = Color(0xFF26332F),
    surfaceDim = Color(0xFF0C1312),
    surfaceContainerLowest = Color(0xFF080E0D),
    surfaceContainerLow = Color(0xFF121A18),
    surfaceContainer = Color(0xFF182220),
    surfaceContainerHigh = Color(0xFF1F2A27),
    surfaceContainerHighest = Color(0xFF26332F),
    outline = Color(0xFF7F958E),
    outlineVariant = Color(0xFF2C3B37),
    inverseSurface = Color(0xFFEAF1EF),
    inverseOnSurface = Color(0xFF1A2220),
    inversePrimary = Color(0xFF0B5D4E),
)

// Every role reads its radius from [Radius], so hand-drawn shapes (the completion morph) and the
// theme's shape roles can never drift apart.
private val SpartanShapes = Shapes(
    extraSmall = RoundedCornerShape(Radius.chip),
    small = RoundedCornerShape(Radius.tile),
    medium = RoundedCornerShape(Radius.medium),
    large = RoundedCornerShape(Radius.card),
    extraLarge = RoundedCornerShape(Radius.extraLarge),
)

/**
 * The calmer theme (You → Display): the same layout and neutrals with the accent, container and
 * tertiary chroma roughly halved in OKLCH. Surfaces, outlines and onSurface roles are copied
 * unchanged, so their audited contrast holds. The sky quiets separately (quieter), and the calmer
 * theme also stills celebration motion (LocalCalmMode).
 *
 * Contrast is by the WCAG 2.x formula — (L1 + 0.05) / (L2 + 0.05) on linearised sRGB, tints
 * alpha-composited over surface first; text needs 4.5:1, non-text 3:1. TokenContrastTest asserts
 * every changed pair (onPrimary on primary, primary on surface / background / its 12% and 14%
 * tints, the containers, tertiary, inversePrimary) for both calm schemes.
 */
internal val CalmLightColors: ColorScheme = LightColors.copy(
    primary = Color(0xFF3E625C),
    primaryContainer = Color(0xFFE2EBE9),
    onPrimaryContainer = Color(0xFF15211F),
    secondary = Color(0xFF3A4448),
    secondaryContainer = Color(0xFFE8EDEC),
    onSecondaryContainer = Color(0xFF182120),
    tertiary = Color(0xFF6F5B3E),
    tertiaryContainer = Color(0xFFF0E9DE),
    onTertiaryContainer = Color(0xFF261E12),
    surfaceTint = Color(0xFF3E625C),
    inversePrimary = Color(0xFFA6C8C1),
)

internal val CalmDarkColors: ColorScheme = DarkColors.copy(
    primary = Color(0xFF9DC4BC),
    onPrimary = Color(0xFF132420),
    primaryContainer = Color(0xFF223330),
    onPrimaryContainer = Color(0xFFD2E4E0),
    secondary = Color(0xFFB5C0BE),
    secondaryContainer = Color(0xFF212A28),
    onSecondaryContainer = Color(0xFFD8E0DE),
    tertiary = Color(0xFFD5BC93),
    onTertiary = Color(0xFF2A2114),
    tertiaryContainer = Color(0xFF3A3224),
    onTertiaryContainer = Color(0xFFEFE2CA),
    surfaceTint = Color(0xFF9DC4BC),
    inversePrimary = Color(0xFF3E625C),
)

/**
 * Spartan's theme. [calmer] picks the lower-chroma scheme and provides [LocalCalmMode], which
 * stills the motion that checks rememberReducedMotion (sweeps, expands, Lottie moments); library
 * motion such as sheet slides follows only the system setting. [wallpaperColours] uses the
 * system's wallpaper-derived scheme on Android 12+ (ignored below, where there is none); it wins
 * over the calmer colours when both are on — the user picked their own palette — while calm
 * motion stays.
 */
@Composable
fun SpartanTheme(
    calmer: Boolean = false,
    wallpaperColours: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val colorScheme = when {
        wallpaperColours && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        calmer -> if (dark) CalmDarkColors else CalmLightColors
        else -> if (dark) DarkColors else LightColors
    }
    CompositionLocalProvider(LocalCalmMode provides calmer) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SpartanTypography,
            shapes = SpartanShapes,
            content = content,
        )
    }
}
