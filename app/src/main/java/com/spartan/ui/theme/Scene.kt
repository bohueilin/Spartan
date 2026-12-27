package com.spartan.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.spartan.domain.engine.RecoveryZone
import kotlin.math.pow

/**
 * The landscape in Spartan's launcher mark, drawn: a sky, a sun and four lines of hills. [sky] runs
 * from the top of the screen to the horizon and [hills] from the farthest line to the nearest.
 * [page] is what the nearest hills fade into, so the picture never ends in an edge.
 */
@Immutable
data class Scene(
    val sky: List<Color>,
    val sun: Color,
    val glow: Color,
    val band: Color,
    val hills: List<Color>,
    val trees: Color,
    val page: Color,
)

/** The poster at the top of Today: one solid color and the one ink that is read on it. */
@Immutable
internal data class TodayColors(val fill: Color, val ink: Color)

/**
 * The zone's own color, pale paper while there is no score, and a [neutral] one while loading or when
 * the plan is held back, so a green score never seems to argue with rest. In the dark the color is in
 * the words and the ground stays deep, so the screen never glares.
 */
internal fun todayBlockColors(zone: RecoveryZone?, neutral: Boolean, dark: Boolean, calm: Boolean): TodayColors {
    val ink = LightColors.onSurface
    val colors = when {
        neutral -> if (dark) TodayColors(Color(0xFF1C2B27), DarkColors.onSurface) else TodayColors(Color(0xFFE4ECE9), ink)
        zone == null -> if (dark) TodayColors(Color(0xFF16302A), Color.White) else TodayColors(Color(0xFFFFF3D6), ink)
        zone == RecoveryZone.GREEN -> if (dark) TodayColors(Color(0xFF0F3523), Color(0xFF5CE09D)) else TodayColors(Color(0xFF0A6B4C), Color.White)
        zone == RecoveryZone.YELLOW -> if (dark) TodayColors(Color(0xFF2C2205), Color(0xFFF7C628)) else TodayColors(Color(0xFFFFC72E), ink)
        else -> if (dark) TodayColors(Color(0xFF381510), Color(0xFFFF8E7A)) else TodayColors(Color(0xFFB3321D), Color.White)
    }
    return if (!calm || neutral || zone == null) colors else colors.calmed(dark)
}

/** The block at the top of Progress. Teal means done, and no zone uses it, so it never reads as a score. */
internal fun weekBlockColors(dark: Boolean, calm: Boolean): TodayColors {
    val colors = TodayColors(if (dark) Color(0xFF16302A) else LightColors.primary, Color.White)
    return if (calm) colors.calmed(dark) else colors
}

/** The block at the top of Insights: the page's ink turned round, because its readings carry no zone and no verdict. */
internal fun insightsBlockColors(dark: Boolean, calm: Boolean): TodayColors {
    val colors = if (dark) TodayColors(Color(0xFF1C2B27), DarkColors.onSurface) else TodayColors(LightColors.onSurface, Color.White)
    return if (calm) colors.calmed(dark) else colors
}

private fun TodayColors.calmed(dark: Boolean): TodayColors {
    val page = if (dark) CalmDarkColors else CalmLightColors
    return TodayColors(lerp(fill, page.background, 0.76f), page.onSurface)
}

/**
 * Sky and sun for each recovery zone, and a plain sky with no sun when there is no reading. The zone
 * is always also a word and a number. A bright sun cannot stand out from a pale sky by itself, so in
 * the light theme a white glow parts them; every sun is at least 3:1 on its glow, or on its sky in the
 * dark, and page ink at least 4.5:1 on all of it (TokenContrastTest).
 */
internal object Skies {
    val light = mapOf(
        RecoveryZone.GREEN to (listOf(Color(0xFFB9DDE0), Color(0xFFDCEBDD), Color(0xFFF8EBC2)) to Color(0xFFC98500)),
        RecoveryZone.YELLOW to (listOf(Color(0xFFC6DFD9), Color(0xFFE6E9DC), Color(0xFFFBDDB4)) to Color(0xFFC65210)),
        RecoveryZone.RED to (listOf(Color(0xFFCBD8DA), Color(0xFFEBDDD3), Color(0xFFF6C9AE)) to Color(0xFFB5341F)),
    )
    val dark = mapOf(
        RecoveryZone.GREEN to (listOf(Color(0xFF0B2024), Color(0xFF17382F), Color(0xFF4A4A22)) to Color(0xFFF0C24B)),
        RecoveryZone.YELLOW to (listOf(Color(0xFF0D1F22), Color(0xFF1C3634), Color(0xFF5E4129)) to Color(0xFFF6A862)),
        RecoveryZone.RED to (listOf(Color(0xFF10191E), Color(0xFF2C2A30), Color(0xFF613126)) to Color(0xFFFF9478)),
    )
    val plainLight = listOf(Color(0xFFCBDCD8), Color(0xFFE2E9E3), Color(0xFFEFF1E8))
    val plainDark = listOf(Color(0xFF0D1B1D), Color(0xFF152726), Color(0xFF22322F))
    val glowLight = Color.White
    const val GLOW_DARK = 0.3f
    val bandLight = Color.White.copy(alpha = 0.62f)
    val bandDark = Color.White.copy(alpha = 0.11f)
}

