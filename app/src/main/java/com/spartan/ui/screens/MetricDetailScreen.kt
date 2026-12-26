package com.spartan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.data.repository.HealthRepository
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.MetricExplainer
import com.spartan.domain.engine.MetricExplainers
import com.spartan.domain.engine.MetricGlossary
import com.spartan.domain.engine.Modality
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.SuggestedAction
import com.spartan.domain.engine.TrainingProfile
import com.spartan.domain.engine.VideoGuide
import com.spartan.domain.engine.VideoLibrary
import com.spartan.domain.engine.fitsGentlePlan
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.DetailScaffold
import com.spartan.ui.components.DisclosureRow
import com.spartan.ui.components.PageGutter
import com.spartan.ui.components.PageWidth
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SecondaryButton
import com.spartan.ui.components.SectionHeader
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.TrendChart
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.todayColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Wearable metrics are read against the person's usual; labs and body measures against the result before. */
private val WEARABLE = SignalEngine.DAILY.toSet() + MetricType.ENERGY_KCAL + MetricType.SLEEP_DURATION

/** The spans a daily chart can cover, in days. */
private val CHART_DAYS = listOf(7, 30)

/** Results a lab or body measure's chart shows, newest last. */
private const val LAB_CHART_RESULTS = 30

private const val MAX_ACTIONS = 2
private const val LISTED_READINGS = 10

/** Test tag on the sentence that says what the reading means. */
internal const val DETAIL_MEANING_TAG = "detail-meaning"

/**
 * One reading in detail: how far it is from the person's usual, and what fits today. The number leads,
 * then its meaning, the days before it and at most two suggestions ([fittingActions]). The background
 * waits in closed rows. A lab or body measure has no usual, so its number comes with its date and the
 * result before it, never with a clinical class.
 */
