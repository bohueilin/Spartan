package com.spartan.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import com.spartan.ui.theme.Motion
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.SpartanTheme
import com.spartan.ui.theme.rememberReducedMotion
import com.spartan.ui.theme.todayColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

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

/** Today's dot, the same size as on every other scale. */
private val TODAY_DOT = 7.dp

/** Half the width of a day before it, and so how far the first one stands in from the edge. */
private val DAY_DOT = 3.dp

/**
 * The days before today as a quiet line in [color], against the pale band of the person's usual, and
 * the latest reading as today's dot with its value ([latestLabel]) beside it. [dayLabels] go under
 * the line, one for each of [axisDates]; a day in it without a reading stays a gap, because a line
 * across it would invent one. Results months apart are joined instead ([joinGaps]) and stand as far
 * apart as they were taken. [tickLabel] names the lowest, middle and highest value, the highest in
 * [topTickLabel]'s words, which is where the unit goes; large text needs their room for the line.
 *
 * TalkBack hears [summary] and none of the marks. With [drawKey] the line runs up to today's dot once
 * per app session; reduced motion and the calmer theme show it whole and still use the moment up, so
 * it never plays on a later ordinary visit. Fewer than two values draw nothing.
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
    topTickLabel: ((Double) -> String)? = tickLabel,
    joinGaps: Boolean = false,
) {
    if (values.size < 2) return
    val reducedMotion = rememberReducedMotion()
    // Claimed first, whatever the motion setting: a reduced-motion sight uses the draw-in up.
    val animate = remember(drawKey) { drawKey != null && ChartDrawSession.claim(drawKey) && !reducedMotion }
    val progress = remember(drawKey) { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(drawKey, reducedMotion) {
        if (reducedMotion) progress.snapTo(1f) else if (animate) progress.animateTo(1f, tween(Motion.medium))
    }

    val colors = MaterialTheme.colorScheme
    val today = todayColor()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val all = values + listOfNotNull(usualLow, usualHigh)
    val min = all.min()
    val max = all.max()
    val tickStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val ticks = if (tickLabel == null || topTickLabel == null || density.fontScale > 1.4f) emptyList() else {
        // Prefer the endpoints when a midpoint would display the same rounded label.
        listOf(max, min, (min + max) / 2).distinctBy(tickLabel)
            .map { it to measurer.measure(if (it == max) topTickLabel(it) else tickLabel(it), tickStyle) }
    }
    val latest = measurer.measure(latestLabel, MaterialTheme.typography.titleSmall.copy(color = colors.onSurface))
    // The value scale stands left of the line and the latest value right of it, so neither can cover it.
    val scale = with(density) { ticks.maxOfOrNull { it.second.size.width }?.toDp()?.plus(Spacing.sm) ?: 0.dp }
    val beside = with(density) { TODAY_DOT + Spacing.sm + latest.size.width.toDp() }
    val positions = chartPositions(readingDates, axisDates, values.size)
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary }) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (usualLabel != null && usualLow != null && usualHigh != null) {
                Row(Modifier.padding(end = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    val swatch = RoundedCornerShape(4.dp)
                    Box(Modifier.size(width = 20.dp, height = 12.dp).background(colors.primaryContainer, swatch).border(1.dp, colors.outlineVariant, swatch))
                    Spacer(Modifier.width(Spacing.sm))
                    Text(usualLabel, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
            if (tickLabel != null && axisCaptions.size == 2) {
                Text(axisCaptions.last(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        // Larger text gets a taller plot, up to half as tall again.
        Canvas(Modifier.fillMaxWidth().padding(top = Spacing.sm).height(chartHeight * density.fontScale.coerceIn(1f, 1.5f))) {
            val left = scale.toPx()
            val right = size.width - beside.toPx()
            val margin = maxOf(10.dp.toPx(), latest.size.height / 2f)
            fun y(v: Double) = margin + (size.height - margin * 2) * if (max == min) 0.5f else ((max - v) / (max - min)).toFloat()
            fun x(i: Int) = left + DAY_DOT.toPx() + (right - left - DAY_DOT.toPx()) * positions[i]
            val points = values.mapIndexed { i, v -> Offset(x(i), y(v)) }
            val last = points.last()
            val edge = right + TODAY_DOT.toPx() // the band and the scale end with today's dot

            ticks.forEach { (value, text) ->
                val height = y(value)
                drawLine(colors.outlineVariant, Offset(left, height), Offset(edge, height), 1.dp.toPx())
                drawText(text, topLeft = Offset(0f, height - text.size.height / 2f))
            }
            if (usualLow != null && usualHigh != null) {
                // A usual that is one value still shows, as a thin band around it.
                val thick = (y(usualLow) - y(usualHigh)).coerceAtLeast(6.dp.toPx())
                val top = (y(usualLow) + y(usualHigh) - thick) / 2
                val corner = CornerRadius(4.dp.toPx())
                drawRoundRect(colors.primaryContainer, Offset(left, top), Size(edge - left, thick), corner)
                // The calmer theme's band is nearly the colour of a card; a hairline keeps its shape.
                drawRoundRect(colors.outlineVariant, Offset(left, top), Size(edge - left, thick), corner, Stroke(1.dp.toPx()))
            }
            clipRect(right = left + (last.x - left) * progress.value) {
                points.forEachIndexed { i, point ->
                    if (i > 0 && (joinGaps || readingDates.size != values.size || readingDates[i - 1].plusDays(1) == readingDates[i])) {
                        drawLine(color, points[i - 1], point, 2.dp.toPx(), StrokeCap.Round)
                    }
                    drawCircle(color, if (points.size > 10) 1.5.dp.toPx() else DAY_DOT.toPx(), point)
                }
            }
            if (progress.value == 1f) {
                drawCircle(today, TODAY_DOT.toPx(), last)
                drawText(latest, topLeft = Offset(last.x + (TODAY_DOT + Spacing.sm).toPx(), last.y - latest.size.height / 2f))
            }
        }
        DayLabels(
            dayLabels, chartPositions(axisDates, axisDates, dayLabels.size), start = scale + DAY_DOT, end = beside,
            modifier = Modifier.padding(top = Spacing.xs),
        )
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
 * Day labels under a chart, each centred on its point ([start] and [end] are how far in the first and
 * last point stand). Labels that would collide are dropped from the oldest end
 * ([visibleLabelIndices]), so the newest day always shows and large text never overlaps.
 */
@Composable
private fun DayLabels(labels: List<String>, positions: List<Float>, start: Dp, end: Dp, modifier: Modifier = Modifier) {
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
        val centers = positions.map { start.toPx() + (width - start.toPx() - end.toPx()) * it }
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

@Preview(name = "Trend chart: HRV 33 ms, usual 28 to 38", showBackground = true, widthDp = 360)
@Composable
private fun TrendChartPreview() {
    SpartanTheme {
        val today = LocalDate.of(2026, 10, 23)
        TrendChart(
            values = listOf(29.0, 30.0, 31.0, 30.0, 32.0, 31.0, 33.0),
            dayLabels = rememberChartDayLabels((6 downTo 0).map { today.minusDays(it.toLong()) }, today),
            color = MaterialTheme.colorScheme.outline,
            summary = "HRV 33 ms, within your usual of 28 to 38 ms",
            latestLabel = "33 ms",
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer).padding(Spacing.xl),
            usualLow = 28.0,
            usualHigh = 38.0,
            usualLabel = "Your usual",
        )
    }
}
