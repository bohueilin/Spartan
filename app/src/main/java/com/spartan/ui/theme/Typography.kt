package com.spartan.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.spartan.R

/**
 * One typeface, one scale, and Archivo for [TodayAnswer] alone. Inter (SIL OFL, see docs/licenses) ships as a single variable font, so
 * every weight below is the same file read at a different `wght` value. Titles from 20sp up also use
 * its display cut (`opsz` 32) with rounder letters: a single-storey a and softer quotes and commas.
 *
 * Weights live in the scale, not at call sites: a screen should never need its own FontWeight.
 * Nothing is smaller than 13sp, and no label is set in capitals. Lines break evenly, so a sentence
 * does not leave one word alone on its last line.
 */
@OptIn(ExperimentalTextApi::class) // variable-font axis settings; stable on every API level we ship
private fun inter(weight: Int, opticalSize: Float) = Font(
    R.font.inter_variable,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", opticalSize)),
)

val Inter = FontFamily(inter(400, 14f), inter(500, 14f), inter(600, 14f), inter(700, 14f))
private val InterDisplay = FontFamily(inter(600, 32f), inter(700, 32f))

private fun text(size: Int, line: Int, weight: Int, tracking: Double = 0.0) = TextStyle(
    fontFamily = Inter,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.em,
    lineBreak = LineBreak.Heading,
)

private fun display(size: Int, line: Int, tracking: Double) = text(size, line, 700, tracking)
    .copy(fontFamily = InterDisplay, fontFeatureSettings = "cv11, ss03, cv06")

/** Archivo (SIL OFL, see docs/licenses), wide and heavy: only Today's one answer and its score. */
@OptIn(ExperimentalTextApi::class)
private val Archivo = FontFamily(
    Font(
        R.font.archivo_variable, FontWeight(800),
        variationSettings = FontVariation.Settings(FontVariation.weight(800), FontVariation.width(110f)),
    ),
)
internal val TodayAnswer = TextStyle(fontFamily = Archivo, fontWeight = FontWeight(800), letterSpacing = (-0.028).em, lineBreak = LineBreak.Heading)

val SpartanTypography = Typography(
    displayLarge = display(48, 52, -0.032), // a reading, alone on its page
    displayMedium = display(40, 44, -0.032),
    displaySmall = display(36, 40, -0.032),
    headlineLarge = display(30, 36, -0.026), // tab titles and tonight
    headlineMedium = display(26, 32, -0.022), // page titles
    headlineSmall = display(22, 28, -0.018), // the next step, and one-line answers
    titleLarge = display(20, 26, -0.014), // section titles
    titleMedium = text(17, 24, 600, -0.008), // row titles
    titleSmall = text(15, 22, 600),
    bodyLarge = text(16, 24, 400),
    bodyMedium = text(15, 22, 400),
    bodySmall = text(14, 20, 400),
    labelLarge = text(16, 20, 600), // buttons
    labelMedium = text(14, 20, 600),
    labelSmall = text(13, 18, 600),
)