/** The sun away from the sky: the dot that means "today" on every scale, chart and week. */
internal object TodayMark {
    val light = Color(0xFFC65210)
    val dark = Color(0xFFF6A862)
    val onLight = Color.White
    val onDark = Color(0xFF2A1A00)
}

@Composable
fun todayColor(): Color = if (isSystemInDarkTheme()) TodayMark.dark else TodayMark.light

/** Words on [todayColor]. */
@Composable
fun onTodayColor(): Color = if (isSystemInDarkTheme()) TodayMark.onDark else TodayMark.onLight

internal val DayHills = listOf(Color(0xFF5E978A), Color(0xFF7FB1A3), Color(0xFF9CC4B7), Color(0xFFC6DED5))
internal val DayHillsDark = listOf(Color(0xFF2F5A54), Color(0xFF28504B), Color(0xFF1F433E), Color(0xFF18322F))

/**
 * The solid night the day's path ends on, as a colour scheme: it stays dark in the light theme, and
 * buttons, checks and text placed on it need no colours of their own. [ColorScheme.tertiary] marks
 * the hours slept on the [ColorScheme.surfaceContainerHighest] track.
 */
internal val NightLight: ColorScheme = DarkColors.copy(
    background = Color(0xFF0D2A2C),
    surface = Color(0xFF0D2A2C),
    onSurface = Color(0xFFEAF3EF),
    onSurfaceVariant = Color(0xFFB4CBC3),
    surfaceVariant = Color(0xFF17393A),
    surfaceContainer = Color(0xFF17393A),
    surfaceContainerHigh = Color(0xFF1C4041),
    surfaceContainerHighest = Color(0xFF23494A),
    primaryContainer = Color(0xFF23494A),
    secondaryContainer = Color(0xFF23494A),
    onSecondaryContainer = Color(0xFFEAF3EF),
    outline = Color(0xFF9FBDB4),
    outlineVariant = Color(0xFF23494A),
    tertiary = Color(0xFFF0B46A),
)

internal val NightDark: ColorScheme = DarkColors.copy(
    background = Color(0xFF081418),
    surface = Color(0xFF081418),
    surfaceVariant = Color(0xFF102226),
    surfaceContainer = Color(0xFF102226),
    surfaceContainerHigh = Color(0xFF142A2E),
    surfaceContainerHighest = Color(0xFF1B3236),
    primaryContainer = Color(0xFF1B3236),
    secondaryContainer = Color(0xFF1B3236),
    onSecondaryContainer = Color(0xFFEAF1EF),
    outline = Color(0xFF7F958E),
    outlineVariant = Color(0xFF1B3236),
    tertiary = Color(0xFFF0B46A),
)

private val NightHills = listOf(Color(0xFF2A5F5B), Color(0xFF1F504E), Color(0xFF17423F), Color(0xFF123638))
private val NightHillsDark = listOf(Color(0xFF17343A), Color(0xFF122B30), Color(0xFF0F252A), Color(0xFF0B1A1E))

@Composable
fun nightColors(): ColorScheme = if (isSystemInDarkTheme()) NightDark else NightLight

/** The same lightness with about half the chroma, for the calmer theme's pictures. */
internal fun Color.quieter(): Color {
    val l = luminance()
    val grey = if (l <= 0.0031308f) l * 12.92f else 1.055f * l.pow(1 / 2.4f) - 0.055f
    return lerp(this, Color(grey, grey, grey), 0.45f)
}

private fun Scene.quietedIf(calm: Boolean) = if (!calm) this else copy(
    sky = sky.map { it.quieter() }, hills = hills.map { it.quieter() }, trees = trees.quieter(),
)

/** Landscape for the welcome screen, goal choices and unscored illustrations. */
@Composable
fun dayScene(zone: RecoveryZone?): Scene {
    val dark = isSystemInDarkTheme()
    val lit = zone?.let { (if (dark) Skies.dark else Skies.light).getValue(it) }
    return Scene(
        sky = lit?.first ?: if (dark) Skies.plainDark else Skies.plainLight,
        sun = lit?.second ?: Color.Unspecified,
        glow = if (dark) (lit?.second ?: Color.Transparent).copy(alpha = Skies.GLOW_DARK) else Skies.glowLight,
        band = if (dark) Skies.bandDark else Skies.bandLight,
        hills = if (dark) DayHillsDark else DayHills,
        trees = if (dark) Color(0xFF17302C) else Color(0xFF8DB9AB),
        page = MaterialTheme.colorScheme.background,
    ).quietedIf(LocalCalmMode.current)
}

/** The same hills after dark, where the day's path ends. The sky starts in the page's own colour. */
@Composable
fun nightScene(): Scene {
    val dark = isSystemInDarkTheme()
    val page = MaterialTheme.colorScheme.background
    val hills = if (dark) NightHillsDark else NightHills
    return Scene(
        sky = listOf(page, lerp(page, hills.first(), 0.62f), hills[1]),
        sun = Color.Unspecified,
        glow = Color.Unspecified,
        band = Color.Unspecified,
        hills = hills,
        trees = if (dark) Color(0xFF0A191C) else Color(0xFF0F3233),
        page = nightColors().background,
    ).quietedIf(LocalCalmMode.current)
}
