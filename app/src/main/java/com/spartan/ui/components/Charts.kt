package com.spartan.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.model.MetricType
import com.spartan.ui.theme.Motion
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.SpartanTheme
import com.spartan.ui.theme.heroColors
import com.spartan.ui.theme.metricAccent
import com.spartan.ui.theme.rememberReducedMotion
import com.spartan.ui.theme.zoneOnHeroColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The share of the ring the arc covers: exactly the recovery score, clamped to 0–100%. */
internal fun ringFraction(score: Int): Float = score.coerceIn(0, 100) / 100f

/**
 * The verdict ring: a track and an arc that fills to exactly [score] percent — the real recovery,
 * never an example value ([ringFraction]). It sweeps in once, on the first verdict of the day
 * ([playOnce]), calling [onPlayed] as it starts so leaving mid-way never replays it; a screen
 * visit, reduce-motion and the calmer theme show the final arc straight away (a reduced-motion
 * first sight still calls [onPlayed], so turning motion back on later never replays the day's). Decorative to
 * TalkBack, with [OneShotKey] as the test hook: the caller states colour, word and number in text
 * ([content] is centred inside the ring).
 */
@Composable
fun RecoveryRing(
    score: Int,
    arcColor: Color,
    trackColor: Color,
    playOnce: Boolean,
    onPlayed: () -> Unit,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 12.dp,
    content: @Composable BoxScope.() -> Unit = {},
) = RecoveryLottieRing(score, arcColor, trackColor, playOnce, onPlayed, modifier, strokeWidth, content)

/**
 * A ring whose arc covers exactly [fraction] (clamped to 0–1) of the circle — a recovery score, or a
 * goal's count against its weekly target. Butt caps, so the arc ends on the value's own angle
 * rather than a rounded cap past it. With [playOnce] it sweeps in from empty once ([onPlayed] is
 * called as it starts; under reduced motion it shows the value at once and still calls [onPlayed],
 * so the moment is used up); otherwise it shows the value at once. A later change of [fraction] (a
 * re-sync, a session logged) re-settles the arc with Motion.measure — never overshooting — and
 * snaps under reduce-motion or the calmer theme. Decorative to TalkBack, with [OneShotKey] as the
 * test hook; [content] is centred inside.
 */
@Composable
fun MeasureRing(
    fraction: Float,
    arcColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    playOnce: Boolean = false,
    onPlayed: () -> Unit = {},
    strokeWidth: Dp = 12.dp,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val reducedMotion = rememberReducedMotion()
    // Decided once per visit: the caller turning playOnce off after onPlayed must not cut it short.
    val playback = remember { oneShotPlayback(endState = true, changedWhileShown = playOnce, reducedMotion = reducedMotion) }
    val latestOnPlayed by rememberUpdatedState(onPlayed)
    val target = fraction.coerceIn(0f, 1f)
    val sweep = remember { Animatable(if (playback == OneShot.PLAY_ONCE) 0f else target) }
    var reported by remember { mutableStateOf(false) }
    LaunchedEffect(target, reducedMotion) {
        // First sight of a fresh verdict uses the moment up, animated or not.
        if (playOnce && !reported) {
            reported = true
            latestOnPlayed()
        }
        if (reducedMotion) sweep.snapTo(target) else sweep.animateTo(target, Motion.measure())
    }
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize().clearAndSetSemantics { oneShot = if (reducedMotion) OneShot.SHOW_FINAL else playback }) {
            val stroke = strokeWidth.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(trackColor, 0f, 360f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
            if (sweep.value > 0f) {
                drawArc(
                    arcColor,
                    startAngle = -90f,
                    sweepAngle = 360f * sweep.value,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Butt),
                )
            }
        }
        content()
    }
}

/**
 * Charts that already drew in during this app session: each chart draws in once — the chart-draw
 * moment — never again on a revisit, a scroll back or a rotation.
 */
internal object ChartDrawSession {
    private val drawn = mutableSetOf<String>()

    @Synchronized
    fun claim(key: String): Boolean = drawn.add(key)

