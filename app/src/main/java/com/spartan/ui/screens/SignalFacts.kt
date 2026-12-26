package com.spartan.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.domain.engine.MetricGlossary
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.engine.SuggestedAction
import com.spartan.domain.engine.Trend
import com.spartan.domain.engine.formatHoursMinutes
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricAssessment
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.TrendChart
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.MinTouchTarget
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Metrics Spartan keeps but does not show — the owner's decision under spec §5 (no blood-pressure
 * data in the UI). Insights leaves out their lab rows and insight cards and Add a result does not
 * offer them; stored readings, the engines and the export are untouched.
 */
internal val HIDDEN_METRICS: Set<MetricType> = setOf(MetricType.SYSTOLIC_BP, MetricType.DIASTOLIC_BP)

/**
 * Days the glossary trend looks back over ("rising over 7 days"; fewer when the readings cover
 * fewer days), and the days a signal card charts.
 */
private const val TREND_DAYS = 7

/** Readings a chart needs before it draws a line ([TrendChart] draws nothing with fewer). */
private const val MIN_CHART_POINTS = 2

/** A previous reading within this many days of today is named by its weekday ("on Tue"), else by its date. */
private const val WEEKDAY_NAME_DAYS = 6L

/** Strain and energy grow until the day is over, so a day still under way always looks low beside whole ones. */
private val ADDS_UP_ALL_DAY = setOf(MetricType.DAY_STRAIN, MetricType.ENERGY_KCAL)

/** The newest day whose reading of [metric] is complete, and so can be compared with other days. */
internal fun newestWholeDay(metric: MetricType, today: LocalDate): LocalDate =
    if (metric in ADDS_UP_ALL_DAY) today.minusDays(1) else today

/** Shared display history; never changes the persisted readings or the planning engines. */
internal fun presentationSignal(original: Signal, today: LocalDate): Signal? {
    val dated = MetricGlossary.hasDates(original)
    val valid = original.history.indices.filter { original.history[it].isFinite() && (!dated || original.dates[it] <= newestWholeDay(original.metric, today)) }
    if (valid.isEmpty()) return null
    if (valid.size == original.history.size) return original
    val values = valid.map { original.history[it] }
    return if (dated) {
        // Rebuild the usual band too: a discarded reading cannot influence the comparison.
        SignalEngine.signal(original.metric, valid.map { index ->
            MetricReading(original.metric, original.history[index], original.dates[index], id = index.toLong())
        })
    } else {
        original.copy(latest = values.last(), history = values, dates = emptyList(),
            normalLow = null, normalHigh = null, position = SignalPosition.LEARNING)
    }
}

/**
 * The readings a signal card charts, oldest first; [dates] holds each one's day, or is empty when
 * the days are unknown. [charted] is false when there are too few to draw a line.
 */
internal data class ChartSeries(val values: List<Double>, val dates: List<LocalDate>) {
    val charted: Boolean get() = values.size >= MIN_CHART_POINTS
}

/**
 * Exactly the readings the trend sentence counts ([MetricGlossary.recentIndices], the window behind
 * [MetricGlossary.trend] and "rising over N days"): those dated within [days] days of the latest, so
 * a gap in wear is never charted as a full week. When the dates do not line up one per value
 * (missing, or fewer than the values), the last [days] values with no dates: the line still draws,
 * and no point is ever given another day's label.
 */
internal fun chartSeries(signal: Signal, days: Int = TREND_DAYS): ChartSeries {
    val shown = MetricGlossary.recentIndices(signal, days)
    val dates = if (MetricGlossary.hasDates(signal)) shown.map { signal.dates[it] } else emptyList()
    return ChartSeries(shown.map { signal.history[it] }, dates)
}

/** Recovery's zone for its latest reading — what colours its tile, chart and zone pill — or null for every other metric. */
internal fun signalZone(signal: Signal): RecoveryZone? =
    if (signal.metric == MetricType.RECOVERY_SCORE) RecoveryZone.of(signal.latest.roundToInt()) else null

