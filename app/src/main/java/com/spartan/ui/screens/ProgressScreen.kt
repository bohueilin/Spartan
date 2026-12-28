@file:OptIn(ExperimentalLayoutApi::class)

package com.spartan.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.spartan.R
import com.spartan.domain.engine.Goal
import com.spartan.domain.engine.GoalPlanning
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.GoalProgress
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.ReviewEngine
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.WeeklyDecision
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.WeeklyReviewSummary
import com.spartan.ui.components.GroupRow
import com.spartan.ui.components.MeasureRing
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SecondaryButton
import com.spartan.ui.components.SectionHeader
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.WeekPicture
import com.spartan.ui.components.pageGutter
import com.spartan.ui.theme.LocalCalmMode
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.weekBlockColors
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * What the person did on the last seven days: how many held a completed action, and which. Below it
 * the weekly check-in when one is due, the goal, the weekly review once there is one, and the way
 * into the weekly plan. How the body is doing lives on Insights. A day without an action is only a
 * gap: nothing here counts runs, resets, or shows a zero.
 */
@Composable
fun ProgressScreen(
    state: MainUiState,
    onSaveGoal: (GoalType, Double, Int) -> Unit,
    onAbandonGoal: (String) -> Unit,
    onDismissGoalNotice: () -> Unit,
    onOpenTrainingWeek: () -> Unit,
    onStartGoalPlan: (GoalPreset, Double, Int, PlanConstraints) -> Unit = { _, _, _, _ -> },
    onWeeklyDecision: (WeeklyDecision) -> Unit = {},
    onResumeGoal: (String) -> Unit = {},
    onOpenToday: () -> Unit = {},
    onOpenConnections: () -> Unit = {},
) {
    var showGoalSheet by rememberSaveable { mutableStateOf(false) }
    var showWizard by rememberSaveable { mutableStateOf(false) }
    var wizardPreset by rememberSaveable { mutableStateOf<GoalPreset?>(null) }
    fun openWizard(preset: GoalPreset?) {
        wizardPreset = preset
        showWizard = true
    }
    val today = rememberCurrentDay()
    val loading = state.profile == null && !state.syncFailed
    // The goal is the only thing here that can carry a reading, so the sample label and the failed
    // sync are only worth a word when it does.
    val goalShowsAReading = !loading && state.goalProgress?.let {
        it.contextNote != null || (state.activeGoal?.type == GoalType.SLEEP_RECOVERY && it.onTrack != null)
    } == true

    val block = weekBlockColors(isSystemInDarkTheme(), LocalCalmMode.current)
    val listState = rememberLazyListState()
    PosterPage(
        block, listState, spacing = Arrangement.spacedBy(Spacing.md),
        poster = {
            CompositionLocalProvider(LocalContentColor provides block.ink) {
                Column(Modifier.padding(bottom = Spacing.sm).fillMaxWidth().background(block.fill).statusBarsPadding().padding(top = Spacing.xs).pageGutter().padding(bottom = Spacing.xl)) {
                    PosterTop(stringResource(R.string.progress_title), onOpenConnections.takeIf { state.whoopIsMock && goalShowsAReading })
                    WeekAnswer(if (loading) null else state.consistencyDays7)
                    if (!loading) WeekPicture(state.consistencyFlags, today, block)
                }
            }        },
    ) {
        if (loading) {
            gutterItem("loading") { TabLoadingSkeleton() }
            return@PosterPage
        }
        if (state.consistencyDays7 == 0) {
            gutterItem("today") { PrimaryButton(stringResource(R.string.progress_open_today), onOpenToday, Modifier.fillMaxWidth()) }
        }
        val dueGoal = state.activeGoal?.takeIf { state.weeklyReviewDue }
        if (dueGoal != null) {
            gutterItem("check-in") {
                WeeklyCheckIn(dueGoal) { decision ->
                    // "Change it" only opens the wizard: the check-in counts once a new goal starts, so
                    // backing out of the sheet keeps this card for when the person is ready.
                    if (decision == WeeklyDecision.CHANGE) openWizard(GoalPreset.forGoalType(dueGoal.type)) else onWeeklyDecision(decision)
                }
            }
        }
        if (state.syncFailed && goalShowsAReading) gutterItem("failed") { SafetyBanner(stringResource(R.string.checkin_sync_failed)) }
        gutterItem("goal") { GoalCard(state, today, ::openWizard, onAbandonGoal, onResumeGoal) }
        state.goalNotice?.let { notice -> gutterItem("goal-notice") { GoalNotice(notice, onDismissGoalNotice) } }
        state.review?.let { review -> gutterItem("review") { WeeklyReview(review) } }
        // Set apart from the review's rows above, which it does not belong to.
        gutterItem("weekly-plan") { WeeklyPlanRow(state, today, onOpenTrainingWeek, Modifier.padding(top = if (state.review != null) Spacing.xl else 0.dp)) }
        pageEnd()
    }

    if (showWizard) {
        GoalWizardSheet(
            state = state,
            initialPreset = wizardPreset,
            onStart = { preset, target, weeks, constraints ->
                onStartGoalPlan(preset, target, weeks, constraints)
                showWizard = false
            },
            onCustomGoal = {
                showWizard = false
                showGoalSheet = true
            },
            onDismiss = { showWizard = false },
        )
    }
    if (showGoalSheet) {
        GoalSetupSheet(
            onSave = { type, target, weeks ->
                onSaveGoal(type, target, weeks)
                showGoalSheet = false
            },
            onDismiss = { showGoalSheet = false },
        )
    }
}

