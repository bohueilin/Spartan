package com.spartan.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.window.core.layout.WindowWidthSizeClass
import com.spartan.R
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.BedtimePlan
import com.spartan.domain.engine.MetricBenefits
import com.spartan.domain.engine.fitsGentlePlan
import com.spartan.domain.engine.forPlanPrompts
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.engine.isGentleGuidance
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.PendingReason
import com.spartan.domain.engine.PlanClock
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.PlanUrgency
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.SleepPlanner
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.engine.SuggestedAction
import com.spartan.domain.engine.TrainingProfile
import com.spartan.domain.engine.VerdictEngine
import com.spartan.domain.engine.VerdictHeadline
import com.spartan.domain.engine.VideoGuide
import com.spartan.domain.engine.VideoLibrary
import com.spartan.domain.engine.WhyToday
import com.spartan.domain.engine.formatHoursMinutes
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.CompletionCheck
import com.spartan.ui.components.HeroCard
import com.spartan.ui.components.IconTile
import com.spartan.ui.components.PageGutter
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RecoveryRing
import com.spartan.ui.components.ScreenTitle
import com.spartan.ui.components.SecondaryButton
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.StatusPill
import com.spartan.ui.components.Tone
import com.spartan.ui.components.categoryIcon
import com.spartan.ui.components.rememberCompletionMorph
import com.spartan.ui.components.toneColor
import com.spartan.ui.theme.HeroColors
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Motion
import com.spartan.ui.theme.Radius
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.heroColors
import com.spartan.ui.theme.rememberReducedMotion
import com.spartan.ui.theme.zoneOnHeroColor
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The four signals that explain a readiness score at a glance, in reading order. */
private val DRIVERS = listOf(MetricType.HRV_RMSSD, MetricType.RESTING_HEART_RATE, MetricType.SLEEP_PERFORMANCE, MetricType.DAY_STRAIN)

/** Training activities: the user's own limits note from plan settings is shown back on these. */
private val LIMITS_NOTE_CATEGORIES = setOf(
    ActivityCategory.ZONE2, ActivityCategory.STRENGTH, ActivityCategory.MOBILITY, ActivityCategory.MOVEMENT, ActivityCategory.RECOVERY,
)

/** Level 1 shows at most this many actions (research §4.2); the rest sit behind "Show N more". */
private const val VISIBLE_ACTIONS = 5

/**
 * The ids the collapsed plan shows, in [ordered] order: the first [VISIBLE_ACTIONS], the next open
 * action wherever it sits, and every row already shown this visit ([kept]). Ids no longer in the
 * plan drop out, so a re-seeded plan starts clean.
 */
internal fun collapsedActionIds(ordered: List<DailyActivity>, nextId: String?, kept: Set<String>): Set<String> =
    ordered.filterIndexed { index, activity -> index < VISIBLE_ACTIONS || activity.id == nextId || activity.id in kept }
        .mapTo(LinkedHashSet()) { it.id }

/**
 * An action's time-of-day urgency pill. The sleep anchor ("In bed by 10:40 PM") is an evening
 * target, not a chore that slips past midday, so it never reads as Due or Overdue; neither does a
 * snoozed or scheduled time still ahead, which is the user's own "later".
 */
private fun urgencyOf(activity: DailyActivity, nowMinuteOfDay: Int): PlanUrgency {
    val now = System.currentTimeMillis()
    val deferred = (activity.snoozedUntilMillis ?: 0L) > now || (activity.scheduledEpochMinute ?: 0L) * 60_000L > now
    return if (activity.isGentleGuidance || activity.ruleId == RuleIds.SLEEP_ANCHOR || deferred) {
        PlanUrgency.NONE
    } else {
        PlanClock.urgencyFor(activity.priority, activity.status, nowMinuteOfDay)
    }
}

/** Sleep debt below this is noise, not worth a line of its own (the same cut-off as WhyTodayEngine). */
private const val DEBT_WORTH_MENTIONING_HOURS = 0.25

/** The single-column list's width cap — a readable measure on any screen. */
private val LIST_MAX_WIDTH = 600.dp

/** The two-pane layout's width cap on expanded windows: the plan list plus the "Why today?" pane. */
private val TWO_PANE_MAX_WIDTH = 1080.dp

/** The hero ring at the default font size; [heroRingSize] grows it with the font. */
private val HERO_RING_SIZE = 112.dp

/** The space between the ring and the verdict text beside it. */
private val HERO_RING_GAP = Spacing.xl

/** The narrowest the verdict text may get beside the ring at the default font size. */
private val HERO_TEXT_MIN_WIDTH = 128.dp

/** Test hook for "one hero per screen": the verdict card, Ready or Pending. */
internal const val TODAY_HERO_TAG = "today-hero"

/**
 * The hero ring's diameter: it grows with the font (up to 1.8×) so the number inside never
 * outgrows the ring at large text sizes, and never shrinks below its default.
 */
internal fun heroRingSize(fontScale: Float): Dp = HERO_RING_SIZE * fontScale.coerceIn(1f, 1.8f)

/**
 * True when the verdict text fits beside the ring in [availableWidth]: at least
 * [HERO_TEXT_MIN_WIDTH] at the default font size, scaled with the font. Otherwise the text drops
 * below the ring, so large text wraps instead of clipping.
 */
internal fun heroRingBeside(availableWidth: Dp, ringSize: Dp, fontScale: Float): Boolean =
    availableWidth - ringSize - HERO_RING_GAP >= HERO_TEXT_MIN_WIDTH * fontScale.coerceAtLeast(1f)

/**
 * The greeting for a device-local minute of day: morning from 5 AM until noon, afternoon until
 * 5 PM, then evening — and still evening late at night, so 1 AM is never "Good morning".
 */
internal fun greetingRes(minuteOfDay: Int): Int {
    val hour = minuteOfDay / 60
    return when {
        hour < 5 -> R.string.checkin_good_evening
        hour < 12 -> R.string.checkin_good_morning
        hour < 17 -> R.string.checkin_good_afternoon
        else -> R.string.checkin_good_evening
    }
}

/** Tonight's wind-down: the one playbook action the Tonight card offers. */
internal fun tonightWindDown(): SuggestedAction = ActionPlaybook.forMetric(MetricType.SLEEP_DEBT).first()

/**
 * Whether the Tonight card shows its wind-down line. Always without a bedtime target, and with one
 * until lights-out passes; after that only when the wind-down is already [planned] ("In today's
 * plan") — the card says "keep the wind-down short", and nothing offers a time already gone.
 */
internal fun tonightShowsWindDown(plan: BedtimePlan?, nowMinuteOfDay: Int, planned: Boolean): Boolean =
    plan == null || planned || !SleepPlanner.isPastLightsOut(plan, nowMinuteOfDay)

/**
 * What the one primary action under the hero opens: the next open action's sheet — "Start: <title>"
 * while nothing is resolved ([first]), else "Next: <title>". [lightsOutPassed] marks the sleep
 * anchor ("In bed by 10:40 PM") once its time has gone, so the button says "Next: Lights out soon"
 * rather than a time already past.
 */
internal data class TodayNextStep(
    val activityId: String,
    val title: String,
    val first: Boolean,
    val lightsOutPassed: Boolean = false,
    val guidance: Boolean = false,
)

/**
 * The next step for [ordered] (the plan in display order), tonight's [bedtime] and the device's
 * [nowMinuteOfDay]: the first action still open. Null with no plan at all (the empty-plan card says
 * what to do instead) and null once every action is done or skipped — then there is no primary
 * button: the Tonight card owns the night (bedtime and wind-down), so nothing is offered twice, and
 * there is never an invented plan for tomorrow or a button that only scrolls. Adding the wind-down
 * makes it an open action, so the step then becomes "Next: <its title>".
 */
