package com.spartan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import com.spartan.R
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.BedtimePlan
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.PendingReason
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.SleepPlanner
import com.spartan.domain.engine.SuggestedAction
import com.spartan.domain.engine.TrainingProfile
import com.spartan.domain.engine.fitsGentlePlan
import com.spartan.domain.engine.forPlanPrompts
import com.spartan.domain.engine.inDayOrder
import com.spartan.domain.engine.isGentleGuidance
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.engine.nextOpen
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.DayFeel
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.pageGutter
import com.spartan.ui.theme.LocalCalmMode
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Motion
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.nightColors
import com.spartan.ui.theme.rememberReducedMotion
import com.spartan.ui.theme.todayBlockColors
import java.time.LocalTime

/** The readings that explain today's score, in reading order. Respiratory rate joins them only when it is up. */
private val DRIVERS = listOf(MetricType.RECOVERY_SCORE, MetricType.HRV_RMSSD, MetricType.RESTING_HEART_RATE, MetricType.SLEEP_PERFORMANCE)

/** The day shows at most this many stops at first; the rest sit behind "Show N more". */
private const val VISIBLE_ACTIONS = 5

/**
 * The ids the collapsed day shows, in [ordered] order: the first [VISIBLE_ACTIONS], the next open
 * stop wherever it sits, and every one already shown this visit ([kept]). Ids no longer in the plan
 * drop out, so a re-seeded plan starts clean.
 */
internal fun collapsedActionIds(ordered: List<DailyActivity>, nextId: String?, kept: Set<String>): Set<String> =
    ordered.filterIndexed { index, activity -> index < VISIBLE_ACTIONS || activity.id == nextId || activity.id in kept }
        .mapTo(LinkedHashSet()) { it.id }

/** The highlighted stop opens the next step. Checking it off is a separate control. */
internal data class TodayNextStep(
    val activityId: String,
    val title: String,
    val first: Boolean,
    val guidance: Boolean = false,
)

/**
 * The one step to do now, from the day in order: the open one that suits this part of the day
 * ([nextOpen]). Once tonight's lights-out has passed, going to bed comes before anything left over.
 */
internal fun todayNextStep(ordered: List<DailyActivity>, bedtime: BedtimePlan?, nowMinuteOfDay: Int): TodayNextStep? {
    val resolved = { activity: DailyActivity -> activity.status == ActivityStatus.DONE || activity.status == ActivityStatus.SKIPPED }
    val late = bedtime != null && SleepPlanner.isPastLightsOut(bedtime, nowMinuteOfDay)
    val next = ordered.firstOrNull { late && it.ruleId == RuleIds.SLEEP_ANCHOR && !resolved(it) }
        ?: ordered.nextOpen(nowMinuteOfDay) ?: return null
    return TodayNextStep(next.id, next.title, first = ordered.none(resolved), guidance = next.isGentleGuidance)
}

/** The one short line beside the highlighted action: why it is on today's plan. */
internal enum class FirstActionReason { CHECK_IN, PAIN, GOAL }

/**
 * Why [next] is on today's [plan] (the saved rows), first match wins: a check-in (its row still
 * open, or today's plan carries one, as "Why?" concludes — a completed row can outlive
 * the plan that added it, and a re-plan can add one the rows saved earlier lack), then a pain
 * report (any pain row, done included, as "Plan adjusted" reads it), then the active [goal] the
 * action counts toward. Never a goal beside a row an adjusted day sets aside, and nothing beside
 * the bedtime anchor.
 */
internal fun firstActionReason(next: TodayNextStep, plan: List<DailyActivity>, goal: GoalType?, planHasCheckIn: Boolean): FirstActionReason? {
    val action = plan.firstOrNull { it.id == next.activityId } ?: return null
    if (action.ruleId == RuleIds.SLEEP_ANCHOR) return null
    val openCheckIn = plan.any {
        it.ruleId == RuleIds.CLINICIAN_REFERRAL && it.status != ActivityStatus.DONE && it.status != ActivityStatus.SKIPPED
    }
    return when {
        openCheckIn || planHasCheckIn -> FirstActionReason.CHECK_IN
        plan.any { it.ruleId == RuleIds.PAIN_DELOAD } -> FirstActionReason.PAIN
        goal != null && action.servesGoal(goal) && (action.fitsGentlePlan || !plan.isGentlePlan()) -> FirstActionReason.GOAL
        else -> null
    }
}

/**
 * Whether checking off this action counts toward a [type] goal: the weekly counts' own sets, with
 * breathwork for Feel steadier. Sleep better has no weekly count, so its sleep actions count here as
 * a display rule. The bedtime anchor and the check-in are never sessions; a weight goal has no action.
 */