@Composable
fun MetricDetailScreen(
    state: MainUiState,
    type: MetricType,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (MetricReading) -> Unit,
    onAddAction: (SuggestedAction, MetricType) -> Unit,
    onOpenConnections: () -> Unit = {},
) {
    val today = rememberCurrentDay()
    // Every entry stays listed so that a wrong one can be corrected, but a future or unreadable value must
    // not become the latest one or push valid days out of the history the usual is worked out from.
    val entries = metricHistory(type, state.readings)
    val readings = metricDisplayHistory(entries, today, state.assessments.firstOrNull { it.reading.type == type })
        .filter { it.recordedAt <= newestWholeDay(type, today) }
    val wearable = type in WEARABLE
    val signal = if (wearable) SignalEngine.signal(type, readings) else null
    val hasNumber = signal != null || readings.firstOrNull()?.value != null
    val name = MetricGlossary.entry(type)?.name ?: type.label
    val gentle = state.todayActivities.isGentlePlan()
    val actions = fittingActions(type, signal, state, today)
    // While the first suggestion can be added, the bar is where: its row then has no second button.
    val barAction = actions.firstOrNull()?.takeIf { hasNumber && !ActionPlaybook.isPlanned(it, state.todayActivities) }
    val videos = if (gentle) emptyList() else VideoLibrary.recommend(
        type, TrainingProfile(ageYears = state.userAgeYears, offTargetMetrics = state.offTargetMetrics),
    )?.guides.orEmpty().filter { it.intensity <= Intensity.EASY || !asksForEase(type, signal, state, today) }

    DetailScaffold(
        title = name,
        onBack = onBack,
        bottomBar = barAction?.let { action -> { AddBar(action) { onAddAction(action, type) } } },
        onSampleData = onOpenConnections.takeIf { readings.any { it.isSampleReading && it.value != null } },
    ) {
        item(key = "number") {
            when {
                signal != null -> SignalNumber(signal, name, state, today)
                hasNumber -> LabNumber(name, readings, today)
                else -> NoNumber(type, readings, today)
            }
        }

        if (signal != null || !wearable) item(key = "meaning") {
            Sentence(
                when {
                    signal == null && ActionPlaybook.forMetric(type).isEmpty() -> stringResource(R.string.detail_clinician_first)
                    signal == null -> stringResource(R.string.v2_healthcare_prompt)
                    gentle -> stringResource(R.string.insights_gentle_plan)
                    else -> signalMeaning(signal, today)
                },
                Modifier.padding(top = Spacing.sm).testTag(DETAIL_MEANING_TAG),
            )
        } else item(key = "open-data") {
            SecondaryButton(stringResource(R.string.detail_open_data), onOpenConnections, Modifier.fillMaxWidth())
        }

        val charts = detailCharts(signal, readings.reversed())
        if (charts.isNotEmpty()) item(key = "chart") { ChartCard(charts, type, name, signal, today) }

        // A wearable's gentle line is already its meaning; a lab has the healthcare line there instead.
        val gentleHere = gentle && !wearable && ActionPlaybook.forMetric(type).isNotEmpty()
        if (actions.isNotEmpty() || gentleHere) item(key = "fits") {
            SectionHeader(stringResource(R.string.detail_fits_today))
            if (gentleHere) Sentence(stringResource(R.string.insights_gentle_plan))
            RowGroup {
                actions.forEach { action ->
                    val add = { onAddAction(action, type) }
                    Suggestion(
                        action, actionReason(action, type, signal), ActionPlaybook.isPlanned(action, state.todayActivities),
                        onAdd = add.takeIf { action != barAction },
                    )
                }
            }
        }

        item(key = "more") {
            RowGroup(Modifier.padding(top = Spacing.xl)) {
                MetricExplainers.forMetric(type)?.let { explainer ->
                    // "About resting heart rate", but "About HRV".
                    val inSentence = if (name[1].isUpperCase()) name else name.replaceFirstChar { it.lowercase() }
                    DisclosureRow(stringResource(R.string.detail_about, inSentence)) { About(explainer) }
                }
                signal?.let { DisclosureRow(stringResource(R.string.detail_usual_how)) { UsualExplained(it) } }
                if (entries.isNotEmpty() || wearable) DisclosureRow(
                    stringResource(R.string.detail_all_readings),
                    if (entries.size > LISTED_READINGS) stringResource(R.string.detail_newest_of, LISTED_READINGS, entries.size) else null,
                ) {
                    ReadingList(entries.take(LISTED_READINGS), today, onEdit)
                    // A lab's own button is at the end of the page. Moved so that its words start where the list does.
                    if (wearable) TextButton(onClick = onAdd, modifier = Modifier.offset(x = -Spacing.md)) { Text(stringResource(R.string.detail_add_entry)) }
                }
                if (videos.isNotEmpty()) DisclosureRow(stringResource(R.string.detail_videos), videoKinds(videos)) { Videos(videos) }
            }
        }

        if (!wearable) item(key = "add") {
            SecondaryButton(stringResource(R.string.insights_add_result), onAdd, Modifier.fillMaxWidth().padding(top = Spacing.sm))
        }
    }
}

/** A sentence of the page itself, broken into even lines so that no word is left alone on the last one. */
@Composable
private fun Sentence(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) =
    Text(text, modifier, color, style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading))

// --- The number ---

/** The page's answer: the value, where it sits against the usual, and the change since the reading before. */
@Composable
private fun SignalNumber(signal: Signal, name: String, state: MainUiState, today: LocalDate) {
    val learning = signal.position == SignalPosition.LEARNING
    val value = formatMetricValue(signal.latest, signal.metric)
    val day = signal.dates.last().takeIf { it != today }?.let { stringResource(R.string.detail_from, dayWords(it, today)) }
    val place = listOfNotNull(
        if (learning) stringResource(R.string.detail_learning, signal.baselineDays, SignalEngine.MIN_BASELINE_DAYS) else stringResource(signalStatusRes(signal)),
        signalZone(signal)?.let { stringResource(R.string.glossary_zone, it.label) },
    ).joinToString(stringResource(R.string.glossary_a11y_separator))
    val against = listOfNotNull(
        spokenUsual(signal)?.let { stringResource(R.string.detail_usual, it) },
        if (learning) null else changeLine(signal, today),
    )
    val context = readingFacts(signal, state, today)

    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    // As tall as the first line, so the dot stays beside it when large text wraps.
    val line = with(LocalDensity.current) { type.titleMedium.lineHeight.toDp() }
    OneStop(listOfNotNull(day, stringResource(R.string.glossary_a11y_value, name, value), place) + against + context) {
        day?.let { Sentence(it) }
        Text(value, style = type.displayLarge, color = colors.onSurface)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Box(Modifier.height(line), contentAlignment = Alignment.Center) {
                Box(Modifier.size(10.dp).background(todayColor(), CircleShape))
            }
            Text(place, style = type.titleMedium, color = colors.onSurface)
        }
        listOf(against, context).filter { it.isNotEmpty() }.forEach { Sentence(it.sentences(), color = colors.onSurfaceVariant) }
    }
}

