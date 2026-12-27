package com.spartan.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.spartan.domain.engine.RecoveryZone
import com.spartan.ui.theme.CalmDarkColors
import com.spartan.ui.theme.CalmLightColors
import com.spartan.ui.theme.DarkColors
import com.spartan.ui.theme.DayHills
import com.spartan.ui.theme.DayHillsDark
import com.spartan.ui.theme.LightColors
import com.spartan.ui.theme.NightDark
import com.spartan.ui.theme.NightLight
import com.spartan.ui.theme.Skies
import com.spartan.ui.theme.TodayMark
import com.spartan.ui.theme.quieter
import com.spartan.ui.theme.todayBlockColors
import com.spartan.ui.components.OPEN_DAY_ALPHA
import com.spartan.ui.theme.insightsBlockColors
import com.spartan.ui.theme.weekBlockColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * Every text and mark pair the redesign relies on, by the WCAG 2.x formula: text 4.5:1, non-text
 * (the sun, chart lines, the check, control outlines) 3:1. Tints are alpha-composited over their
 * surface first, as they are drawn. All schemes: light, dark, their calmer versions, and the night
 * the day ends on in each theme.
 */
class TokenContrastTest {

    private fun channel(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double {
        val argb = color.toArgb()
        return 0.2126 * channel(argb shr 16 and 0xFF) + 0.7152 * channel(argb shr 8 and 0xFF) + 0.0722 * channel(argb and 0xFF)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun tint(color: Color, alpha: Float, over: Color) = color.copy(alpha = alpha).compositeOver(over)

    private val failures = mutableListOf<String>()

    private fun check(label: String, fg: Color, bg: Color, need: Double) {
        val ratio = contrast(fg, bg)
        if (ratio < need) failures += "%s: %.2f:1, needs %.1f:1".format(label, ratio, need)
    }

    private fun text(label: String, fg: Color, bg: Color) = check(label, fg, bg, 4.5)
    private fun mark(label: String, fg: Color, bg: Color) = check(label, fg, bg, 3.0)

    private fun assertNoFailures() = assertTrue(failures.joinToString("\n"), failures.isEmpty())

    private val schemes = mapOf(
        "light" to LightColors,
        "dark" to DarkColors,
        "calm light" to CalmLightColors,
        "calm dark" to CalmDarkColors,
        "night" to NightLight,
        "dark night" to NightDark,
    )

    private fun ColorScheme.isDark() = luminance(surface) < 0.2

    @Test
    fun everySchemesTextRoles_meet4point5() {
        schemes.forEach { (name, s) ->
            for ((bgName, bg) in listOf("surface" to s.surface, "background" to s.background, "surfaceVariant" to s.surfaceVariant, "surfaceContainer" to s.surfaceContainer, "surfaceContainerHigh" to s.surfaceContainerHigh)) {
                text("$name onSurface on $bgName", s.onSurface, bg)
                text("$name onSurfaceVariant on $bgName", s.onSurfaceVariant, bg)
                text("$name primary on $bgName", s.primary, bg)
            }
            text("$name onPrimary on primary", s.onPrimary, s.primary)
            text("$name onPrimaryContainer on primaryContainer", s.onPrimaryContainer, s.primaryContainer)
            text("$name onSecondary on secondary", s.onSecondary, s.secondary)
            text("$name onSecondaryContainer on secondaryContainer", s.onSecondaryContainer, s.secondaryContainer)
            text("$name tertiary on surface", s.tertiary, s.surface)
            text("$name onTertiary on tertiary", s.onTertiary, s.tertiary)
            text("$name onTertiaryContainer on tertiaryContainer", s.onTertiaryContainer, s.tertiaryContainer)
            text("$name inversePrimary on inverseSurface", s.inversePrimary, s.inverseSurface)
            text("$name inverseOnSurface on inverseSurface", s.inverseOnSurface, s.inverseSurface)
            // StatusPill INFO and the urgency chip draw primary on its own tint.
            text("$name primary on its 14% tint", s.primary, tint(s.primary, 0.14f, s.surface))
            text("$name primary on its 12% tint", s.primary, tint(s.primary, 0.12f, s.surface))
            // NEUTRAL status pills draw onSurfaceVariant on its own tint.
            text("$name onSurfaceVariant on its 14% tint", s.onSurfaceVariant, tint(s.onSurfaceVariant, 0.14f, s.surface))
            mark("$name primary on primaryContainer", s.primary, s.primaryContainer)
            mark("$name primary on surfaceContainerHighest (track)", s.primary, s.surfaceContainerHighest)
            // The outline is the only boundary of an unchecked switch and an outlined field.
            mark("$name outline on surface", s.outline, s.surface)
            mark("$name outline on background", s.outline, s.background)
            mark("$name outline (switch thumb) on surfaceContainerHighest (switch track)", s.outline, s.surfaceContainerHighest)
        }
        assertNoFailures()
    }

    @Test
    fun standardPalette_isTheDayPalette() {
        assertEquals(Color(0xFFF7FAF8), LightColors.background)
        assertEquals(Color(0xFF12241F), LightColors.onSurface)
        assertEquals(Color(0xFF47574F), LightColors.onSurfaceVariant)
        assertEquals(Color(0xFF0B5D4E), LightColors.primary)
        assertTrue(contrast(LightColors.onSurfaceVariant, LightColors.background) > 7.0)
        assertTrue(contrast(DarkColors.onSurfaceVariant, DarkColors.surface) > 7.0)
    }

    @Test
    fun todaysPoster_canBeReadInEveryState_lightDarkAndCalmer() {
        val fills = mapOf(
            RecoveryZone.GREEN to (Color(0xFF0A6B4C) to Color(0xFF0F3523)),
            RecoveryZone.YELLOW to (Color(0xFFFFC72E) to Color(0xFF2C2205)),
            RecoveryZone.RED to (Color(0xFFB3321D) to Color(0xFF381510)),
            null to (Color(0xFFFFF3D6) to Color(0xFF16302A)),
        )
        for ((zone, pair) in fills) for (dark in listOf(false, true)) for (calm in listOf(false, true)) for (neutral in listOf(false, true)) {
            val block = todayBlockColors(zone, neutral, dark, calm)
            if (!neutral && (!calm || zone == null)) assertEquals(if (dark) pair.second else pair.first, block.fill)
            // A day held back for pain or a reading looks the same whatever its score.
            if (neutral) assertEquals(todayBlockColors(null, true, dark, calm), block)
            val name = "zone=$zone neutral=$neutral dark=$dark calm=$calm"
            // The score is the same pair the other way round, so this covers it too.
            text("$name words", block.ink, block.fill)
            mark("$name usual band", tint(block.ink, 0.8f, block.fill), block.fill)
            // The one button on a poster without a score.
            if (zone == null) mark("$name import button", if (dark) TodayMark.dark else TodayMark.light, block.fill)
        }
        assertNoFailures()
    }

    @Test
    fun theBlocksOfInsightsAndProgress_canBeRead_andAnOpenDayIsStillSeen() {
        for (dark in listOf(false, true)) for (calm in listOf(false, true)) {
            text("insights dark=$dark calm=$calm", insightsBlockColors(dark, calm).let { it.ink }, insightsBlockColors(dark, calm).fill)
            val week = weekBlockColors(dark, calm)
            text("progress dark=$dark calm=$calm", week.ink, week.fill)
            mark("open day dark=$dark calm=$calm", tint(week.ink, OPEN_DAY_ALPHA, week.fill), week.fill)
        }
        assertNoFailures()
    }

    /** "Import a newer export" and the outcome of an import, in both themes. */
    @Test
    fun wordsOnTheTodayColor_andOnAFailedImport_canBeRead() {
        text("light today button", TodayMark.onLight, TodayMark.light)
        text("dark today button", TodayMark.onDark, TodayMark.dark)
        schemes.forEach { (name, s) -> text("$name onErrorContainer on errorContainer", s.onErrorContainer, s.errorContainer) }
        assertNoFailures()
    }

    /** Every place text or the sun can land on the sky: a gradient, with or without the pale "usual" band. */
    private fun skyUnder(sky: List<Color>, band: Color): List<Pair<Color, Color>> =
        sky.zipWithNext().flatMap { (from, to) -> (0..10).map { lerp(from, to, it / 10f) } }.map { it to band.compositeOver(it) }

    @Test
    fun landscapeSky_carriesTheSunAndItsText_inEveryZoneAndTheme() {
        val calm = listOf<(Color) -> Color>({ it }, { it.quieter() })
        for ((theme, skies, band, ink) in listOf(
            Sky("light", Skies.light, Skies.bandLight, LightColors.onSurface),
            Sky("dark", Skies.dark, Skies.bandDark, DarkColors.onSurface),
        )) for ((zone, lit) in skies) for (quiet in calm) {
            // A white glow parts the sun from a pale sky; in the dark the sun is bright enough alone.
            if (theme == "light") mark("$theme $zone sun in its glow", lit.second, Skies.glowLight)
            for ((bare, banded) in skyUnder(lit.first.map(quiet), band)) {
                if (theme == "dark") {
                    mark("$theme $zone sun on the sky", lit.second, bare)
                    mark("$theme $zone sun on the band", lit.second, banded)
                    text("$theme $zone ink in the glow", ink, lit.second.copy(alpha = Skies.GLOW_DARK / 2).compositeOver(banded))
                }
                text("$theme $zone ink on the sky", ink, bare)
                text("$theme $zone ink on the band", ink, banded)
            }
        }
        for ((plain, ink) in listOf(Skies.plainLight to LightColors.onSurface, Skies.plainDark to DarkColors.onSurface)) {
            plain.forEach { text("ink on the plain sky", ink, it) }
        }
        assertNoFailures()
    }

    private data class Sky(val theme: String, val skies: Map<RecoveryZone, Pair<List<Color>, Color>>, val band: Color, val ink: Color)

    /** A low score puts the number over the farthest hills. */
    @Test
    fun aLowScoresNumber_staysReadableOverTheHills() {
        text("light number on the hills", LightColors.onSurface, DayHills.first())
        text("dark number on the hills", DarkColors.onSurface, DayHillsDark.first())
        assertNoFailures()
    }

    @Test
    fun todaysDot_showsOnThePageTheCardsAndYourUsual() {
        for ((name, s) in listOf("light" to LightColors, "calm light" to CalmLightColors)) {
            for (bg in listOf(s.background, s.surface, s.surfaceContainer, s.primaryContainer)) mark("$name today's dot", TodayMark.light, bg)
        }
        for ((name, s) in listOf("dark" to DarkColors, "calm dark" to CalmDarkColors)) {
            for (bg in listOf(s.background, s.surface, s.surfaceContainer, s.primaryContainer)) mark("$name today's dot", TodayMark.dark, bg)
        }
        for ((name, s) in listOf("night" to NightLight, "dark night" to NightDark)) {
            mark("$name slept hours on the track", s.tertiary, s.surfaceContainerHighest)
        }
        assertNoFailures()
    }

    @Test
    fun theCompletionCheck_andADoneRow_stayReadable() {
        val lightGreen = LightColors.primary
        val darkGreen = DarkColors.primary
        mark("light check circle on surface", lightGreen, LightColors.surface)
        mark("light check mark on the circle", Color.White, lightGreen)
        mark("dark check circle on surface", darkGreen, DarkColors.surface)
        mark("dark check mark on the circle", Color(0xFF04211D), darkGreen)
        mark("unchecked outline, light", LightColors.onSurfaceVariant, LightColors.surface)
        mark("unchecked outline, dark", DarkColors.onSurfaceVariant, DarkColors.surface)
        // A done row keeps its normal text colours on the faint green tint.
        val lightDone = tint(lightGreen, 0.08f, LightColors.surface)
        val darkDone = tint(darkGreen, 0.12f, DarkColors.surface)
        text("light done title", LightColors.onSurface, lightDone)
        text("light done meta", LightColors.onSurfaceVariant, lightDone)
        text("dark done title", DarkColors.onSurface, darkDone)
        text("dark done meta", DarkColors.onSurfaceVariant, darkDone)
        assertNoFailures()
    }
}
