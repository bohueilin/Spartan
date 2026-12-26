package com.spartan.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.PendingReason
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.engine.VerdictEngine
import com.spartan.domain.engine.VerdictHeadline
import com.spartan.domain.engine.WhyToday
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.Horizon
import com.spartan.ui.components.SpartanSheet
import com.spartan.ui.components.SampleLabel
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.TodayButton
import com.spartan.ui.components.UsualReading
import com.spartan.ui.components.UsualRows
import com.spartan.ui.components.pageGutter
import com.spartan.ui.components.usualOffset
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Motion
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.dayScene
import com.spartan.ui.theme.rememberReducedMotion
import com.spartan.ui.theme.todayColor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Test hook for "one hero per screen": the day's verdict, or that there is no score. */
internal const val TODAY_HERO_TAG = "today-hero"

/** Rules that answer a reading. Goal cards and daily habits name a metric too, but it did not add them. */
private val READING_RULES = setOf(
    RuleIds.LOW_RECOVERY, RuleIds.GOOD_RECOVERY_GREENLIGHT, RuleIds.POOR_SLEEP, RuleIds.LOW_HRV_TREND, RuleIds.ELEVATED_RHR_TREND,
)

/** On the sky: the date, which opens recovery history once there is any, and whose readings these are. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DayHeader(
    today: LocalDate,
    state: MainUiState,
    recovery: Signal?,
    onManageConnections: () -> Unit,
    onOpenRecoveryExplainer: () -> Unit,
) {
    val history = remember(recovery, today) {
        recovery?.dates.orEmpty().zip(recovery?.history.orEmpty())
            .filter { (date, value) -> date < today && value in 0.0..100.0 }
            .toMap()
    }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    val historyTitle = stringResource(R.string.daybreak_today_history)
    FlowRow(Modifier.statusBarsPadding().pageGutter().fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val open = if (history.isEmpty()) Modifier else {
            Modifier.clickable(role = Role.Button, onClickLabel = historyTitle) { showHistory = true }
        }
        Row(Modifier.padding(end = Spacing.md).then(open).heightIn(min = MinTouchTarget), verticalAlignment = Alignment.CenterVertically) {
            Text(
                today.format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault())),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
            )
            if (history.isNotEmpty()) {
                Icon(Icons.Outlined.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            }
        }
        if (state.showsSampleData) SampleLabel(onManageConnections)
        else state.importInUse?.let { ImportLabel(it, today, onManageConnections) }
    }
    if (showHistory && history.isNotEmpty()) {
        HistorySheet(today, state, recovery, history, onDismiss = { showHistory = false }) {
            showHistory = false
            onOpenRecoveryExplainer()
        }
    }
}

/** The last seven days on one scale: a dot a day over the band that is the person's own usual. */
@Composable
private fun HistorySheet(
    today: LocalDate,
    state: MainUiState,
    recovery: Signal?,
    history: Map<LocalDate, Double>,
    onDismiss: () -> Unit,
    onOpenRecoveryExplainer: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val latest = history.keys.max()
    val end = if (latest < today.minusDays(6)) latest else today
    val stacked = LocalDensity.current.fontScale > 1.3f
    // The day, the scale and the score, side by side; large text puts the scale on a line of its own.
    val words = if (stacked) 0f else 0.29f
    val track = if (stacked) 1f else 0.38f
    val low = recovery?.normalLow?.toFloat()
    val high = recovery?.normalHigh?.toFloat()
    SpartanSheet(stringResource(R.string.daybreak_today_history), onDismiss) {
        val usual = recovery?.let { spokenUsual(it) }?.let { stringResource(R.string.glossary_usual, it) }
        val sample = if (state.showsSampleData) stringResource(R.string.checkin_sample_data) else null
        listOfNotNull(usual, sample).forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        Column(
            Modifier.padding(top = Spacing.md).drawBehind {
                if (low == null || high == null) return@drawBehind
                val left = size.width * (words + track * low / 100f)
                val width = maxOf(size.width * track * (high - low) / 100f, 3.dp.toPx())
                drawRoundRect(colors.primaryContainer, Offset(left, 0f), Size(width, size.height), CornerRadius(minOf(width / 2, 12.dp.toPx())))
            },
        ) {
            repeat(7) { offset ->
                val day = end.minusDays(offset.toLong())
                val score = if (day == today) (state.verdict as? MorningVerdict.Ready)?.recoveryScore else history[day]?.toInt()
                HistoryRow(day, day == today, score, stacked, words, track)
            }
        }
        TextButton(onClick = onOpenRecoveryExplainer, contentPadding = NoPadding, modifier = Modifier.padding(top = Spacing.sm).heightIn(min = MinTouchTarget)) {
            Text(stringResource(R.string.today_recovery_details), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun HistoryRow(day: LocalDate, isToday: Boolean, score: Int?, stacked: Boolean, words: Float, track: Float) {
    val colors = MaterialTheme.colorScheme
    val dot = if (isToday) todayColor() else colors.onSurfaceVariant
    val value = if (score == null) stringResource(R.string.daybreak_today_no_reading)
        else stringResource(R.string.today_join_dot, RecoveryZone.of(score).label, stringResource(R.string.today_ring_value, score))
    val scale: @Composable (Modifier) -> Unit = { modifier ->
        Canvas(modifier.height(28.dp)) {
            drawLine(colors.outlineVariant, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
            if (score != null) drawCircle(dot, 6.dp.toPx(), Offset(size.width * score / 100f, center.y))
        }
    }
    val dayText: @Composable (Modifier) -> Unit = {
        Text(shortDayLabel(day.toEpochDay()), it, style = if (isToday) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
    }
    val valueText: @Composable (Modifier) -> Unit = {
        Text(
            value, it, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End,
            color = if (score == null) colors.onSurfaceVariant else colors.onSurface,
        )
    }
    val row = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = MinTouchTarget)
    if (stacked) {
        Column(row.padding(vertical = Spacing.sm)) {
            dayText(Modifier)
            valueText(Modifier)
            scale(Modifier.fillMaxWidth())
        }
    } else {
        Row(row, verticalAlignment = Alignment.CenterVertically) {
            dayText(Modifier.weight(words))
            scale(Modifier.weight(track))
            valueText(Modifier.weight(1f - words - track).padding(start = Spacing.sm))
        }
    }
}

/** What the picture, its spoken form and "Why?" all say about today's score, worked out once. */
internal class RecoveryFacts(
    /** "Yellow recovery, below your usual." */
    val line: String,
    /** The plan was held back for pain or a reading, so the score alone does not explain the day. */
    val adjusted: Boolean,
    val spoken: String,
    val usual: ClosedFloatingPointRange<Float>?,
    val usualLabel: String,
    val details: List<String>,
)

@Composable
internal fun recoveryFacts(verdict: MorningVerdict.Ready, state: MainUiState, recovery: Signal?, today: LocalDate): RecoveryFacts {
    val zone = verdict.zone.label
    val before = verdict.previousRecoveryScore
    val previous = before?.let {
        when {
            verdict.recoveryScore > it -> stringResource(R.string.today_vs_up, it)
            verdict.recoveryScore < it -> stringResource(R.string.today_vs_down, it)
            else -> stringResource(R.string.today_vs_same)
        }
    }
    // A usual is only this score's when the reading is the same score from the same day.
    val signal = recovery?.takeIf {
        it.latest.toInt() == verdict.recoveryScore &&
            (it.dates.isEmpty() || it.dates.last().toEpochDay() == verdict.cycleEpochDay)
    }
    val low = signal?.normalLow
    val high = signal?.normalHigh
    val line = when {
        signal != null -> stringResource(
            when (signal.position) {
                SignalPosition.ABOVE -> R.string.today_line_above
                SignalPosition.BELOW -> R.string.today_line_below
                SignalPosition.WITHIN -> R.string.today_line_within
                SignalPosition.LEARNING -> R.string.today_line_learning
            },
            zone,
        )
        before == null -> stringResource(R.string.today_line, zone)
        verdict.recoveryScore == before -> stringResource(R.string.today_line_same, zone)
        else -> stringResource(if (verdict.recoveryScore > before) R.string.today_line_up else R.string.today_line_down, zone, before)
    }
    val strain = verdict.strainTarget ?: state.strainTarget
    val source = freshnessSource(state)
    val reach = freshnessReach(state)
    val spoken = listOfNotNull(
        stringResource(R.string.today_zone_a11y, zone, verdict.recoveryScore),
        previous,
        signal?.let { stringResource(signalStatusRes(it)) },
        signal?.let { usualLine(it) },
        strain?.let { strainTargetLabel(it) },
        source, reach,
    )
    return RecoveryFacts(
        line = line,
        adjusted = state.todayActivities.isGentlePlan(),
        spoken = joinParts(spoken, stringResource(R.string.today_join_sentence)),
        usual = if (low != null && high != null) low.toFloat()..high.toFloat() else null,
        usualLabel = signal?.let { spokenUsual(it) }?.let { stringResource(R.string.glossary_usual, it) }.orEmpty(),
        details = listOfNotNull(
            previous.takeIf { signal != null },
            strain?.let { strainTargetLabel(it) },
            // The sample label and the last import are already on screen by the date.
            source?.takeUnless { state.whoopIsMock || state.importInUse != null }, reach,
            state.activeGoal?.let { stringResource(R.string.daybreak_today_goal, goalTitle(it)) },
        ),
    )
}

/** The verdict in a few words under the picture. The whole of it is one button that opens Recovery. */
@Composable
internal fun ReadyHero(
    verdict: MorningVerdict.Ready,
    state: MainUiState,
    facts: RecoveryFacts,
    finished: Boolean,
    onOpenRecoveryExplainer: () -> Unit,
    onMorningRevealPlayed: (Long) -> Unit,
    header: @Composable () -> Unit,
) {
    // A pain or check-in adjustment takes precedence over the score.
    val plan = VerdictEngine.headline(verdict, state.todayActivities)
    val headline = stringResource(
        when {
            finished -> R.string.today_plan_complete
            plan == VerdictHeadline.GENTLE || plan == VerdictHeadline.RECOVERY -> R.string.daybreak_today_rest
            plan == VerdictHeadline.BIG_DAY -> {
                val strength = state.todayActivities.any { it.category == ActivityCategory.STRENGTH && it.status == ActivityStatus.PLANNED }
                if (strength) R.string.daybreak_today_strength else R.string.daybreak_today_move
            }
            plan == VerdictHeadline.STEADY -> R.string.today_verdict_balanced
            else -> R.string.today_verdict_easy
        },
    )
    val description = stringResource(R.string.today_join_sentence, headline, facts.spoken)
    Horizon(
        scene = dayScene(verdict.zone),
        score = verdict.recoveryScore,
        usual = facts.usual,
        modifier = Modifier.testTag(TODAY_HERO_TAG)
            .clickable(
                role = Role.Button,
                onClick = onOpenRecoveryExplainer,
                onClickLabel = stringResource(R.string.checkin_open_metric, MetricType.RECOVERY_SCORE.label),
            ).semantics { contentDescription = description; heading() },
        number = stringResource(R.string.today_ring_value, verdict.recoveryScore),
        caption = MetricType.RECOVERY_SCORE.label,
        usualLabel = facts.usualLabel,
        playOnce = verdict.cycleEpochDay != state.morningRevealPlayedForDay,
        onPlayed = { onMorningRevealPlayed(verdict.cycleEpochDay) },
        header = header,
    ) {
        Text(
            headline, Modifier.pageGutter().fillMaxWidth(),
            style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** A saved plan is still usable without a recovery reading: the same hills, no sun, no number, no zone. */
@Composable
internal fun PendingHero(state: MainUiState, finished: Boolean, onManageConnections: () -> Unit, header: @Composable () -> Unit) {
    val why = state.whyToday
    val reason = (state.verdict as? MorningVerdict.Pending)?.reason
    val saved = state.todayActivities.isNotEmpty()
    val colors = MaterialTheme.colorScheme
    Horizon(
        scene = dayScene(null), score = null, usual = null, header = header,
        modifier = Modifier.testTag(TODAY_HERO_TAG).semantics(mergeDescendants = true) {},
    ) {
        Column(Modifier.pageGutter().fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(
                stringResource(if (finished) R.string.today_plan_complete else R.string.daybreak_today_no_score),
                style = MaterialTheme.typography.displaySmall, color = colors.onSurface, modifier = Modifier.semantics { heading() },
            )
            Text(holdingPlanNote(state), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
            if (!finished && why != null) {
                val more = if (reason == PendingReason.NO_DATA) why.reasons else emptyList()
                val closing = why.conclusion.takeIf { reason == PendingReason.SYNC_FAILED || (saved && reason == PendingReason.NO_DATA) }
                (more + listOfNotNull(closing)).forEach {
                    Text(it, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                }
            }
        }
    }
    val holding = reason == PendingReason.STALE || reason == PendingReason.NO_COMPLETED_CYCLE
    if (saved && !finished && why != null && holding) {
        WhyRow(stringResource(R.string.daybreak_today_holding)) {
            Text(why.conclusion, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            (why.reasons + listOfNotNull(freshnessSource(state)?.takeUnless { state.whoopIsMock || state.importInUse != null })).forEach {
                Text(it, Modifier.padding(top = Spacing.md), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
    // Files never update themselves, so a day without a score always has this one way on.
    if (holding && state.whoopSource == WhoopSource.IMPORT) {
        TodayButton(
            stringResource(R.string.whoop_import_newer), onManageConnections,
            Modifier.pageGutter().fillMaxWidth().padding(vertical = Spacing.md),
        )
    }
}

/**
 * The one line under the verdict. With [details] it is a button that opens them right below, in place;
 * without (a wide window keeps the explanation open beside the day) it is only the line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WhyRow(line: String, adjusted: Boolean = false, details: @Composable (() -> Unit)? = null) {
    var open by rememberSaveable { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()
    val shown = stringResource(if (open) R.string.today_why_expanded else R.string.today_why_collapsed)
    val toggle = if (details == null) Modifier else {
        Modifier.clickable(
            onClickLabel = stringResource(if (open) R.string.today_why_collapse else R.string.today_why_expand),
            role = Role.Button,
        ) { open = !open }.semantics { stateDescription = shown }
    }
    Column(
        toggle.fillMaxWidth().heightIn(min = MinTouchTarget).pageGutter().fillMaxWidth().padding(top = Spacing.xs, bottom = Spacing.md),
        verticalArrangement = Arrangement.Center,
    ) {
        if (adjusted) {
            Text(stringResource(R.string.daybreak_today_adjusted), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (details != null) {
                Text(
                    stringResource(if (open) R.string.today_why_hide else R.string.daybreak_today_why),
                    Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
    if (details != null) {
        AnimatedVisibility(
            visible = open,
            enter = if (reducedMotion) EnterTransition.None else expandVertically(Motion.settle()) + fadeIn(Motion.settle()),
            exit = if (reducedMotion) ExitTransition.None else shrinkVertically(Motion.settle()) + fadeOut(Motion.settle()),
        ) {
            SpartanCard(Modifier.pageGutter().padding(bottom = Spacing.md)) { details() }
        }
    }
}

/** The explanation kept open beside the day on a wide window, as a panel from top to bottom. */
@Composable
internal fun WhyPane(modifier: Modifier, details: @Composable () -> Unit) {
    Column(
        modifier.background(MaterialTheme.colorScheme.surfaceContainer).verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = Spacing.section, vertical = Spacing.md),
    ) {
        Text(
            stringResource(R.string.today_why_title), style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.semantics { heading() }.padding(bottom = Spacing.lg),
        )
        details()
    }
}

/**
 * Why today looks like this: the conclusion, then each reading against the person's usual with what
 * it put in the plan, then the few facts that have no usual. [plan] is what the day still asks for,
 * so a session set aside is never given as a reading's answer.
 */
@Composable
internal fun WhyDetails(
    why: WhyToday,
    facts: RecoveryFacts,
    signals: List<Signal>,
    plan: List<DailyActivity>,
    onOpenMetric: (MetricType) -> Unit,
) {
    Text(why.conclusion, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
    val readings = signals.map { signal ->
        val name = when (signal.metric) {
            MetricType.HRV_RMSSD -> stringResource(R.string.driver_hrv)
            MetricType.RESTING_HEART_RATE -> stringResource(R.string.driver_rhr)
            MetricType.SLEEP_PERFORMANCE -> stringResource(R.string.driver_sleep)
            else -> signal.metric.label
        }
        val value = formatMetricValue(signal.latest, signal.metric)
        val spoken = stringResource(R.string.checkin_driver_a11y, name, value, stringResource(signalStatusRes(signal)))
        val answer = plan.firstOrNull { it.ruleId in READING_RULES && it.relatedMetric == signal.metric }?.title
        UsualReading(
            name = name, value = value, offset = usualOffset(signal),
            spoken = answer?.let { stringResource(R.string.today_join_sentence, spoken, stringResource(R.string.usual_in_plan_named, it)) } ?: spoken,
            onClickLabel = stringResource(R.string.checkin_open_metric, signal.metric.label),
            onClick = { onOpenMetric(signal.metric) },
            note = answer,
        )
    }
    if (readings.isEmpty()) {
        why.reasons.forEach {
            Text(it, Modifier.padding(top = Spacing.md), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    } else {
        UsualRows(readings, Modifier.padding(top = Spacing.lg))
    }
    Column(Modifier.padding(top = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        // Strain has no usual, so beside the readings it is the one reason still in words.
        val strain = why.strain?.takeIf { readings.isNotEmpty() }?.trimEnd('.')
        (listOfNotNull(strain) + facts.details).forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A missing score never becomes zero. A stale import names the newest cycle only when known. */
@Composable
private fun holdingPlanNote(state: MainUiState): String {
    val verdict = state.verdict as? MorningVerdict.Pending
    val newestDay = verdict?.lastCycleEpochDay ?: state.dataThroughEpochDay
    return when (verdict?.reason) {
        PendingReason.NO_COMPLETED_CYCLE -> stringResource(R.string.today_holding_note_cycle)
        PendingReason.STALE -> when (newestDay) {
            null -> stringResource(R.string.today_holding_note_stale)
            LocalDate.now().toEpochDay() - 1 -> stringResource(R.string.today_holding_note_stale_yesterday)
            else -> stringResource(R.string.today_holding_note_stale_date, shortDayLabel(newestDay))
        }
        PendingReason.NO_DATA -> stringResource(R.string.today_holding_note_no_data)
        // No verdict at all here means the first sync failed with nothing cached.
        PendingReason.SYNC_FAILED, null -> stringResource(R.string.today_holding_note_sync_failed)
    }
}

/** "Strain target 14 to 17, High". Light reads "Strain target under 10, Light". */
@Composable
private fun strainTargetLabel(zone: StrainZone): String = when (zone) {
    StrainZone.LIGHT -> stringResource(R.string.today_strain_under, StrainZone.MODERATE.low, zone.label)
    else -> stringResource(R.string.today_strain_range, zone.low, zone.high, zone.label)
}

/**
 * Where today's numbers come from: "Sample data" or "Imported 6:42 AM" (only a WHOOP CSV import
 * stamps a time; none is shown without one). Null when neither is known.
 */
@Composable
private fun freshnessSource(state: MainUiState): String? {
    if (state.whoopIsMock) return stringResource(R.string.today_fresh_sample)
    val clock = clockFormatter()
    return state.lastSyncedAtMillis?.let { millis ->
        val imported = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val at = if (imported.toLocalDate() == LocalDate.now()) {
            imported.toLocalTime().format(clock)
        } else {
            imported.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
        }
        stringResource(if (state.whoopSource == WhoopSource.LIVE) R.string.today_fresh_synced else R.string.today_fresh_imported, at)
    }
}

/**
 * How far the data reaches, read against the verdict so the two never contradict each other. A stale
 * cycle is never called today's, so it names its day even if the dates disagree. Null when unknown.
 */
@Composable
private fun freshnessReach(state: MainUiState): String? {
    val day = state.dataThroughEpochDay ?: return null
    val age = LocalDate.now().toEpochDay() - day
    return when {
        age <= 0L -> stringResource(R.string.today_fresh_through_today)
        age == 1L -> stringResource(R.string.today_fresh_through_yesterday)
        else -> stringResource(R.string.today_fresh_through_date, shortDayLabel(day))
    }
}

/** An epoch day as "Sat, Oct 22" in the device's locale. */
private fun shortDayLabel(day: Long): String =
    LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))

/** [parts] folded through a two-argument [format] ("%1$s. %2$s"), so separators stay in resources. */
private fun joinParts(parts: List<String>, format: String): String =
    if (parts.isEmpty()) "" else parts.reduce { joined, part -> String.format(format, joined, part) }