/** A lab or body measure's newest result, its date and the result before it. */
@Composable
private fun LabNumber(name: String, readings: List<MetricReading>, today: LocalDate) {
    val latest = readings.first()
    val value = formatMetricValue(latest.value!!, latest.type)
    val day = latest.recordedAt.inShort(today)
    val before = resultBefore(readings, today)
    OneStop(listOfNotNull(stringResource(R.string.glossary_a11y_value, name, value), day, before)) {
        Text(value, style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(day, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        before?.let { Sentence(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** No number to show: the test is not back yet, or nothing is recorded and the metric says what it is instead. */
@Composable
private fun NoNumber(type: MetricType, readings: List<MetricReading>, today: LocalDate) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            stringResource(if (readings.isEmpty()) R.string.detail_no_readings else R.string.detail_waiting),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        (resultBefore(readings, today) ?: MetricGlossary.entry(type)?.sentence)?.let { Sentence(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** [lines] heard as one stop, in place of the separate texts of [content]. */
@Composable
private fun OneStop(lines: List<String>, content: @Composable () -> Unit) {
    val spoken = lines.sentences()
    Column(Modifier.clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) { content() }
}

private fun List<String>.sentences() = joinToString(" ") { "$it." }

/** "Dec 12", with the year when it is not this one. */
private fun LocalDate.inShort(today: LocalDate): String =
    format(DateTimeFormatter.ofPattern(if (year == today.year) "MMM d" else "MMM d, yyyy", Locale.getDefault()))

/** The day of a reading that is not today's: "yesterday", "Tuesday, Dec 22", or its date in another year. */
@Composable
private fun dayWords(day: LocalDate, today: LocalDate): String = when {
    day == today.minusDays(1) -> stringResource(R.string.detail_yesterday)
    day.year == today.year -> day.format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
    else -> day.inShort(today)
}

/** "96 mg/dL before (Jun 7)": the newest result older than the first of [readings], or null. */
@Composable
private fun resultBefore(readings: List<MetricReading>, today: LocalDate): String? {
    val before = readings.drop(1).firstOrNull { it.value != null } ?: return null
    return stringResource(R.string.detail_before, formatMetricValue(before.value!!, before.type), before.recordedAt.inShort(today))
}

/**
 * What the reading means, in the words Insights shares ([insightMeaningRes]). Those lines open by naming
 * where the reading sits, which stands right above, so only the rest is shown, or the whole line when
 * that is all it says. An old reading gets a sentence that is still true today.
 */
@Composable
private fun signalMeaning(signal: Signal, today: LocalDate): String {
    val line = stringResource(insightMeaningRes(signal))
    if (signal.position == SignalPosition.LEARNING) return line
    if (signal.dates.last() != newestWholeDay(signal.metric, today)) return stringResource(R.string.detail_meaning_old)
    val tip = if (debtTipShown(signal)) stringResource(R.string.glossary_debt_payback) else null
    return listOfNotNull(line.substringAfter(". ", "").ifEmpty { null }, tip).joinToString(" ").ifEmpty { line }
}

// --- The chart ---

/** The days before this reading against the usual, with a month as well when there is more than a week of them. */
@Composable
private fun ChartCard(charts: List<ChartSeries>, type: MetricType, name: String, signal: Signal?, today: LocalDate) {
    var span by rememberSaveable { mutableIntStateOf(0) }
    val series = charts[span.coerceAtMost(charts.lastIndex)]
    // Every day has a place on a daily chart, so a missing one shows as a gap. Results stand on their own dates.
    val days = if (signal == null) series.dates.distinct()
    else generateSequence(series.dates.firstOrNull()) { it.plusDays(1) }.takeWhile { it <= series.dates.last() }.toList()
    SpartanCard(Modifier.padding(top = Spacing.md)) {
        if (charts.size > 1) SpanChoice(span) { span = it }
        TrendChart(
            values = series.values,
            dayLabels = detailDayLabels(days, today, stringResource(R.string.chart_today), Locale.getDefault()),
            color = MaterialTheme.colorScheme.outline,
            summary = stringResource(
                R.string.v2_chart_detail_summary, detailChartSummary(name, series.values, type, signal), chartAxes(series, type).spokenDates,
            ),
            latestLabel = formatMetricValue(series.values.last(), type),
            usualLow = signal?.normalLow,
            usualHigh = signal?.normalHigh,
            usualLabel = stringResource(R.string.detail_band),
            drawKey = "detail-${type.name}",
            chartHeight = 176.dp,
            readingDates = series.dates,
            axisDates = days,
            tickLabel = { formatNumber(it, type) },
            topTickLabel = { formatMetricValue(it, type) },
            joinGaps = signal == null,
        )
        if (signal != null) {
            val average = formatMetricValue(series.values.average(), type)
            Text(
                if (days.size == series.values.size) stringResource(R.string.detail_average, days.size, average)
                else stringResource(R.string.detail_average_gaps, days.size, average, series.values.size),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.md),
            )
        }
    }
}

/** Week or month. The check is part of the label: the button's own one slides the word along, whatever the motion setting. */
@Composable
private fun SpanChoice(chosen: Int, onChoose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = Spacing.lg)) {
        listOf(R.string.v2_insights_week, R.string.v2_insights_month).forEachIndexed { i, label ->
            SegmentedButton(
                selected = i == chosen,
                onClick = { onChoose(i) },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.background, activeContentColor = colors.onSurface, activeBorderColor = colors.outlineVariant,
                    inactiveContainerColor = colors.surfaceContainer, inactiveContentColor = colors.onSurfaceVariant, inactiveBorderColor = colors.outlineVariant,
                ),
                icon = {},
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    if (i == chosen) Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/**
 * The charts to choose from, shortest span first, each oldest reading first: a daily signal's week, and its
 * month when that holds more readings, or a lab or body measure's last results ([oldestFirst]). A span with
 * fewer than two readings has no line to draw and is left out.
 */
internal fun detailCharts(signal: Signal?, oldestFirst: List<MetricReading>): List<ChartSeries> {
    val spans = if (signal != null) CHART_DAYS.map { chartSeries(signal, it) } else {
        val results = oldestFirst.filter { it.value != null }.takeLast(LAB_CHART_RESULTS)
        listOf(ChartSeries(results.mapNotNull { it.value }, results.map { it.recordedAt }))
    }
    return spans.filter { it.charted }.distinctBy { it.values.size }
}

/**
 * One label per day: its weekday ("Mon") within a week, its date ("Oct 3") over longer spans, where a
 * weekday would repeat, its month and year over more than a year, and [todayLabel] for [today].
 */
internal fun detailDayLabels(dates: List<LocalDate>, today: LocalDate, todayLabel: String, locale: Locale): List<String> {
    if (dates.isEmpty()) return emptyList()
    val span = ChronoUnit.DAYS.between(dates.first(), dates.last())
    val format = DateTimeFormatter.ofPattern(if (span < 7) "EEE" else if (span < 365) "MMM d" else "MMM yyyy", locale)
    return dates.map { if (it == today) todayLabel else it.format(format) }
}

/**
 * The chart as one TalkBack sentence: its readings' lowest, highest and latest, Recovery's latest with its
 * zone in words ([signalZone]), then the usual when there is one: "HRV, last 31 readings: lowest 28 ms,
 * highest 41 ms, latest 33 ms, your usual 28 to 38 ms".
 */
@Composable
private fun detailChartSummary(name: String, values: List<Double>, type: MetricType, signal: Signal?): String {
    val latest = listOfNotNull(
        formatMetricValue(values.last(), type), signal?.let(::signalZone)?.let { stringResource(R.string.glossary_zone, it.label) },
    ).joinToString(stringResource(R.string.glossary_a11y_separator))
    val range = pluralStringResource(
        R.plurals.detail_chart_a11y, values.size,
        name, values.size, formatMetricValue(values.min(), type), formatMetricValue(values.max(), type), latest,
    )
    val usual = signal?.let { spokenUsual(it) } ?: return range
    return stringResource(R.string.detail_chart_a11y_usual, range, usual)
}

// --- What fits today ---

/**
 * Whether nothing harder than easy movement fits: the reading sits on the side of the usual that asks for an
 * easier day, is not today's or is missing, or today's own plan holds nothing harder either.
 */
private fun asksForEase(type: MetricType, signal: Signal?, state: MainUiState, today: LocalDate): Boolean {
    val plan = state.todayActivities.filter { it.ruleId != ActionPlaybook.USER_ADDED_RULE }
    val askingSide = when (type) {
        MetricType.HRV_RMSSD, MetricType.RECOVERY_SCORE, MetricType.SLEEP_PERFORMANCE, MetricType.SLEEP_DURATION -> SignalPosition.BELOW
        MetricType.RESTING_HEART_RATE, MetricType.SLEEP_DEBT, MetricType.RESPIRATORY_RATE, MetricType.DAY_STRAIN -> SignalPosition.ABOVE
        else -> null
    }
    return plan.isNotEmpty() && plan.all { it.fitsGentlePlan } ||
        type in WEARABLE && (signal == null || signal.position == askingSide || signal.dates.last() != newestWholeDay(type, today))
}

/**
 * "What fits today": at most two of the metric's actions, best first, and none on a gentle plan. When the day
 * asks for ease ([asksForEase]) only rest and easy movement are left, and HRV's cardio becomes the easy walk.
 */
internal fun fittingActions(type: MetricType, signal: Signal?, state: MainUiState, today: LocalDate): List<SuggestedAction> {
    if (state.todayActivities.isGentlePlan()) return emptyList()
    val actions = ActionPlaybook.forMetric(type)
    if (!asksForEase(type, signal, state, today)) return actions.take(MAX_ACTIONS)
    val walk = ActionPlaybook.forMetric(MetricType.ENERGY_KCAL).first()
    return actions.map { if (type == MetricType.HRV_RMSSD && it.intensity > Intensity.EASY) walk else it }
        .filter { it.intensity <= Intensity.EASY }.take(MAX_ACTIONS)
}

/**
 * Why an action is offered here. Steady cardio's own reason is about resting heart rate and the evening
 * stretch's is about a big day, so on any other page or day their first step says what they are instead.
 */
internal fun actionReason(action: SuggestedAction, type: MetricType, signal: Signal?): String = when {
    action.key == "zone2" && type != MetricType.RESTING_HEART_RATE -> action.steps.first()
    action.key == "stretch-reset" && signal?.position != SignalPosition.ABOVE -> action.steps.first()
    else -> action.why
}

/** One suggestion as a row of the block: what it is, its minutes and why it fits, and a way to add it unless the bar has it. */
@Composable
private fun Suggestion(action: SuggestedAction, reason: String, planned: Boolean, onAdd: (() -> Unit)?) = Box(
    Modifier.fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(4.dp))
        .padding(horizontal = Spacing.xl, vertical = Spacing.lg),
) {
    val minutes = stringResource(R.string.insights_minutes, action.minutes)
    ActionLine(action, planned, stringResource(R.string.today_join_sentence, minutes, reason), onAdd)
}

/** The first suggestion, one press from today's plan. */
@Composable
private fun AddBar(action: SuggestedAction, onAdd: () -> Unit) {
    // The page's column is centred on a wide screen, and the bar stands under it.
    BoxWithConstraints(Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = PageWidth - PageGutter * 2)) {
        val summary: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier.semantics(mergeDescendants = true) {}) {
                Text(action.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.insights_minutes, action.minutes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val button: @Composable (Modifier) -> Unit = { PrimaryButton(stringResource(R.string.detail_add_to_today), onAdd, it) }
        // The action keeps its whole name when text growth leaves too little room beside the button.
        if (LocalDensity.current.fontScale >= 1.3f || maxWidth < 320.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                summary(Modifier.fillMaxWidth())
                button(Modifier.fillMaxWidth())
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                summary(Modifier.weight(1f).padding(end = Spacing.md))
                button(Modifier)
            }
        }
    }
}

// --- The closed rows ---

@Composable
private fun RowText(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)

@Composable
private fun RowHeading(text: String) = Text(
    text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
    modifier = Modifier.padding(top = Spacing.sm).semantics { heading() },
)

@Composable
private fun About(explainer: MetricExplainer) {
    RowText(explainer.whatItIs)
    RowHeading(stringResource(R.string.explainer_what_moves_it))
    explainer.whatMovesIt.forEach {
        Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(Spacing.sm)) {
            RowText("•")
            RowText(it)
        }
    }
    RowHeading(stringResource(R.string.explainer_how_used))
    RowText(explainer.howSpartanUsesIt)
}

@Composable
private fun UsualExplained(signal: Signal) {
    val days = signal.baselineDays
    val minimum = SignalEngine.MIN_BASELINE_DAYS
    RowText(stringResource(R.string.insights_usual_note))
    RowText(
        spokenUsual(signal)?.let { stringResource(R.string.detail_usual_yours, it, days) }
            ?: pluralStringResource(R.plurals.detail_usual_so_far, days, days),
    )
    RowText(pluralStringResource(R.plurals.daybreak_baseline, minimum, minimum))
}

/**
 * Readings newest first, a day and its value on each line. One they typed in can be corrected; the others
 * say where they came from, once when it is the same for all.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingList(entries: List<MetricReading>, today: LocalDate, onEdit: (MetricReading) -> Unit) {
    val sources = entries.map { reading ->
        when {
            reading.note !in HealthRepository.SOURCE_TAGS -> null
            reading.isSampleReading -> R.string.sample_data_a11y
            else -> R.string.detail_whoop
        }
    }
    val sameForAll = sources.distinct().singleOrNull()
    sameForAll?.let { RowText(stringResource(if (it == R.string.detail_whoop) R.string.detail_from_whoop else it)) }
    entries.zip(sources).forEach { (reading, source) ->
        val beside = if (sameForAll == null) source?.let { stringResource(it) } else null
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    listOfNotNull(reading.recordedAt.inShort(today), beside).joinToString(stringResource(R.string.glossary_a11y_separator)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    reading.value?.takeIf(Double::isFinite)?.let { formatMetricValue(it, reading.type) } ?: stringResource(R.string.detail_waiting),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (source == null) {
                // Its picture, not its edge, ends where the row's own icon does.
                IconButton(onClick = { onEdit(reading) }, modifier = Modifier.offset(x = Spacing.md).size(MinTouchTarget)) {
                    Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.metrics_edit_entry))
                }
            } else if (beside != null) {
                Spacer(Modifier.size(MinTouchTarget)) // keeps the values in one column
            }
        }
    }
}

private val VIDEO_KINDS = mapOf(
    Modality.WALK to R.string.detail_video_walking,
    Modality.CARDIO to R.string.detail_video_cardio,
    Modality.STRENGTH to R.string.detail_video_strength,
    Modality.MOBILITY to R.string.detail_video_stretching,
    Modality.PILATES to R.string.detail_video_pilates,
    Modality.YOGA to R.string.detail_video_yoga,
    Modality.BREATH to R.string.detail_video_breathing,
)

/** What the listed videos are, taken from the list itself, so the row never promises one that is not there. */
@Composable
private fun videoKinds(videos: List<VideoGuide>): String {
    val kinds = videos.map { it.modality }.distinct().map { stringResource(VIDEO_KINDS.getValue(it)) }
    val joined = if (kinds.size == 1) kinds.single() else stringResource(R.string.detail_and, kinds.dropLast(1).joinToString(", "), kinds.last())
    return joined.replaceFirstChar { it.uppercase() }
}

@Composable
private fun Videos(videos: List<VideoGuide>) {
    RowText(stringResource(R.string.metrics_train_disclaimer))
    videos.forEach { video ->
        Column(
            Modifier.fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.metrics_train_open_video, video.title), onClick = videoClick(video))
                .heightIn(min = MinTouchTarget),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(video.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            // Most titles already give the length.
            val minutes = if (video.minutes.toString() in video.title) null else stringResource(R.string.insights_minutes, video.minutes)
            Text(
                listOfNotNull(video.channel, minutes).joinToString(stringResource(R.string.glossary_a11y_separator)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