internal fun todayNextStep(ordered: List<DailyActivity>, bedtime: BedtimePlan?, nowMinuteOfDay: Int): TodayNextStep? {
    val resolved = { activity: DailyActivity -> activity.status == ActivityStatus.DONE || activity.status == ActivityStatus.SKIPPED }
    val next = ordered.firstOrNull { !resolved(it) } ?: return null
    val lightsOutPassed = next.ruleId == RuleIds.SLEEP_ANCHOR && bedtime != null && SleepPlanner.isPastLightsOut(bedtime, nowMinuteOfDay)
    return TodayNextStep(
        next.id, next.title, first = ordered.none(resolved),
        lightsOutPassed = lightsOutPassed, guidance = next.isGentleGuidance,
    )
}

/**
 * Today — the hero screen, answering one question: what should I do today? One hero (the morning
 * verdict as ring + colour + word + number and one strain target — or a calm "plan pending"), one
 * primary action under it while an action is still open ([todayNextStep]), then 3–5 checkable
 * actions, an expandable "Why today?", and a Tonight card that always offers an action and owns
 * the night: tonight's bedtime and wind-down live there, never in the hero or a second button. Every interactive element carries TalkBack semantics and a 48dp target. The full
 * disclaimer lives in You → About; Today ends with its one short in-context line.
 *
 * On an expanded window (840dp+, M3's breakpoint) with a Ready verdict, "Why today?" becomes a
 * supporting pane beside the plan, always open with its driver tiles; everything else keeps its
 * order in the left column. Compact and medium widths keep the single column.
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
) {
    // Device-local minute of day, re-read each minute so an untouched plan escalates live.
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
    // Plan settings, opened from the Tonight card's "Set your usual bedtime".
    var showPlanSettings by rememberSaveable { mutableStateOf(false) }
    val completeWithDebrief: (String) -> Unit = { id ->
        onComplete(id)
        state.todayActivities.firstOrNull { it.id == id && it.category in DEBRIEF_CATEGORIES }?.let { debriefForId = it.id }
    }
    // Skeleton only while this session's first sync is genuinely in flight: the verdict is null
    // exactly until a sync settles (success, failure, or the known-empty state after erase-all).
    val loading = state.verdict == null && !state.syncFailed
    // Priority first, then the natural order of the day (morning → evening).
    val ordered = remember(state.todayActivities) {
        state.todayActivities.sortedWith(compareBy({ it.priority.ordinal }, { it.bestTimeOfDay.ordinal }))
    }
    // Nothing to act on until the first sync settles; after that, a primary step only while an action is open.
    val promptable = remember(ordered) { ordered.forPlanPrompts() }
    val nextStep = if (loading) null else todayNextStep(promptable, bedtime, nowMinuteOfDay)
    // The first action still open is the one to do next — always on screen, even past the fold.
    val nextId = nextStep?.activityId
    // Rows the collapsed list has shown stay shown for this visit, so checking the next action past
    // the fold never pulls its row away mid-morph. Only an explicit "Show less" resets them.
    var keptActionIds by remember { mutableStateOf(emptySet<String>()) }
    val collapsedIds = collapsedActionIds(ordered, nextId, keptActionIds)
    SideEffect { if (!showAllActions && collapsedIds != keptActionIds) keptActionIds = collapsedIds }
    val reducedMotion = rememberReducedMotion()
    val verdict = state.verdict
    val today = rememberCurrentDay()
    val displaySignals = remember(state.signals, today) { state.signals.mapNotNull { presentationSignal(it, today) } }
    val drivers = remember(displaySignals) { DRIVERS.mapNotNull { metric -> displaySignals.firstOrNull { it.metric == metric } } }
    // A pending verdict already explains itself (and the holding plan) on its own card.
    val why = state.whyToday?.takeIf { verdict is MorningVerdict.Ready }
    val expandedWidth = currentWindowAdaptiveInfo().windowSizeClass.windowWidthSizeClass == WindowWidthSizeClass.EXPANDED
    val whyPane = why?.takeIf { expandedWidth }
    // One primary state: a resolved plan becomes the hero's headline, never a second card.
    val finished = planFinished(state)
    // One list state for both layouts, so a window resize across the breakpoint keeps the scroll.
    val listState = rememberLazyListState()
    val listContent: LazyListScope.() -> Unit = {
        item(key = "header") { TodayTitle(state, nowMinuteOfDay) }
        // The verdict is never fabricated: Ready, Pending, or (before the first sync settles) the
        // shared loading skeleton below, which stands in for the whole tab.
        when {
            verdict is MorningVerdict.Ready -> item(key = "verdict") {
                ReadyHero(verdict, state, displaySignals, finished, onOpenRecoveryExplainer, onMorningRevealPlayed)
            }
            verdict is MorningVerdict.Pending || state.syncFailed -> item(key = "verdict") { PendingHero(state, finished) }
        }
        nextStep?.let { step ->
            item(key = "primary") {
                TodayPrimaryAction(step = step, onOpenAction = { openActivityId = it }, modifier = Modifier.animatedItem(this, reducedMotion))
            }
        }

        if (loading) {
            item(key = "loading") { TabLoadingSkeleton() }
        } else {
            // With nothing cached there is no "most recent sync" to show: the Pending card
            // already says the refresh failed, so the banner would only contradict it.
            val nothingCached = verdict is MorningVerdict.Pending && verdict.reason == PendingReason.SYNC_FAILED
            if (state.syncFailed && !nothingCached) {
                item(key = "sync-banner") { SafetyBanner(stringResource(R.string.checkin_sync_failed), Modifier.animatedItem(this, reducedMotion)) }
            }
            item(key = "plan-header") { PlanHeader(promptable) }
            if (state.todayActivities.isEmpty()) {
                item(key = "empty-plan") { EmptyPlan(state) }
            } else {
                val visible = if (showAllActions) ordered else ordered.filter { it.id in collapsedIds }
                items(visible, key = { it.id }) { activity ->
                    PlanRow(
                        activity = activity,
                        isNext = activity.id == nextId,
                        setAside = activity !in promptable,
                        nowMinuteOfDay = nowMinuteOfDay,
                        calendarIsStub = state.calendarIsStub,
                        onToggle = { if (activity.status == ActivityStatus.DONE) onUncomplete(activity.id) else completeWithDebrief(activity.id) },
                        onOpen = { openActivityId = activity.id },
                        modifier = Modifier.animatedItem(this, reducedMotion),
                    )
                }
                val extra = ordered.size - collapsedIds.size
                if (extra > 0) {
                    item(key = "show-more") {
                        ShowMoreToggle(showAllActions, extra) {
                            // "Show less" is the one explicit collapse: back to the first few + next.
                            if (showAllActions) keptActionIds = emptySet()
                            showAllActions = !showAllActions
                        }
                    }
                }
            }
            // In the two-pane layout the same content lives, expanded, in the pane beside the plan.
            if (why != null && whyPane == null) {
                item(key = "why-today") {
                    WhyTodayCard(
                        why = why,
                        drivers = drivers,
                        onOpenMetric = onOpenMetric,
                        onOpenRecoveryExplainer = onOpenRecoveryExplainer,
                    )
                }
            }
            state.planSafetyBanner?.let { banner -> item(key = "safety-banner") { SafetyBanner(banner, Modifier.animatedItem(this, reducedMotion)) } }
            item(key = "tonight") { TonightCard(bedtime, nowMinuteOfDay, state, onAddAction, onSetBedtime = { showPlanSettings = true }) }
            if (state.consistencyFlags.any { it }) {
                // A fact only: the Tonight card already carries what is next.
                item(key = "consistency") { ConsistencyCard(state.consistencyFlags) }
            }
            if (!state.whoopConnected || state.whoopNeedsReauth) {
                item(key = "connect-prompt") { ConnectPrompt(state, onManageConnections, Modifier.animatedItem(this, reducedMotion)) }
            }
            if (state.showRemindersOffer) {
                item(key = "reminders-offer") { RemindersOffer(onEnableReminders, onDismissRemindersOffer, Modifier.animatedItem(this, reducedMotion)) }
            }
        }
        item(key = "in-context") { InContextLine() }
    }
    PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        if (whyPane != null) {
            Row(Modifier.align(Alignment.TopCenter).widthIn(max = TWO_PANE_MAX_WIDTH).fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    state = listState,
                    contentPadding = PaddingValues(start = PageGutter, end = Spacing.md, bottom = Spacing.section),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    content = listContent,
                )
                WhyTodayPane(
                    why = whyPane,
                    drivers = drivers,
                    onOpenMetric = onOpenMetric,
                    onOpenRecoveryExplainer = onOpenRecoveryExplainer,
                    modifier = Modifier.weight(0.7f).fillMaxHeight(),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = LIST_MAX_WIDTH).fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(start = PageGutter, end = PageGutter, bottom = Spacing.section),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
                content = listContent,
            )
        }
    }

    state.todayActivities.firstOrNull { it.id == openActivityId }?.let { activity ->
        ActivitySheet(
            activity = activity,
            setAside = !activity.fitsGentlePlan && ordered.isGentlePlan(),
            nowMinuteOfDay = nowMinuteOfDay,
            calendarIsStub = state.calendarIsStub,
            trainingProfile = trainingProfile,
            limitsNote = state.planConstraints.limitsNote,
            onDismiss = { openActivityId = null },
            onToggleDone = {
                openActivityId = null
                if (activity.status == ActivityStatus.DONE) onUncomplete(activity.id) else completeWithDebrief(activity.id)
            },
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

/**
 * The date as a quiet label (Today has no other day to pick), then the screen's one headline, the
 * time-aware greeting, with the sample-data chip trailing. Everything below it is smaller.
 */