    @Synchronized
    fun reset() = drawn.clear()
}

/**
 * Which of a row of labels fit without overlapping: every label when they fit, otherwise every
 * second, third, … counted back from the newest (rightmost), so "Today" always shows and the kept
 * days stay evenly spaced. Label i is [widths] wide, centred on [centers] i but kept inside
 * [totalWidth], and needs [gap] clear of its neighbour. At large font sizes this thins the row
 * instead of overlapping or clipping words; a label too wide for the row still shows alone.
 */
internal fun visibleLabelIndices(centers: List<Float>, widths: List<Int>, totalWidth: Int, gap: Int): Set<Int> {
    if (centers.isEmpty()) return emptySet()
    val last = centers.lastIndex
    fun left(i: Int) = (centers[i] - widths[i] / 2f).coerceIn(0f, (totalWidth - widths[i]).toFloat().coerceAtLeast(0f))
    for (stride in 1..centers.size) {
        val kept = (last downTo 0 step stride).toList() // newest first
        val fits = kept.zipWithNext().all { (right, leftNeighbour) -> left(leftNeighbour) + widths[leftNeighbour] + gap <= left(right) }
        if (fits) return kept.toSet()
    }
    return setOf(last)
}

/** "Mon", "Tue", … for each reading's date, with today's reading called "Today". */
@Composable
fun rememberChartDayLabels(dates: List<LocalDate>, today: LocalDate = LocalDate.now()): List<String> {
    val todayLabel = stringResource(R.string.chart_today)
    val locale = Locale.getDefault()
    return remember(dates, today, todayLabel, locale) {
        val weekday = DateTimeFormatter.ofPattern("EEE", locale)
        dates.map { if (it == today) todayLabel else it.format(weekday) }
    }
}

/** Relative calendar positions. Without dates, preserve reading order and leave dates unknown. */
internal fun chartPositions(dates: List<LocalDate>, axis: List<LocalDate>, count: Int): List<Float> {
    val span = if (axis.isEmpty()) 0L else axis.last().toEpochDay() - axis.first().toEpochDay()
    if (span <= 0 || dates.size != count) return List(count) { it.toFloat() / (count - 1).coerceAtLeast(1) }
    return dates.map { (it.toEpochDay() - axis.first().toEpochDay()).toFloat() / span }
}

