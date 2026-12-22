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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.data.repository.HealthRepository
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.engine.MetricExplainers
import com.spartan.domain.engine.MetricGlossary
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SuggestedAction
import com.spartan.domain.engine.TrainingProfile
import com.spartan.domain.engine.VideoLibrary
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.DetailScaffold
import com.spartan.ui.components.IconTile
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.SectionHeader
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.StatusPill
import com.spartan.ui.components.TrendChart
import com.spartan.ui.components.metricIcon
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.metricAccent
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Wearable metrics use their personal usual; other metrics show recorded values and their own trend. */
private val WEARABLE_DETAIL = SignalEngine.DAILY.toSet() + MetricType.ENERGY_KCAL + MetricType.SLEEP_DURATION

/** Entries a lab or body metric's chart shows, newest last. */
private const val DETAIL_CHART_READINGS = 30

/** Readings spanning fewer days than this are labelled by weekday; longer spans by date. */
private const val WEEKDAY_LABEL_SPAN_DAYS = 7L

/** Test tag on the "What this means for you" line. */
internal const val DETAIL_MEANING_TAG = "detail-meaning"

/**
 * One metric, laid out like a listing (level 2 → level 3): for a coached WHOOP metric, its one
 * human sentence, then the number against the user's usual and trend; its chart (the usual band
 * labelled, day labels, the latest point labelled, one TalkBack summary), what it means — the same
 * wellness line Insights shows ([insightMeaningRes]) — how to move it, and the raw entries last. A
 * sticky bar puts the best action into today's plan, and "How to improve it" lists only the rest
 * ([improveActions]), so no action shows twice. Lab metrics show their own recorded trend
 * without a clinical classification. The tile and chart take the metric's colour, Recovery its zone's ([signalAccent]).
 */