@Composable
private fun TodayTitle(state: MainUiState, nowMinuteOfDay: Int) {
    val base = stringResource(greetingRes(nowMinuteOfDay))
    val name = state.profile?.displayName?.takeIf { it.isNotBlank() && it != "You" }
    val greeting = if (name != null) stringResource(R.string.today_greeting_named, base, name) else base
    val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, MMM\u00A0d", Locale.getDefault()))
    Column(Modifier.fillMaxWidth().padding(top = Spacing.lg)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(
                stringResource(R.string.today_date_pill, date),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = Spacing.xxl, vertical = Spacing.md),
            )
        }
        ScreenTitle(
            title = greeting,
            trailing = if (state.showsSampleData) { { SampleDataChip() } } else null,
        )
    }
}

/**
 * Today's hero for a Ready verdict: the ring filled to exactly the recovery score (swept once per
 * verdict day), the zone word in its on-hero colour, one headline, the comparison, the
 * day's strain target and where the numbers come from. Tonight's bedtime is not repeated here: it
 * lives in the Tonight card. A resolved plan swaps only the headline ("Today's plan complete") —
 * the ring and the zone facts stay. The ring leads with the text beside it when there is room; at
 * large font sizes the text drops below the ring instead of clipping. The whole card is one
 * TalkBack stop that opens the Recovery explainer.
 */
@Composable
private fun ReadyHero(
    verdict: MorningVerdict.Ready,
    state: MainUiState,
    signals: List<Signal>,
    finished: Boolean,
    onOpenRecoveryExplainer: () -> Unit,
    onMorningRevealPlayed: (Long) -> Unit,
) {
    val hero = heroColors()
    val zoneColor = zoneOnHeroColor(verdict.zone)
    // From the verdict AND the plan: a pain flag or a check-in prompt makes the day gentle, whatever the band.
    val headline = if (finished) {
        stringResource(R.string.today_plan_complete)
    } else {
        stringResource(verdictHeadline(VerdictEngine.headline(verdict, state.todayActivities)))
    }
    val zoneText = stringResource(R.string.today_recovery_zone, verdict.zone.label)
    val comparison = verdict.previousRecoveryScore?.let { previous ->
        when {
            verdict.recoveryScore > previous -> stringResource(R.string.today_vs_up, previous)
            verdict.recoveryScore < previous -> stringResource(R.string.today_vs_down, previous)
            else -> stringResource(R.string.today_vs_same)
        }
    }
    val recoverySignal = signals.firstOrNull { it.metric == MetricType.RECOVERY_SCORE && it.latest.toInt() == verdict.recoveryScore }
    val usualStatus = recoverySignal?.let { stringResource(signalStatusRes(it)) }
    val usualFacts = recoverySignal?.let { glossaryFacts(it, state) }
    val strainZone = verdict.strainTarget ?: state.strainTarget
    val source = freshnessSource(state)
    val reach = freshnessReach(state)
    // In sample mode TalkBack hears "Sample data" with the verdict; on screen the title's chip says it once.
    val description = joinParts(
        listOfNotNull(
            headline,
            stringResource(R.string.today_zone_a11y, verdict.zone.label, verdict.recoveryScore),
            comparison,
            usualStatus,
            usualFacts?.usualLine,
            strainZone?.let { strainTargetLabel(it, spoken = true) },
            source,
            reach,
        ),
        stringResource(R.string.today_join_sentence),
    )
    val shownFreshness = listOfNotNull(source.takeUnless { state.whoopIsMock }, reach)
    HeroCard(
        modifier = Modifier.testTag(TODAY_HERO_TAG).semantics(mergeDescendants = true) {
            contentDescription = description
            role = Role.Button
        },
        onClick = onOpenRecoveryExplainer,
        onClickLabel = stringResource(R.string.checkin_open_metric, MetricType.RECOVERY_SCORE.label),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fontScale = LocalDensity.current.fontScale
            val ringSize = heroRingSize(fontScale).coerceAtMost(maxWidth)
            val ring: @Composable (Modifier) -> Unit = { ringModifier ->
                RecoveryRing(
                    score = verdict.recoveryScore,
                    arcColor = zoneColor,
                    trackColor = hero.track,
                    playOnce = verdict.cycleEpochDay != state.morningRevealPlayedForDay,
                    onPlayed = { onMorningRevealPlayed(verdict.cycleEpochDay) },
                    modifier = ringModifier.size(ringSize),
                ) {
                    RingNumber(verdict.recoveryScore, hero.content)
                }
            }
            if (heroRingBeside(maxWidth, ringSize, fontScale)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ring(Modifier)
                    Spacer(Modifier.width(HERO_RING_GAP))
                    HeroVerdictText(zoneText, zoneColor, headline, comparison, hero, Modifier.weight(1f))
                }
            } else {
                // Full width, so the ring centres on the card, not within the widest line of text.
                Column(Modifier.fillMaxWidth()) {
                    ring(Modifier.align(Alignment.CenterHorizontally))
                    HeroVerdictText(zoneText, zoneColor, headline, comparison, hero, Modifier.fillMaxWidth().padding(top = Spacing.lg))
                }
            }
        }
        usualStatus?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = hero.content, modifier = Modifier.padding(top = Spacing.lg))
        }
        usualFacts?.usualLine?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = hero.contentVariant, modifier = Modifier.padding(top = Spacing.xs))
        }
        strainZone?.let {
            Text(
                strainTargetLabel(it, spoken = false),
                style = MaterialTheme.typography.labelLarge,
                color = hero.content,
                modifier = Modifier.padding(top = Spacing.lg),
            )
        }
        if (shownFreshness.isNotEmpty()) {
            FreshnessLine(joinParts(shownFreshness, stringResource(R.string.today_join_dot)), hero.contentVariant, Modifier.padding(top = Spacing.sm))
        }
        // One visible affordance for the card's one click target, including at large font sizes.
        Row(Modifier.padding(top = Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.today_recovery_details),
                style = MaterialTheme.typography.labelLarge,
                color = hero.content,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = hero.content)
        }
    }
}

