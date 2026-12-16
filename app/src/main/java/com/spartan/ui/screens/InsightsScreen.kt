package com.spartan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.engine.MetricGlossary
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.engine.SuggestedAction
import com.spartan.domain.engine.Trend
import com.spartan.domain.engine.TrendHalves
import com.spartan.domain.engine.formatHoursMinutes
import com.spartan.domain.model.InsightCard
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricAssessment
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.IconTile
import com.spartan.ui.components.PageGutter
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.ScreenTitle
import com.spartan.ui.components.SectionHeader
import com.spartan.ui.components.SecondaryButton
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.Tone
import com.spartan.ui.components.TrendChart
import com.spartan.ui.components.metricIcon
import com.spartan.ui.components.toneColor
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.metricAccent
import com.spartan.ui.theme.rememberReducedMotion
import com.spartan.ui.theme.MinTouchTarget
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/** Metrics that come from the wearable rather than a lab or a tape measure. */
private val WEARABLE = SignalEngine.DAILY.toSet() + MetricType.ENERGY_KCAL + MetricType.SLEEP_DURATION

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

/**
 * The selected signal follows its filters immediately. The explanation, daily readings and import
 * history are available without leaving the currently selected period and signal.
 */
@Composable
fun InsightsScreen(
    state: MainUiState,
    onOpenMetric: (MetricType) -> Unit,
    onAddAction: (SuggestedAction, MetricType) -> Unit,
    onAddLabResult: () -> Unit,
    onOpenConnections: () -> Unit = {},
) {
    val labs = state.assessments.filter { it.reading.type !in WEARABLE && it.reading.type !in HIDDEN_METRICS }
    var period by rememberSaveable { mutableStateOf(InsightPeriod.WEEK) }
    var category by rememberSaveable { mutableStateOf(InsightCategory.ALL) }
    val today = rememberCurrentDay()
    val selected = selectedSignals(state.signals, period, category, today)
    val hasRecent = selected.isNotEmpty() ||
        selectedSignals(state.signals, InsightPeriod.MONTH, InsightCategory.ALL, today).isNotEmpty()
    // One action per card in the order the cards appear, never the same one twice on the screen.
    val actions = if (state.todayActivities.isGentlePlan()) emptyMap()
    else ActionPlaybook.uniqueFirstActions(state.signals.map { it.metric })
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 600.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = PageGutter, end = PageGutter, bottom = Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item(key = "title") {
                ScreenTitle(
                    stringResource(R.string.insights_title),
                    trailing = if (state.showsSampleData && selected.isNotEmpty()) { { SampleDataChip() } } else null,
                )
            }

            if (hasRecent) item(key = "selectors") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    InsightSelectors(InsightPeriod.entries, period, { period = it }, segmented = true) { stringResource(it.label) }
                    InsightSelectors(InsightCategory.entries, category, { category = it }, segmented = false) { stringResource(it.label) }
                }
            }
            if (state.signals.isEmpty() && state.profile == null && !state.syncFailed) {
                item(key = "loading") { TabLoadingSkeleton() }
            } else if (state.syncFailed && state.signals.isEmpty()) {
                item(key = "failed") { SafetyBanner(stringResource(R.string.checkin_sync_failed)) }
            } else {
                if (selected.isEmpty()) {
                    item(key = "signals-empty") {
                        val emptyText = when {
                            hasRecent -> R.string.v2_insights_no_readings
                            state.whoopSignedIn -> R.string.v2_insights_wait
                            state.whoopSignInAvailable -> R.string.today_personal_prompt_body
                            state.signals.any { presentationSignal(it, today) != null } -> R.string.v2_insights_empty_recent
                            else -> R.string.v2_insights_empty_import
                        }
                        SpartanCard {
                            Text(stringResource(emptyText), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (hasRecent) {
                                Text(stringResource(R.string.v2_insights_adjust_filters), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Spacer(Modifier.height(Spacing.lg))
                                PrimaryButton(stringResource(R.string.v2_insights_connections), onOpenConnections, Modifier.fillMaxWidth())
                            }
                        }
                    }
                } else {
                    item(key = "signal-carousel") {
                        // A different filter starts its own pager. Rotating retains the current page.
                        key(period, category) {
                            val pager = rememberPagerState(pageCount = { selected.size })
                            val current = pager.currentPage.coerceIn(selected.indices)
                            val signal = selected[current]
                            val scope = rememberCoroutineScope()
                            val reducedMotion = rememberReducedMotion()
                            Column {
                                HorizontalPager(
                                    state = pager,
                                    modifier = Modifier.fillMaxWidth().testTag("insights-carousel"),
                                    pageSpacing = Spacing.md,
                                    verticalAlignment = Alignment.Top,
                                    key = { selected[it].metric.name },
                                ) { page ->
                                    SignalCard(selected[page], state, onOpenMetric, period, today)
                                }
                                if (selected.size > 1) {
                                    SignalPager(current, selected.size, signal.metric) { target ->
                                        scope.launch {
                                            if (reducedMotion) pager.scrollToPage(target)
                                            else pager.animateScrollToPage(target)
                                        }
                                    }
                                }
                                key(signal.metric) {
                                    SignalDetails(signal, state, period, today, actions[signal.metric], onAddAction)
                                }
                            }
                        }
                    }
                }
            }

            if (state.whoopSource != WhoopSource.LIVE) {
                state.whoopImportInfo?.let { info ->
                    item(key = "import") {
                        val last = LocalDate.ofEpochDay(info.lastDayEpoch)
                        InsightDisclosure(
                            Icons.Outlined.Download,
                            stringResource(R.string.daybreak_import_details),
                            stringResource(R.string.daybreak_import_through, compactChartDates(last, last, Locale.getDefault())),
                        ) {
                            WhoopImportBanner(info)
                            if (hasRecent) {
                                SecondaryButton(stringResource(R.string.v2_insights_connections), onOpenConnections, Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }

            if (state.weekdayEffects.isNotEmpty()) {
                item(key = "patterns-header") { SectionHeader(stringResource(R.string.insights_patterns)) }
                items(state.weekdayEffects, key = { it.stressorDay.name }) { effect ->
                    SpartanCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Quieter than the signals, and no status colour without a status word.
                            IconTile(Icons.Outlined.CalendarMonth, toneColor(Tone.NEUTRAL))
                            Spacer(Modifier.width(Spacing.lg))
                            Text(effect.insight, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }

            item(key = "labs-header") {
                SectionHeader(stringResource(R.string.insights_labs), action = stringResource(R.string.insights_add_result), onAction = onAddLabResult)
            }
            if (labs.isEmpty()) {
                item(key = "labs-empty") {
                    SpartanCard {
                        Text(stringResource(R.string.insights_labs_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(Spacing.lg))
                        SecondaryButton(stringResource(R.string.insights_add_result), onAddLabResult, Modifier.fillMaxWidth(), icon = Icons.Outlined.Add)
                    }
                }
            } else {
                items(labs, key = { "lab-" + it.reading.type.name }) { LabRow(it, state.readings, today, onOpenMetric) }
                item(key = "healthcare-prompt") {
                    Text(stringResource(R.string.v2_healthcare_prompt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Date and category selections only filter real readings; they never invent aggregates. */
internal enum class InsightPeriod(val days: Int, val label: Int) {
    TODAY(1, R.string.v2_insights_today), WEEK(7, R.string.v2_insights_week), MONTH(30, R.string.v2_insights_month),
}
internal enum class InsightCategory(val label: Int) {
    ALL(R.string.v2_insights_all), SLEEP(R.string.v2_insights_sleep), RECOVERY(R.string.v2_insights_recovery), STRAIN(R.string.v2_insights_strain),
}

internal fun insightSeries(signal: Signal, period: InsightPeriod, today: LocalDate): ChartSeries {
    if (!MetricGlossary.hasDates(signal)) {
        // Without dates we can show recent readings, but cannot claim a reading belongs to today.
        return ChartSeries(if (period == InsightPeriod.TODAY) emptyList() else signal.history.takeLast(period.days).filter(Double::isFinite), emptyList())
    }
    val window = today.minusDays(period.days - 1L)..today
    val indices = signal.history.indices.filter { signal.dates[it] in window && signal.history[it].isFinite() }
    return ChartSeries(indices.map { signal.history[it] }, indices.map { signal.dates[it] })
}

/** Shared display history; never changes the persisted readings or the planning engines. */
internal fun presentationSignal(original: Signal, today: LocalDate): Signal? {
    val dated = MetricGlossary.hasDates(original)
    val valid = original.history.indices.filter { original.history[it].isFinite() && (!dated || original.dates[it] <= today) }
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

internal fun selectedSignals(signals: List<Signal>, period: InsightPeriod, category: InsightCategory, today: LocalDate): List<Signal> =
    signals.mapNotNull { original ->
        val signal = presentationSignal(original, today) ?: return@mapNotNull null
        val matches = when (category) {
            InsightCategory.ALL -> true
            InsightCategory.SLEEP -> signal.metric in setOf(MetricType.SLEEP_PERFORMANCE, MetricType.SLEEP_DURATION, MetricType.SLEEP_DEBT)
            InsightCategory.RECOVERY -> signal.metric in setOf(MetricType.RECOVERY_SCORE, MetricType.HRV_RMSSD, MetricType.RESTING_HEART_RATE, MetricType.RESPIRATORY_RATE)
            InsightCategory.STRAIN -> signal.metric in setOf(MetricType.DAY_STRAIN, MetricType.ENERGY_KCAL)
        }
        signal.takeIf { matches && insightSeries(signal, period, today).values.isNotEmpty() }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> InsightSelectors(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    segmented: Boolean,
    label: @Composable (T) -> String,
) {
    val colors = MaterialTheme.colorScheme
    val surface = if (segmented) Modifier.background(colors.surfaceVariant, MaterialTheme.shapes.extraLarge)
        .padding(3.dp) else Modifier
    FlowRow(
        modifier = Modifier.fillMaxWidth().then(surface).selectableGroup(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        options.forEach { option ->
            val active = selected == option
            val fill = when {
                !active -> Color.Transparent
                segmented -> colors.primary
                else -> colors.primaryContainer
            }
            val ink = when {
                !active -> colors.onSurface
                segmented -> colors.onPrimary
                else -> colors.onPrimaryContainer
            }
            // Let the measured words determine line breaks. Equal quarters can split “Recovery”.
            Box(
                (if (segmented && LocalDensity.current.fontScale < 1.2f) Modifier.weight(1f) else Modifier)
                    .widthIn(min = MinTouchTarget).heightIn(min = MinTouchTarget)
                    .clip(CircleShape).background(fill)
                    .selectable(active, role = Role.RadioButton, onClick = { onSelect(option) })
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(option), color = ink, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun SignalPager(page: Int, count: Int, metric: MetricType, onSelect: (Int) -> Unit) {
    val name = MetricGlossary.entry(metric)?.name ?: metric.label
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onSelect(page - 1) }, enabled = page > 0, modifier = Modifier.size(MinTouchTarget)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.v2_insights_previous))
        }
        Text(
            stringResource(R.string.v2_insights_page, page + 1, count, name),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
        )
        IconButton(onClick = { onSelect(page + 1) }, enabled = page < count - 1, modifier = Modifier.size(MinTouchTarget)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = stringResource(R.string.v2_insights_next))
        }
    }
}

/** Include unrecorded days in the calendar without inserting a zero into any reading or trend. */
internal fun ChartSeries.calendar(period: InsightPeriod, today: LocalDate): List<LocalDate> =
    if (dates.isEmpty()) emptyList() else List(period.days) { today.minusDays(period.days - 1L - it) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignalCard(
    signal: Signal,
    state: MainUiState,
    onOpenMetric: (MetricType) -> Unit,
    period: InsightPeriod,
    today: LocalDate,
) {
    val series = insightSeries(signal, period, today)
    val facts = glossaryFacts(signal, state, period.days, series, today = today)
    val calendar = series.calendar(period, today)
    val colors = MaterialTheme.colorScheme
    val date = series.dates.lastOrNull()
    SpartanCard(
        onClick = { onOpenMetric(signal.metric) },
        onClickLabel = stringResource(R.string.checkin_open_metric, facts.name),
        contentPadding = PaddingValues(Spacing.lg),
    ) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(facts.name, style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
            if (calendar.isNotEmpty()) {
                Text(
                    compactChartDates(calendar.first(), calendar.last(), Locale.getDefault()),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically).clearAndSetSemantics {},
                )
            }
        }
        if (series.charted) {
            val axes = chartAxes(series, signal.metric)
            val summary = stringResource(
                R.string.v2_chart_insights_summary, facts.cardSummary, series.values.size, axes.spokenDates,
                formatMetricValue(series.values.min(), signal.metric), formatMetricValue(series.values.max(), signal.metric),
            )
            val missing = calendar.size - series.values.size
            val locale = Locale.getDefault()
            val days = remember(calendar, locale) {
                val pattern = if (period == InsightPeriod.WEEK) "EEE" else "MMM d"
                val format = DateTimeFormatter.ofPattern(pattern, locale)
                calendar.map { it.format(format) }
            }
            TrendChart(
                values = series.values,
                dayLabels = days,
                readingDates = series.dates,
                axisDates = calendar,
                // One hue for the whole series. A zone belongs to the latest reading alone.
                color = colors.primary,
                summary = if (missing > 0) summary + " " + pluralStringResource(
                    R.plurals.daybreak_missing_readings, missing, missing,
                ) else summary,
                latestLabel = facts.value,
                modifier = Modifier.padding(top = Spacing.sm),
                usualLow = signal.normalLow,
                usualHigh = signal.normalHigh,
                usualLabel = facts.usualLabel,
                drawKey = "insights-${signal.metric.name}-${period.name}",
                chartHeight = 134.dp,
                axisCaptions = listOf(
                    if (calendar.isEmpty()) axes.captions.first() else stringResource(R.string.daybreak_date),
                    axes.captions.last(),
                ),
                tickLabel = { formatNumber(it, signal.metric) },
            )
        } else {
            val hint = if (period != InsightPeriod.MONTH && insightSeries(signal, InsightPeriod.MONTH, today).charted)
                R.string.v2_insights_compare_month else R.string.v2_insights_one_reading
            Text(
                stringResource(hint),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.md),
            )
        }
        // One announcement, through either the chart or the single-reading summary.
        val stamp = date?.let { stringResource(R.string.v2_chart_date_spoken, compactChartDates(it, it, Locale.getDefault())) }
        Column(Modifier.padding(top = Spacing.sm).clearAndSetSemantics {
            if (!series.charted) contentDescription = listOfNotNull(facts.cardSummary, stamp).joinToString(", ")
        }) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    facts.value, style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
                    modifier = Modifier.align(Alignment.CenterVertically).testTag(signalCardTag(signal.metric, SIGNAL_VALUE)),
                )
                facts.factsLine?.let {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically).testTag(signalCardTag(signal.metric, SIGNAL_FACTS)),
                    )
                }
            }
            facts.change?.let {
                Text(
                    it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    modifier = Modifier.testTag(signalCardTag(signal.metric, SIGNAL_CHANGE)),
                )
            }
            if (stamp != null && date != today) {
                Text(stringResource(R.string.daybreak_latest_date, stamp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignalDetails(
    signal: Signal,
    state: MainUiState,
    period: InsightPeriod,
    today: LocalDate,
    action: SuggestedAction?,
    onAddAction: (SuggestedAction, MetricType) -> Unit,
) {
    val series = insightSeries(signal, period, today)
    val facts = glossaryFacts(signal, state, period.days, series, today = today)
    val calendar = series.calendar(period, today)
    val colors = MaterialTheme.colorScheme
    val gentle = state.todayActivities.isGentlePlan()
    val meaning = stringResource(if (gentle) R.string.insights_gentle_plan else insightMeaningRes(signal))
    val prior = signal.baselineDays
    InsightDisclosure(
        Icons.AutoMirrored.Outlined.HelpOutline,
        stringResource(R.string.daybreak_usual_question),
        pluralStringResource(R.plurals.daybreak_prior_readings, prior, prior),
    ) {
        Text(
            stringResource(R.string.insights_usual_note),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.testTag(INSIGHTS_USUAL_NOTE_TAG),
        )
        val minimum = SignalEngine.MIN_BASELINE_DAYS
        Text(
            pluralStringResource(R.plurals.daybreak_baseline, minimum, minimum),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }
    HorizontalDivider(color = colors.outlineVariant)
    // The card's trend in plain words: the two groups it compares, after the day-to-day change.
    facts.trendHalves?.let { halves ->
        InsightDisclosure(Icons.AutoMirrored.Outlined.ShowChart, stringResource(R.string.daybreak_trend_question)) {
            val compared = stringResource(
                when (halves.direction) {
                    Trend.RISING -> R.string.daybreak_trend_more
                    Trend.FALLING -> R.string.daybreak_trend_less
                    else -> R.string.daybreak_trend_same
                },
            )
            val count = halves.perGroup
            listOfNotNull(
                facts.change?.let { stringResource(R.string.today_join_sentence, it, compared) } ?: compared,
                pluralStringResource(
                    R.plurals.daybreak_trend_averages, count, count,
                    formatMetricValue(halves.earlierAverage, signal.metric, wholeNumber = false),
                    formatMetricValue(halves.laterAverage, signal.metric, wholeNumber = false),
                ),
                stringResource(R.string.daybreak_trend_split),
                if (halves.middleLeftOut) stringResource(R.string.daybreak_trend_middle) else null,
            ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
    InsightDisclosure(Icons.AutoMirrored.Outlined.List, stringResource(R.string.daybreak_readings)) {
        val readings = series.dates.zip(series.values).toMap()
        val formatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())
        if (calendar.isEmpty()) {
            Text(stringResource(R.string.v2_chart_dates_unknown), style = MaterialTheme.typography.bodySmall)
            series.values.forEach { Text(formatMetricValue(it, signal.metric), style = MaterialTheme.typography.bodyMedium) }
        } else {
            for (date in calendar.asReversed()) {
                val reading = readings[date]
                ReadingRow(date.format(formatter), reading?.let { formatMetricValue(it, signal.metric) }
                    ?: stringResource(R.string.daybreak_no_reading))
            }
        }
    }
    // These labels describe the latest score, not the entire history. The chart summary speaks both.
    FlowRow(
        Modifier.fillMaxWidth().padding(top = Spacing.xxl).clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        signalPills(signal).forEach { status ->
            val color = toneColor(status.tone)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                status.zone?.let { zone ->
                    val shape = if (zone == RecoveryZone.GREEN) CircleShape else RoundedCornerShape(1.dp)
                    Box(Modifier.size(9.dp).rotate(if (zone == RecoveryZone.YELLOW) 45f else 0f).background(color, shape))
                }
                Text(
                    status.zone?.let { stringResource(status.labelRes, it.label) } ?: stringResource(status.labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    color = color,
                    modifier = Modifier.testTag(signalCardTag(signal.metric, SIGNAL_PILL)),
                )
            }
        }
    }
    val advice = if (debtTipShown(signal) && !gentle) stringResource(R.string.glossary_debt_payback) else null
    Text(
        advice?.let { stringResource(R.string.insights_sentences, meaning, it) } ?: meaning,
        style = MaterialTheme.typography.bodyMedium,
        color = colors.onSurfaceVariant,
        modifier = Modifier.padding(top = Spacing.xs).testTag(signalCardTag(signal.metric, SIGNAL_LINE)),
    )
    if (action != null) {
        Spacer(Modifier.height(Spacing.md))
        ActionLine(action, ActionPlaybook.isPlanned(action, state.todayActivities)) { onAddAction(action, signal.metric) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingRow(day: String, reading: String) {
    FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(day, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(reading, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun InsightDisclosure(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val state = stringResource(if (open) R.string.daybreak_expanded else R.string.daybreak_collapsed)
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
            .clickable(role = Role.Button) { open = !open }
            .semantics { stateDescription = state }
            .padding(vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = colors.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
        Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = colors.primary)
    }
    if (open) {
        Column(Modifier.fillMaxWidth().padding(bottom = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            content()
        }
    }
}

/** A signal card's parts, as test tags: "insights-RECOVERY_SCORE-pill" and so on. */
internal fun signalCardTag(metric: MetricType, part: String): String = "insights-${metric.name}-$part"

/** [signalCardTag] parts: the value, each status pill, the line under the value, the day-to-day change, the plain-language line. */
internal const val SIGNAL_VALUE = "value"
internal const val SIGNAL_PILL = "pill"
internal const val SIGNAL_FACTS = "facts"
internal const val SIGNAL_CHANGE = "change"
internal const val SIGNAL_LINE = "line"

/** The explanation opened from "What’s my usual range?". */
internal const val INSIGHTS_USUAL_NOTE_TAG = "insights-usual-note"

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
 * A signal's icon-tile and chart colour, on Insights and in metric detail: its [metricAccent], with
 * Recovery in its zone's mark colour ([signalZone]) — never the brand teal, and never grey while
 * there is a reading.
 */
@Composable
internal fun signalAccent(signal: Signal): Color = metricAccent(signal.metric, signalZone(signal))

/**
 * One status pill on a signal card: [labelRes] in [tone]; [zone] is the recovery zone whose word
 * fills [labelRes] ("Yellow zone"), null for the position pill.
 */
internal data class SignalPill(val labelRes: Int, val tone: Tone, val zone: RecoveryZone? = null)

/**
 * A signal card's pills, in order: the position against the user's usual ([signalStatusRes], in
 * the neutral [POSITION_TONE]), then, for Recovery only, its zone as a word in the zone's own tone
 * ([zoneTone]). The only status colour is the zone's, and it always comes with its word.
 */
internal fun signalPills(signal: Signal): List<SignalPill> =
    listOf(SignalPill(signalStatusRes(signal), POSITION_TONE)) +
        listOfNotNull(signalZone(signal)?.let { SignalPill(R.string.glossary_zone, zoneTone(it), it) })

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

/**
 * The insight cards "Lab results" shows, known by the metric each card is about: never a wearable
 * metric's — WHOOP's resting heart rate is a signal card, read against the user's usual, and its
 * population reference lives in its metric detail — and never the [HIDDEN_METRICS] (blood pressure).
 */
internal fun shownLabInsights(cards: List<InsightCard>): List<InsightCard> =
    cards.filterNot { it.metric in WEARABLE || it.metric in HIDDEN_METRICS }

/**
 * What a coached metric's number is always shown with (research §3.1–3.3), ready to render:
 * [usualLine] is the user's usual plus the trend, [contextLine] the metric-specific addition
 * ("Yellow zone · Up from 58% on Tue", "7h 40m of about 8h 10m needed"), and [summary] the one
 * TalkBack sentence for all of the numbers. [populationNote] remains null for call compatibility.
 *
 * The Insights card reads the rest: [usualLabel] is the chart band's legend ("Your usual 49–78%";
 * null while Spartan is still learning), [factsLine] the line under the value — the usual's numbers
 * whenever no band legend shows them (while learning, the days so far; with too few readings this
 * week to chart, "Your usual 49–78%"), then the trend, then the numeric context, without the zone
 * (a pill beside the number), [change] (its own line) or [advice] (said in the card's
 * plain-language line) — and [cardSummary] the card's one TalkBack sentence: value, zone, usual,
 * trend, numeric context and change, with the advice left to the line itself. [change] is
 * Recovery's day-to-day change ("Up from 58% yesterday"), kept apart from the period's trend, and
 * [trendHalves] the two groups that trend compares (null while learning), for "How is the trend
 * worked out?".
 */
internal data class GlossaryFacts(
    val name: String,
    val value: String,
    val usualLine: String,
    val contextLine: String?,
    val populationNote: String?,
    val summary: String,
    val usualLabel: String? = null,
    val factsLine: String? = null,
    val advice: String? = null,
    val cardSummary: String = summary,
    val change: String? = null,
    val trendHalves: TrendHalves? = null,
)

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
 * The glossary presentation of [signal]: personal usual, a direction-only trend (never better
 * or worse), and metric-specific context.
 */
@Composable
internal fun glossaryFacts(
    signal: Signal,
    state: MainUiState,
    days: Int = TREND_DAYS,
    series: ChartSeries = chartSeries(signal, days),
    today: LocalDate,
): GlossaryFacts {
    val metric = signal.metric
    val entry = MetricGlossary.entry(metric)
    val name = entry?.name ?: metric.label
    val value = formatMetricValue(signal.latest, metric)
    val spoken = spokenUsual(signal)
    val low = signal.normalLow
    val high = signal.normalHigh
    // The calendar days the trend's readings actually cover, so gaps in wear are never called "7 days".
    val trendSignal = signal.copy(history = series.values, dates = series.dates)
    val trendDays = MetricGlossary.trendSpanDays(trendSignal, days)
    val halves = MetricGlossary.trendHalves(trendSignal, days)
    val direction = halves?.direction ?: Trend.LEARNING
    val trend = when (direction) {
        Trend.RISING -> pluralStringResource(R.plurals.glossary_trend_rising, trendDays, trendDays)
        Trend.FALLING -> pluralStringResource(R.plurals.glossary_trend_falling, trendDays, trendDays)
        Trend.STEADY -> pluralStringResource(R.plurals.glossary_trend_steady, trendDays, trendDays)
        Trend.LEARNING -> null
    }
    // The same trend opening a line: "Rising over 7 days · 7h 40m of about 8h 10m needed".
    val trendLead = when (direction) {
        Trend.RISING -> pluralStringResource(R.plurals.insights_trend_rising, trendDays, trendDays)
        Trend.FALLING -> pluralStringResource(R.plurals.insights_trend_falling, trendDays, trendDays)
        Trend.STEADY -> pluralStringResource(R.plurals.insights_trend_steady, trendDays, trendDays)
        Trend.LEARNING -> null
    }
    val needed = SignalEngine.MIN_BASELINE_DAYS
    val usual: String
    val usualLabel: String?
    val comparison: String
    if (low == null || high == null || spoken == null) {
        usual = pluralStringResource(R.plurals.glossary_usual_learning, needed, signal.baselineDays, needed)
        usualLabel = null
        comparison = pluralStringResource(R.plurals.glossary_a11y_learning, needed, signal.baselineDays, needed)
    } else {
        val highText = formatMetricValue(high, metric)
        // A middle half that rounds to one value reads as that value, never "78–78 ms".
        val single = formatMetricValue(low, metric) == highText
        val comparisonRes = when (signal.position) {
            SignalPosition.ABOVE -> R.string.glossary_a11y_above
            SignalPosition.BELOW -> R.string.glossary_a11y_below
            else -> R.string.glossary_a11y_within
        }
        usual = stringResource(R.string.glossary_usual, if (single) highText else stringResource(R.string.glossary_range, formatNumber(low, metric), highText))
        usualLabel = usual
        comparison = stringResource(comparisonRes, spoken)
    }
    // The usual's numbers lead the line under the value whenever no band legend shows them: while
    // learning, the days so far (beside the "Learning your usual" pill, so "learning" is said once);
    // and when too few readings fall in this week to draw the chart, the usual itself.
    val factsUsual = when {
        usualLabel == null -> pluralStringResource(R.plurals.insights_learning_days, needed, signal.baselineDays, needed)
        !series.charted -> usualLabel
        else -> null
    }
    val spokenValue = stringResource(R.string.glossary_a11y_value, name, value)
    val context = glossaryContext(signal, state, today)
    val dot = stringResource(R.string.glossary_separator)
    val comma = stringResource(R.string.glossary_a11y_separator)
    return GlossaryFacts(
        name = name,
        value = value,
        usualLine = listOfNotNull(usual, trend).joinToString(dot),
        contextLine = context.all.takeIf { it.isNotEmpty() }?.joinToString(dot),
        populationNote = null,
        summary = (listOfNotNull(spokenValue, comparison, trend) + context.all).joinToString(comma),
        usualLabel = usualLabel,
        factsLine = (listOfNotNull(factsUsual, trendLead) + context.facts).takeIf { it.isNotEmpty() }?.joinToString(dot),
        advice = context.advice,
        cardSummary = (listOfNotNull(spokenValue, context.zoneText, comparison, trend) + context.facts + listOfNotNull(context.change))
            .joinToString(comma),
        change = context.change,
        trendHalves = halves,
    )
}

/**
 * A coached number's metric-specific context: Recovery's zone in words ([zoneText]) and day-to-day
 * [change], [facts] — numbers, and words for numbers — and [advice], a plain-language tip. [all] is
 * the order [GlossaryFacts.contextLine] shows them in.
 */
private data class MetricContext(
    val zoneText: String? = null,
    val change: String? = null,
    val facts: List<String> = emptyList(),
    val advice: String? = null,
) {
    val all: List<String> get() = listOfNotNull(zoneText, change) + facts + listOfNotNull(advice)
}

/**
 * The metric-specific addition next to a coached number; empty when the metric has none. Sleep and
 * strain context appears only when it belongs to the reading's own day ([sleepGotVsNeeded],
 * [strainTargetForReading]); [today] is the screen's calendar day.
 */
@Composable
private fun glossaryContext(signal: Signal, state: MainUiState, today: LocalDate): MetricContext = when (signal.metric) {
    MetricType.RECOVERY_SCORE -> MetricContext(
        zoneText = signalZone(signal)?.let { stringResource(R.string.glossary_zone, it.label) },
        change = MetricGlossary.previousValue(signal)?.let { previous ->
            val value = formatMetricValue(previous, signal.metric)
            val direction = when {
                formatMetricValue(signal.latest, signal.metric) == value -> R.string.glossary_recovery_same
                signal.latest > previous -> R.string.glossary_recovery_up
                else -> R.string.glossary_recovery_down
            }
            stringResource(direction, previousReadingLine(signal, value, today))
        },
    )
    MetricType.SLEEP_PERFORMANCE -> MetricContext(
        facts = listOfNotNull(
            sleepGotVsNeeded(signal, state, today)?.let { (slept, need) ->
                stringResource(R.string.glossary_sleep_got_of_need, formatHoursMinutes(slept), formatHoursMinutes(need))
            },
        ),
    )
    MetricType.SLEEP_DEBT -> if (debtTipShown(signal)) MetricContext(advice = stringResource(R.string.glossary_debt_payback)) else MetricContext()
    MetricType.DAY_STRAIN -> MetricContext(
        facts = listOfNotNull(
            stringResource(R.string.glossary_zone, StrainZone.of(signal.latest).label),
            strainTargetForReading(signal, state, today)?.let { stringResource(R.string.glossary_strain_target, it.label, it.low, it.high) },
        ),
    )
    else -> MetricContext()
}

/**
 * The reading before the latest, named by its real day: "58% yesterday" only when it is dated the
 * day before the latest reading and the latest is today's; otherwise "58% on Tue" (or "on Oct 3"
 * past a week), and "the previous reading of 58%" when the signal carries no dates. [today] is the
 * screen's day.
 */
@Composable
private fun previousReadingLine(signal: Signal, value: String, today: LocalDate): String {
    val previous = MetricGlossary.previousDate(signal)
        ?: return stringResource(R.string.glossary_recovery_previous, value)
    if (MetricGlossary.previousIsYesterday(signal) && signal.dates.lastOrNull() == today) {
        return stringResource(R.string.glossary_recovery_yesterday, value)
    }
    val pattern = if (ChronoUnit.DAYS.between(previous, today) in 0L..WEEKDAY_NAME_DAYS) "EEE" else "MMM d"
    val day = previous.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
    return stringResource(R.string.glossary_recovery_on_day, value, day)
}

/** The usual-and-trend line, then any metric-specific context. Wraps at any font size, never clipped. */
@Composable
internal fun GlossaryFactLines(facts: GlossaryFacts) {
    Text(
        facts.usualLine,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Spacing.sm),
    )
    facts.contextLine?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = Spacing.xs))
    }
}

/** "TRY · 5-minute breathing protocol · 5 min" with an Add button, or a calm "In today's plan". */
@Composable
internal fun ActionLine(action: SuggestedAction, planned: Boolean, onAdd: () -> Unit) {
    val summary: @Composable () -> Unit = {
        Text(stringResource(R.string.insights_try), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Text(action.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(stringResource(R.string.insights_minutes, action.minutes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val control: @Composable () -> Unit = {
        if (planned) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Spacing.xs))
                Text(stringResource(R.string.insights_in_plan), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        } else {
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
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (LocalDensity.current.fontScale >= 1.3f || maxWidth < 280.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Column { summary() }
                control()
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = Spacing.sm)) { summary() }
                control()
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

/**
 * A lab or body-metric entry uses neutral value-and-history copy. Stored clinical assessments
 * stay out of the presentation.
 */
@Composable
private fun LabRow(assessment: MetricAssessment, readings: List<MetricReading>, today: LocalDate, onOpenMetric: (MetricType) -> Unit) {
    val type = assessment.reading.type
    val history = metricDisplayHistory(metricHistory(type, readings), today, assessment)
    val tone = Tone.NEUTRAL
    SpartanCard(onClick = { onOpenMetric(type) }, onClickLabel = stringResource(R.string.checkin_open_metric, type.label)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(metricIcon(type), toneColor(tone))
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(type.label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    history.firstOrNull()?.value?.let { formatMetricValue(it, type) } ?: stringResource(R.string.common_pending),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(historyTrendLine(type, history), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.sm))
    }
}

/** Compares only this person's recorded values; no population reference or interpretation. */
@Composable
internal fun historyTrendLine(type: MetricType, readings: List<MetricReading>): String {
    val latest = readings.firstOrNull()?.value ?: return stringResource(R.string.v2_history_learning)
    val previous = readings.asSequence().drop(1).firstNotNullOfOrNull { it.value } ?: return stringResource(R.string.v2_history_learning)
    val direction = when {
        latest > previous -> R.string.v2_history_up
        latest < previous -> R.string.v2_history_down
        else -> R.string.v2_history_steady
    }
    return stringResource(direction, formatMetricValue(previous, type))
}

/** Preserve the year and avoid repeating a shared month, year or date. */
internal fun compactChartDates(first: LocalDate, last: LocalDate, locale: Locale): String {
    fun LocalDate.label(pattern: String) = format(DateTimeFormatter.ofPattern(pattern, locale))
    return when {
        first == last -> first.label("MMM d, yyyy")
        first.year != last.year -> "${first.label("MMM d, yyyy")} – ${last.label("MMM d, yyyy")}"
        first.month != last.month -> "${first.label("MMM d")} – ${last.label("MMM d, yyyy")}"
        else -> "${first.label("MMM d")}–${last.label("d, yyyy")}"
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
 * Status label and tone for a signal — shared by Today and metric detail; an Insights card shows
 * the same as its first pill ([signalPills]). The label is the position against the user's own
 * usual and nothing more ([signalStatusRes]), in [POSITION_TONE].
 */
@Composable
internal fun signalStatus(signal: Signal): Pair<String, Tone> = stringResource(signalStatusRes(signal)) to POSITION_TONE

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

/**
 * The tone of every position pill — above, below, in or still learning the user's usual — on every
 * metric, Recovery included: neutral. The pill names a direction, never a grade, so its colour does
 * not grade it either (green for the "healthy" way, amber for the other). Green, amber and red are
 * Recovery's zone pill's alone ([zoneTone]), always with the zone's word.
 */
internal val POSITION_TONE: Tone = Tone.NEUTRAL

/**
 * The pill tone for a recovery zone. Tones read the same contrast-audited band palette as the zone
 * text colours, so toneColor(zoneTone(zone)) is zoneColor(zone): Green, Yellow (amber) or Red, always
 * with the zone's word.
 */
internal fun zoneTone(zone: RecoveryZone): Tone = when (zone) {
    RecoveryZone.GREEN -> Tone.POSITIVE
    RecoveryZone.YELLOW -> Tone.CAUTION
    RecoveryZone.RED -> Tone.ALERT
}

/** "Your usual 61–71 ms · 6 days", or how long until there is one. */
@Composable
internal fun normalRangeLabel(signal: Signal): String {
    val low = signal.normalLow
    val high = signal.normalHigh
    if (low == null || high == null) {
        val needed = SignalEngine.MIN_BASELINE_DAYS
        return pluralStringResource(R.plurals.signal_learning_days, needed, signal.baselineDays, needed)
    }
    val highText = formatMetricValue(high, signal.metric)
    val range = if (formatMetricValue(low, signal.metric) == highText) highText else "${formatNumber(low, signal.metric)}–$highText"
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
    if (wholeNumber) return value.roundToInt().toString()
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