@Composable
fun MetricDetailScreen(
    state: MainUiState,
    type: MetricType,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (MetricReading) -> Unit,
    onAddAction: (SuggestedAction, MetricType) -> Unit,
) {
    val today = rememberCurrentDay()
    // Keep manual entries editable. Future or invalid rows must not change the latest value or
    // displace valid days from SignalEngine's rolling history before it computes the usual band.
    val history = metricHistory(type, state.readings)
    val displayHistory = metricDisplayHistory(history, today, state.assessments.firstOrNull { it.reading.type == type })
    val signal = if (type in WEARABLE_DETAIL) SignalEngine.signal(type, displayHistory) else null
    val gentle = state.todayActivities.isGentlePlan()
    val actions = if (gentle) emptyList() else ActionPlaybook.forMetric(type)
    val topAction = actions.firstOrNull()
    val explainer = MetricExplainers.forMetric(type)
    val training = if (gentle) null else VideoLibrary.recommend(
        type, TrainingProfile(ageYears = state.userAgeYears, offTargetMetrics = state.offTargetMetrics),
    )
    val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
    // Coached WHOOP metrics carry a plain-language glossary entry; labs and body metrics do not.
    val glossary = MetricGlossary.entry(type)
    val title = glossary?.name ?: type.label
    val facts = signal?.let { glossaryFacts(it, state, today = today) }
    val accent = signal?.let { signalAccent(it) } ?: metricAccent(type)

    DetailScaffold(
        title = title,
        onBack = onBack,
        bottomBar = topAction?.let { action ->
            { StickyActionBar(action, ActionPlaybook.isPlanned(action, state.todayActivities)) { onAddAction(action, type) } }
        },
    ) {
        item(key = "hero") {
            Column(Modifier.padding(top = Spacing.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(metricIcon(type), accent, size = 52.dp)
                    Spacer(Modifier.weight(1f))
                    if (state.showsSampleData && signal != null) SampleDataChip()
                }
                // Human language before numbers: the one sentence leads, even before the first reading.
                glossary?.let {
                    Text(it.sentence, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = Spacing.lg))
                }
                if (signal != null && glossary != null && facts != null) {
                    val (status, statusTone) = signalStatus(signal)
                    // TalkBack hears the value, usual, trend and context as one sentence.
                    Column(Modifier.padding(top = Spacing.lg).clearAndSetSemantics { contentDescription = facts.summary }) {
                        Text(facts.value, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface)
                        StatusPill(status, statusTone, Modifier.padding(top = Spacing.sm))
                        GlossaryFactLines(facts)
                    }
                } else {
                    Text(
                        displayHistory.firstOrNull()?.value?.let { formatMetricValue(it, type) } ?: stringResource(R.string.common_pending),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = Spacing.lg),
                    )
                    if (signal != null) {
                        val (status, statusTone) = signalStatus(signal)
                        Row(Modifier.padding(top = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(status, statusTone)
                            Spacer(Modifier.width(Spacing.sm))
                            Text(normalRangeLabel(signal), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Text(historyTrendLine(type, displayHistory), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.sm))
                    }
                }
            }
        }

        val series = detailChartSeries(signal, displayHistory.reversed())
        if (series.charted) {
            item(key = "chart") {
                SpartanCard(Modifier.padding(top = Spacing.lg)) {
                    // Silent to TalkBack: the chart's summary below already says "last N readings".
                    Text(
                        stringResource(R.string.detail_trend_title, series.values.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                    val axes = chartAxes(series, type)
                    TrendChart(
                        values = series.values,
                        dayLabels = rememberDetailDayLabels(series.dates),
                        readingDates = if (signal != null) series.dates else emptyList(),
                        color = accent,
                        summary = stringResource(
                            R.string.v2_chart_detail_summary, detailChartSummary(title, series.values, type, signal), axes.spokenDates,
                        ),
                        latestLabel = formatMetricValue(series.values.last(), type),
                        modifier = Modifier.padding(top = Spacing.md),
                        usualLow = signal?.normalLow,
                        usualHigh = signal?.normalHigh,
                        usualLabel = facts?.usualLabel,
                        drawKey = "detail-${type.name}",
                        chartHeight = 160.dp,
                        axisCaptions = axes.captions,
                    )
                    // A collapsed usual draws no band, so there is nothing for the legend to point at.
                    if (signal?.normalLow != null && signal.normalLow != signal.normalHigh) {
                        Text(stringResource(R.string.detail_band_legend), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.sm))
                    }
                }
            }
        }

        item(key = "meaning") {
            SectionHeader(stringResource(R.string.detail_meaning))
            Text(
                when {
                    signal == null -> stringResource(R.string.v2_healthcare_prompt)
                    gentle -> stringResource(R.string.insights_gentle_plan)
                    else -> stringResource(insightMeaningRes(signal))
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag(DETAIL_MEANING_TAG),
            )

        }

        val listed = improveActions(actions)
        if (listed.isNotEmpty()) {
            item(key = "improve-header") { SectionHeader(stringResource(R.string.detail_improve)) }
            items(listed, key = { "action-" + it.key }) { action ->
                SpartanCard {
                    ActionLine(action, ActionPlaybook.isPlanned(action, state.todayActivities)) { onAddAction(action, type) }
                    Text(action.why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.sm))
                }
            }
        } else if (type in setOf(MetricType.APOB, MetricType.LPA, MetricType.CAC)) {
            item(key = "clinician") {
                SectionHeader(stringResource(R.string.detail_improve))
                Text(stringResource(R.string.detail_clinician_first), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }

        if (training != null) {
            item(key = "videos-header") {
                SectionHeader(stringResource(R.string.metrics_train_title))
                Text(training.intro, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(training.guides, key = { "video-" + it.id }) { guide ->
                SpartanCard(
                    onClick = videoClick(guide),
                    onClickLabel = stringResource(R.string.metrics_train_open_video, guide.title),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Icons.Outlined.PlayCircle, MaterialTheme.colorScheme.primary, size = 56.dp)
                        Spacer(Modifier.width(Spacing.lg))
                        Column(Modifier.weight(1f)) {
                            Text(guide.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                stringResource(R.string.metrics_train_video_meta, guide.channel, guide.minutes, intensityLabel(guide.intensity)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            item(key = "videos-note") {
                Text(stringResource(R.string.metrics_train_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (explainer != null) {
            item(key = "about") {
                SectionHeader(stringResource(R.string.detail_about, title))
                Text(explainer.whatItIs, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                AboutBlock(stringResource(R.string.explainer_what_moves_it)) {
                    explainer.whatMovesIt.forEach {
                        Text("•  $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                AboutBlock(stringResource(R.string.explainer_good_pattern)) {
                    Text(explainer.whatGoodLooksLike, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
                AboutBlock(stringResource(R.string.explainer_how_used)) {
                    Text(explainer.howSpartanUsesIt, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }

        item(key = "history-header") {
            SectionHeader(stringResource(R.string.metrics_entries), action = stringResource(R.string.detail_add_entry), onAction = onAdd)
        }
        items(history.take(10), key = { "entry-" + it.id }) { reading ->
            Column {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            reading.value?.takeIf(Double::isFinite)?.let { formatMetricValue(it, type) } ?: stringResource(R.string.common_pending),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(reading.recordedAt.format(dateFormat), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (reading.note in HealthRepository.SOURCE_TAGS) {
                        Text(
                            if (reading.isSampleReading) stringResource(R.string.sample_data_a11y) else "WHOOP",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        IconButton(onClick = { onEdit(reading) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.metrics_edit_entry))
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

/**
 * The actions "How to improve it" lists: all but the first, which the sticky bar already offers
 * whenever there is one — so the top action and its Add button show once. Empty when the bar holds
 * the only action, and the section is then left out.
 */
internal fun improveActions(actions: List<SuggestedAction>): List<SuggestedAction> = actions.drop(1)

/**
 * What metric detail charts, oldest first: a daily signal's own history — one reading per day, up
 * to a month, with its days when they line up — or, for a lab or body metric, its last
 * [DETAIL_CHART_READINGS] entries ([oldestFirst]) with the day each was recorded.
 */
internal fun detailChartSeries(signal: Signal?, oldestFirst: List<MetricReading>): ChartSeries {
    if (signal != null) return ChartSeries(signal.history, if (MetricGlossary.hasDates(signal)) signal.dates else emptyList())
    val entries = oldestFirst.mapNotNull { reading -> reading.value?.let { it to reading.recordedAt } }.takeLast(DETAIL_CHART_READINGS)
    return ChartSeries(entries.map { it.first }, entries.map { it.second })
}

/**
 * One day label per charted reading: the short weekday ("Mon") while the readings span under a
 * week, else the date ("Oct 3") — over a month a weekday name would repeat — and [todayLabel] for
 * [today]'s reading.
 */
internal fun detailDayLabels(dates: List<LocalDate>, today: LocalDate, todayLabel: String, locale: Locale): List<String> {
    if (dates.isEmpty()) return emptyList()
    val pattern = if (ChronoUnit.DAYS.between(dates.first(), dates.last()) < WEEKDAY_LABEL_SPAN_DAYS) "EEE" else "MMM d"
    val format = DateTimeFormatter.ofPattern(pattern, locale)
    return dates.map { if (it == today) todayLabel else it.format(format) }
}

@Composable
internal fun rememberDetailDayLabels(dates: List<LocalDate>): List<String> {
    val todayLabel = stringResource(R.string.chart_today)
    val locale = Locale.getDefault()
    val today = LocalDate.now()
    return remember(dates, today, todayLabel, locale) { detailDayLabels(dates, today, todayLabel, locale) }
}

/**
 * The detail chart as one TalkBack sentence: its readings' lowest, highest and latest — Recovery's
 * latest with its zone in words, as the chart's colour shows it ([signalZone]) — then the user's
 * usual when there is one: "HRV, last 31 readings: lowest 28 ms, highest 41 ms, latest 33 ms, your
 * usual 28 to 38 ms"; "…, latest 64%, Yellow zone, your usual 49 to 78%".
 */
@Composable
private fun detailChartSummary(name: String, values: List<Double>, type: MetricType, signal: Signal?): String {
    val value = formatMetricValue(values.last(), type)
    val latest = signal?.let { signalZone(it) }?.let { zone ->
        listOf(value, stringResource(R.string.glossary_zone, zone.label)).joinToString(stringResource(R.string.glossary_a11y_separator))
    } ?: value
    val range = pluralStringResource(
        R.plurals.detail_chart_a11y,
        values.size,
        name,
        values.size,
        formatMetricValue(values.min(), type),
        formatMetricValue(values.max(), type),
        latest,
    )
    val usual = signal?.let { spokenUsual(it) } ?: return range
    return stringResource(R.string.detail_chart_a11y_usual, range, usual)
}

/** The listing-style sticky footer: the best action for this metric, one tap from today's plan. */
@Composable
private fun StickyActionBar(action: SuggestedAction, planned: Boolean, onAdd: () -> Unit) {
    val summary: @Composable () -> Unit = {
        Text(action.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(stringResource(R.string.insights_minutes, action.minutes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val control: @Composable (Modifier) -> Unit = { modifier ->
        if (planned) {
            Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Spacing.xs))
                Text(stringResource(R.string.insights_in_plan), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        } else {
            PrimaryButton(stringResource(R.string.detail_add_to_today), onAdd, modifier)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Preserve the full action identity when text growth leaves too little room beside Add.
        val stack = LocalDensity.current.fontScale >= 1.3f || maxWidth < 320.dp
        if (stack) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Column(Modifier.fillMaxWidth()) { summary() }
                control(Modifier.fillMaxWidth())
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = Spacing.md)) { summary() }
                control(Modifier)
            }
        }
    }
}

@Composable
private fun AboutBlock(title: String, content: @Composable () -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = Spacing.lg, bottom = Spacing.xs).semantics { heading() },
    )
    content()
}

@Composable
private fun intensityLabel(intensity: Intensity): String = when (intensity) {
    Intensity.REST -> stringResource(R.string.intensity_rest)
    Intensity.EASY -> stringResource(R.string.intensity_easy)
    Intensity.MODERATE -> stringResource(R.string.intensity_moderate)
    Intensity.HARD -> stringResource(R.string.intensity_hard)
}