/**
 * The verdict's words beside (or under) the ring: the zone word first — the zone colour
 * only reinforces what the text says — then the one headline (titleLarge: the screen title is the
 * headline) and the comparison with yesterday.
 */
@Composable
private fun HeroVerdictText(
    zoneText: String,
    zoneColor: Color,
    headline: String,
    comparison: String?,
    hero: HeroColors,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(zoneText, style = MaterialTheme.typography.titleMedium, color = zoneColor)
        Text(
            headline,
            style = MaterialTheme.typography.titleLarge,
            color = hero.content,
            modifier = Modifier.padding(top = Spacing.xs).semantics { heading() },
        )
        comparison?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = hero.contentVariant, modifier = Modifier.padding(top = Spacing.xs))
        }
    }
}

/**
 * The real score inside the ring. The percent sign is set at half size, so even "100%" fits inside
 * the ring. It merges into the card, whose description speaks the score together with the zone.
 */
@Composable
private fun RingNumber(score: Int, color: Color) {
    val text = stringResource(R.string.today_ring_value, score)
    val styled = remember(text) {
        buildAnnotatedString {
            append(text)
            text.forEachIndexed { index, char -> if (char == '%') addStyle(SpanStyle(fontSize = 0.5.em), index, index + 1) }
        }
    }
    Text(styled, style = MaterialTheme.typography.displaySmall, color = color)
}

/**
 * No verdict yet: the hero without ring, colour or number — what Spartan is waiting for and the
 * cycle rule, never a guess at the score. Once the holding plan is resolved the headline says so
 * ("Today's holding plan complete") and its secondary line is [holdingPlanNote] — data only, never
 * "Plan pending" under "complete": one primary state, never two headlines. That note already says
 * how far the data reaches, so the freshness line then keeps only the source. In sample mode the
 * title's chip says "Sample data" once, so it is not repeated here.
 */
@Composable
private fun PendingHero(state: MainUiState, finished: Boolean) {
    val hero = heroColors()
    val why = state.whyToday
    val freshness = listOfNotNull(
        freshnessSource(state).takeUnless { state.whoopIsMock },
        if (finished) null else freshnessReach(state),
    )
    val note = if (finished) holdingPlanNote(state) else why?.summary ?: stringResource(R.string.today_pending_fallback)
    HeroCard(modifier = Modifier.testTag(TODAY_HERO_TAG).semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Neutral on purpose: a pending verdict has no zone, so not even the check is green.
            IconTile(if (finished) Icons.Rounded.Check else Icons.Outlined.HourglassEmpty, hero.content)
            Spacer(Modifier.width(Spacing.lg))
            Text(
                stringResource(if (finished) R.string.today_holding_plan_complete else R.string.today_pending_title),
                style = MaterialTheme.typography.titleLarge,
                color = hero.content,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
        }
        if (finished) {
            Text(note, style = MaterialTheme.typography.bodyMedium, color = hero.contentVariant, modifier = Modifier.padding(top = Spacing.md))
        } else {
            Text(note, style = MaterialTheme.typography.bodyLarge, color = hero.content, modifier = Modifier.padding(top = Spacing.md))
            // The engine's reasons carry the cycle rule (or, with no data at all, how to get some).
            (why?.reasons ?: listOf(stringResource(R.string.today_pending_cycle_rule))).forEach { reason ->
                Text(reason, style = MaterialTheme.typography.bodyMedium, color = hero.contentVariant, modifier = Modifier.padding(top = Spacing.sm))
            }
            // A failed refresh ends with retry guidance. The other conclusions promise a holding plan.
            val retry = (state.verdict as? MorningVerdict.Pending)?.reason == PendingReason.SYNC_FAILED
            if (why != null && (retry || state.todayActivities.isNotEmpty())) {
                Text(why.conclusion, style = MaterialTheme.typography.bodyMedium, color = hero.content, modifier = Modifier.padding(top = Spacing.sm))
            }
        }
        if (freshness.isNotEmpty()) {
            FreshnessLine(joinParts(freshness, stringResource(R.string.today_join_dot)), hero.contentVariant, Modifier.padding(top = Spacing.lg))
        }
    }
}

/**
 * A finished holding plan's secondary line, from the real pending reason and the newest day Spartan
 * has (the day the freshness line would name): "Waiting on newer WHOOP data · newest from Fri,
 * Oct 23", "Today's cycle is still being scored", or the failed-refresh / no-data line. No day is
 * ever guessed: without one, the stale line names none.
 */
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

@Composable
private fun FreshnessLine(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, modifier = modifier)
}

/** Test hook for "one primary action": the button under the hero, present only when it acts. */
internal const val TODAY_PRIMARY_TAG = "today-primary"

/**
 * The one primary action, directly under the hero, full width — shown only while an action is
 * open: "Start: <title>" (nothing resolved yet) or "Next: <title>", opening that action's
 * sheet. Its TalkBack label starts with the visible text and says what the tap does.
 */
@Composable
private fun TodayPrimaryAction(step: TodayNextStep, onOpenAction: (String) -> Unit, modifier: Modifier = Modifier) {
    val title = if (step.lightsOutPassed) stringResource(R.string.tonight_title_late) else step.title
    val text = when {
        step.guidance -> stringResource(R.string.today_primary_guidance)
        step.first -> stringResource(R.string.today_primary_start, title)
        else -> stringResource(R.string.today_primary_next, title)
    }
    val description = when {
        step.guidance -> stringResource(R.string.today_primary_guidance_a11y, title)
        step.first -> stringResource(R.string.today_primary_start_a11y, title)
        else -> stringResource(R.string.today_primary_next_a11y, title)
    }
    PrimaryButton(
        text = text,
        onClick = { onOpenAction(step.activityId) },
        modifier = modifier
            .fillMaxWidth()
            .testTag(TODAY_PRIMARY_TAG)
            .semantics { contentDescription = description },
    )
}

/** The one emphasised headline for the verdict, as [VerdictEngine.headline] picked it. */
private fun verdictHeadline(headline: VerdictHeadline): Int = when (headline) {
    VerdictHeadline.BIG_DAY -> R.string.today_verdict_primed
    VerdictHeadline.STEADY -> R.string.today_verdict_balanced
    VerdictHeadline.EASIER -> R.string.today_verdict_easy
    VerdictHeadline.RECOVERY -> R.string.today_verdict_rest
    VerdictHeadline.GENTLE -> R.string.today_verdict_gentle
}

/** "Strain target 14–17 · High"; Light reads "under 10 · Light". [spoken] drops the symbols for TalkBack. */
@Composable
private fun strainTargetLabel(zone: StrainZone, spoken: Boolean): String = when (zone) {
    StrainZone.LIGHT -> stringResource(
        if (spoken) R.string.today_strain_under_a11y else R.string.today_strain_under,
        StrainZone.MODERATE.low,
        zone.label,
    )
    else -> stringResource(
        if (spoken) R.string.today_strain_range_a11y else R.string.today_strain_range,
        zone.low,
        zone.high,
        zone.label,
    )
}

/**
 * Where today's numbers come from (research §1.5.6): "Sample data" or "Imported 6:42 AM" (only a
 * WHOOP CSV import stamps a time; none is shown without one). Null when neither is known.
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
 * How far the data reaches, read against the verdict so the line never contradicts the card under
 * it: "Data through today's cycle" for a Ready verdict, "Today's cycle is still in progress" while
 * it is unscored, "Data through <that day>" when stale, and a neutral "Couldn't refresh just now"
 * when a sync failed with nothing cached. Null when nothing is known yet.
 */