/**
 * The plain-language line, on an Insights card and in metric detail's "What this means for you":
 * what today's reading means against the user's own usual, in wellness words — observations and a
 * gentle next step, never a claim about the body's systems or what will follow. Recovery's line
 * also follows its zone ([recoveryMeaningRes]).
 */
internal fun insightMeaningRes(signal: Signal): Int {
    val p = signal.position
    if (p == SignalPosition.LEARNING) return R.string.insights_meaning_learning
    signalZone(signal)?.let { return recoveryMeaningRes(p, it) }
    return when (signal.metric) {
        MetricType.HRV_RMSSD ->
            byPosition(p, R.string.insights_meaning_hrv_above, R.string.insights_meaning_hrv_within, R.string.insights_meaning_hrv_below)
        MetricType.RESTING_HEART_RATE ->
            byPosition(p, R.string.insights_meaning_rhr_above, R.string.insights_meaning_rhr_within, R.string.insights_meaning_rhr_below)
        MetricType.SLEEP_PERFORMANCE ->
            byPosition(p, R.string.insights_meaning_sleep_above, R.string.insights_meaning_sleep_within, R.string.insights_meaning_sleep_below)
        MetricType.SLEEP_DEBT ->
            byPosition(p, R.string.insights_meaning_debt_above, R.string.insights_meaning_debt_within, R.string.insights_meaning_debt_below)
        MetricType.RESPIRATORY_RATE ->
            byPosition(p, R.string.insights_meaning_respiratory_above, R.string.insights_meaning_respiratory_within, R.string.insights_meaning_respiratory_below)
        MetricType.DAY_STRAIN ->
            byPosition(p, R.string.insights_meaning_strain_above, R.string.insights_meaning_strain_within, R.string.insights_meaning_strain_below)
        else -> R.string.insights_meaning_other
    }
}

/**
 * Recovery's line from its position against the user's usual AND its zone, so it never contradicts
 * the zone pill beside it: a Yellow or Red day above its usual is never "a good day for a quality
 * session", and a Green day — even one below its usual — is never told to keep it gentle.
 */
internal fun recoveryMeaningRes(position: SignalPosition, zone: RecoveryZone): Int = when (zone) {
    RecoveryZone.GREEN -> byPosition(
        position,
        R.string.insights_meaning_recovery_green_above,
        R.string.insights_meaning_recovery_green_within,
        R.string.insights_meaning_recovery_green_below,
    )
    RecoveryZone.YELLOW -> byPosition(
        position,
        R.string.insights_meaning_recovery_yellow_above,
        R.string.insights_meaning_recovery_yellow_within,
        R.string.insights_meaning_recovery_yellow_below,
    )
    RecoveryZone.RED -> byPosition(
        position,
        R.string.insights_meaning_recovery_red_above,
        R.string.insights_meaning_recovery_red_within,
        R.string.insights_meaning_recovery_red_below,
    )
}

private fun byPosition(position: SignalPosition, above: Int, within: Int, below: Int): Int = when (position) {
    SignalPosition.ABOVE -> above
    SignalPosition.BELOW -> below
    else -> within
}

/**
 * Whether Sleep debt's "pay it back over a few nights" tip follows its line: only while the debt is
 * at or above the user's usual — never on a lighter-than-usual night, and never while Spartan is
 * still learning, when the tip would follow no number.
 */
internal fun debtTipShown(signal: Signal): Boolean =
    signal.metric == MetricType.SLEEP_DEBT && (signal.position == SignalPosition.ABOVE || signal.position == SignalPosition.WITHIN)

