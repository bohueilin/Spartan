package com.spartan.ui.screens

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.domain.engine.MetricGlossary
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.WeekdayEffect
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.GroupRow
import com.spartan.ui.components.saidAlready
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SectionHeader
import com.spartan.ui.components.TodayButton
import com.spartan.ui.components.pageGutter
import com.spartan.ui.theme.LocalCalmMode
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.insightsBlockColors
import com.spartan.ui.theme.todayBlockColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Days a reading stays on Insights. Older ones still open from their own page. */
private const val RECENT_DAYS = 30L

/**
 * Which readings are outside the person's usual, and which way. The headline answers, those readings
 * come first, and everything about one reading is on its own page. The only plan named here is the one
 * Today already holds.
 */
@Composable
fun InsightsScreen(
    state: MainUiState,
    onOpenMetric: (MetricType) -> Unit,
    onOpenLabs: () -> Unit,
    onOpenConnections: () -> Unit,
) {
    val today = rememberCurrentDay()
    val shown = state.signals.mapNotNull { presentationSignal(it, today) }
        .filter { signal -> signal.dates.lastOrNull()?.let { it > today.minusDays(RECENT_DAYS) } ?: true }
    val labs = labResults(state, today)
    // Someone new has a profile before their first sync ends, so only the verdict can tell it has.
    val loading = state.signals.isEmpty() && state.verdict == null && !state.syncFailed
    val words = when {
        loading -> InsightsWords(stringResource(R.string.insights_loading))
        shown.isNotEmpty() -> insightsWords(shown, today, LocalContext.current.resources)
        else -> InsightsWords(
            stringResource(if (state.signals.isEmpty()) R.string.insights_none else R.string.insights_none_recent),
            // After a failed sync the banner says what to do.
            if (state.syncFailed) null else stringResource(
                when {
                    state.whoopSignedIn -> R.string.insights_none_wait
                    state.whoopSignInAvailable -> R.string.today_personal_prompt_body
                    state.signals.isEmpty() -> R.string.insights_none_import
                    else -> R.string.insights_none_import_newer
                },
            ),
        )
    }
    val empty = shown.isEmpty() && !loading && !state.syncFailed
    val dark = isSystemInDarkTheme()
    // With nothing to read it is the same pale paper as Today without a score.
    val block = if (empty) todayBlockColors(null, neutral = false, dark, LocalCalmMode.current) else insightsBlockColors(dark, LocalCalmMode.current)
    val listState = rememberLazyListState()
    PosterPage(
        block, listState, spacing = Arrangement.spacedBy(Spacing.md),
        poster = {
            CompositionLocalProvider(LocalContentColor provides block.ink) {
                Column(Modifier.fillMaxWidth().background(block.fill).statusBarsPadding().padding(top = Spacing.xs).pageGutter().padding(bottom = Spacing.xl)) {
                    PosterTop(stringResource(R.string.tab_insights), onOpenConnections.takeIf { state.showsSampleData && shown.isNotEmpty() })
                    state.importInUse?.takeUnless { empty }?.let { ImportDates(it, onOpenConnections) }
                    LoudText(words.headline, MaterialTheme.typography.displaySmall, 38.dp)
                    words.line?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                    if (empty) OpenData(needsImport = !state.whoopSignedIn && !state.whoopSignInAvailable, onOpenConnections)
                }
            }        },
    ) {
        /** Everything below the block keeps inside the page's gutters. */
        fun row(key: String, content: @Composable () -> Unit) = item(key = key) { Box(Modifier.pageGutter()) { content() } }

        if (loading) {
            row("loading") { TabLoadingSkeleton() }
            return@PosterPage
        }
        if (state.syncFailed) row("failed") { SafetyBanner(stringResource(R.string.checkin_sync_failed)) }
        if (shown.isNotEmpty()) {
            row("readings") { Readings(shown, today, changedToday(state, shown, today), onOpenMetric) }
            row("hint") {
                Text(stringResource(R.string.insights_open_hint), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.weekdayEffects.isNotEmpty()) row("patterns") { Patterns(state.weekdayEffects) }
        }
        row("labs") { LabsRow(labs, onOpenLabs) }
        if (shown.isNotEmpty() || labs.isNotEmpty()) row("care") { HealthcareLine() }
        pageEnd()
    }
}

/** The one way on while there is nothing to compare. It is orange only when the person has something to do. */
@Composable
private fun OpenData(needsImport: Boolean, onOpen: () -> Unit) {
    val text = stringResource(R.string.insights_open_data)
    val wide = Modifier.fillMaxWidth().padding(top = Spacing.lg)
    if (needsImport) TodayButton(text, onOpen, wide) else PrimaryButton(text, onOpen, wide)
}

/**
 * What the readings outside the usual put in today's plan, as Today's "Why?" says it. Empty unless the
 * plan was built today from a score, and on a gentle day, when nothing on this page may suggest training.
 */
private fun changedToday(state: MainUiState, shown: List<Signal>, today: LocalDate): Map<Signal, List<String>> {
    if (state.verdict !is MorningVerdict.Ready || !state.isBuiltFor(today) || state.todayActivities.isGentlePlan()) return emptyMap()
    val plan = state.todayActivities.filter { it.status != ActivityStatus.SKIPPED }
    return shown.filter { it.isOutside && it.dates.lastOrNull() == today }
        .associateWith { signal -> plan.answersTo(signal.metric).map { it.title } }
        .filterValues { it.isNotEmpty() }
}

private val Signal.isOutside: Boolean get() = position == SignalPosition.ABOVE || position == SignalPosition.BELOW

/** What is outside the usual, what that put in today's plan, then the readings with nothing to report. */
@Composable
private fun Readings(shown: List<Signal>, today: LocalDate, changed: Map<Signal, List<String>>, onOpenMetric: (MetricType) -> Unit) {
    val resources = LocalContext.current.resources
    val newest = shown.mapNotNull { it.dates.lastOrNull() }.maxOrNull()
    val row: @Composable (Signal) -> Unit = { signal -> ReadingRow(signal, today, newest, resources) { onOpenMetric(signal.metric) } }
    val (learning, compared) = shown.partition { it.position == SignalPosition.LEARNING }
    val (outside, within) = compared.partition { it.isOutside }
    Column {
        outside.forEachIndexed { i, signal ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            row(signal)
        }
        if (changed.isNotEmpty()) {
            SectionHeader(stringResource(R.string.insights_changed))
            RowGroup {
                changed.forEach { (signal, steps) ->
                    val listed = (steps.take(1) + steps.drop(1).map { step -> step.replaceFirstChar { it.lowercase() } }).joinToString(", ")
                    GroupRow(metricName(signal.metric), Modifier.semantics(mergeDescendants = true) {}, stringResource(R.string.usual_in_plan_named, listed))
                }
            }
        }
        if (within.isNotEmpty()) {
            SectionHeader(stringResource(R.string.insights_inside))
            RowGroup { within.forEach { row(it) } }
        }
        if (learning.isNotEmpty()) {
            // With nothing to compare, the headline has already said it.
            if (compared.isNotEmpty()) SectionHeader(stringResource(R.string.signal_learning))
            RowGroup { learning.forEach { row(it) } }
        }
    }
}

private fun metricName(metric: MetricType): String = MetricGlossary.entry(metric)?.name ?: metric.label

/** One reading and its usual, read out in one go. One that is outside is larger, with an arrow for which way. */
@Composable
private fun ReadingRow(signal: Signal, today: LocalDate, newest: LocalDate?, resources: Resources, onOpen: () -> Unit) {
    val name = metricName(signal.metric)
    val value = formatMetricValue(signal.latest, signal.metric)
    val day = signal.dates.lastOrNull()
    val usual = spokenUsual(signal)
    val needed = SignalEngine.MIN_BASELINE_DAYS
    val spoken = listOfNotNull(
        stringResource(R.string.glossary_a11y_value, name, value),
        day?.takeIf { it != today }?.let { stringResource(R.string.insights_from_day, dayName(it, today, resources)) },
        when (signal.position) {
            SignalPosition.ABOVE -> stringResource(R.string.glossary_a11y_above, usual!!)
            SignalPosition.BELOW -> stringResource(R.string.glossary_a11y_below, usual!!)
            SignalPosition.WITHIN -> stringResource(R.string.glossary_a11y_within, usual!!)
            SignalPosition.LEARNING -> pluralStringResource(R.plurals.glossary_a11y_learning, needed, signal.baselineDays, needed)
        },
    ).joinToString(stringResource(R.string.glossary_a11y_separator))
    // The headline has the day all rows share. A row that differs carries its own.
    val title = if (day == null || day == newest) name else stringResource(R.string.insights_row_from, name, dayName(day, today, resources))
    val label = stringResource(R.string.checkin_open_metric, name)
    if (signal.isOutside) {
        val above = signal.position == SignalPosition.ABOVE
        OutsideRow(title, stringResource(if (above) R.string.insights_above else R.string.insights_below, usual!!), value, above, spoken, label, onOpen)
    } else {
        ValueRow(title, listOfNotNull(usual?.let { stringResource(R.string.glossary_usual, it) }), spoken, label, onOpen) {
            Text(value, Modifier.saidAlready(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** The arrow is a direction in the page's own ink. It is never red or green, because neither way is good or bad. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutsideRow(title: String, line: String, value: String, above: Boolean, spoken: String, onClickLabel: String, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = spoken }.heightIn(min = 72.dp).padding(vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(
            if (above) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward, contentDescription = null, tint = MaterialTheme.colorScheme.background,
            modifier = Modifier.size(40.dp).background(colors.onSurface, RoundedCornerShape(12.dp)).padding(Spacing.sm),
        )
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.padding(end = Spacing.md).align(Alignment.CenterVertically)) {
                Text(title, Modifier.saidAlready(), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Text(line, Modifier.saidAlready(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Text(value, Modifier.align(Alignment.CenterVertically).saidAlready(), style = MaterialTheme.typography.headlineMedium, color = colors.onSurface)
        }
    }
}

/** Weekdays whose mornings keep running lower: what was seen, with no reason and no promise. */
@Composable
private fun Patterns(effects: List<WeekdayEffect>) {
    Column {
        SectionHeader(stringResource(R.string.insights_patterns_heading))
        RowGroup {
            effects.forEach { effect ->
                // The engine names the day before the low mornings.
                val morning = effect.stressorDay.plus(1).getDisplayName(TextStyle.FULL, Locale.getDefault())
                GroupRow(
                    stringResource(R.string.insights_pattern_title, morning),
                    Modifier.semantics(mergeDescendants = true) {},
                    stringResource(R.string.insights_pattern_line, abs(effect.recoveryDelta).roundToInt(), effect.sampleWeeks),
                )
            }
        }
    }
}

/** The way to everything that is not from the wearable, with how much is there. */
@Composable
private fun LabsRow(labs: List<LabResult>, onOpenLabs: () -> Unit) {
    val waiting = labs.count { it.latest.value == null }
    val results = labs.size - waiting
    RowGroup(Modifier.padding(top = Spacing.xl)) {
        GroupRow(
            stringResource(R.string.labs_title),
            subtitle = listOfNotNull(
                if (results > 0) pluralStringResource(R.plurals.labs_results, results, results) else null,
                if (waiting > 0) stringResource(R.string.labs_waiting, waiting) else null,
            ).joinToString(", ").ifEmpty { stringResource(R.string.labs_none) },
            onClick = onOpenLabs, onClickLabel = stringResource(R.string.labs_open),
        )
    }
}

/** The two lines at the top of Insights. */
internal data class InsightsWords(val headline: String, val line: String? = null)

/**
 * How much of [shown] sits outside the person's usual, and which way, counted from the same numbers
 * the dots are drawn from. A reading still being learned has no dot and is in no claim. "Today" is
 * said only when every compared reading is today's, and older readings are told in the past.
 */
internal fun insightsWords(shown: List<Signal>, today: LocalDate, resources: Resources): InsightsWords {
    val newest = shown.mapNotNull { it.dates.lastOrNull() }.maxOrNull()
    val past = newest != null && newest != today
    val compared = shown.filter { it.position != SignalPosition.LEARNING }
    val outside = compared.count { it.position != SignalPosition.WITHIN }
    // Beside today's readings the newest whole day of strain is yesterday's, so it is told apart.
    val (yesterdays, rest) = compared.partition {
        !past && it.metric == MetricType.DAY_STRAIN && it.dates.lastOrNull() == today.minusDays(1)
    }
    val allToday = rest.all { it.dates.lastOrNull() == today }
    val lower = rest.filter { it.position == SignalPosition.BELOW }
    val higher = rest.filter { it.position == SignalPosition.ABOVE }

    /** "Recovery, HRV and sleep are lower.", or null when no reading went that way. */
    fun sentence(readings: List<Signal>, words: Int): String? {
        val names = readings.map { sentenceName(it.metric, resources) }
        val list = when (names.size) {
            0 -> return null
            1 -> names.single()
            else -> resources.getString(R.string.insights_and, names.dropLast(1).joinToString(", "), names.last())
        }
        return resources.getQuantityString(words, names.size, list).replaceFirstChar { it.titlecase() }
    }

    val headline = when {
        past -> resources.getString(R.string.insights_headline_from, dayName(newest, today, resources))
        compared.isEmpty() -> resources.getString(R.string.signal_learning)
        outside == 0 -> resources.getString(if (allToday) R.string.insights_headline_usual else R.string.insights_headline_usual_mixed)
        else -> resources.getQuantityString(R.plurals.insights_headline_outside, outside, outside)
    }
    val line = when {
        compared.isEmpty() -> {
            val days = shown.maxOfOrNull { it.baselineDays } ?: 0
            if (days == 0) resources.getString(R.string.insights_days_none, SignalEngine.MIN_BASELINE_DAYS)
            else resources.getString(R.string.insights_days_so_far, SignalEngine.MIN_BASELINE_DAYS, days)
        }
        outside == 0 -> {
            val all = compared.size == shown.size
            resources.getString(
                if (past) { if (all) R.string.insights_was_inside else R.string.insights_was_inside_some }
                else { if (all) R.string.insights_is_inside else R.string.insights_is_inside_some },
            )
        }
        else -> listOfNotNull(
            sentence(lower, if (past) R.plurals.insights_were_lower else R.plurals.insights_are_lower),
            sentence(higher, if (past) R.plurals.insights_were_higher else R.plurals.insights_are_higher),
            when (yesterdays.singleOrNull()?.position) {
                SignalPosition.BELOW -> resources.getString(R.string.insights_strain_was_lower)
                SignalPosition.ABOVE -> resources.getString(R.string.insights_strain_was_higher)
                else -> null
            },
        ).joinToString(" ")
    }
    return InsightsWords(headline, line)
}

/** What a person would call [metric] in a sentence. Its row keeps its own name. */
private fun sentenceName(metric: MetricType, resources: Resources): String = when (metric) {
    MetricType.RECOVERY_SCORE -> resources.getString(R.string.insights_name_recovery)
    MetricType.HRV_RMSSD -> resources.getString(R.string.insights_name_hrv)
    MetricType.RESTING_HEART_RATE -> resources.getString(R.string.insights_name_rhr)
    MetricType.SLEEP_PERFORMANCE -> resources.getString(R.string.insights_name_sleep)
    MetricType.SLEEP_DEBT -> resources.getString(R.string.insights_name_debt)
    MetricType.RESPIRATORY_RATE -> resources.getString(R.string.insights_name_breathing)
    MetricType.DAY_STRAIN -> resources.getString(R.string.insights_name_strain)
    else -> metric.label
}

/** "yesterday", then "Tuesday" while the weekday has not come round again, then "Dec 12". */
private fun dayName(day: LocalDate, today: LocalDate, resources: Resources): String = when {
    day == today.minusDays(1) -> resources.getString(R.string.detail_yesterday)
    day > today.minusDays(7) -> day.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()))
    else -> shortDate(day, today)
}

/** "Dec 12", with the year when it is not this one. */
internal fun shortDate(day: LocalDate, today: LocalDate): String =
    day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "MMM d" else "MMM d, yyyy", Locale.getDefault()))