@Composable
private fun freshnessReach(state: MainUiState): String? {
    val today = LocalDate.now()
    val verdict = state.verdict
    return if (verdict is MorningVerdict.Pending) {
        when (verdict.reason) {
            PendingReason.NO_COMPLETED_CYCLE -> stringResource(R.string.today_fresh_cycle_in_progress)
            PendingReason.STALE -> (verdict.lastCycleEpochDay ?: state.dataThroughEpochDay)?.let { day ->
                dataThroughLabel(day, today, staleOnly = true)
            }
            PendingReason.SYNC_FAILED -> stringResource(R.string.today_fresh_refresh_failed)
            PendingReason.NO_DATA -> null
        }
    } else {
        state.dataThroughEpochDay?.let { day -> dataThroughLabel(day, today, staleOnly = false) }
    }
}

/**
 * "Data through today's cycle" / "… yesterday" / "… Sat, Oct 22". A stale cycle ([staleOnly]) is
 * never called today's, so it names its day even if the dates disagree.
 */
@Composable
private fun dataThroughLabel(day: Long, today: LocalDate, staleOnly: Boolean): String {
    val age = today.toEpochDay() - day
    return when {
        age <= 0L && !staleOnly -> stringResource(R.string.today_fresh_through_today)
        age == 1L -> stringResource(R.string.today_fresh_through_yesterday)
        else -> stringResource(R.string.today_fresh_through_date, shortDayLabel(day))
    }
}

/** An epoch day as "Sat, Oct 22" in the device's locale. */
private fun shortDayLabel(day: Long): String =
    LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))

/** [parts] folded through a two-argument [format] ("%1$s · %2$s"), so separators stay in resources. */
private fun joinParts(parts: List<String>, format: String): String =
    if (parts.isEmpty()) "" else parts.reduce { joined, part -> String.format(format, joined, part) }

/** A minute of day on the device's 12/24-hour clock. */
private fun minuteLabel(minuteOfDay: Int, clock: DateTimeFormatter): String =
    LocalTime.of(minuteOfDay / 60 % 24, minuteOfDay % 60).format(clock)

@Composable
private fun PlanHeader(activities: List<DailyActivity>) {
    val total = activities.size
    val done = activities.count { it.status == ActivityStatus.DONE }
    val minutes = activities.filter { it.status != ActivityStatus.SKIPPED }.sumOf { it.estimatedMinutes }
    val reducedMotion = rememberReducedMotion()
    // A real value: the no-overshoot measure spring, so the bar never shows more done than is done.
    val progress by animateFloatAsState(if (total == 0) 0f else done.toFloat() / total, if (reducedMotion) snap() else Motion.measure(), label = "progress")
    val progressDescription = stringResource(R.string.checkin_progress_a11y, done, total)
    Column(Modifier.padding(top = Spacing.section - Spacing.md, bottom = Spacing.xs)) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(
                stringResource(R.string.checkin_todays_plan),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            if (total > 0) {
                Text(
                    stringResource(R.string.checkin_plan_summary, done, total, minutes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { stateDescription = progressDescription },
                )
            }
        }
        if (total > 0) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.md).height(6.dp).clip(CircleShape).clearAndSetSemantics {},
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                drawStopIndicator = {},
            )
        }
    }
}

/**
 * One plan item: what it is, how long, when, and a check. Tapping opens everything else. The next
 * action carries a "Next up" label and a little more room, but its title stays titleMedium so it
 * never competes with the hero. A done row reads as done, not deleted: no strikethrough, its title
 * in the normal onSurface style, the filled green check, and the card morph (corner + a faint green
 * container). A skipped row keeps its "Skipped for today" pill and a quieter title, also without
 * strikethrough.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanRow(
    activity: DailyActivity,
    setAside: Boolean,
    isNext: Boolean,
    nowMinuteOfDay: Int,
    calendarIsStub: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val done = activity.status == ActivityStatus.DONE
    val skipped = activity.status == ActivityStatus.SKIPPED
    val resolved = done || skipped
    val urgency = if (setAside) PlanUrgency.NONE else urgencyOf(activity, nowMinuteOfDay)
    val morph = rememberCompletionMorph(done)
    val colors = MaterialTheme.colorScheme
    // The faint green done container keeps onSurface / onSurfaceVariant at full contrast.
    val titleColor = if (skipped) colors.onSurfaceVariant else colors.onSurface
    val iconTint = if (skipped) colors.onSurfaceVariant else colors.primary
    val verticalPadding = if (isNext) Spacing.lg else Spacing.md
    ActionCardSurface(
        cornerRadius = morph.cornerRadius,
        containerColor = morph.containerColor,
        contentColor = colors.onSurface,
        onClick = onOpen,
        onClickLabel = stringResource(R.string.checkin_open_activity, activity.title),
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(start = Spacing.lg, top = verticalPadding, bottom = verticalPadding, end = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (setAside) {
                Icon(
                    Icons.Outlined.Remove, contentDescription = null, tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(MinTouchTarget).padding(Spacing.md),
                )
            } else {
                PlanCheck(done = done, label = activity.title, onToggle = onToggle)
            }
            Spacer(Modifier.width(Spacing.sm))
            Column(Modifier.weight(1f)) {
                if (isNext) {
                    Text(stringResource(R.string.today_plan_next), style = MaterialTheme.typography.labelMedium, color = colors.primary)
                }
                Text(activity.title, style = MaterialTheme.typography.titleMedium, color = titleColor)
                Text(
                    stringResource(R.string.checkin_minutes_time_of_day, activity.estimatedMinutes, timeOfDayLabel(activity)),
                    style = if (isNext) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                val statusText = if (setAside) stringResource(R.string.checkin_set_aside) else statusLine(activity, calendarIsStub)
                val showRequired = activity.priority == ActivityPriority.REQUIRED && !activity.isGentleGuidance && !resolved && !setAside
                if (showRequired || urgency != PlanUrgency.NONE || statusText != null) {
                    FlowRow(
                        Modifier.padding(top = Spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        if (showRequired) StatusPill(stringResource(R.string.checkin_priority_required_label), Tone.INFO)
                        when (urgency) {
                            PlanUrgency.DUE -> StatusPill(stringResource(R.string.checkin_urgency_due), Tone.CAUTION)
                            PlanUrgency.OVERDUE -> StatusPill(stringResource(R.string.checkin_urgency_overdue), Tone.ALERT)
                            PlanUrgency.NONE -> Unit
                        }
                        statusText?.let { StatusPill(it, Tone.NEUTRAL) }
                    }
                }
            }
        }
    }
}

/**
 * An action row's card: [SpartanCard]'s look — flat, 0dp, with a hairline outline in both themes,
 * no shadow — carrying the completion morph's corner radius and container colour.
 */
@Composable
private fun ActionCardSurface(
    cornerRadius: Dp,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    onClickLabel: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClickLabel = onClickLabel, onClick = onClick),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        content = content,
    )
}

/**
 * The action's check: [CompletionCheck] inside a 48dp checkbox target with a haptic on completion.
 * The press ripple is round and fills the 48dp target, like M3's Checkbox, not a square highlight.
 * The animation plays only when checked while shown — never on a screen visit.
 */
@Composable
private fun PlanCheck(done: Boolean, label: String, onToggle: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val completedDescription = stringResource(R.string.checkin_completed)
    val notCompletedDescription = stringResource(R.string.checkin_not_completed)
    Box(
        Modifier
            .size(MinTouchTarget)
            .toggleable(
                value = done,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = MinTouchTarget / 2),
                role = Role.Checkbox,
                onValueChange = {
                    if (!done) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggle()
                },
            )
            .semantics { stateDescription = if (done) completedDescription else notCompletedDescription; contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        CompletionCheck(done)
    }
}