/** The usual as TalkBack says it — "49 to 78%", or "78 ms" when both ends round alike — or null while learning. */
@Composable
internal fun spokenUsual(signal: Signal): String? {
    val low = signal.normalLow ?: return null
    val high = signal.normalHigh ?: return null
    val highText = formatMetricValue(high, signal.metric)
    if (formatMetricValue(low, signal.metric) == highText) return highText
    return stringResource(R.string.glossary_a11y_range, formatNumber(low, signal.metric), highText)
}

/**
 * The usual in numbers, or the days so far while it is being learned, then the week's direction,
 * never better or worse: "Your usual 56 to 63%, falling over 7 days".
 */
@Composable
internal fun usualLine(signal: Signal): String {
    val needed = SignalEngine.MIN_BASELINE_DAYS
    val usual = spokenUsual(signal)?.let { stringResource(R.string.glossary_usual, it) }
        ?: pluralStringResource(R.plurals.glossary_usual_learning, needed, signal.baselineDays, needed)
    // The calendar days the trend's readings actually cover, so gaps in wear are never called "7 days".
    val series = chartSeries(signal)
    val shown = signal.copy(history = series.values, dates = series.dates)
    val days = MetricGlossary.trendSpanDays(shown, TREND_DAYS)
    val trend = when (MetricGlossary.trend(shown, TREND_DAYS)) {
        Trend.RISING -> R.plurals.glossary_trend_rising
        Trend.FALLING -> R.plurals.glossary_trend_falling
        Trend.STEADY -> R.plurals.glossary_trend_steady
        Trend.LEARNING -> null
    }?.let { pluralStringResource(it, days, days) }
    return listOfNotNull(usual, trend).joinToString(stringResource(R.string.glossary_separator))
}

/**
 * What a reading's own number leaves open: the hours behind a night, the zone and target of a day's
 * strain. Hours and target appear only while they belong to the day they are shown on
 * ([sleepGotVsNeeded], [strainTargetForReading]).
 */
@Composable
internal fun readingFacts(signal: Signal, state: MainUiState, today: LocalDate): List<String> = when (signal.metric) {
    MetricType.SLEEP_PERFORMANCE -> listOfNotNull(
        sleepGotVsNeeded(signal, state, today)?.let { (slept, need) ->
            stringResource(R.string.glossary_sleep_got_of_need, formatHoursMinutes(slept), formatHoursMinutes(need))
        },
    )
    MetricType.DAY_STRAIN -> listOfNotNull(
        stringResource(R.string.glossary_zone, StrainZone.of(signal.latest).label),
        strainTargetForReading(signal, state, today)?.let { stringResource(R.string.glossary_strain_target, it.label, it.low, it.high) },
    )
    else -> emptyList()
}

/** "Down from 63 ms yesterday": a direction since the reading before, never a grade. Null when there is none before it. */
@Composable
internal fun changeLine(signal: Signal, today: LocalDate): String? {
    val previous = MetricGlossary.previousValue(signal) ?: return null
    val value = formatMetricValue(previous, signal.metric)
    val direction = when {
        formatMetricValue(signal.latest, signal.metric) == value -> R.string.glossary_recovery_same
        signal.latest > previous -> R.string.glossary_recovery_up
        else -> R.string.glossary_recovery_down
    }
    return stringResource(direction, previousReadingLine(signal, value, today))
}

/**
 * The reading before the latest, named by its real day: "58% yesterday" only when it is dated the
 * day before the latest reading and the latest is today's; otherwise "58% on Tue" (or "on Oct 3"
 * past a week), and "the previous reading of 58%" when the signal carries no dates. [today] is the
 * screen's day.
 */
@Composable
internal fun previousReadingLine(signal: Signal, value: String, today: LocalDate): String {
    val previous = MetricGlossary.previousDate(signal)
        ?: return stringResource(R.string.glossary_recovery_previous, value)
    if (MetricGlossary.previousIsYesterday(signal) && signal.dates.lastOrNull() == today) {
        return stringResource(R.string.glossary_recovery_yesterday, value)
    }
    val pattern = if (ChronoUnit.DAYS.between(previous, today) in 0L..WEEKDAY_NAME_DAYS) "EEE" else "MMM d"
    val day = previous.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
    return stringResource(R.string.glossary_recovery_on_day, value, day)
}