internal fun DailyActivity.servesGoal(type: GoalType): Boolean {
    if (ruleId == RuleIds.SLEEP_ANCHOR || ruleId == RuleIds.CLINICIAN_REFERRAL) return false
    return when (type) {
        GoalType.STRESS_RESILIENCE -> category == ActivityCategory.BREATHWORK
        GoalType.FITNESS -> category in TRAINING_CATEGORIES
        GoalType.RECOVERY -> category in RECOVERY_CATEGORIES
        GoalType.SLEEP_RECOVERY -> category == ActivityCategory.SLEEP
        GoalType.WEIGHT_LOSS -> false
    }
}

/**
 * Today opens with the morning verdict and data status. The line down the page
 * is the plan in the order it happens, and it ends at night with the time to be in bed. One step is
 * raised: the one to do now.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckInScreen(
    state: MainUiState,
    onComplete: (String) -> Unit,
    onUncomplete: (String) -> Unit,
    onSnooze: (String) -> Unit,
    onSkip: (String) -> Unit,
    onSchedule: (String) -> Unit,
    onManageConnections: () -> Unit,
    onLogExercise: (DailyActivity, Int, Int, Boolean) -> Unit = { _, _, _, _ -> },
    onOpenRecoveryExplainer: () -> Unit = {},
    onOpenMetric: (MetricType) -> Unit = {},
    onRefresh: () -> Unit = {},
    onEnableReminders: () -> Unit = {},
    onDismissRemindersOffer: () -> Unit = {},
    bedtime: BedtimePlan? = null,
    onAddAction: (SuggestedAction, MetricType) -> Unit = { _, _ -> },
    onMorningRevealPlayed: (Long) -> Unit = {},
    onSavePlanConstraints: (PlanConstraints) -> Unit = {},
    onFeel: (DayFeel) -> Unit = {},
) {
    // Device-local minute of day, re-read each minute so the next step and tonight follow the clock.
    val nowMinuteOfDay by produceState(initialValue = LocalTime.now().let { it.hour * 60 + it.minute }) {
        while (true) {
            LocalTime.now().let { value = it.hour * 60 + it.minute }
            kotlinx.coroutines.delay(60_000)
        }
    }
    val trainingProfile = remember(state.userAgeYears, state.offTargetMetrics) {
        TrainingProfile(ageYears = state.userAgeYears, offTargetMetrics = state.offTargetMetrics)
    }
    // Checking off a training activity opens a short debrief (minutes/effort/pain) for the adaptive rules.
    var debriefForId by rememberSaveable { mutableStateOf<String?>(null) }
    var openActivityId by rememberSaveable { mutableStateOf<String?>(null) }
    var showAllActions by rememberSaveable { mutableStateOf(false) }
    // Plan settings, opened from the night's "Set your usual bedtime".
    var showPlanSettings by rememberSaveable { mutableStateOf(false) }
    var changeFeel by rememberSaveable { mutableStateOf(false) }
    val toggle: (DailyActivity) -> Unit = { activity ->
        if (activity.status == ActivityStatus.DONE) onUncomplete(activity.id) else {
            onComplete(activity.id)
            if (activity.category in DEBRIEF_CATEGORIES) debriefForId = activity.id
        }
    }
    val verdict = state.verdict
    // Skeleton only while this session's first sync is genuinely in flight: the verdict is null
    // exactly until a sync settles (success, failure, or the known-empty state after erase-all).
    val loading = verdict == null && !state.syncFailed
    val ordered = remember(state.todayActivities) { state.todayActivities.inDayOrder() }
    // What the day still asks for: a gentle day sets harder sessions aside but keeps them in sight.
    val plan = remember(ordered) { ordered.forPlanPrompts() }
    // Bedtime is where the line ends, so it is never one of the stops above.
    val stops = remember(ordered) { ordered.filter { it.ruleId != RuleIds.SLEEP_ANCHOR } }
    val anchor = ordered.firstOrNull { it.ruleId == RuleIds.SLEEP_ANCHOR }
    val nextStep = if (loading) null else todayNextStep(plan, bedtime, nowMinuteOfDay)
    val nextId = nextStep?.activityId
    // Stops the collapsed day has shown stay shown for this visit, so checking one off never pulls
    // it away mid-animation. Only an explicit "Show less" resets them.
    var keptActionIds by remember { mutableStateOf(emptySet<String>()) }
    val collapsedIds = collapsedActionIds(stops, nextId, keptActionIds)
    SideEffect { if (!showAllActions && collapsedIds != keptActionIds) keptActionIds = collapsedIds }
    val visible = if (showAllActions) stops else stops.filter { it.id in collapsedIds }
    val reducedMotion = rememberReducedMotion()
    val today = rememberCurrentDay()
    val signals = remember(state.signals, today) { state.signals.mapNotNull { presentationSignal(it, today) } }
    val recovery = signals.firstOrNull { it.metric == MetricType.RECOVERY_SCORE }
    val drivers = remember(signals) {
        DRIVERS.mapNotNull { metric -> signals.firstOrNull { it.metric == metric } } +
            signals.filter { it.metric == MetricType.RESPIRATORY_RATE && it.position == SignalPosition.ABOVE }
    }
    val ready = verdict as? MorningVerdict.Ready
    val facts = ready?.let { recoveryFacts(it, state, recovery) }
    val why = state.whyToday
    val explain: (@Composable () -> Unit)? =
        if (facts == null || why == null) null else { { WhyDetails(why, facts, drivers, plan, onOpenMetric) } }
    // One short reason on the highlighted step: Ready days only, from the state built for today, and
    // never once lights-out has passed.
    val reason = nextStep?.takeIf {
        ready != null && state.isBuiltFor(today) &&
            (bedtime == null || !SleepPlanner.isPastLightsOut(bedtime, nowMinuteOfDay))
    }?.let { firstActionReason(it, state.todayActivities, state.activeGoal?.type, state.planHasCheckIn) }
    val reasonLine = when (reason) {
        FirstActionReason.CHECK_IN -> stringResource(R.string.daybreak_today_reason_check_in)
        FirstActionReason.PAIN -> stringResource(R.string.daybreak_today_reason_pain)
        FirstActionReason.GOAL -> state.activeGoal?.let { GoalPreset.forGoalType(it.type) }
            ?.let { stringResource(R.string.daybreak_today_reason_goal, it.label) }
        null -> null
    }
    val clock = clockFormatter()
    val windDownAt = bedtime?.takeUnless { SleepPlanner.isPastLightsOut(it, nowMinuteOfDay) }?.let { minuteLabel(it.windDownMinute, clock) }
    val windDown = remember { tonightWindDown() }
    // One primary state: a finished plan becomes the headline, never a second card.
    val finished = planFinished(state.todayActivities)
    val dark = isSystemInDarkTheme()
    // A day held back for pain or a reading gives up the zone's color, and so does one still loading.
    val block = todayBlockColors(ready?.zone, neutral = loading || (ready != null && ordered.isGentlePlan()), dark, LocalCalmMode.current)
    // The next step sits on the poster. With a newer export to bring in, that is the one thing to do,
    // and at bedtime the night has it.
    val raised = nextStep?.takeIf { !state.needsNewerExport }?.let { next -> stops.firstOrNull { it.id == next.activityId } }
    val listed = visible.filter { it.id != raised?.id }

    // Kept here for the night that fills the room under the last item.
    val listState = rememberLazyListState()
    val poster: @Composable () -> Unit = {
        Column(Modifier.padding(bottom = Spacing.sm)) {
            CompositionLocalProvider(LocalContentColor provides block.ink) {
                Column(Modifier.fillMaxWidth().background(block.fill)) {
                    DayHeader(today, state, recovery, onManageConnections, onOpenRecoveryExplainer)
                    if (ready != null && facts != null) {
                        ReadyHero(ready, state, facts, finished, onOpenRecoveryExplainer, onMorningRevealPlayed, block, explain)
                    } else if (!loading) {
                        PendingHero(state, finished, onManageConnections, onChangeFeel = { changeFeel = true })
                    }
                    if (raised != null) Spacer(Modifier.height(PosterOverlap + Spacing.lg)) else if (ready != null) Spacer(Modifier.height(Spacing.xl))
                }
            }
            if (raised != null) {
                NextStep(
                    raised, nextStep, reasonLine, state.calendarIsStub,
                    windDownAt?.takeIf { ActionPlaybook.isPlanned(windDown, listOf(raised)) },
                    onToggle = { toggle(raised) }, onOpen = { openActivityId = raised.id },
                    onSchedule = { onSchedule(raised.id) }, onSkip = { onSkip(raised.id) },
                )
            }
        }
    }
    val day: LazyListScope.() -> Unit = {
        // A day held back for pain already has its answer, and so does a plan made before WHOOP went out of reach.
        val answered = ordered.isGentlePlan() ||
            (state.dayFeel == null && ordered.isNotEmpty() && (state.verdict as? MorningVerdict.Pending)?.reason == PendingReason.SYNC_FAILED)
        if (ready == null && !loading && !finished && !answered && (state.dayFeel == null || changeFeel)) {
            item(key = "feel") {
                FeelQuestion(state.dayFeel) {
                    changeFeel = false
                    onFeel(it)
                }
            }
        }
        if (ready == null && !loading) item(key = "holding") { HoldingExplanation(state, finished) }
        if (loading) {
            item(key = "loading") { Box(Modifier.pageGutter().fillMaxWidth()) { TabLoadingSkeleton() } }
            item(key = "in-context") { InContextLine(Modifier.pageGutter()) }
        } else {
            // With nothing cached there is no "most recent sync" to show: the hero already says the
            // refresh failed, so the banner would only contradict it.
            val nothingCached = (verdict as? MorningVerdict.Pending)?.reason == PendingReason.SYNC_FAILED
            if (state.syncFailed && !nothingCached) {
                item(key = "sync-banner") {
                    SafetyBanner(stringResource(R.string.checkin_sync_failed), Modifier.animatedItem(this, reducedMotion).pageGutter().padding(bottom = Spacing.lg))
                }
            }
            val emptyPlan = state.todayActivities.isEmpty()
            if (emptyPlan && !state.needsNewerExport) item(key = "empty-plan") { EmptyPlan(state, onManageConnections) }
            itemsIndexed(listed, key = { _, stop -> stop.id }) { index, stop ->
                val previous = listed.getOrNull(index - 1)
                Column(Modifier.animatedItem(this, reducedMotion)) {
                    val part = dayPart(stop)
                    if (previous == null || dayPart(previous) != part) DayHeading(part, plan.takeIf { previous == null }, lineAfter(previous))
                    DayStop(
                        activity = stop,
                        previous = previous,
                        setAside = stop !in plan,
                        calendarIsStub = state.calendarIsStub,
                        windDownAt = windDownAt?.takeIf { ActionPlaybook.isPlanned(windDown, listOf(stop)) },
                        onToggle = { toggle(stop) },
                        onOpen = { openActivityId = stop.id },
                    )
                }
            }
            val hidden = stops.size - collapsedIds.size
            if (hidden > 0) {
                item(key = "show-more") {
                    ShowMoreToggle(showAllActions, hidden, lineAfter(listed.lastOrNull())) {
                        // "Show less" is the one explicit collapse: back to the first few and the next one.
                        if (showAllActions) keptActionIds = emptySet()
                        showAllActions = !showAllActions
                    }
                }
            }
            state.planSafetyBanner?.let { note ->
                item(key = "safety-banner") { Box(Modifier.animatedItem(this, reducedMotion)) { PathNote(note, lineAfter(listed.lastOrNull())) } }
            }
            item(key = "night") {
                NightPanel(
                    anchor = anchor,
                    next = nextStep?.takeIf { anchor?.id == nextId },
                    plan = bedtime,
                    nowMinuteOfDay = nowMinuteOfDay,
                    state = state,
                    today = today,
                    line = lineAfter(listed.lastOrNull()),
                    onToggle = { anchor?.let(toggle) },
                    onOpen = { openActivityId = anchor?.id },
                    onAddAction = onAddAction,
                    onSetBedtime = { showPlanSettings = true },
                ) {
                    // One quiet question at a time. A broken sign-in stops new readings, so it goes first.
                    when {
                        state.whoopNeedsReauth -> ConnectPrompt(state, onManageConnections)
                        state.showRemindersOffer -> RemindersOffer(onEnableReminders, onDismissRemindersOffer)
                        // Without a plan the page already opens on the same way in.
                        !state.whoopConnected && !emptyPlan -> ConnectPrompt(state, onManageConnections)
                    }
                    InContextLine()
                }
            }
        }
    }
    val night = nightColors().background
    val pull = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
        state = pull,
        indicator = { PullToRefreshDefaults.Indicator(pull, state.isRefreshing, Modifier.align(Alignment.TopCenter).statusBarsPadding()) },
    ) {
        PosterPage(block, listState, Modifier.drawBehind { nightBelow(listState, night) }, poster = poster, rows = day)
    }

    state.todayActivities.firstOrNull { it.id == openActivityId }?.let { activity ->
        ActivitySheet(
            activity = activity,
            setAside = !activity.fitsGentlePlan && ordered.isGentlePlan(),
            calendarIsStub = state.calendarIsStub,
            trainingProfile = trainingProfile,
            limitsNote = state.planConstraints.limitsNote,
            onDismiss = { openActivityId = null },
            onToggleDone = { openActivityId = null; toggle(activity) },
            onSchedule = { openActivityId = null; onSchedule(activity.id) },
            onSnooze = { openActivityId = null; onSnooze(activity.id) },
            onSkip = { openActivityId = null; onSkip(activity.id) },
            onOpenMetric = { openActivityId = null; onOpenMetric(it) },
        )
    }

    state.todayActivities.firstOrNull { it.id == debriefForId }?.let { activity ->
        ExerciseDebriefSheet(
            activity = activity,
            alreadyLoggedToday = debriefRepeatsLog(activity, state.todayActivities, state.workoutsLoggedToday),
            onSave = { minutes, rpe, pain ->
                onLogExercise(activity, minutes, rpe, pain)
                debriefForId = null
            },
            onSkip = { debriefForId = null },
        )
    }

    if (showPlanSettings) {
        PlanConstraintsSheet(
            state = state,
            onSave = { constraints ->
                onSavePlanConstraints(constraints)
                showPlanSettings = false
            },
            onDismiss = { showPlanSettings = false },
        )
    }
}

/**
 * Apply the same spring to placement and opacity. Reduce Motion skips the animation entirely.
 */