/**
 * A metric's recent days as one chart: the user's usual range as a shaded band labelled with its
 * numbers ([usualLabel], e.g. "Your usual 49–78%"), the line drawn oldest → newest in [color],
 * [dayLabels] under it, and the latest point labelled with its value ([latestLabel]). TalkBack hears
 * the whole chart as [summary] — the value, the usual and the trend in one sentence — never the
 * marks. With [drawKey] the line draws in once per app session (Motion.measure, no overshoot);
 * reduce-motion and the calmer theme show it whole and still use the draw-in up, so it never plays
 * on a later ordinary visit. Fewer than two values draws nothing. Daily signals use [readingDates]
 * to leave gaps, with [axisDates] also including the days on which nothing was recorded.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrendChart(
    values: List<Double>,
    dayLabels: List<String>,
    color: Color,
    summary: String,
    latestLabel: String,
    modifier: Modifier = Modifier,
    usualLow: Double? = null,
    usualHigh: Double? = null,
    usualLabel: String? = null,
    drawKey: String? = null,
    chartHeight: Dp = 96.dp,
    axisCaptions: List<String> = emptyList(),
    readingDates: List<LocalDate> = emptyList(),
    axisDates: List<LocalDate> = readingDates,
    tickLabel: ((Double) -> String)? = null,
) {
    if (values.size < 2) return
    val reducedMotion = rememberReducedMotion()
    // Claimed first, whatever the motion setting: a reduced-motion sight uses the draw-in up.
    val animate = remember(drawKey) { drawKey != null && ChartDrawSession.claim(drawKey) && !reducedMotion }
    val progress = remember(drawKey) { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(drawKey, reducedMotion) {
        if (reducedMotion) progress.snapTo(1f) else if (animate) progress.animateTo(1f, Motion.measure())
    }

    val colors = MaterialTheme.colorScheme
    val shown = if (reducedMotion) 1f else progress.value.coerceIn(0f, 1f)
    val bandFill = color.copy(alpha = 0.14f * shown)
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(color = colors.onPrimary)
    val tickStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val all = values + listOfNotNull(usualLow, usualHigh)
    val min = all.min()
    val max = all.max()
    val ticks = if (tickLabel == null || LocalDensity.current.fontScale > 1.4f) emptyList() else {
        // Prefer the endpoints when a midpoint would display the same rounded label.
        listOf(min, max, (min + max) / 2).distinctBy(tickLabel).map { it to measurer.measure(tickLabel(it), tickStyle) }
    }
    val tickWidth = with(LocalDensity.current) { ticks.maxOfOrNull { it.second.size.width }?.toDp()?.plus(Spacing.sm) ?: 0.dp }
    val positions = chartPositions(readingDates, axisDates, values.size)
    val labelPositions = chartPositions(axisDates, axisDates, dayLabels.size)
    // Larger text gets a taller plot (up to 1.5×), so the label's lane never squashes the line.
    val plotHeight = chartHeight * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary }) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (usualLabel != null && usualLow != null && usualHigh != null) {
                Row(Modifier.padding(end = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(width = 16.dp, height = 10.dp)
                            .background(bandFill, RoundedCornerShape(2.dp))
                            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(2.dp)),
                    )
                    Spacer(Modifier.width(Spacing.sm))
                    Text(usualLabel, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            if (tickLabel != null && axisCaptions.size == 2) {
                Text(axisCaptions.last(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Canvas(Modifier.fillMaxWidth().padding(top = Spacing.sm).height(plotHeight)) {
            val dot = 6.dp.toPx()
            val start = tickWidth.toPx()
            val label = measurer.measure(latestLabel, labelStyle)
            val pad = 5.dp.toPx()
            val labelWidth = label.size.width + pad * 2
            val labelHeight = label.size.height + 2.dp.toPx()
            val gap = dot + 2.dp.toPx()
            val padY = 10.dp.toPx()
            val lane = labelHeight + gap
            val labelBelow = values.last() < values[values.lastIndex - 1]
            val padTop = if (labelBelow) padY else lane
            val plotH = size.height - padY - lane
            fun y(v: Double) = padTop + plotH * if (max == min) 0.5f else ((max - v) / (max - min)).toFloat()
            fun x(i: Int) = start + dot + (size.width - start - dot * 2) * positions[i]

            ticks.forEach { (value, text) ->
                val height = y(value)
                drawLine(colors.outlineVariant, Offset(start, height), Offset(size.width, height), strokeWidth = 1.dp.toPx())
                drawText(text, topLeft = Offset(0f, height - text.size.height / 2f))
            }
            if (usualLow != null && usualHigh != null) {
                val top = y(usualHigh)
                val bottom = y(usualLow)
                drawRoundRect(
                    bandFill, topLeft = Offset(start, top), size = Size(size.width - start, bottom - top),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                )
                if (usualHigh == usualLow) {
                    drawLine(color.copy(alpha = 0.45f * shown), Offset(start, top), Offset(size.width, top), strokeWidth = 2.dp.toPx())
                }
            }

            // Reveal by x coordinate. Interpolation across missing days would invent observations.
            val points = values.mapIndexed { i, v -> Offset(x(i), y(v)) }
            clipRect(right = start + (size.width - start) * shown) {
                points.forEachIndexed { i, point ->
                    if (i > 0 && (readingDates.size != values.size || readingDates[i - 1].plusDays(1) == readingDates[i])) {
                        drawLine(color, points[i - 1], point, strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    }
                    drawCircle(color, radius = if (points.size > 10) 2.dp.toPx() else 3.dp.toPx(), center = point)
                }
            }
            // The label has its own clear lane. Anchor it to the actual latest point even when
            // the selected period ends with missing days.
            val reveal = ((shown - 0.85f) / 0.15f).coerceIn(0f, 1f)
            if (reveal > 0f) {
                val last = points.last()
                drawCircle(colors.surface.copy(alpha = reveal), radius = dot, center = last)
                drawCircle(color.copy(alpha = reveal), radius = 4.dp.toPx(), center = last)
                val left = (last.x - labelWidth / 2).coerceIn(start, (size.width - labelWidth).coerceAtLeast(start))
                // Keep the label close to its point while clearing nearby peaks and dips.
                val nearby = points.filter { it.x >= left - gap }
                val top = if (labelBelow) nearby.maxOf { it.y } + gap else nearby.minOf { it.y } - gap - labelHeight
                drawRoundRect(
                    colors.primary.copy(alpha = reveal), Offset(left, top), Size(labelWidth, labelHeight),
                    CornerRadius(labelHeight / 2),
                )
                drawText(label, topLeft = Offset(left + pad, top + 1.dp.toPx()), alpha = reveal)
            }
        }
        DayLabels(dayLabels, labelPositions, inset = 6.dp, modifier = Modifier.padding(start = tickWidth, top = Spacing.xs))
        if (tickLabel != null && axisCaptions.size == 2) {
            Text(
                axisCaptions.first(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        } else if (axisCaptions.isNotEmpty()) {
            Column(Modifier.padding(top = Spacing.sm)) {
                axisCaptions.forEach { caption ->
                    Text(caption, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Day labels under a chart, each centred on its point (the plot is inset by [inset] each side, as
 * the dots are). Labels that would collide are dropped from the oldest end ([visibleLabelIndices]),
 * so the newest day always shows and large text never overlaps.
 */