/**
 * One suggested action: its name and [detail], one spoken stop, with an Add button beside them, or a check
 * and "In today's plan" under them once it is there. Without [onAdd] it is only named, for a page that
 * adds it from somewhere else.
 */
@Composable
internal fun ActionLine(
    action: SuggestedAction,
    planned: Boolean,
    detail: String = stringResource(R.string.insights_minutes, action.minutes),
    onAdd: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.semantics(mergeDescendants = true) {}) {
            Text(action.title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (planned) {
                Row(Modifier.padding(top = Spacing.xs), Arrangement.spacedBy(Spacing.xs), Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.insights_in_plan), style = MaterialTheme.typography.labelMedium, color = colors.primary)
                }
            }
        }
    }
    if (planned || onAdd == null) return words(Modifier.fillMaxWidth())
    val button: @Composable () -> Unit = {
        val addLabel = stringResource(R.string.insights_add_a11y, action.title)
        FilledTonalButton(
            onClick = onAdd,
            shape = CircleShape,
            modifier = Modifier.heightIn(min = MinTouchTarget).semantics { contentDescription = addLabel },
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.xs))
            Text(stringResource(R.string.insights_add), style = MaterialTheme.typography.labelLarge)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (LocalDensity.current.fontScale >= 1.3f || maxWidth < 280.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                words(Modifier)
                button()
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                words(Modifier.weight(1f).padding(end = Spacing.sm))
                button()
            }
        }
    }
}

/** The most recent same-day entry wins, matching the wearable signal engine. */
internal fun metricHistory(type: MetricType, readings: List<MetricReading>): List<MetricReading> =
    readings.filter { it.type == type }
        .sortedWith(compareByDescending<MetricReading> { it.recordedAt }.thenByDescending { it.id })

/** Summaries skip future/nonfinite values, but an explicitly pending lab stays pending. */
internal fun metricDisplayHistory(
    newestFirst: List<MetricReading>,
    today: LocalDate,
    assessment: MetricAssessment?,
): List<MetricReading> = newestFirst.ifEmpty { listOfNotNull(assessment?.reading) }
    .filter { it.recordedAt <= today && it.value?.isFinite() != false }

/** Preserve the year and avoid repeating a shared month, year or date. */
internal fun compactChartDates(first: LocalDate, last: LocalDate, locale: Locale): String {
    fun LocalDate.label(pattern: String) = format(DateTimeFormatter.ofPattern(pattern, locale))
    return when {
        first == last -> first.label("MMM d, yyyy")
        first.year != last.year -> "${first.label("MMM d, yyyy")} to ${last.label("MMM d, yyyy")}"
        first.month != last.month -> "${first.label("MMM d")} to ${last.label("MMM d, yyyy")}"
        else -> "${first.label("MMM d")} to ${last.label("d, yyyy")}"
    }
}

internal data class ChartAxes(val captions: List<String>, val spokenDates: String)

/** Keep the visual axes terse. The spoken summary gives both dates in full and the range once. */
@Composable
internal fun chartAxes(series: ChartSeries, metric: MetricType): ChartAxes {
    val dateCaption: String
    val spokenDates: String
    if (series.dates.isEmpty()) {
        dateCaption = stringResource(R.string.v2_chart_dates_unknown)
        spokenDates = stringResource(R.string.v2_chart_dates_unknown_spoken)
    } else {
        val first = series.dates.first()
        val last = series.dates.last()
        val locale = Locale.getDefault()
        val full = DateTimeFormatter.ofPattern("MMM d, yyyy", locale)
        val title = if (first == last) R.string.v2_chart_date else R.string.v2_chart_dates
        dateCaption = stringResource(title, compactChartDates(first, last, locale))
        spokenDates = if (first == last) stringResource(R.string.v2_chart_date_spoken, first.format(full))
        else stringResource(R.string.v2_chart_dates_spoken, first.format(full), last.format(full))
    }
    val low = series.values.min()
    val high = formatMetricValue(series.values.max(), metric)
    val range = if (formatMetricValue(low, metric) == high) high
        else stringResource(R.string.glossary_range, formatNumber(low, metric), high)
    return ChartAxes(listOf(dateCaption, stringResource(R.string.v2_chart_values, metric.label, range)), spokenDates)
}