/** An item in the page's own column; the block at the top is the one that runs to both screen edges. */
private fun LazyListScope.gutterItem(key: String, content: @Composable () -> Unit) =
    item(key) { Box(Modifier.pageGutter()) { content() } }

/**
 * How many of the last seven days held a completed action, as one large number: a count of what was done,
 * never a grade. [activeDays] is null while the page is still loading.
 */
@Composable
private fun WeekAnswer(activeDays: Int?) {
    if (activeDays == null || activeDays == 0) {
        LoudText(stringResource(if (activeDays == null) R.string.progress_week_loading else R.string.progress_week_none), MaterialTheme.typography.displaySmall, 38.dp)
    } else {
        val spoken = if (activeDays == 7) stringResource(R.string.progress_week_all) else stringResource(R.string.progress_week_some, activeDays)
        val number = with(LocalDensity.current) { 88.dp.toSp() }
        FlowRow(
            Modifier.padding(bottom = Spacing.sm).clearAndSetSemantics { contentDescription = spoken; heading() },
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text("$activeDays", style = MaterialTheme.typography.displayLarge.copy(fontSize = number, lineHeight = 1.1.em))
            Text(
                stringResource(R.string.progress_week_days), Modifier.align(Alignment.CenterVertically).widthIn(max = 260.dp),
                style = MaterialTheme.typography.headlineMedium,
            )
        }
    }
    val line = when (activeDays) {
        null -> return
        0 -> R.string.progress_week_none_line
        7 -> R.string.progress_week_all_line
        else -> R.string.progress_week_some_line
    }
    Text(stringResource(line), Modifier.padding(bottom = Spacing.lg), style = MaterialTheme.typography.bodyLarge)
}

/**
 * Today's date, re-read each minute ([DAY_CHECK_MILLIS]) while a screen stays open, so whatever is
 * keyed to it follows the clock across midnight instead of keeping the day the screen opened on.
 * [now] is the clock (a test seam).
 */
@Composable
internal fun rememberCurrentDay(now: () -> LocalDate = LocalDate::now): LocalDate {
    val clock by rememberUpdatedState(now)
    val day by produceState(initialValue = clock()) {
        while (true) {
            delay(DAY_CHECK_MILLIS)
            value = clock()
        }
    }
    return day
}

/** How often an open screen re-reads the date: a new day shows within a minute of midnight. */
internal const val DAY_CHECK_MILLIS = 60_000L

/**
 * The weekly check-in: keep the goal, change it, or pause it. No score and no reset, because a quiet
 * week is about how the goal was set, never about the person.
 */