/** "Show 2 more" / "Show less" — the rest of a long plan, one 48dp tap away. */
@Composable
private fun ShowMoreToggle(expanded: Boolean, hiddenCount: Int, onToggle: () -> Unit) {
    TextButton(onClick = onToggle, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(
            if (expanded) stringResource(R.string.today_plan_show_less) else stringResource(R.string.today_plan_show_more, hiddenCount),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** The engine's summary repeats the hero. Lead with one observation or the plan's own conclusion. */
private val WhyToday.preview: String get() = reasons.firstOrNull() ?: conclusion

/** The preview stays in the header when the remaining evidence opens. */
@Composable
private fun WhyTodayCard(
    why: WhyToday,
    drivers: List<Signal>,
    onOpenMetric: (MetricType) -> Unit,
    onOpenRecoveryExplainer: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()
    val chevron by animateFloatAsState(if (expanded) 180f else 0f, if (reducedMotion) snap() else Motion.settle(), label = "whyChevron")
    val stateText = stringResource(if (expanded) R.string.today_why_expanded else R.string.today_why_collapsed)
    SpartanCard(contentPadding = PaddingValues(0.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(
                    onClickLabel = stringResource(if (expanded) R.string.today_why_collapse else R.string.today_why_expand),
                    role = Role.Button,
                    onClick = { expanded = !expanded },
                )
                .semantics {
                    heading()
                    stateDescription = stateText
                }
                .heightIn(min = 48.dp)
                .padding(Spacing.xl),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.today_why_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    why.preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.xs),
                )
            }
            Spacer(Modifier.width(Spacing.md))
            Icon(Icons.Outlined.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.rotate(chevron))
        }
        // The size settles on a spring; only the opacity keeps a tween. Reduced motion snaps open and shut.
        AnimatedVisibility(
            visible = expanded,
            enter = if (reducedMotion) EnterTransition.None else expandVertically(Motion.settle()) + fadeIn(Motion.settle()),
            exit = if (reducedMotion) ExitTransition.None else shrinkVertically(Motion.settle()) + fadeOut(Motion.settle()),
        ) {
            WhyTodayDetails(
                why = why,
                drivers = drivers,
                onOpenMetric = onOpenMetric,
                onOpenRecoveryExplainer = onOpenRecoveryExplainer,
                modifier = Modifier.padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.lg),
            )
        }
    }
}

/**
 * "Why today?" as a supporting pane beside the plan on expanded windows: always open, so the
 * observations, what the plan does about them and the driver tiles sit next to the actions they
 * explain. It scrolls on its own; the header and copy are the same as the collapsible card's.
 */
@Composable
private fun WhyTodayPane(
    why: WhyToday,
    drivers: List<Signal>,
    onOpenMetric: (MetricType) -> Unit,
    onOpenRecoveryExplainer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.md, end = PageGutter, top = Spacing.xxl, bottom = Spacing.section),
    ) {
        SpartanCard {
            Text(
                stringResource(R.string.today_why_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                why.preview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs, bottom = Spacing.lg),
            )
            WhyTodayDetails(why, drivers, onOpenMetric, onOpenRecoveryExplainer)
        }
    }
}

/**
 * The body of "Why today?" — the observations behind the plan, what the plan does about them, the
 * four driver tiles, and a way down to the data — shared by the collapsible card and the pane.
 */