/**
 * "In your usual range" only when the reading is inside it; otherwise "Above your usual" or "Below
 * your usual" — the direction, never a grade — and "Learning your usual" before there is one.
 */
internal fun signalStatusRes(signal: Signal): Int = when (signal.position) {
    SignalPosition.LEARNING -> R.string.signal_learning
    SignalPosition.WITHIN -> R.string.signal_within
    SignalPosition.ABOVE -> R.string.signal_above
    SignalPosition.BELOW -> R.string.signal_below
}

/** "Your usual 61 to 71 ms · 6 days", or how long until there is one. */
@Composable
internal fun normalRangeLabel(signal: Signal): String {
    val low = signal.normalLow
    val high = signal.normalHigh
    if (low == null || high == null) {
        val needed = SignalEngine.MIN_BASELINE_DAYS
        return pluralStringResource(R.plurals.signal_learning_days, needed, signal.baselineDays, needed)
    }
    val highText = formatMetricValue(high, signal.metric)
    val range = if (formatMetricValue(low, signal.metric) == highText) highText else stringResource(R.string.glossary_range, formatNumber(low, signal.metric), highText)
    return pluralStringResource(R.plurals.signal_normal_range, signal.baselineDays, range, signal.baselineDays)
}

/** Metrics that read as whole numbers; everything else keeps one decimal when it has one. */
private val WHOLE_NUMBERS = setOf(
    MetricType.RECOVERY_SCORE, MetricType.HRV_RMSSD, MetricType.RESTING_HEART_RATE, MetricType.SLEEP_PERFORMANCE,
    MetricType.ENERGY_KCAL, MetricType.FASTING_GLUCOSE, MetricType.TRIGLYCERIDES, MetricType.HDL_C, MetricType.APOB,
    MetricType.LPA, MetricType.CAC, MetricType.SYSTOLIC_BP, MetricType.DIASTOLIC_BP, MetricType.EXERCISE_MINUTES,
    MetricType.STRENGTH_SESSIONS,
)

internal fun formatNumber(value: Double, metric: MetricType, wholeNumber: Boolean = metric in WHOLE_NUMBERS): String {
    // "1h 48m" carries its own units, so a sleep-debt range reads "12m–1h 48m", never "0.2–1h 48m".
    if (metric == MetricType.SLEEP_DEBT) return formatHoursMinutes(value)
    if (wholeNumber) return String.format(Locale.getDefault(), "%,d", value.roundToInt())
    val oneDecimal = String.format(Locale.getDefault(), "%.1f", value)
    return if ((value * 10).roundToInt() % 10 == 0) value.roundToInt().toString() else oneDecimal
}

/** "58 ms", "1h 48m", "42%" — how every metric value is shown. An average passes [wholeNumber] false: "66.3%". */
internal fun formatMetricValue(value: Double, metric: MetricType, wholeNumber: Boolean = metric in WHOLE_NUMBERS): String {
    val number = formatNumber(value, metric, wholeNumber)
    if (metric == MetricType.SLEEP_DEBT) return number
    return when (metric.unit) {
        "" -> number
        "%" -> "$number%"
        "sessions" -> if (number == "1") "1 session" else "$number sessions"
        else -> "$number ${metric.unit}"
    }
}