@Composable
private fun WeeklyCheckIn(goal: Goal, onDecision: (WeeklyDecision) -> Unit) {
    ButtonCard {
        CardTitle(stringResource(R.string.progress_checkin_title))
        CardLine(stringResource(R.string.progress_checkin_body, goalName(goal.type).lowercase()))
        CardButtons {
            SecondaryButton(stringResource(R.string.wizard_checkin_keep), { onDecision(WeeklyDecision.KEEP) }, PillInCard)
            QuietButton(stringResource(R.string.wizard_checkin_change), Modifier.align(Alignment.CenterVertically)) { onDecision(WeeklyDecision.CHANGE) }
            QuietButton(stringResource(R.string.wizard_checkin_pause), Modifier.align(Alignment.CenterVertically)) { onDecision(WeeklyDecision.PAUSE) }
        }
    }
}

/** Why a goal was set, made safer or refused. It appears when the wizard closes, so it is announced. */
@Composable
private fun GoalNotice(notice: String, onDismiss: () -> Unit) {
    ButtonCard {
        Text(
            notice, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        CardButtons { QuietButton(stringResource(R.string.progress_notice_dismiss), onClick = onDismiss) }
    }
}

/** The week in the review engine's words, one row each, leaving out what has nothing to say. */
@Composable
private fun WeeklyReview(review: WeeklyReviewSummary) {
    val rows = listOf(
        R.string.progress_review_next to listOf(review.nextWeekFocus),
        R.string.review_what_improved to review.improved,
        R.string.progress_review_look to review.needsAttention - ReviewEngine.NOTHING_NEEDS_ATTENTION,
        R.string.review_reflections_title to review.fromReflections,
    ).filter { (_, lines) -> lines.isNotEmpty() }
    val oneStop = Modifier.semantics(mergeDescendants = true) {}
    Column {
        SectionHeader(stringResource(R.string.progress_review_header))
        RowGroup {
            rows.forEach { (title, lines) -> GroupRow(stringResource(title), oneStop, subtitle = lines.joinToString("\n")) }
            if (review.strengthSessions > 0) {
                GroupRow(stringResource(R.string.review_strength), oneStop) {
                    Text("${review.strengthSessions}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

/** The way into the weekly plan: what today's own plan holds, then the next two days of the usual week. */
@Composable
private fun WeeklyPlanRow(state: MainUiState, today: LocalDate, onOpen: () -> Unit, modifier: Modifier) {
    RowGroup(modifier) {
        GroupRow(stringResource(R.string.plan_title), subtitle = weeklyPlanLine(state, today), onClick = onOpen)
        // The two days after it, unless today stays gentle: then nothing here looks ahead to training.
        val ahead = state.weeklyPlan?.workouts.orEmpty().takeUnless { state.todayActivities.isEmpty() || state.todayActivities.isGentlePlan() }
        if (ahead != null) (1L..2L).map { today.plusDays(it).dayOfWeek }.forEach { day ->
            val sessions = ahead.filter { it.dayOfWeek == day }
            if (sessions.isNotEmpty()) GroupRow(day.inFull(), subtitle = sessionsInWords(sessions).replaceFirstChar { it.uppercase() }, onClick = onOpen)
        }
    }
}

// --- The goal ---

/**
 * The goal and where it stands: its name, what it asks for, one line on how it is going, and the
 * ring. A paused goal can be picked up again, and with no goal the card offers to choose one.
 */
@Composable
internal fun GoalCard(
    state: MainUiState,
    today: LocalDate,
    onOpenWizard: (GoalPreset?) -> Unit,
    onAbandon: (String) -> Unit,
    onResume: (String) -> Unit,
) {
    val goal = state.activeGoal
    val paused = state.pausedGoal
    var retiring by rememberSaveable { mutableStateOf<String?>(null) }
    ButtonCard(outlined = true) {
        when {
            goal != null -> {
                GoalStanding(goal, state, today)
                CardButtons {
                    QuietButton(stringResource(R.string.wizard_goal_change)) { onOpenWizard(GoalPreset.forGoalType(goal.type)) }
                    QuietButton(stringResource(R.string.coach_goal_abandon)) { retiring = goal.id }
                }
            }
            paused != null -> {
                CardTitle(goalName(paused.type))
                CardLine(stringResource(R.string.progress_goal_paused, goalTargetSentence(paused)))
                CardButtons {
                    SecondaryButton(stringResource(R.string.wizard_goal_resume), { onResume(paused.id) }, PillInCard)
                    QuietButton(stringResource(R.string.wizard_goal_new), Modifier.align(Alignment.CenterVertically)) { onOpenWizard(null) }
                }
            }
            else -> {
                CardTitle(stringResource(R.string.progress_goal_none))
                CardLine(stringResource(R.string.progress_goal_none_line))
                CardButtons { SecondaryButton(stringResource(R.string.progress_goal_choose), { onOpenWizard(null) }, PillInCard) }
            }
        }
    }
    retiring?.let { id ->
        AlertDialog(
            onDismissRequest = { retiring = null },
            title = { Text(stringResource(R.string.progress_retire_title)) },
            text = { Text(stringResource(R.string.progress_retire_body), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { QuietButton(stringResource(R.string.coach_goal_abandon)) { retiring = null; onAbandon(id) } },
            dismissButton = { QuietButton(stringResource(R.string.wizard_checkin_keep)) { retiring = null } },
        )
    }
}

/** The goal's words with its ring beside them, or below them where large text leaves no room. */
@Composable
private fun GoalStanding(goal: Goal, state: MainUiState, today: LocalDate) {
    val progress = state.goalProgress
    val gentle = state.todayActivities.isGentlePlan()
    val face = progress?.takeIf { it.onTrack != null }?.let { goalRingFace(goal, it) }
        .takeUnless { gentle && it is GoalRingFace.ToGo }
    val words = @Composable { modifier: Modifier ->
        Column(modifier) {
            CardTitle(goalName(goal.type))
            CardLine(goalTargetSentence(goal))
            val standing = listOfNotNull(goalStatus(progress, gentle), goalNote(goal, state, today)).joinToString(". ")
            if (standing.isNotEmpty()) {
                Text(
                    standing, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = Spacing.xs),
                )
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        when {
            progress == null || face == null -> words(Modifier)
            goalRingBeside(maxWidth, LocalDensity.current.fontScale) -> Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.CenterVertically,
            ) {
                words(Modifier.weight(1f))
                GoalRing(face, goalRingFraction(progress))
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                words(Modifier)
                GoalRing(face, goalRingFraction(progress))
            }
        }
    }
}

/** On track or not, in words. Before the first session there is no pace to judge, and a gentle day never urges. */
@Composable
private fun goalStatus(progress: GoalProgress?, gentle: Boolean): String? = when {
    progress?.onTrack == null || progress.sessionsThisWeek == 0 -> null
    progress.onTrack -> stringResource(R.string.coach_goal_on_track)
    gentle -> null
    else -> stringResource(R.string.coach_goal_behind)
}

/**
 * One line on how the goal is going. A sleep goal gives the average of the nights recorded this week;
 * a goal still waiting for its first or its next reading says where that one comes from.
 */
@Composable
private fun goalNote(goal: Goal, state: MainUiState, today: LocalDate): String? {
    val progress = state.goalProgress ?: return null
    val sleep = weekMean(state.signals.firstOrNull { it.metric == MetricType.SLEEP_PERFORMANCE }, today)
        ?.takeIf { goal.type == GoalType.SLEEP_RECOVERY && progress.onTrack != null }
    return when {
        sleep != null -> pluralStringResource(R.plurals.progress_goal_sleep_average, sleep.days, sleep.value, sleep.days)
        progress.onTrack != null -> goalHeroNote(progress)
        goal.type == GoalType.SLEEP_RECOVERY ->
            stringResource(if (goal.baselineValue != null) R.string.progress_goal_sleep_next else R.string.progress_goal_sleep_reading)
        goal.type == GoalType.WEIGHT_LOSS ->
            stringResource(if (goal.baselineValue != null) R.string.progress_goal_weight_next else R.string.progress_goal_weight_reading)
        else -> goalHeroNote(progress)
    }
}

/**
 * The goal's ring, filled to the engine's real share: teal is what is done, never a zone. Its number
 * and words are one stop for TalkBack ("2 of 3 in the last 7 days"); the arc itself is silent.
 */
@Composable
private fun GoalRing(face: GoalRingFace, fraction: Float) {
    val (numeral, caption, spoken) = when (face) {
        is GoalRingFace.Count -> Triple(
            "${face.done}", stringResource(R.string.progress_goal_ring_of, face.target),
            stringResource(R.string.progress_goal_ring_count_a11y, face.done, face.target),
        )
        is GoalRingFace.ToGo -> Triple(
            "${face.target}", stringResource(R.string.progress_goal_ring_to_go),
            stringResource(R.string.progress_goal_ring_none_a11y, face.target),
        )
        is GoalRingFace.Percent -> Triple(
            stringResource(R.string.progress_goal_ring_percent, face.percent), stringResource(R.string.progress_goal_ring_there),
            stringResource(R.string.progress_goal_ring_percent_a11y, face.percent),
        )
    }
    val colors = MaterialTheme.colorScheme
    MeasureRing(
        fraction, arcColor = colors.primary, trackColor = colors.outlineVariant,
        modifier = Modifier.size(goalRingSize(LocalDensity.current.fontScale)).clearAndSetSemantics { contentDescription = spoken },
        strokeWidth = GOAL_RING_STROKE,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(numeral, style = MaterialTheme.typography.headlineSmall, color = colors.onSurface)
            Text(caption, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

// --- This page's cards ---

/** A card that ends in buttons. They bring their own space, so it keeps less under them. Only the goal is [outlined]. */
@Composable
private fun ButtonCard(outlined: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val padding = PaddingValues(start = Spacing.xl, top = Spacing.lg, end = Spacing.xl, bottom = Spacing.xs)
    if (!outlined) return SpartanCard(contentPadding = padding, content = content)
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth(), RoundedCornerShape(22.dp), colors.surface,
        border = BorderStroke(2.dp, if (isSystemInDarkTheme()) colors.outline else colors.onSurface),
    ) { Column(Modifier.padding(padding), content = content) }
}

@Composable
private fun CardTitle(text: String) = Text(
    text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface,
    modifier = Modifier.padding(bottom = Spacing.xs).semantics { heading() },
)

@Composable
private fun CardLine(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/**
 * Wraps a card's buttons. A text button pads its own label, so the row starts that much further left
 * and every label lines up with the words above it; a pill, which has no such edge, steps back in.
 */
@Composable
private fun CardButtons(content: @Composable FlowRowScope.() -> Unit) = FlowRow(Modifier.offset(x = -Spacing.md), content = content)

private val PillInCard = Modifier.padding(start = Spacing.md, top = Spacing.md, end = Spacing.sm, bottom = Spacing.md)

@Composable
private fun QuietButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    TextButton(onClick, modifier.heightIn(min = MinTouchTarget)) { Text(text, style = MaterialTheme.typography.labelLarge) }

/** "Get fitter": the wizard's own name for a goal; weight has none there, only in the custom goal sheet. */
@Composable
private fun goalName(type: GoalType): String = GoalPreset.forGoalType(type)?.label ?: stringResource(R.string.coach_goal_type_weight)

/**
 * What the goal asks for: "3 training sessions a week". A sleep goal gives the share of sleep need
 * the wizard promised ("85% of your sleep need"), and the gain only while its start is unknown.
 */
@Composable
private fun goalTarget(goal: Goal): String {
    // roundToInt() throws on NaN; a corrupt stored target must not crash the page.
    val n = if (goal.targetValue.isNaN()) 0 else goal.targetValue.roundToInt()
    return when (goal.type) {
        GoalType.WEIGHT_LOSS -> stringResource(R.string.progress_goal_target_weight, n)
        GoalType.SLEEP_RECOVERY -> GoalPlanning.sleepTargetPercent(goal)?.takeIf { it.isFinite() }
            ?.let { stringResource(R.string.progress_goal_target_sleep, it.roundToInt()) }
            ?: stringResource(R.string.progress_goal_target_sleep_gain, n)
        GoalType.STRESS_RESILIENCE -> pluralStringResource(R.plurals.progress_goal_target_calm, n, n)
        GoalType.FITNESS -> pluralStringResource(R.plurals.progress_goal_target_training, n, n)
        GoalType.RECOVERY -> pluralStringResource(R.plurals.progress_goal_target_recovery, n, n)
    }
}

@Composable
private fun goalTargetSentence(goal: Goal): String = goalTarget(goal).replaceFirstChar { it.uppercase() }

/** The goal in one line: "Get fitter · 3 training sessions a week". */
@Composable
internal fun goalTitle(goal: Goal): String = stringResource(R.string.progress_goal_title, goalName(goal.type), goalTarget(goal))

// --- Pure helpers (unit-tested) ---

/**
 * A habit goal's week in words: the sessions of the last seven days, uncapped, so 7 against a target
 * of 5 reads "7 of 5" rather than the ring's full "5 of 5", and the weekly target. Null for goals
 * that are not counted in sessions, or whose stored target is not a number.
 */
internal fun weeklyRingCount(goal: Goal, progress: GoalProgress): Pair<Int, Int>? {
    val sessions = progress.sessionsThisWeek ?: return null
    val target = goal.targetValue.takeIf { it.isFinite() } ?: return null
    return sessions to target.coerceAtLeast(1.0).roundToInt()
}

/**
 * The engine's line on a goal. A habit goal's ring already states the week's count, so its line is
 * only the body signal that rides along ("Resting HR down 1.5 bpm since your goal started"), and nothing
 * without one. An outcome goal keeps the engine's summary.
 */
internal fun goalHeroNote(progress: GoalProgress): String? =
    if (progress.sessionsThisWeek != null) progress.contextNote?.replaceFirstChar { it.uppercaseChar() } else progress.summary

/** What the goal ring shows inside: a count, the sessions still to go (never a big 0), or a share. */
internal sealed interface GoalRingFace {
    data class Count(val done: Int, val target: Int) : GoalRingFace
    data class ToGo(val target: Int) : GoalRingFace
    data class Percent(val percent: Int) : GoalRingFace
}

/**
 * The ring's face for [goal]: a habit goal shows the week's sessions against its target or, before
 * the first one, how many are to go; an outcome goal the engine's real share of the way, uncapped in
 * words. Null while there is nothing to show.
 */
internal fun goalRingFace(goal: Goal, progress: GoalProgress): GoalRingFace? {
    weeklyRingCount(goal, progress)?.let { (done, target) ->
        return if (done > 0) GoalRingFace.Count(done, target) else GoalRingFace.ToGo(target)
    }
    val percent = (progress.fraction * 100).takeIf { it.isFinite() }?.roundToInt() ?: 0
    return if (percent > 0) GoalRingFace.Percent(percent) else null
}

/** The arc's share of the circle: the engine's fraction, clamped to 0-1; a corrupt value draws empty. */
internal fun goalRingFraction(progress: GoalProgress): Float =
    progress.fraction.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)?.toFloat() ?: 0f

/** The goal ring's diameter: it grows with the text (up to 2x) so its number always fits. */
internal fun goalRingSize(fontScale: Float): Dp = 84.dp * fontScale.coerceIn(1f, 2f)

/** The goal ring's stroke: fixed, so the room inside grows faster than the text. */
internal val GOAL_RING_STROKE = 8.dp

/** True when the ring fits beside the goal's words and still leaves them 128dp, scaled with the text. */
internal fun goalRingBeside(availableWidth: Dp, fontScale: Float): Boolean =
    availableWidth - goalRingSize(fontScale) - Spacing.lg >= 128.dp * fontScale.coerceAtLeast(1f)

/** A rounded mean over the trailing week and how many days of readings it covers. */
internal data class WeekMean(val value: Int, val days: Int)

/**
 * The mean of [signal]'s readings dated in the seven days ending [today], so a gap in wear shortens
 * the count instead of reaching back past the week. A signal without dates falls back to its last
 * seven readings. Null when there is nothing to average.
 */
internal fun weekMean(signal: Signal?, today: LocalDate): WeekMean? {
    signal ?: return null
    val values = if (signal.dates.size == signal.history.size) {
        val window = today.minusDays(6)..today
        signal.history.filterIndexed { i, _ -> signal.dates[i] in window }
    } else {
        signal.history.takeLast(7)
    }.filter { it.isFinite() }
    if (values.isEmpty()) return null
    return WeekMean(values.average().roundToInt(), values.size)
}