@Composable
private fun WhyTodayDetails(
    why: WhyToday,
    drivers: List<Signal>,
    onOpenMetric: (MetricType) -> Unit,
    onOpenRecoveryExplainer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        // The header already shows the first reason (or the conclusion if there are no reasons).
        why.reasons.drop(1).forEach { reason ->
            Row(Modifier.padding(top = Spacing.md), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.padding(top = Spacing.sm).size(6.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant),
                )
                Spacer(Modifier.width(Spacing.md))
                Text(reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        if (why.reasons.isNotEmpty()) {
            Text(
                why.conclusion,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = Spacing.md),
            )
        }
        if (drivers.isNotEmpty()) {
            Text(
                stringResource(R.string.checkin_drivers),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.lg),
            )
            Column(Modifier.padding(top = Spacing.xs)) {
                drivers.chunked(2).forEach { pair ->
                    Row {
                        pair.forEach { DriverTile(it, Modifier.weight(1f)) { onOpenMetric(it.metric) } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        TextButton(onClick = onOpenRecoveryExplainer, modifier = Modifier.padding(top = Spacing.sm)) {
            Icon(Icons.AutoMirrored.Outlined.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.sm))
            Text(stringResource(R.string.today_why_data), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun DriverTile(signal: Signal, modifier: Modifier, onClick: () -> Unit) {
    val (status, tone) = signalStatus(signal)
    val color = toneColor(tone)
    val label = stringResource(
        when (signal.metric) {
            MetricType.HRV_RMSSD -> R.string.driver_hrv
            MetricType.RESTING_HEART_RATE -> R.string.driver_rhr
            MetricType.SLEEP_PERFORMANCE -> R.string.driver_sleep
            else -> R.string.driver_strain
        },
    )
    val value = formatMetricValue(signal.latest, signal.metric)
    val description = stringResource(R.string.checkin_driver_a11y, label, value, status)
    Column(
        modifier
            .clip(RoundedCornerShape(Radius.tile))
            .clickable(onClickLabel = stringResource(R.string.checkin_open_metric, signal.metric.label), onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        // Wraps rather than truncates: at large font sizes the status is the part that matters.
        Row(verticalAlignment = Alignment.Top) {
            val arrow = when (signal.position) {
                SignalPosition.ABOVE -> Icons.Outlined.ArrowUpward
                SignalPosition.BELOW -> Icons.Outlined.ArrowDownward
                SignalPosition.WITHIN -> Icons.Outlined.Remove
                SignalPosition.LEARNING -> null
            }
            arrow?.let { Icon(it, contentDescription = null, tint = color, modifier = Modifier.padding(top = 2.dp).size(14.dp)) }
            Text(status, style = MaterialTheme.typography.labelMedium, color = color)
        }
    }
}

/** Everything about one activity, and every way to act on it, in one sheet. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ActivitySheet(
    activity: DailyActivity,
    setAside: Boolean,
    nowMinuteOfDay: Int,
    calendarIsStub: Boolean,
    trainingProfile: TrainingProfile,
    limitsNote: String,
    onDismiss: () -> Unit,
    onToggleDone: () -> Unit,
    onSchedule: () -> Unit,
    onSnooze: () -> Unit,
    onSkip: () -> Unit,
    onOpenMetric: (MetricType) -> Unit,
) {
    val done = activity.status == ActivityStatus.DONE
    val urgency = if (setAside) PlanUrgency.NONE else urgencyOf(activity, nowMinuteOfDay)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = PageGutter, end = PageGutter, bottom = Spacing.xxl)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(categoryIcon(activity.category), MaterialTheme.colorScheme.primary, size = 52.dp)
                Spacer(Modifier.width(Spacing.lg))
                Column(Modifier.weight(1f)) {
                    // titleLarge: the screen title stays the one headline, even under the sheet.
                    Text(activity.title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.semantics { heading() })
                    Text(
                        stringResource(R.string.checkin_minutes_time_of_day, activity.estimatedMinutes, timeOfDayLabel(activity)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (setAside) {
                val skipped = activity.status == ActivityStatus.SKIPPED
                if (done || skipped) {
                    Spacer(Modifier.height(Spacing.md))
                    StatusPill(stringResource(if (done) R.string.checkin_completed else R.string.checkin_skipped_today), Tone.NEUTRAL)
                }
                val note = if (done || skipped) R.string.checkin_recorded_gentle_note else R.string.checkin_set_aside_note
                Text(
                    stringResource(note),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(vertical = Spacing.lg),
                )
                if (done) {
                    PrimaryButton(stringResource(R.string.checkin_mark_not_done), onToggleDone, Modifier.fillMaxWidth())
                } else if (!skipped) {
                    SheetAction(Icons.Outlined.SkipNext, stringResource(R.string.checkin_skip_today), onSkip)
                }
                return@Column
            }
            // Wraps like the plan row's pills: a long status line or a large font never squeezes the last pill.
            FlowRow(
                Modifier.padding(top = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (activity.priority == ActivityPriority.REQUIRED && !activity.isGentleGuidance) {
                    StatusPill(stringResource(R.string.checkin_priority_required_label), Tone.INFO)
                }
                when (urgency) {
                    PlanUrgency.DUE -> StatusPill(stringResource(R.string.checkin_urgency_due), Tone.CAUTION)
                    PlanUrgency.OVERDUE -> StatusPill(stringResource(R.string.checkin_urgency_overdue), Tone.ALERT)
                    PlanUrgency.NONE -> Unit
                }
                statusLine(activity, calendarIsStub)?.let { StatusPill(it, Tone.NEUTRAL) }
            }

            SheetSection(stringResource(R.string.checkin_why_this_matters_title)) {
                Text(activity.whyItMatters, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            activity.relatedMetric?.let { metric ->
                SheetSection(stringResource(R.string.checkin_what_improves_title)) {
                    MetricBenefits.forMetric(metric)?.let {
                        Text(stringResource(R.string.checkin_improves_detail, metric.label, it), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                    TextButton(onClick = { onOpenMetric(metric) }, modifier = Modifier.padding(top = Spacing.xs)) {
                        Icon(Icons.AutoMirrored.Outlined.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.sm))
                        Text(stringResource(R.string.checkin_see_metric, metric.label), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (activity.instructions.isNotEmpty()) {
                SheetSection(stringResource(R.string.checkin_how_to)) {
                    ActivitySteps(activity.instructions)
                }
            }
            activity.safetyNote?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(top = Spacing.lg))
            }
            if (activity.category in LIMITS_NOTE_CATEGORIES && limitsNote.isNotBlank()) {
                LimitsNote(limitsNote)
            }
            VideoLibrary.guideForActivity(activity.id, trainingProfile)?.let { guide ->
                Spacer(Modifier.height(Spacing.lg))
                VideoGuideCard(guide)
            }

            Spacer(Modifier.height(Spacing.xxl))
            PrimaryButton(
                stringResource(if (done) R.string.checkin_mark_not_done else R.string.checkin_mark_done),
                onToggleDone,
                Modifier.fillMaxWidth(),
                icon = if (done) null else Icons.Rounded.Check,
            )
            Spacer(Modifier.height(Spacing.sm))
            SheetAction(Icons.Outlined.CalendarMonth, stringResource(R.string.checkin_find_time), onSchedule)
            SheetAction(Icons.Outlined.Snooze, stringResource(R.string.checkin_snooze_hour), onSnooze)
            SheetAction(Icons.Outlined.SkipNext, stringResource(R.string.checkin_skip_today), onSkip)
        }
    }
}

/** One full-width instruction per page. The buttons also make every step reachable without a swipe. */
@Composable
private fun ActivitySteps(steps: List<String>) {
    if (steps.size == 1) {
        SpartanCard { Text(steps.single(), style = MaterialTheme.typography.bodyLarge) }
        return
    }
    val pager = rememberPagerState(pageCount = { steps.size })
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()
    val current = pager.settledPage.coerceIn(0, steps.lastIndex)
    fun moveTo(page: Int) {
        scope.launch {
            if (reducedMotion) pager.scrollToPage(page) else pager.animateScrollToPage(page, animationSpec = Motion.settle())
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        IconButton(onClick = { moveTo(current - 1) }, enabled = current > 0, modifier = Modifier.size(MinTouchTarget)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.today_step_previous))
        }
        Text(
            stringResource(R.string.today_step_count, current + 1, steps.size),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
        )
        IconButton(onClick = { moveTo(current + 1) }, enabled = current < steps.lastIndex, modifier = Modifier.size(MinTouchTarget)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = stringResource(R.string.today_step_next))
        }
    }
    HorizontalPager(
        state = pager,
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        pageSpacing = Spacing.md,
        flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = if (reducedMotion) snap() else Motion.settle()),
    ) { page ->
        SpartanCard { Text(steps[page], style = MaterialTheme.typography.bodyLarge) }
    }
}

/**
 * The limits the user wrote in plan settings, shown back on training activities as they wrote
 * them — never interpreted, never turned into a training rule — with a clinician prompt.
 */
@Composable
private fun LimitsNote(note: String) {
    Surface(
        modifier = Modifier.padding(top = Spacing.lg).fillMaxWidth(),
        shape = RoundedCornerShape(Radius.tile),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(Modifier.padding(Spacing.lg), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Spacing.md))
            Text(
                stringResource(R.string.today_limits_note, note.trim().trimEnd('.')),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun SheetSection(title: String, content: @Composable () -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = Spacing.xxl, bottom = Spacing.sm).semantics { heading() },
    )
    content()
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.tile)).clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(Spacing.lg))
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** "Snoozed until 3:15 PM", "Scheduled for 5:30 PM (sample calendar)", … or null when nothing to say. */
@Composable
private fun statusLine(activity: DailyActivity, calendarIsStub: Boolean): String? {
    val clock = clockFormatter()
    fun time(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime().format(clock)
    return when (activity.status) {
        ActivityStatus.SNOOZED -> when (val until = activity.snoozedUntilMillis) {
            null -> stringResource(R.string.checkin_snoozed)
            // Once the time passes the row is simply open again; the next sync marks it PLANNED.
            else -> if (until > System.currentTimeMillis()) stringResource(R.string.checkin_snoozed_until, time(until)) else null
        }
        ActivityStatus.SKIPPED -> stringResource(R.string.checkin_skipped_today)
        // A slot found against stub free/busy must say so — real-feeling artifacts from fake
        // availability are exactly what the provenance system exists to prevent.
        ActivityStatus.RESCHEDULED -> activity.scheduledEpochMinute?.let {
            if (calendarIsStub) stringResource(R.string.checkin_scheduled_for_sample, time(it * 60_000))
            else stringResource(R.string.checkin_scheduled_for, time(it * 60_000))
        } ?: stringResource(R.string.checkin_rescheduled)
        else -> null
    }
}

/** Clock times follow the device's 12/24-hour setting rather than assuming "h:mm a". */
@Composable
internal fun clockFormatter(): DateTimeFormatter {
    val context = LocalContext.current
    val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    return remember(pattern) { DateTimeFormatter.ofPattern(pattern, Locale.getDefault()) }
}

/**
 * Tonight's lights-out and wind-down from the user's own sleep need (or the bedtime they gave) —
 * never a fixed eight hours. Last night reads as hours got of hours needed; debt is shown alongside,
 * to pay back over a few nights, and the wind-down routine is one tap from the plan. Without a target
 * the card is never a dead end: "Plan tonight's sleep", one line, "Set your usual bedtime" (which
 * opens plan settings) and the wind-down below it; with no WHOOP sleep from last night either, the
 * line says what to do — import the latest export, or set a bedtime. The card owns the night: no
 * primary button repeats its actions. Past lights-out the wind-down line shows only once it is in
 * the plan ([tonightShowsWindDown]).
 */
@Composable
private fun TonightCard(
    plan: BedtimePlan?,
    nowMinuteOfDay: Int,
    state: MainUiState,
    onAddAction: (SuggestedAction, MetricType) -> Unit,
    onSetBedtime: () -> Unit,
) {
    val clock = clockFormatter()
    val windDown = tonightWindDown()
    val title: String
    val body: String
    if (plan == null) {
        title = stringResource(R.string.today_tonight_no_target_title)
        body = stringResource(tonightNoTargetBody(hasLastNight = state.sleptHours != null))
    } else {
        val lightsOut = minuteLabel(plan.lightsOutMinute, clock)
        val windDownAt = minuteLabel(plan.windDownMinute, clock)
        // A user's own bedtime is checked first: it can also carry hours (bedtime to wake), which are
        // time in bed, not the estimated need. Otherwise the planned night is the need itself.
        val plannedSleep = plan.sleepHours
        val late = SleepPlanner.isPastLightsOut(plan, nowMinuteOfDay)
        title = if (late) stringResource(R.string.tonight_title_late) else stringResource(R.string.tonight_title, lightsOut)
        body = when {
            late -> stringResource(R.string.tonight_body_late, lightsOut)
            plan.fromUserBedtime -> stringResource(R.string.today_tonight_wind_down_user, windDownAt)
            plannedSleep != null -> stringResource(R.string.today_tonight_wind_down_need, windDownAt, formatHoursMinutes(plannedSleep))
            else -> stringResource(R.string.today_tonight_wind_down, windDownAt)
        }
    }
    val slept = state.sleptHours
    val need = state.sleepNeedHours
    val lastNight = if (slept != null && need != null) {
        stringResource(R.string.today_tonight_last_night, formatHoursMinutes(slept), formatHoursMinutes(need))
    } else {
        null
    }
    val debt = plan?.debtHours?.takeIf { it >= DEBT_WORTH_MENTIONING_HOURS }?.let {
        stringResource(R.string.today_tonight_debt, formatHoursMinutes(it))
    }
    SpartanCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Outlined.Bedtime, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(Spacing.lg))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.tonight_eyebrow), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
            }
        }
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.md),
        )
        listOfNotNull(lastNight, debt).forEach { line ->
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }
        if (plan == null) {
            val settingsDescription = stringResource(R.string.today_set_bedtime_a11y)
            SecondaryButton(
                text = stringResource(R.string.today_set_bedtime),
                onClick = onSetBedtime,
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.lg).semantics { contentDescription = settingsDescription },
            )
        }
        val windDownPlanned = ActionPlaybook.isPlanned(windDown, state.todayActivities)
        if (tonightShowsWindDown(plan, nowMinuteOfDay, windDownPlanned)) {
            HorizontalDivider(Modifier.padding(vertical = Spacing.lg), color = MaterialTheme.colorScheme.outlineVariant)
            ActionLine(windDown, windDownPlanned) { onAddAction(windDown, MetricType.SLEEP_DEBT) }
        }
    }
}