private fun Modifier.animatedItem(scope: LazyItemScope, reducedMotion: Boolean): Modifier =
    if (reducedMotion) this else with(scope) {
        animateItem(fadeInSpec = Motion.settle(), placementSpec = Motion.settle(), fadeOutSpec = Motion.settle())
    }

/** A short day still ends at night: whatever room is left under the last item is the night's colour. */
private fun DrawScope.nightBelow(listState: LazyListState, night: Color) {
    val layout = listState.layoutInfo
    val last = layout.visibleItemsInfo.lastOrNull()?.takeIf { it.key == "night" && it.index == layout.totalItemsCount - 1 } ?: return
    val end = (last.offset + last.size).toFloat()
    if (end < size.height) drawRect(night, Offset(0f, end))
}

/** Where their own readings come from, for a person looking at sample data or signed out. */
@Composable
private fun ConnectPrompt(state: MainUiState, onManageConnections: () -> Unit) {
    SpartanCard(Modifier.padding(top = Spacing.xxl), onClick = onManageConnections) {
        Text(
            stringResource(if (state.whoopSignInAvailable) R.string.today_personal_prompt else R.string.checkin_connect_whoop),
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            stringResource(when {
                state.whoopNeedsReauth -> R.string.connections_sign_in_again
                state.whoopSignInAvailable -> R.string.today_personal_prompt_body
                state.showsSampleData -> R.string.checkin_connect_prompt_body_sample
                else -> R.string.checkin_connect_prompt_body_import
            }),
            Modifier.padding(top = Spacing.xs),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Asked only once a plan is on screen, and never again once declined. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemindersOffer(onEnable: () -> Unit, onDismiss: () -> Unit) {
    SpartanCard(Modifier.padding(top = Spacing.xxl)) {
        Text(stringResource(R.string.checkin_reminders_offer_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(
            stringResource(R.string.checkin_reminders_offer_body), Modifier.padding(top = Spacing.xs),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(Modifier.fillMaxWidth().padding(top = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            FilledTonalButton(onEnable, Modifier.heightIn(min = MinTouchTarget), shape = CircleShape) {
                Text(stringResource(R.string.checkin_reminders_offer_enable), style = MaterialTheme.typography.labelLarge)
            }
            TextButton(onDismiss, Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.checkin_reminders_offer_dismiss), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** No plan yet: the picture says why, so this is the one thing to do about it, or that WHOOP is still on its way. */
@Composable
private fun EmptyPlan(state: MainUiState, onManageConnections: () -> Unit) {
    val modifier = Modifier.pageGutter().fillMaxWidth().padding(vertical = Spacing.lg)
    if (state.whoopSignedIn) {
        Text(stringResource(R.string.checkin_empty_wait), modifier, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    } else {
        PrimaryButton(stringResource(if (state.whoopSignInAvailable) R.string.today_personal_prompt else R.string.onboarding_import), onManageConnections, modifier)
    }
}

/** Today's one safety line, always last. The full general-wellness disclaimer lives in You, About. */
@Composable
private fun InContextLine(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.today_in_context),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = Spacing.xxl),
    )
}

/** The whole plan is resolved and at least one thing was actually done. */
internal fun planFinished(activities: List<DailyActivity>): Boolean {
    val plan = activities.forPlanPrompts()
    return plan.any { it.status == ActivityStatus.DONE } &&
        plan.all { it.status == ActivityStatus.DONE || it.status == ActivityStatus.SKIPPED }
}