@Composable
private fun DayLabels(labels: List<String>, positions: List<Float>, inset: Dp, modifier: Modifier = Modifier) {
    if (labels.size < 2) return
    val gapDp = Spacing.sm
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            labels.forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeables.sumOf { it.width }
        val start = inset.toPx()
        val centers = positions.map { start + (width - start * 2) * it }
        val keep = visibleLabelIndices(centers, placeables.map { it.width }, width, gapDp.roundToPx())
        val height = placeables.maxOf { it.height }
        layout(width, height) {
            placeables.forEachIndexed { i, placeable ->
                if (i in keep) {
                    val left = (centers[i] - placeable.width / 2f).coerceIn(0f, (width - placeable.width).toFloat().coerceAtLeast(0f))
                    placeable.place(left.toInt(), 0)
                }
            }
        }
    }
}

// Previews use the real screenshot data (spec §1), never the AI images' invented values.

@Preview(name = "Recovery ring — 64% Yellow on the hero", showBackground = true)
@Composable
private fun RecoveryRingPreview() {
    SpartanTheme {
        val hero = heroColors()
        Box(Modifier.background(hero.container).padding(Spacing.xxl)) {
            RecoveryRing(64, zoneOnHeroColor(RecoveryZone.YELLOW), hero.track, playOnce = false, onPlayed = {}, modifier = Modifier.size(132.dp)) {
                Text("64%", style = MaterialTheme.typography.displaySmall, color = hero.content)
            }
        }
    }
}

@Preview(name = "Trend chart — HRV 33 ms, usual 28–38", showBackground = true, widthDp = 360)
@Composable
private fun TrendChartPreview() {
    SpartanTheme {
        val today = LocalDate.of(2026, 10, 23)
        val dates = (6 downTo 0).map { today.minusDays(it.toLong()) }
        Column(Modifier.background(MaterialTheme.colorScheme.surface).padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            TrendChart(
                values = listOf(29.0, 30.0, 31.0, 30.0, 32.0, 31.0, 33.0),
                dayLabels = rememberChartDayLabels(dates, today),
                color = metricAccent(MetricType.HRV_RMSSD),
                summary = "HRV 33 ms, within your usual of 28 to 38 ms, rising over 7 days",
                latestLabel = "33 ms",
                usualLow = 28.0,
                usualHigh = 38.0,
                usualLabel = "Your usual 28–38 ms",
            )
        }
    }
}