/**
 * The Tonight card's line without a target: with last night's WHOOP sleep, what a bedtime does;
 * without it, what to do (import the latest export, or set a bedtime) — never only what is missing.
 */
internal fun tonightNoTargetBody(hasLastNight: Boolean): Int =
    if (hasLastNight) R.string.today_tonight_set_bedtime_body else R.string.today_tonight_no_sleep_body

/**
 * Seven calm dots, oldest → today. Consistency shown, never a streak to lose. A fact only: what is
 * next tonight lives in the Tonight card, so it is never repeated here. One TalkBack stop that reads
 * the title and the facts line once each; the dots are decorative and silent.
 */
@Composable
private fun ConsistencyCard(flags: List<Boolean>) {
    val activeDays = flags.count { it }
    val facts = stringResource(R.string.checkin_consistency_a11y, activeDays)
    SpartanCard(modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.checkin_consistency_label), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(facts, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                flags.forEachIndexed { index, active ->
                    Box(
                        Modifier
                            .size(if (index == flags.lastIndex) 12.dp else 10.dp)
                            .clip(CircleShape)
                            .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest),
                    )
                }
            }
        }
    }
}

/** The catalog is local. Only an explicit tap opens a public watch URL in another app. */
internal fun openVideo(guide: VideoGuide, launch: (String) -> Unit): Boolean = try {
    launch(guide.url)
    true
} catch (_: IllegalArgumentException) {
    false // Compose maps an unresolved ACTION_VIEW to IllegalArgumentException.
} catch (_: android.content.ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

@Composable
internal fun videoClick(guide: VideoGuide): () -> Unit {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    return {
        if (!openVideo(guide, uriHandler::openUri)) {
            android.widget.Toast.makeText(context, R.string.video_unavailable, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun VideoGuideCard(guide: VideoGuide) {
    val accent = MaterialTheme.colorScheme.primary
    val a11y = stringResource(R.string.checkin_video_a11y, guide.title, guide.channel, guide.minutes)
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.card))
            .clickable(onClickLabel = stringResource(R.string.checkin_video_opens_youtube), onClick = videoClick(guide))
            .clearAndSetSemantics { contentDescription = a11y },
    ) {
        Row(Modifier.padding(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(72.dp).clip(RoundedCornerShape(Radius.tile))
                    .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.36f), accent.copy(alpha = 0.10f)))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.PlayCircle, contentDescription = null, tint = accent, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.checkin_video_eyebrow), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                // Title and meta wrap rather than ellipsize, so large font sizes keep every word.
                Text(guide.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    stringResource(R.string.checkin_video_meta, guide.channel, guide.minutes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ConnectPrompt(state: MainUiState, onManageConnections: () -> Unit, modifier: Modifier = Modifier) {
    SpartanCard(modifier = modifier, onClick = onManageConnections) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Outlined.Link, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(Spacing.lg))
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (state.whoopSignInAvailable) R.string.today_personal_prompt else R.string.checkin_connect_whoop), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    stringResource(when {
                        state.whoopNeedsReauth -> R.string.connections_sign_in_again
                        state.whoopSignInAvailable -> R.string.today_personal_prompt_body
                        state.showsSampleData -> R.string.checkin_connect_prompt_body_sample
                        else -> R.string.checkin_connect_prompt_body_import
                    }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The reminders offer, shown only once a plan is on screen — value before the ask — and never
 * re-asked once declined.
 */
@Composable
private fun RemindersOffer(onEnable: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    SpartanCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Outlined.NotificationsActive, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(Spacing.lg))
            Text(stringResource(R.string.checkin_reminders_offer_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        }
        Text(
            stringResource(R.string.checkin_reminders_offer_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.md),
        )
        Row(Modifier.fillMaxWidth().padding(top = Spacing.md), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.checkin_reminders_offer_dismiss), style = MaterialTheme.typography.labelLarge) }
            Spacer(Modifier.width(Spacing.sm))
            FilledTonalButton(onClick = onEnable, shape = CircleShape) { Text(stringResource(R.string.checkin_reminders_offer_enable), style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun EmptyPlan(state: MainUiState) {
    val text = when {
        state.whoopSignedIn -> R.string.checkin_empty_wait
        state.whoopSignInAvailable -> R.string.today_personal_prompt_body
        else -> R.string.checkin_empty_plan
    }
    SpartanCard {
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * Today's one in-context safety line, quietly at the end of the list. The full general-wellness
 * disclaimer lives once, in You → About.
 */
@Composable
private fun InContextLine() {
    Text(
        stringResource(R.string.today_in_context),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Spacing.lg),
    )
}

private fun timeOfDayLabel(activity: DailyActivity): String =
    // ROOT for the ASCII enum constant; default locale only for the display titlecase.
    activity.bestTimeOfDay.name.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.getDefault()) }

/** The whole plan is resolved and at least one thing was actually done. */
internal fun planFinished(state: MainUiState): Boolean {
    val plan = state.todayActivities.forPlanPrompts()
    return plan.any { it.status == ActivityStatus.DONE } &&
        plan.all { it.status == ActivityStatus.DONE || it.status == ActivityStatus.SKIPPED }
}
