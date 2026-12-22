package com.spartan.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spartan.R
import com.spartan.ui.widget.NextActivityWidget
import dagger.hilt.android.qualifiers.ApplicationContext
import com.spartan.data.calendar.AvailabilityService
import com.spartan.data.calendar.CalendarAuthManager
import com.spartan.data.calendar.CalendarClient
import com.spartan.data.profile.ProfileCrop
import com.spartan.data.profile.ProfilePhotoStore
import com.spartan.data.profile.ProfilePhotoUiState
import com.spartan.data.export.LocalExportFormatter
import com.spartan.data.local.ConnectionStatus
import com.spartan.data.local.GoalEntity
import com.spartan.data.local.IntegrationProvider
import com.spartan.data.local.MetricEntryEntity
import com.spartan.data.local.PlanWorkoutOverrideEntity
import com.spartan.data.local.PreferencesStore
import com.spartan.data.local.PressureWindowEntity
import com.spartan.data.local.WhoopCycleDao
import com.spartan.data.local.ReminderEntity
import com.spartan.data.local.TargetEntity
import com.spartan.data.local.UserProfileEntity
import com.spartan.data.local.WorkoutSessionEntity
import com.spartan.data.local.toDomain
import com.spartan.data.reminder.ReminderScheduler
import com.spartan.data.repository.HealthRepository
import com.spartan.data.whoop.WhoopAuthManager
import com.spartan.data.whoop.WhoopConfig
import com.spartan.data.whoop.WhoopSource
import com.spartan.data.local.toEntity
import com.spartan.data.whoop.csv.WhoopCsvImporter
import com.spartan.data.whoop.csv.toWhoopSnapshot
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.AvoidOption
import com.spartan.domain.engine.BedtimePlan
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SleepNeed
import com.spartan.domain.engine.SuggestedAction
import com.spartan.domain.engine.Goal
import com.spartan.domain.engine.GoalEngine
import com.spartan.domain.engine.GoalPlanModifiers
import com.spartan.domain.engine.GoalProgress
import com.spartan.domain.engine.GoalStatus
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.GoalValidation
import com.spartan.domain.engine.GoalBaselines
import com.spartan.domain.engine.GoalPlanning
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.engine.VerdictEngine
import com.spartan.domain.engine.WeeklyDecision
import com.spartan.domain.engine.WhyToday
import com.spartan.domain.engine.WhyTodayEngine
import com.spartan.domain.engine.InsightEngine
import com.spartan.domain.engine.PressureWindow
import com.spartan.domain.engine.SexAtBirth
import com.spartan.domain.engine.StressPatterns
import com.spartan.domain.engine.WeekdayEffect
import com.spartan.domain.engine.MetricEngine
import com.spartan.domain.engine.PlanEngine
import com.spartan.domain.engine.ReviewEngine
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.TargetStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.DailyReflection
import com.spartan.domain.model.DailyPlan
import com.spartan.domain.model.InsightCard
import com.spartan.domain.model.MetricAssessment
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.PlannedWorkout
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.ReflectionMood
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.domain.model.TargetValue
import com.spartan.domain.engine.MetricProjection
import com.spartan.domain.engine.ProjectionEngine
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.WeeklyPlan
import com.spartan.domain.model.WeeklyReviewSummary
import com.spartan.domain.model.WhoopSnapshot
import com.spartan.domain.model.WorkoutLog
import com.spartan.domain.model.WorkoutType
import com.spartan.domain.usecase.DailyPlanSync
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

internal enum class LocalAccess { CHECKING, READY, DELETING, RETRY_DELETE, RETRY_OPEN }

data class MainUiState(
    val initializing: Boolean = false,
    val onboardingComplete: Boolean = false,
    val notificationDenied: Boolean = false,
    val notificationsAvailable: Boolean = false,
    val planRemindersEnabled: Boolean = false,
    /**
     * True when Today should offer to turn on reminders: the plan is on screen (value delivered
     * first), permission is not granted, and the user has not already answered the offer.
     */
    val showRemindersOffer: Boolean = false,
    val profile: UserProfileEntity? = null,
    /** Only private decoded pixels; no picker URI is retained in screen or saved state. */
    val profilePhoto: ProfilePhotoUiState = ProfilePhotoUiState(),
    /** From the profile's birth year; tailors follow-along video picks to the user's age. */
    val userAgeYears: Int? = null,
    /** Metrics outside a personal target the user chose. */
    val offTargetMetrics: Set<MetricType> = emptySet(),
    val readings: List<MetricReading> = emptyList(),
    val assessments: List<MetricAssessment> = emptyList(),
    val insights: List<InsightCard> = emptyList(),
    val weeklyPlan: WeeklyPlan? = null,
    val review: WeeklyReviewSummary? = null,
    val reminders: List<ReminderEntity> = emptyList(),
    val exportText: String = "",
    // Spartan daily check-in
    val todayActivities: List<DailyActivity> = emptyList(),
    /** Sessions already logged today per workout type, so a repeat log is flagged first. */
    val workoutsLoggedToday: Map<WorkoutType, Int> = emptyMap(),
    val planHeadline: String = "",
    val readinessBand: ReadinessBand? = null,
    val recoveryScore: Int? = null,
    /** Plain-language reasons the engine derived from the user's own baselines (may be empty). */
    val readinessNotes: List<String> = emptyList(),
    /** Each daily wearable signal read against the user's own normal range (see [SignalEngine]). */
    val signals: List<Signal> = emptyList(),
    val planSafetyBanner: String? = null,
    val whoopIsMock: Boolean = true,
    val whoopConnected: Boolean = false,
    val whoopSignInAvailable: Boolean = false,
    val whoopSignedIn: Boolean = false,
    val whoopConnecting: Boolean = false,
    val whoopNeedsReauth: Boolean = false,
    val whoopSource: WhoopSource = WhoopSource.NONE,
    val calendarConnected: Boolean = false,
    /** True when the calendar integration is the offline stub — its data is sample, not the user's. */
    val calendarIsStub: Boolean = true,
    val syncFailed: Boolean = false,
    /** Days with ≥1 completed activity in the trailing week — calm consistency, not gamification. */
    val consistencyDays7: Int = 0,
    /** True when the in-app review prompt should be shown (rate-limited; positive moments only). */
    val requestReview: Boolean = false,
    /** Expected-improvement ranges at the current consistency (typical ranges, never guarantees). */
    val projections: List<MetricProjection> = emptyList(),
    /** Oldest→today: which of the trailing 7 days had a completed activity (consistency strip). */
    val consistencyFlags: List<Boolean> = emptyList(),
    /**
     * Oldest→today: the same flags over the trailing [STREAK_WINDOW_DAYS] (two weeks), for the
     * streak summary — so a run or a gap that began last week gives this week's figures context.
     * Its last seven entries are [consistencyFlags].
     */
    val streakFlags: List<Boolean> = emptyList(),
    /** True while a user-initiated refresh (pull-to-refresh) is in flight. */
    val isRefreshing: Boolean = false,
    /** State of an in-flight or finished WHOOP CSV import (null when none this session). */
    val whoopImport: WhoopImportUiState? = null,
    /** Persistent summary of imported WHOOP data, for the Metrics-tab banner (null when none). */
    val whoopImportInfo: WhoopImportInfo? = null,
    // Coach hub
    val activeGoal: Goal? = null,
    val goalProgress: GoalProgress? = null,
    /** Counter-offer / confirmation copy from the last goal save (transient, dismissible). */
    val goalNotice: String? = null,
    val pressureWindows: List<PressureWindow> = emptyList(),
    val weekdayEffects: List<WeekdayEffect> = emptyList(),
    val userSexAtBirth: SexAtBirth = SexAtBirth.UNSPECIFIED,
    // Today: one verdict, one target, why today
    /** Today's morning verdict, or Pending — never fabricated. Null only until the first sync settles. */
    val verdict: MorningVerdict? = null,
    /** The expandable "Why today?" explanation; null until the first sync settles. */
    val whyToday: WhyToday? = null,
    /** Today's strain target zone from the plan; null when the plan sets none (pending/holding plan). */
    val strainTarget: StrainZone? = null,
    /**
     * Last night's hours asleep and the estimated need behind them, for "7h 40m of about 8h 10m".
     * Only when the newest snapshot is today's night ([DailyPlanSync.lastNight]); null otherwise,
     * so an older night is never labelled "Last night".
     */
    val sleptHours: Double? = null,
    val sleepNeedHours: Double? = null,
    /**
     * The local planning day [sleptHours], [sleepNeedHours], [strainTarget] and [planHasCheckIn] were built for (the
     * same day as [DailyPlanSync.lastNight] and today's plan). A screen still open past midnight
     * compares it with its own date and drops that context. Transient; not the data's coverage date
     * ([dataThroughEpochDay]). Null when unknown.
     */
    val contextEpochDay: Long? = null,
    /**
     * Whether today's plan carries the check-in ([RuleIds.CLINICIAN_REFERRAL]), as its "Why this
     * plan?" conclusion reads it. The saved rows can differ: a completed check-in row stays on the
     * list across a re-plan, and a re-plan can add a check-in the rows saved earlier lack.
     */
    val planHasCheckIn: Boolean = false,
    /** Wake day of the newest cycle the plan is built on. */
    val dataThroughEpochDay: Long? = null,
    /**
     * When WHOOP data was last imported — only the CSV import stamps this, so the UI labels it
     * "Imported". Null when WHOOP is not connected or the data on screen is sample ([importedAtMillis]).
     */
    val lastSyncedAtMillis: Long? = null,
    /** The cycle day the morning reveal last played for: it plays once per verdict, never on every visit. */
    val morningRevealPlayedForDay: Long? = null,
    // Goal wizard
    /** Bed / wake minute of day from the newest WHOOP sleep, to pre-fill the wizard's sleep window. */
    val observedBedMinute: Int? = null,
    val observedWakeMinute: Int? = null,
    /** What the user told the wizard about their time, limits, sleep window, and won't-dos. */
    val planConstraints: PlanConstraints = PlanConstraints(),
    /** The user's own recent averages the goal presets anchor to. */
    val goalBaselines: GoalBaselines = GoalBaselines(),
    /** A goal paused at a weekly check-in: it no longer steers the plan until resumed. */
    val pausedGoal: Goal? = null,
    /** True when the active goal has run a week since it started or since the last check-in. */
    val weeklyReviewDue: Boolean = false,
    // Display (You → Display)
    /** The quieter colour scheme; it also stills rememberReducedMotion motion. Off until the user opts in. */
    val calmerTheme: Boolean = false,
    /** Colours from the wallpaper on Android 12+. Off until the user opts in. */
    val wallpaperColours: Boolean = false,
    /**
     * The newest saved reflection's mood, to pre-fill the evening sheet — only while that answer is
     * recent ([REFLECTION_PREFILL_DAYS]); null before the first one or after a longer gap.
     */
    val lastReflectionMood: ReflectionMood? = null,
) {
    /** Sample numbers are on screen (a sample verdict or sample signals): never label an empty state. */
    val showsSampleData: Boolean get() = whoopIsMock && (verdict is MorningVerdict.Ready || signals.isNotEmpty())
}

/** Days of check-off history behind [MainUiState.streakFlags]: two weeks of runs; the strip shows the last 7. */
internal const val STREAK_WINDOW_DAYS = 14

internal val MetricReading.isSampleReading: Boolean
    get() = note == HealthRepository.SAMPLE_WHOOP_NOTE || note == "Seed demo data"

/** Keep the stored record intact. Never splice the example feed into a personal time series. */
internal fun List<MetricReading>.forDisplay(sample: Boolean): List<MetricReading> =
    filter { row ->
        when {
            row.isSampleReading -> sample
            row.note == "WHOOP" -> !sample
            else -> true
        }
    }

internal fun List<MetricReading>.forAssessments(throughDay: Long): List<MetricReading> =
    filter { it.value?.isFinite() != false && it.recordedAt.toEpochDay() <= throughDay }

/** Drop invalid points before taking any chart or baseline window. */
internal fun List<MetricReading>.forTrends(throughDay: Long): List<MetricReading> =
    filter { it.value?.isFinite() == true && it.recordedAt.toEpochDay() <= throughDay }

/** Old debug versions seeded these three exact targets without user input. Keep the raw
 * records for export, clearly named, but never use them to choose a personal recommendation. */
internal fun TargetEntity.isDemoTarget(): Boolean = when (metricType) {
    MetricType.VITAMIN_D_25OH -> minValue == 30.0 && maxValue == null && note == "Personal target"
    MetricType.RESTING_HEART_RATE -> minValue == null && maxValue == 60.0 && note == "Personal fitness target"
    MetricType.TG_HDL_RATIO -> minValue == null && maxValue == 2.5 && note == "Personal optimization target"
    else -> false
}

/**
 * A 7-day average can differ from the 14-day starting average on day one. That isn't a
 * change since the goal began. Wait for a newer day of the same metric. If the goal
 * predated its first observation, that first day is itself the baseline. The engine still
 * gets the full history once comparable, and habit counts are always supplied separately.
 */
internal fun Goal.progressReadings(history: List<MetricReading>, today: Long): List<MetricReading> {
    if (baselineValue == null || today <= startEpochDay) return emptyList()
    val metric = GoalEngine.metricFor(type)
    val hasStartingHistory = GoalEngine.baselineFor(type, history, startEpochDay) != null
    var earliest = if (hasStartingHistory) startEpochDay else Long.MAX_VALUE
    var latest = Long.MIN_VALUE
    for (reading in history) {
        if (reading.type != metric || reading.value?.isFinite() != true) continue
        val day = reading.recordedAt.toEpochDay()
        if (day <= startEpochDay || day > today) continue
        earliest = minOf(day, earliest)
        latest = maxOf(day, latest)
        if (latest > earliest) return history
    }
    return emptyList()
}

internal data class PersonalGoalHistory(val goals: List<GoalEntity>, val readings: List<MetricReading>)

/**
 * An outcome goal can predate the first import or manual entry. Prefer its original baseline
 * window, falling back to the earliest later observation. Never move the anchor with each sync.
 */
internal suspend fun HealthRepository.personalGoalHistory(
    goals: List<GoalEntity>,
    metrics: List<MetricReading>,
    today: Long,
): PersonalGoalHistory {
    val readings = metrics.forDisplay(sample = false).forTrends(today)
    var reload = false
    for (goal in goals) {
        if (goal.baselineValue != null || goal.startEpochDay > today) continue
        if (goal.status != GoalStatus.ACTIVE && goal.status != GoalStatus.PAUSED) continue
        if (goal.type != GoalType.SLEEP_RECOVERY && goal.type != GoalType.WEIGHT_LOSS) continue

        val baseline = GoalEngine.baselineFor(goal.type, readings, goal.startEpochDay) ?: run {
            val metric = GoalEngine.metricFor(goal.type)
            val firstDay = readings.asSequence().filter { it.type == metric }
                .map { it.recordedAt.toEpochDay() }.filter { it > goal.startEpochDay }.minOrNull()
            firstDay?.let { GoalEngine.baselineFor(goal.type, readings, it) }
        }
        if (baseline != null && baseline.isFinite()) {
            setGoalBaselineIfMissing(goal.id, baseline)
            reload = true
        }
    }
    // Read back the actual row in case a pause, another import or an erasure won the race.
    return PersonalGoalHistory(if (reload) this.goals.first() else goals, readings)
}

/** Days of check-off history behind [MainUiState.consistencyFlags] and the weekly count. */
internal const val CONSISTENCY_WINDOW_DAYS = 7

/** How many days old the newest reflection may be and still pre-fill tonight's (yesterday's or so). */
internal const val REFLECTION_PREFILL_DAYS = 2

/**
 * Whether Today should offer to turn on reminders. Value first: the offer appears only once a plan
 * is actually on screen, never when permission is already granted, and never after the user has
 * answered it once (the system dialog is one-shot per install — it must not be spent at launch).
 */
internal fun shouldOfferReminders(
    hasActivities: Boolean,
    offerSettled: Boolean,
    permissionGranted: Boolean,
): Boolean = hasActivities && !offerSettled && !permissionGranted

/**
 * A permission prompt completes asynchronously. Keep only the requested change in memory in the
 * activity-scoped ViewModel, never the Activity or a persisted action that could replay later.
 * All requests and permission callbacks start on the main thread.
 */
internal class ReminderChoices(
    private val repository: HealthRepository,
    private val preferences: PreferencesStore,
    private val scheduler: ReminderScheduler,
) {
    private data class Pending(val generation: Long, val apply: suspend () -> Unit)
    private var pending: Pending? = null

    suspend fun setPlanEnabled(enabled: Boolean, requestPermission: () -> Unit) =
        change(enabled, requestPermission, settleOffer = true) {
            preferences.setPlanRemindersEnabled(enabled)
            if (!enabled) scheduler.dismissPlanReminders()
        }

    suspend fun save(reminder: ReminderEntity, requestPermission: () -> Unit) =
        change(reminder.enabled, requestPermission) {
            repository.upsertReminder(reminder)
            scheduler.schedule(reminder)
        }

    private suspend fun change(
        enabled: Boolean,
        requestPermission: () -> Unit,
        settleOffer: Boolean = false,
        apply: suspend () -> Unit,
    ) {
        val generation = repository.erasureGeneration
        repository.writeUnlessErasedSince(generation) {
            if (!preferences.onboardingComplete.first()) return@writeUnlessErasedSince
            pending = null
            if (settleOffer) preferences.setRemindersOfferSettled(true)
            if (enabled && !scheduler.hasNotificationPermission()) {
                if (repository.erasureGeneration != generation) return@writeUnlessErasedSince
                pending = Pending(generation, apply)
                requestPermission()
            } else {
                if (enabled) preferences.setNotificationPermissionDenied(false)
                apply()
            }
        }
    }

    suspend fun onPermissionResult(granted: Boolean) {
        val request = pending ?: return
        pending = null
        repository.writeUnlessErasedSince(request.generation) {
            if (!preferences.onboardingComplete.first()) return@writeUnlessErasedSince
            val allowed = granted && scheduler.hasNotificationPermission()
            preferences.setNotificationPermissionDenied(!allowed)
            if (allowed) request.apply()
        }
    }
}

/**
 * The newest saved reflection's mood — one tap to answer "same as last time". Null when there is
 * none, or when it is more than [REFLECTION_PREFILL_DAYS] before [todayEpochDay]: an answer from
 * weeks ago is not "last time", and pre-selecting it would make saving it a single tap.
 */
internal fun lastReflectionMood(reflections: List<DailyReflection>, todayEpochDay: Long): ReflectionMood? =
    reflections.maxByOrNull { it.dateEpochDay }
        ?.takeIf { todayEpochDay - it.dateEpochDay <= REFLECTION_PREFILL_DAYS }
        ?.mood

/** The shortest a weekly slot is ever trimmed to, however little time a day the user gave. */
internal const val MIN_WEEKLY_SLOT_MINUTES = 10

// Zone 2 copy for a swapped strength slot when the week has no Zone 2 slot to borrow it from —
// the same words the weekly template uses (PlanEngine).
private const val ZONE2_INTENSITY = "Easy conversational pace"
private const val ZONE2_GUIDANCE = "Keep it repeatable."

/**
 * The weekly template works around a won't-do the way the daily plan does (finding SCO-17): with
 * strength training on the user's won't-do list, its slots become Zone 2 sessions. A swapped slot
 * takes the week's own Zone 2 minutes and copy, so a deload week stays a deload week.
 */
internal fun swapAvoidedSessions(plan: WeeklyPlan, constraints: PlanConstraints): WeeklyPlan {
    if (AvoidOption.STRENGTH_TRAINING !in constraints.avoid) return plan
    val zone2 = plan.workouts.firstOrNull { it.type == WorkoutType.ZONE_2 }
    return plan.copy(
        workouts = plan.workouts.map { slot ->
            if (slot.type != WorkoutType.STRENGTH) {
                slot
            } else {
                slot.copy(
                    type = WorkoutType.ZONE_2,
                    minutes = zone2?.minutes ?: slot.minutes,
                    intensity = zone2?.intensity ?: ZONE2_INTENSITY,
                    guidance = zone2?.guidance ?: ZONE2_GUIDANCE,
                )
            }
        },
    )
}

/**
 * Caps every weekly slot at the minutes a day the user said they have — never below
 * [MIN_WEEKLY_SLOT_MINUTES], so a slot stays worth doing. No limit given (null) changes nothing.
 */
internal fun capSlotMinutes(plan: WeeklyPlan, minutesPerDay: Int?): WeeklyPlan {
    val cap = minutesPerDay?.coerceAtLeast(MIN_WEEKLY_SLOT_MINUTES) ?: return plan
    return plan.copy(workouts = plan.workouts.map { if (it.minutes > cap) it.copy(minutes = cap) else it })
}

/** The hour after which the day is done enough to reflect on it. */
internal const val REFLECTION_HOUR = 18

/**
 * Whether to offer the end-of-day reflection. Evening only, only when there was a plan to reflect
 * on, and never twice for the same day — an offer the user has already answered stays answered.
 */
internal fun shouldOfferReflection(
    hourOfDay: Int,
    hasActivities: Boolean,
    alreadyAnsweredToday: Boolean,
    firstDay: Boolean,
): Boolean = hourOfDay >= REFLECTION_HOUR && hasActivities && !alreadyAnsweredToday && !firstDay

/** The workout type a Today training check-off is logged as. */
internal fun workoutTypeFor(category: ActivityCategory): WorkoutType = when (category) {
    ActivityCategory.STRENGTH -> WorkoutType.STRENGTH
    ActivityCategory.MOBILITY, ActivityCategory.RECOVERY -> WorkoutType.MOBILITY
    else -> WorkoutType.ZONE_2 // ZONE2 / MOVEMENT map to easy aerobic work
}

/** Today check-offs in these categories open the exercise debrief, which logs a session. */
internal val DEBRIEF_CATEGORIES = setOf(
    ActivityCategory.ZONE2, ActivityCategory.STRENGTH, ActivityCategory.MOBILITY, ActivityCategory.MOVEMENT,
)

/**
 * Sessions logged on [day] per type. Today and Coach can both log the same real session, so a
 * repeat is flagged before saving — never silently merged or dropped.
 */
internal fun workoutsLoggedOn(logs: List<WorkoutLog>, day: LocalDate): Map<WorkoutType, Int> =
    logs.filter { it.completedAt == day }.groupingBy { it.type }.eachCount()

/**
 * Whether debriefing [activity] would log its type again. Logs explained by today's other
 * checked-off activities don't count: two planned mobility sessions are not a double log, but one
 * also logged from Coach (or an activity checked off twice) is.
 */
internal fun debriefRepeatsLog(
    activity: DailyActivity,
    todayActivities: List<DailyActivity>,
    loggedToday: Map<WorkoutType, Int>,
): Boolean {
    val type = workoutTypeFor(activity.category)
    val otherCheckOffs = todayActivities.count {
        it.id != activity.id && it.status == ActivityStatus.DONE &&
            it.category in DEBRIEF_CATEGORIES && workoutTypeFor(it.category) == type
    }
    return (loggedToday[type] ?: 0) > otherCheckOffs
}

/**
 * Today's verdict, or null while this session's first sync is still in flight — Today shows its
 * loading state, never a guess. Once a sync has settled, success or failure, there is always an
 * answer: with no readiness at all it is Pending(NO_DATA), or Pending(SYNC_FAILED) when the sync
 * failed — a connected user offline is never told they have no data. [readinessToday] must already
 * be carried forward to today, so a snapshot left over from yesterday reads as stale, not as today's.
 */
internal fun todayVerdict(
    settled: Boolean,
    readinessToday: ReadinessSnapshot?,
    strainTarget: StrainZone?,
    syncFailed: Boolean = false,
): MorningVerdict? =
    if (settled) VerdictEngine.verdict(readinessToday, strainTarget, syncFailed = syncFailed) else null

/**
 * When WHOOP data was last imported, for Today's freshness line. Only the CSV import stamps this
 * time, so it is shown only while WHOOP is connected and the data on screen is real — never beside
 * sample data, and never after a disconnect, where it would describe data no longer in use.
 */
internal fun importedAtMillis(lastSyncMillis: Long?, whoopConnected: Boolean, isSample: Boolean): Long? =
    lastSyncMillis?.takeIf { whoopConnected && !isSample }

/**
 * Whether answering the weekly check-in with [decision] completes this week's review. Keep and
 * pause do. Change does not: the review completes when the wizard saves the new goal (a fresh goal
 * is its own check-in), so backing out of the wizard leaves the check-in due.
 */
internal fun completesWeeklyReview(decision: WeeklyDecision): Boolean = decision != WeeklyDecision.CHANGE

/** Logged workout types that count toward a fitness goal's sessions. */
internal val TRAINING_WORKOUTS: Set<WorkoutType> = setOf(WorkoutType.ZONE_2, WorkoutType.STRENGTH)

/** Logged workout types that count toward a recovery goal's sessions. */
internal val RECOVERY_WORKOUTS: Set<WorkoutType> = setOf(WorkoutType.MOBILITY)

/** Today check-offs in these categories count toward a fitness goal's sessions. */
internal val TRAINING_CATEGORIES: Set<ActivityCategory> = setOf(ActivityCategory.ZONE2, ActivityCategory.STRENGTH)

/**
 * Today check-offs in these categories count toward a recovery goal's sessions: mobility, the
 * gentle recovery cards and the sleep wind-down. The "In bed by" anchor is not a session; the
 * count itself leaves it out ([HealthRepository.completedActivitiesByDay]).
 */
internal val RECOVERY_CATEGORIES: Set<ActivityCategory> =
    setOf(ActivityCategory.MOBILITY, ActivityCategory.RECOVERY, ActivityCategory.SLEEP)

/**
 * A habit goal's sessions over today and the six days before, from the two places a session is
 * recorded, each counted per local day: Today check-offs ([checkOffsByDay]) and logged workouts
 * ([loggedByDay]). A debriefed check-off is in both on its day, so each day counts the larger of the
 * two and the seven days are added: a Monday check-off and a Wednesday log are two sessions. Nothing
 * links a log to its check-off, so unrelated same-day sessions from the two sources can be
 * undercounted, and one session recorded on two local days (a debrief saved after midnight, or a
 * Training-week log entered the next day) counts twice.
 */
internal fun habitSessionsThisWeek(checkOffsByDay: Map<Long, Int>, loggedByDay: Map<Long, Int>, todayEpochDay: Long): Int =
    ((todayEpochDay - 6)..todayEpochDay).sumOf { day -> maxOf(checkOffsByDay[day] ?: 0, loggedByDay[day] ?: 0) }

/**
 * A habit goal's sessions in the last seven days, from saved rows: check-offs in [categories] and
 * logged workouts of [types] per local day, combined by [habitSessionsThisWeek]. Nothing is cached,
 * so a restart derives the same count.
 */
internal suspend fun HealthRepository.habitSessionsInWindow(
    categories: Set<ActivityCategory>,
    types: Set<WorkoutType>,
    todayEpochDay: Long,
): Int = habitSessionsThisWeek(
    checkOffsByDay = completedActivitiesByDay(categories, todayEpochDay - 6, todayEpochDay),
    loggedByDay = workoutsByDay(types, todayEpochDay - 6, todayEpochDay),
    todayEpochDay = todayEpochDay,
)

/**
 * Everything needed to put an activity back exactly as it was before a snooze/skip/reschedule.
 * Captured before the write so Undo is a true restore, not a guess at the prior state.
 */
data class UndoToken(
    val activityId: String,
    val previousStatus: ActivityStatus,
    val previousSnoozedUntilMillis: Long? = null,
    val previousScheduledEpochMinute: Long? = null,
    val previousCompletedAtMillis: Long? = null,
    /** Undo means "take it back out": the action added this activity rather than changing it. */
    val removeOnUndo: Boolean = false,
)

/**
 * A one-shot, user-facing message (snackbar). An event rather than UI state: it is delivered once
 * and must not replay on rotation or tab switch. [undo] is present only for reversible actions.
 */
data class UserMessage(
    val textRes: Int,
    val formatArg: String? = null,
    val undo: UndoToken? = null,
)

/** Persistent "your WHOOP data is in" summary derived from the imported cycle table. */
data class WhoopImportInfo(
    val days: Int,
    val firstDayEpoch: Long,
    val lastDayEpoch: Long,
    val importedAtMillis: Long? = null,
)

/** Progress + outcome of a WHOOP CSV import, rendered on the Connections screen. */
data class WhoopImportUiState(
    val inProgress: Boolean = false,
    val summary: WhoopCsvImporter.Summary? = null,
    val failed: Boolean = false,
    /** Files that WERE recognized when the import still failed (e.g. journal-only pick). */
    val failedButRecognized: List<String> = emptyList(),
    val failureMessage: Int? = null,
)

private data class HealthBundle(
    val profile: UserProfileEntity?,
    val rawMetrics: List<MetricEntryEntity>,
    val rawTargets: List<TargetEntity>,
    val rawWorkouts: List<WorkoutSessionEntity>,
    val readings: List<MetricReading>,
    val targets: List<TargetValue>,
    val logs: List<WorkoutLog>,
    val reminders: List<ReminderEntity>,
    val exportText: String = "",
    val planOverrides: List<PlanWorkoutOverrideEntity> = emptyList(),
    val whoopImportInfo: WhoopImportInfo? = null,
    val coach: CoachBundle = CoachBundle(),
    val reflections: List<DailyReflection> = emptyList(),
)

/** Coach-hub state derived from persisted goals/windows + imported cycles. */
data class CoachBundle(
    val activeGoal: Goal? = null,
    val goalProgress: GoalProgress? = null,
    val windows: List<PressureWindow> = emptyList(),
    val weekdayEffects: List<WeekdayEffect> = emptyList(),
    val pausedGoal: Goal? = null,
    val goalBaselines: GoalBaselines = GoalBaselines(),
    val weeklyReviewDue: Boolean = false,
    val planConstraints: PlanConstraints = PlanConstraints(),
    /** Every saved goal and window as stored, for the export (which carries all of them). */
    val goalRows: List<GoalEntity> = emptyList(),
    val windowRows: List<PressureWindowEntity> = emptyList(),
    /** The day of the last weekly goal check-in, for the export; null when there has been none. */
    val lastGoalReviewDay: Long? = null,
)

private data class CheckInBundle(
    val activities: List<DailyActivity>,
    val plan: DailyPlan?,
    val readiness: ReadinessSnapshot?,
    val latestSnapshot: WhoopSnapshot?,
    /** True once this session's first sync has finished (either way); see [todayVerdict]. */
    val syncSettled: Boolean,
    val source: WhoopSource,
    val signedIn: Boolean,
    val signingIn: Boolean,
    val needsReauth: Boolean,
    val sampleConnected: Boolean,
    val liveSyncMillis: Long?,
    val calendarConnected: Boolean,
    val consistencyDays7: Int,
    val consistencyFlags: List<Boolean>,
    val streakFlags: List<Boolean>,
)

@OptIn(ExperimentalCoroutinesApi::class) // flatMapLatest: day-scoped flows re-subscribe at midnight
@HiltViewModel
class MainViewModel @Inject constructor(
    private val repository: HealthRepository,
    private val preferencesStore: PreferencesStore,
    private val metricEngine: MetricEngine,
    private val insightEngine: InsightEngine,
    private val planEngine: PlanEngine,
    private val reviewEngine: ReviewEngine,
    private val reminderScheduler: ReminderScheduler,
    private val dailyPlanSync: DailyPlanSync,
    private val calendarClient: CalendarClient,
    private val availabilityService: AvailabilityService,
    private val whoopAuthManager: WhoopAuthManager,
    private val calendarAuthManager: CalendarAuthManager,
    private val whoopCsvImporter: WhoopCsvImporter,
    private val whoopCycleDao: WhoopCycleDao,
    @param:ApplicationContext private val appContext: Context,
) : ViewModel() {
    private val profilePhotoStore = ProfilePhotoStore(appContext.filesDir)
    private val profilePhotoState = MutableStateFlow(ProfilePhotoUiState())
    private var profilePhotoJob: Job? = null

    /**
     * The local date and time the app is working from, re-read by [readClock]. The day and the hour
     * both come from this one reading, so an evening hour never meets the next day's date.
     */
    private val clockReading = MutableStateFlow(LocalDateTime.now())

    /**
     * The day the app is currently planning. The process routinely outlives local midnight, so
     * this is a flow that is re-read on a ticker rather than a value captured at construction —
     * otherwise Today keeps showing yesterday's plan and check-offs are written to yesterday's row.
     */
    private val todayFlow = clockReading.map { it.toLocalDate().toEpochDay() }.distinctUntilChanged()

    /** The current day for imperative reads/writes; always the live value, never a stale capture. */
    private val today: Long get() = clockReading.value.toLocalDate().toEpochDay()

    /** Day-scoped activity flow that re-subscribes when the date rolls over. */
    private val dailyActivitiesFlow = todayFlow.flatMapLatest { repository.dailyActivities(it) }
    private val projectionEngine = ProjectionEngine()

    /**
     * What the last sync delivered, held as one value so Today never renders a half-applied sync (a
     * new readiness beside the old plan). [settled] turns true once the session's first sync has
     * finished, whether it succeeded or failed; until then there is no verdict to show.
     */
    private data class SyncedDay(
        val plan: DailyPlan? = null,
        val readiness: ReadinessSnapshot? = null,
        val latestSnapshot: WhoopSnapshot? = null,
        val bedtime: BedtimePlan? = null,
        val settled: Boolean = false,
        val source: WhoopSource = WhoopSource.NONE,
        val liveSyncMillis: Long? = null,
    )

    private val synced = MutableStateFlow(SyncedDay())

    /**
     * Tonight's lights-out target from the same inputs the daily sync plans with — last night's
     * wake time, estimated sleep need and debt, and the bed / wake times the user gave — so this
     * card and the plan's sleep anchor agree. The sync's own target wins while it is today's: it is
     * the one today's anchor was built from. An older night never sizes the target (or its debt
     * line); with stale data only the user's own times do. Null until there is enough for a target
     * (never 8 hours).
     */
    val bedtimePlan: StateFlow<BedtimePlan?> = combine(
        synced,
        preferencesStore.planConstraints,
        todayFlow,
    ) { day, constraints, planningDay ->
        day.bedtime?.takeIf { day.plan?.dateEpochDay == planningDay }
            ?: DailyPlanSync.tonightFor(DailyPlanSync.lastNight(day.latestSnapshot, planningDay), constraints)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The latest app-open / pull-to-refresh sync, and the latest CSV import, for erasure to stop. */
    private var refreshJob: Job? = null
    private var authJob: Job? = null
    private val access = MutableStateFlow(LocalAccess.CHECKING)
    internal val localAccess: StateFlow<LocalAccess> = access
    private val erasing get() = access.value != LocalAccess.READY
    private var importJob: Job? = null

    private val syncFailed = MutableStateFlow(false)
    private val reviewRequested = MutableStateFlow(false)
    private val refreshing = MutableStateFlow(false)
    private val whoopImportState = MutableStateFlow<WhoopImportUiState?>(null)

    /** Persistent imported-data summary for the Metrics banner; null when nothing is imported. */
    private val whoopImportInfoFlow = whoopCycleDao.observeImportInfo().map { row ->
        if (row.dayCount == 0 || row.firstDay == null || row.lastDay == null) null
        else WhoopImportInfo(row.dayCount, row.firstDay, row.lastDay, row.importedAtMillis?.takeIf { it > 0 })
    }

    /** The goal-side inputs, folded so the coach combine stays within its five. */
    private data class GoalInputs(
        val goals: List<GoalEntity>,
        val logs: List<WorkoutLog>,
        val lastReviewDay: Long?,
        val constraints: PlanConstraints,
    )

    private val goalInputs = combine(
        repository.goals,
        repository.workoutLogs(),
        preferencesStore.lastGoalReviewDay,
        preferencesStore.planConstraints,
    ) { goals, logs, lastReviewDay, constraints -> GoalInputs(goals, logs, lastReviewDay, constraints) }

    /** Goals + pressure windows + stress patterns for the Coach hub, all reactive. */
    private val coachFlow = combine(
        goalInputs,
        repository.pressureWindows,
        whoopCycleDao.observeRecentCycles(),
        repository.metricReadings(),
        // Completing a calm session must move a stress goal's progress immediately: a one-shot
        // read here would only refresh when some other Coach input happened to change.
        dailyActivitiesFlow,
    ) { inputs, windows, cycles, metrics, _ ->
        val day = today
        val (goalRows, readings) = repository.personalGoalHistory(inputs.goals, metrics, day)
        val goals = goalRows.map { it.toDomain() }
        val activeGoal = goals.firstOrNull { it.status == GoalStatus.ACTIVE }
        val breathworkThisWeek = repository.completedBreathworkCount(day - 6, day)
        CoachBundle(
            activeGoal = activeGoal,
            goalProgress = activeGoal?.let {
                GoalEngine.progress(
                    goal = it,
                    readings = it.progressReadings(readings, day),
                    todayEpochDay = day,
                    breathworkThisWeek = breathworkThisWeek,
                    // Check-offs and logged workouts per day (see habitSessionsThisWeek). These reads are
                    // one-shot: they re-run because goalInputs carries workoutLogs() and the combine carries
                    // dailyActivitiesFlow, so a debrief, a Training-week log, a check-off or an undo shows.
                    trainingSessionsThisWeek = repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, day),
                    recoverySessionsThisWeek = repository.habitSessionsInWindow(RECOVERY_CATEGORIES, RECOVERY_WORKOUTS, day),
                )
            },
            windows = windows.map { it.toDomain() },
            weekdayEffects = StressPatterns.weekdayEffects(
                cycles.sortedBy { it.dateEpochDay }.map { it.toWhoopSnapshot() },
            ),
            // Goals arrive newest first, so the first paused one is the most recent.
            pausedGoal = goals.firstOrNull { it.status == GoalStatus.PAUSED },
            goalBaselines = GoalPlanning.baselines(
                readings = readings,
                logs = inputs.logs,
                calmSessionsLast28Days = repository.completedBreathworkCount(day - 27, day),
                todayEpochDay = day,
            ),
            weeklyReviewDue = GoalPlanning.isWeeklyReviewDue(activeGoal, inputs.lastReviewDay, day),
            planConstraints = inputs.constraints,
            goalRows = goalRows,
            windowRows = windows,
            lastGoalReviewDay = inputs.lastReviewDay,
        )
    }

    /** Transient signals folded into one flow (combine caps at five inputs). */
    private val goalNotice = MutableStateFlow<String?>(null)

    /**
     * One-shot user messages (snackbars). A Channel, not UiState: a snackbar must fire once and
     * never replay when the state flow re-emits on rotation or a tab switch.
     */
    private val _messages = Channel<UserMessage>(Channel.BUFFERED)
    val messages: Flow<UserMessage> = _messages.receiveAsFlow()

    /**
     * The day Today should present the reflection sheet for, or null for no sheet. An answer is
     * saved under this day, even when midnight passes first. Kept out of [MainUiState] so the offer
     * rules stay readable and the uiState combine stays within its five inputs.
     */
    val reflectionDay: StateFlow<Long?> = combine(
        dailyActivitiesFlow,
        repository.reflections,
        preferencesStore.reflectionDismissedDay,
        clockReading.onStart { readClock() }, // back on screen: the last reading may be from last evening
        preferencesStore.firstOpenMillis,
    ) { activities, reflections, dismissedDay, time, firstOpen ->
        val day = time.toLocalDate().toEpochDay()
        val offer = shouldOfferReflection(
            hourOfDay = time.hour,
            hasActivities = activities.isNotEmpty(),
            alreadyAnsweredToday = reflections.any { it.dateEpochDay == day } || dismissedDay == day,
            // Asking "how did today feel?" on the day of onboarding asks about a day spent without us.
            firstDay = firstOpen == null || epochDayOf(firstOpen) == day,
        )
        day.takeIf { offer }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private data class Transients(
        val syncFailed: Boolean,
        val reviewWanted: Boolean,
        val whoopImport: WhoopImportUiState?,
        val goalNotice: String?,
        val refreshing: Boolean,
    )

    private val transientFlags =
        combine(syncFailed, reviewRequested, whoopImportState, goalNotice, refreshing) { s, r, i, g, f ->
            Transients(s, r, i, g, f)
        }

    private val healthBundle = combine(
        repository.profile,
        repository.metrics,
        repository.targets,
        repository.workouts,
        repository.reminders,
    ) { profile, metrics, targets, workouts, reminders ->
        val readings = metrics.map {
            MetricReading(
                type = it.type,
                value = it.value,
                recordedAt = LocalDate.ofEpochDay(it.recordedAtEpochDay),
                note = it.note,
                id = it.id,
            )
        }
        val targetValues = targets.filterNot { it.isDemoTarget() }.map {
            TargetValue(
                metricType = it.metricType,
                minValue = it.minValue,
                maxValue = it.maxValue,
                note = it.note,
            )
        }
        val logs = workouts.map {
            WorkoutLog(
                type = it.type,
                plannedMinutes = it.plannedMinutes,
                completedMinutes = it.completedMinutes,
                rpe = it.rpe,
                painFlag = it.painFlag,
                completedAt = LocalDate.ofEpochDay(it.completedAtEpochDay),
            )
        }
        HealthBundle(
            profile = profile,
            rawMetrics = metrics,
            rawTargets = targets.map { if (it.isDemoTarget()) it.copy(note = "Seed demo target") else it },
            rawWorkouts = workouts,
            readings = readings,
            targets = targetValues,
            logs = logs,
            reminders = reminders,
        )
    }.let { baseFlow ->
        combine(
            baseFlow,
            repository.planOverrides,
            whoopImportInfoFlow,
            coachFlow,
            // All of them, not the recent page: the export carries every reflection, and the
            // weekly review picks its own window out of them.
            repository.allReflections,
        ) { base, overrides, importInfo, coach, reflections ->
            base.copy(
                planOverrides = overrides,
                whoopImportInfo = importInfo,
                coach = coach,
                // A mood this version doesn't know is left out of the review, never a crash; the
                // export below still carries the row as stored.
                reflections = reflections.mapNotNull { row ->
                    ReflectionMood.entries.firstOrNull { it.name == row.mood }
                        ?.let { DailyReflection(row.dateEpochDay, it, row.note) }
                },
                // Export is a privacy control: everything the user saved leaves with it, goals,
                // pressure windows, the wizard's plan settings, reflections and the last weekly
                // check-in included.
                exportText = LocalExportFormatter.format(
                    profile = base.profile,
                    metrics = base.rawMetrics,
                    targets = base.rawTargets,
                    workouts = base.rawWorkouts,
                    planOverrides = overrides,
                    reminders = base.reminders,
                    goals = coach.goalRows,
                    pressureWindows = coach.windowRows,
                    planConstraints = coach.planConstraints,
                    reflections = reflections,
                    lastGoalReviewDay = coach.lastGoalReviewDay,
                ),
            )
        }
    }

    /** The week's active-day count and the two weeks of flags behind the strip and the streaks. */
    private val consistencyFlow = todayFlow.flatMapLatest { day ->
        repository.dailyActivities(day).map {
            repository.consistencyDays(CONSISTENCY_WINDOW_DAYS, day) to
                repository.consistencyFlags(STREAK_WINDOW_DAYS, day)
        }
    }

    private val checkInBundle = combine(
        dailyActivitiesFlow,
        repository.connections,
        synced,
        consistencyFlow,
        combine(whoopAuthManager.connected, whoopAuthManager.connecting) { connected, busy -> connected to busy },
    ) { entities, connections, syncedDay, (consistencyCount, streakBits), (signedIn, busy) ->
        val whoop = connections.firstOrNull { it.provider == IntegrationProvider.WHOOP }
        CheckInBundle(
            activities = entities.map { it.toDomain() },
            plan = syncedDay.plan,
            readiness = syncedDay.readiness,
            latestSnapshot = syncedDay.latestSnapshot,
            syncSettled = syncedDay.settled,
            source = syncedDay.source,
            signedIn = signedIn,
            signingIn = busy,
            needsReauth = whoopAuthManager.isAvailable && !signedIn && !busy &&
                whoop?.status == ConnectionStatus.CONNECTED && whoop.scopes.contains("read:recovery"),
            sampleConnected = whoop?.status == ConnectionStatus.CONNECTED && whoop.scopes == "sample",
            liveSyncMillis = syncedDay.liveSyncMillis,
            calendarConnected = connections.any {
                it.provider == IntegrationProvider.GOOGLE_CALENDAR && it.status == ConnectionStatus.CONNECTED
            },
            consistencyDays7 = consistencyCount,
            // The strip's week is the last seven of the same two weeks: one read, so they never disagree.
            consistencyFlags = streakBits.takeLast(CONSISTENCY_WINDOW_DAYS),
            streakFlags = streakBits,
        )
    }

    /** The small preferences Today reads, bundled so the uiState combine stays within its five inputs. */
    private data class PrefsBundle(
        val onboardingComplete: Boolean,
        val notificationDenied: Boolean,
        val offerSettled: Boolean,
        val planRemindersEnabled: Boolean,
        val morningRevealPlayedDay: Long?,
        /** Calmer theme to wallpaper colours, folded so this combine stays within its five. */
        val display: Pair<Boolean, Boolean>,
    )

    private val prefsBundle = combine(
        preferencesStore.onboardingComplete,
        preferencesStore.notificationPermissionDenied,
        combine(preferencesStore.remindersOfferSettled, preferencesStore.planRemindersEnabled) { settled, enabled ->
            settled to enabled
        },
        preferencesStore.morningRevealPlayedDay,
        combine(preferencesStore.calmerTheme, preferencesStore.wallpaperColours) { calmer, wallpaper ->
            calmer to wallpaper
        },
    ) { onboarding, denied, reminders, revealDay, display ->
        PrefsBundle(onboarding, denied, reminders.first, reminders.second, revealDay, display)
    }

    val uiState: StateFlow<MainUiState> = combine(
        prefsBundle,
        healthBundle,
        checkInBundle,
        transientFlags,
        profilePhotoState,
    ) { prefs, health, checkIn, transients, photo ->
        val onboardingComplete = prefs.onboardingComplete
        val notificationsAvailable = reminderScheduler.hasNotificationPermission()
        val notificationDenied = !notificationsAvailable &&
            (prefs.notificationDenied || prefs.planRemindersEnabled || health.reminders.any { it.enabled })
        val (syncDidFail, reviewWanted, whoopImport, goalNoticeText, refreshBusy) = transients
        val day = today
        val isMockData = checkIn.source == WhoopSource.SAMPLE && health.whoopImportInfo == null
        val visibleReadings = health.readings.forDisplay(sample = isMockData)
        val trendReadings = visibleReadings.forTrends(day)
        // A pending lab can be opened and edited even without a numeric reading.
        val latest = latestReadings(visibleReadings.forAssessments(day))
        val targetMap = health.targets.associateBy(TargetValue::metricType)
        // Assess only values the engine considers valid: one out-of-range persisted row
        // (e.g. from an imported export) must never be able to crash the whole UI state.
        val assessments = latest
            .filter { metricEngine.validate(it.type, it.value) }
            .map { metricEngine.assess(it, targetMap[it.type]) }
        // The weekly template, in order: won't-dos swapped out, goal emphasis (extra Zone-2 volume
        // for a weight goal), the minutes-a-day cap, then the user's own per-slot edits — last, so a
        // minute changed on the Training screen shows exactly as entered. The recovery-gated daily
        // engine still owns the intensity floor.
        val modifiers = GoalEngine.planModifiers(health.coach.activeGoal, health.coach.windows)
        val constraints = health.coach.planConstraints
        val plan = applyPlanOverrides(
            capSlotMinutes(
                applyGoalEmphasis(swapAvoidedSessions(planEngine.defaultPlan(health.logs), constraints), modifiers),
                constraints.minutesPerDay,
            ),
            health.planOverrides,
        )
        // No sessions logged yet means there is no week to review — hand the UI null so it shows
        // the designed empty state instead of a fabricated "Adherence 0%" the user never earned.
        val review = health.logs.takeIf { logs ->
            logs.any { it.completedAt.toEpochDay() in (day - 6)..day }
        }?.let { logs ->
            reviewEngine.summarize(
                health.readings.forDisplay(sample = false).forTrends(day), logs,
                referenceDate = LocalDate.ofEpochDay(day), reflections = health.reflections,
            )
        }
        val offTarget = assessments.filter { a ->
            a.targetStatus == TargetStatus.ABOVE_PERSONAL_TARGET || a.targetStatus == TargetStatus.BELOW_PERSONAL_TARGET
        }.map { it.reading.type }.toSet()
        // Today's verdict and its "why": built only from a sync that has settled, against today.
        // After a failed sync past midnight the cached snapshot is yesterday's — carried forward it
        // reads as stale (Pending), and yesterday's plan lends it no strain target.
        val readinessToday = checkIn.readiness?.let { DailyPlanSync.carryForward(it, day) }
        // The sync always plans under the day it ran for, so a plan from any other day is not today's.
        val planToday = checkIn.plan?.takeIf { it.dateEpochDay == day }
        val signals = SignalEngine.signals(trendReadings)
        // Only today's night is "last night": an older snapshot (lagging sync, old import) is not.
        val lastNight = DailyPlanSync.lastNight(checkIn.latestSnapshot, day)
        val sleptHours = lastNight?.sleepDurationHours
        // WHOOP's own need when the data has it, else the estimate — the same need tonight's target uses.
        val sleepNeedHours = SleepNeed.forSnapshot(lastNight)
        val verdict = todayVerdict(checkIn.syncSettled, readinessToday, planToday?.strainTarget, syncFailed = syncDidFail)
        MainUiState(
            onboardingComplete = onboardingComplete,
            notificationDenied = notificationDenied,
            notificationsAvailable = notificationsAvailable,
            planRemindersEnabled = prefs.planRemindersEnabled,
            // Ask for reminders only once the plan has proved its worth on screen — never at
            // launch, and never again once the user has answered either way.
            showRemindersOffer = shouldOfferReminders(
                hasActivities = checkIn.activities.isNotEmpty(),
                offerSettled = prefs.offerSettled,
                permissionGranted = notificationsAvailable,
            ),
            profile = health.profile,
            userAgeYears = health.profile?.birthYear?.let { java.time.Year.now().value - it }?.takeIf { it in 13..100 },
            offTargetMetrics = offTarget,
            readings = visibleReadings,
            assessments = assessments,
            insights = insightEngine.generate(assessments),
            weeklyPlan = plan,
            review = review,
            reminders = health.reminders,
            // Exported text must carry the same provenance as the screens that show it.
            exportText = if (health.readings.any { it.isSampleReading }) {
                appContext.getString(R.string.privacy_export_sample_line) + "\n" + health.exportText
            } else {
                health.exportText
            },
            todayActivities = checkIn.activities,
            workoutsLoggedToday = workoutsLoggedOn(health.logs, LocalDate.ofEpochDay(today)),
            planHeadline = checkIn.plan?.headline ?: "",
            readinessBand = checkIn.readiness?.band,
            recoveryScore = checkIn.readiness?.recoveryScore,
            readinessNotes = checkIn.readiness?.trendNotes.orEmpty(),
            signals = signals,
            planSafetyBanner = checkIn.plan?.safetyBanner,
            whoopIsMock = isMockData,
            whoopConnected = checkIn.signedIn || health.whoopImportInfo != null || (isMockData && checkIn.sampleConnected),
            whoopSource = checkIn.source,
            whoopSignInAvailable = whoopAuthManager.isAvailable,
            whoopSignedIn = checkIn.signedIn,
            whoopConnecting = checkIn.signingIn,
            whoopNeedsReauth = checkIn.needsReauth,
            calendarConnected = checkIn.calendarConnected,
            calendarIsStub = calendarClient.isStub,
            syncFailed = syncDidFail,
            consistencyDays7 = checkIn.consistencyDays7,
            requestReview = reviewWanted,
            consistencyFlags = checkIn.consistencyFlags,
            streakFlags = checkIn.streakFlags,
            isRefreshing = refreshBusy,
            whoopImport = whoopImport,
            whoopImportInfo = health.whoopImportInfo,
            activeGoal = health.coach.activeGoal,
            goalProgress = health.coach.goalProgress,
            goalNotice = goalNoticeText,
            pressureWindows = health.coach.windows,
            weekdayEffects = health.coach.weekdayEffects,
            // Locale-invariant: parsing a stored value into an enum must not vary with the
            // device locale (Turkish dotted/dotless i would break default-locale mapping).
            userSexAtBirth = when (health.profile?.sexAtBirth?.uppercase(java.util.Locale.ROOT)) {
                "FEMALE" -> SexAtBirth.FEMALE
                "MALE" -> SexAtBirth.MALE
                else -> SexAtBirth.UNSPECIFIED
            },
            projections = projectionEngine.project(
                restingHeartRate = checkIn.readiness?.restingHeartRate
                    ?: latestValue(trendReadings, MetricType.RESTING_HEART_RATE),
                hrvMs = checkIn.readiness?.hrvMs ?: latestValue(trendReadings, MetricType.HRV_RMSSD),
                recoveryScore = checkIn.readiness?.recoveryScore
                    ?: latestValue(trendReadings, MetricType.RECOVERY_SCORE)?.toInt(),
                consistencyDays7 = checkIn.consistencyDays7,
            ),
            verdict = verdict,
            whyToday = verdict?.let {
                WhyTodayEngine.explain(
                    readinessToday, it, planToday, signals, sleptHours, sleepNeedHours,
                    signInAvailable = whoopAuthManager.isAvailable, signedIn = checkIn.signedIn,
                )
            },
            strainTarget = planToday?.strainTarget,
            planHasCheckIn = planToday?.activities.orEmpty().any { it.ruleId == RuleIds.CLINICIAN_REFERRAL },
            sleptHours = sleptHours,
            sleepNeedHours = sleepNeedHours,
            contextEpochDay = day,
            dataThroughEpochDay = checkIn.readiness?.cycleEpochDay,
            lastSyncedAtMillis = when (checkIn.source) {
                WhoopSource.LIVE -> checkIn.liveSyncMillis
                WhoopSource.IMPORT -> health.whoopImportInfo?.importedAtMillis
                else -> null
            },
            morningRevealPlayedForDay = prefs.morningRevealPlayedDay,
            observedBedMinute = checkIn.latestSnapshot?.bedMinuteOfDay,
            observedWakeMinute = checkIn.latestSnapshot?.wakeMinuteOfDay,
            planConstraints = health.coach.planConstraints,
            // Goals anchor to the user's own average; sample data is nobody's average, so the
            // wizard falls back to its labelled "still learning" defaults instead.
            goalBaselines = health.coach.goalBaselines,
            pausedGoal = health.coach.pausedGoal,
            weeklyReviewDue = health.coach.weeklyReviewDue,
            calmerTheme = prefs.display.first,
            wallpaperColours = prefs.display.second,
            lastReflectionMood = lastReflectionMood(health.reflections, day),
            profilePhoto = photo,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MainUiState(initializing = true))

    private fun latestValue(readings: List<MetricReading>, type: MetricType): Double? =
        readings.filter { it.type == type && it.value != null }.maxByOrNull { it.recordedAt }?.value

    init {
        openLocalData()
        viewModelScope.launch {
            dailyPlanSync.backgroundUpdates.collect { update ->
                if (update.day == today && update.outcome.isCurrent(repository, update.erasureGeneration)) {
                    publishDay(update.outcome)
                }
            }
        }
        // Watch the clock while the app is alive, so the evening offer can appear and local midnight
        // is noticed. Without this the Today tab serves yesterday until the process is killed.
        viewModelScope.launch {
            while (true) {
                delay(60_000)
                readClock()
            }
        }
    }

    /** Re-reads the clock. On a new day the day-scoped flows re-subscribe and its plan is built. */
    private fun readClock() {
        val previousDay = today
        clockReading.value = LocalDateTime.now()
        if (today != previousDay) loadToday()
    }

    /**
     * Run the shared daily sync ([DailyPlanSync] — same path the background worker uses). A failed
     * sync (offline, expired token) never crashes or wipes the last-known plan — it just sets
     * [syncFailed] so the UI can say so quietly.
     */
    fun loadToday() {
        if (erasing || refreshJob?.isActive == true) return
        val generation = repository.erasureGeneration
        refreshJob = viewModelScope.launch {
            // All of it inside the try: erasure cancels this job, and a cancel that lands in the
            // first-open write must still take the pull-to-refresh spinner down.
            try {
                if (!preferencesStore.onboardingComplete.first()) return@launch
                refreshing.value = true
                repository.writeUnlessErasedSince(generation) {
                    preferencesStore.recordFirstOpenIfNeeded(System.currentTimeMillis())
                    if (!preferencesStore.demoSeedCompleted.first()) {
                        if (!whoopAuthManager.isAvailable && preferencesStore.sampleDataEnabled.first()) {
                            repository.seedIfEmpty()
                        }
                        preferencesStore.setDemoSeedCompleted(true)
                    }
                    if (generation == repository.erasureGeneration) reminderScheduler.ensureDailyWork()
                } ?: return@launch
                refreshPlan(forceReseed = false, erasureGeneration = generation)
            } finally {
                refreshing.value = false
            }
        }
    }

    /**
     * [erasureGeneration] is the store's erasure count when this refresh's work began (an import
     * passes the one it started under). If all data is erased meanwhile, nothing is written or shown.
     */
    private suspend fun refreshPlan(forceReseed: Boolean, erasureGeneration: Long = repository.erasureGeneration) {
        val day = today
        val outcome = dailyPlanSync.sync(day, forceReseed = forceReseed, erasureGeneration = erasureGeneration)
        // Erased while this ran: what it fetched is the data the user just deleted, and erasure has
        // already reset what Today shows — publishing now would draw it back on screen.
        if (erasedSince(erasureGeneration, outcome)) return
        reminderScheduler.updateMorningWork(outcome, day, erasureGeneration, repository, preferencesStore, whoopAuthManager)
        // Pressure-window nudges come from windows the user declared locally — they owe nothing to
        // WHOOP, so an offline sync must not silently disarm them.
        schedulePressureNudges(erasureGeneration)
        // Again after that suspension; nothing below suspends before the state is published.
        if (erasedSince(erasureGeneration, outcome)) return
        publishDay(outcome)
        runCatching { NextActivityWidget().updateAll(appContext) }
    }

    private fun publishDay(outcome: DailyPlanSync.Outcome) {
        outcome.replacedReminderIds.forEach(reminderScheduler::cancelActivityReminder)
        if (outcome.clearedPreviousPlan) synced.value = SyncedDay(settled = true)
        if (outcome.failed) {
            syncFailed.value = true
            // Settled all the same, keeping the last-known day: a failed first sync with nothing
            // cached reads as "couldn't reach WHOOP" (Pending SYNC_FAILED) — never as "no data
            // yet", never as a verdict and never as endless loading.
            synced.update { it.copy(settled = true, plan = outcome.plan ?: it.plan) }
            return
        }
        syncFailed.value = outcome.liveFailed
        synced.value = SyncedDay(
            plan = outcome.plan,
            readiness = outcome.readiness,
            latestSnapshot = outcome.latestSnapshot,
            bedtime = outcome.bedtime,
            source = outcome.source,
            liveSyncMillis = if (outcome.source == WhoopSource.LIVE && outcome.latestSnapshot != null)
                System.currentTimeMillis() else null,
            settled = true,
        )
    }

    private fun erasedSince(generation: Long, outcome: DailyPlanSync.Outcome): Boolean =
        !outcome.isCurrent(repository, generation)

    /**
     * Arms today's pre-window breathwork nudges (5 minutes before each declared high-pressure
     * window). Past times and quiet hours are filtered by the scheduler; re-arming replaces the
     * previous one-shot for the same window, so re-syncing never duplicates.
     *
     * [erasureGeneration] is the store's erasure count when the caller's work began. Once an
     * erasure has begun since, nothing is armed: a nudge carries the window's label, which the user
     * just deleted, and WorkManager would keep it past the erasure.
     */
    private suspend fun schedulePressureNudges(erasureGeneration: Long) {
        val windows = repository.pressureWindows.first().map { it.toDomain() }
        if (windows.isEmpty()) return
        val zone = ZoneId.systemDefault()
        val date = LocalDate.now()
        for (window in StressPatterns.windowsForDay(windows, date)) {
            // Right before each enqueue, after the suspension above. Erasure marks itself on this
            // same main thread, so it cannot begin between this check and the enqueue.
            if (repository.erasureGeneration != erasureGeneration) return
            val trigger = date.atTime(LocalTime.ofSecondOfDay(StressPatterns.nudgeMinuteFor(window) * 60L))
                .atZone(zone).toInstant().toEpochMilli()
            reminderScheduler.scheduleActivityReminder(
                activityId = "pressure-${window.id}",
                triggerAtMillis = trigger,
            )
        }
    }

    /**
     * Imports a WHOOP CSV export picked by the user, then rebuilds today's plan from the real
     * data (completed check-ins are kept; pending sample-driven items are replaced).
     */
    fun importWhoopCsv(uris: List<Uri>) {
        if (erasing || uris.isEmpty() || authJob?.isActive == true || whoopAuthManager.connecting.value) return
        if (whoopImportState.value?.inProgress == true) return // one import at a time
        importJob = viewModelScope.launch {
            val generation = repository.erasureGeneration
            whoopImportState.value = WhoopImportUiState(inProgress = true)
            // Reading the files can take seconds on a slow or cloud-backed provider, so it holds no
            // lock and an erasure never waits on it. Only the write runs under the store lock, so it
            // never interleaves with an erasure; one that lands first means it never writes at all.
            val result = whoopCsvImporter.read(uris).fold(
                onSuccess = { staged ->
                    repository.writeUnlessErasedSince(generation) { whoopCsvImporter.persist(staged) }
                },
                onFailure = { Result.failure<WhoopCsvImporter.Summary>(it) },
            )
            if (result == null) {
                whoopImportState.value = null
                return@launch
            }
            result
                .onSuccess { summary ->
                    // A first import starts the same daily flow as other welcome choices.
                    // Until the selected files are saved, cancellation and errors stay on welcome.
                    if (!preferencesStore.onboardingComplete.first()) {
                        repository.writeUnlessErasedSince(generation) {
                            finishWelcome(sample = false)
                        } ?: return@launch
                        loadToday()
                    } else if (summary.days > 0) {
                        refreshAfterSourceChange(generation)
                    }
                    // Erased meanwhile: the summary would describe data that no longer exists.
                    whoopImportState.value =
                        if (repository.erasureGeneration == generation) WhoopImportUiState(summary = summary) else null
                }
                .onFailure { failure ->
                    whoopImportState.value = WhoopImportUiState(
                        failed = true,
                        failureMessage = when (failure) {
                            is WhoopCsvImporter.ImportError.TooLarge -> R.string.connections_import_too_large
                            is WhoopCsvImporter.ImportError.Unreadable -> R.string.connections_import_unreadable
                            is WhoopCsvImporter.ImportError -> null
                            else -> R.string.connections_import_not_saved
                        },
                        failedButRecognized = (failure as? WhoopCsvImporter.ImportError.NoUsableData)
                            ?.recognized ?: emptyList(),
                    )
                }
        }
    }

    fun dismissWhoopImportResult() {
        whoopImportState.value = null
    }

    // --- Coach hub: goals, pressure windows, demographics ---

    /**
     * Validates and saves a goal. A too-aggressive ask is never refused — GoalEngine
     * counter-offers the nearest safe version, which is what gets saved, and [MainUiState.goalNotice]
     * explains the adjustment. Any active or paused goal is retired (one primary goal at a time).
     */
    fun saveGoal(type: GoalType, targetValue: Double, weeks: Int) {
        viewModelScope.launch {
            persistGoal(type, targetValue, weeks) { adjustedWhy ->
                adjustedWhy ?: "Goal set. The weekly plan now leans toward it."
            }
        }
    }

    /**
     * The goal wizard's finish: the user's constraints are saved first, then the goal through the
     * same validated path as [saveGoal]. The baseline is the goal metric's own recent average
     * ([GoalEngine.baselineFor]), not the wizard's display anchor. Today's plan is left as it is —
     * reseeding would throw away check-offs — so the notice says the plan leans in from tomorrow.
     */
    fun startGoalPlan(preset: GoalPreset, targetValue: Double, weeks: Int, constraints: PlanConstraints) {
        viewModelScope.launch {
            preferencesStore.setPlanConstraints(constraints)
            val saved = persistGoal(preset.goalType, targetValue, weeks) { adjustedWhy ->
                adjustedWhy?.let { appContext.getString(R.string.vm_goal_plan_started_adjusted, it) }
                    ?: appContext.getString(R.string.vm_goal_plan_started)
            }
            // A fresh goal is its own check-in: the next weekly review is a week from today.
            if (saved) preferencesStore.setLastGoalReviewDay(today)
        }
    }

    /** Plan settings edited outside the wizard (time a day, limits, sleep window, won't-dos). */
    fun savePlanConstraints(constraints: PlanConstraints) {
        viewModelScope.launch { preferencesStore.setPlanConstraints(constraints) }
    }

    /**
     * The weekly keep / change / pause check-in. Keep and pause confirm with a kind snackbar and
     * complete this week's review. Change only hands over to the wizard the UI opens: the review
     * completes when [startGoalPlan] saves the new goal, so backing out of the wizard leaves the
     * check-in due ([completesWeeklyReview]). A missed week is a goal-design problem, never the user's.
     */
    fun recordWeeklyDecision(decision: WeeklyDecision) {
        viewModelScope.launch {
            when (decision) {
                WeeklyDecision.KEEP -> _messages.send(UserMessage(textRes = R.string.vm_weekly_kept))
                WeeklyDecision.PAUSE -> {
                    val active = repository.goals.first().firstOrNull { it.status == GoalStatus.ACTIVE }
                    if (active != null) {
                        repository.updateGoalStatus(active.id, GoalStatus.PAUSED)
                        _messages.send(UserMessage(textRes = R.string.vm_weekly_paused))
                    }
                }
                WeeklyDecision.CHANGE -> Unit
            }
            if (completesWeeklyReview(decision)) preferencesStore.setLastGoalReviewDay(today)
        }
    }

    /** Brings a paused goal back as the one primary goal; any other active goal is retired. */
    fun resumeGoal(id: String) {
        viewModelScope.launch {
            val goals = repository.goals.first()
            if (goals.none { it.id == id }) return@launch
            goals.filter { it.status == GoalStatus.ACTIVE && it.id != id }
                .forEach { repository.updateGoalStatus(it.id, GoalStatus.ABANDONED) }
            repository.updateGoalStatus(id, GoalStatus.ACTIVE)
            preferencesStore.setLastGoalReviewDay(today)
            _messages.send(UserMessage(textRes = R.string.vm_goal_resumed))
        }
    }

    /** The morning reveal has played for [cycleEpochDay]'s verdict; it never replays for that day. */
    fun markMorningRevealPlayed(cycleEpochDay: Long) {
        viewModelScope.launch { preferencesStore.setMorningRevealPlayedDay(cycleEpochDay) }
    }

    /**
     * Validates and saves a goal as the one primary goal; false when it was refused outright. A
     * too-aggressive ask is saved as GoalEngine's nearest safe counter-offer, and any ACTIVE or
     * PAUSED goal is retired. [notice] turns the counter-offer's explanation (null when the ask
     * was saved as-is) into the confirmation copy.
     */
    private suspend fun persistGoal(
        type: GoalType,
        targetValue: Double,
        weeks: Int,
        notice: (adjustedWhy: String?) -> String,
    ): Boolean {
        val day = today
        val requested = Goal(
            id = java.util.UUID.randomUUID().toString(),
            type = type,
            targetValue = targetValue,
            baselineValue = GoalEngine.baselineFor(type, repository.metricReadings().first().forDisplay(sample = false).forTrends(day), day),
            startEpochDay = day,
            targetEpochDay = day + weeks * 7L,
        )
        val (toSave, adjustedWhy) = when (val v = GoalEngine.validate(requested)) {
            is GoalValidation.Ok -> v.goal to null
            is GoalValidation.Adjusted -> v.adjusted to v.why
            is GoalValidation.Invalid -> {
                goalNotice.value = v.why
                return false
            }
        }
        repository.goals.first()
            .filter { it.status == GoalStatus.ACTIVE || it.status == GoalStatus.PAUSED }
            .forEach { repository.updateGoalStatus(it.id, GoalStatus.ABANDONED) }
        repository.upsertGoal(toSave.toEntity())
        goalNotice.value = notice(adjustedWhy)
        return true
    }

    fun abandonGoal(id: String) {
        viewModelScope.launch { repository.updateGoalStatus(id, GoalStatus.ABANDONED) }
    }

    fun dismissGoalNotice() {
        goalNotice.value = null
    }

    fun addPressureWindow(daysOfWeekMask: Int, startMinuteOfDay: Int, endMinuteOfDay: Int, label: String) {
        if (daysOfWeekMask == 0 || endMinuteOfDay <= startMinuteOfDay) return
        viewModelScope.launch {
            val generation = repository.erasureGeneration
            repository.upsertPressureWindow(
                PressureWindow(
                    id = java.util.UUID.randomUUID().toString(),
                    daysOfWeekMask = daysOfWeekMask,
                    startMinuteOfDay = startMinuteOfDay,
                    endMinuteOfDay = endMinuteOfDay,
                    label = label.trim(),
                ).toEntity(),
            )
            schedulePressureNudges(generation)
        }
    }

    fun removePressureWindow(id: String) {
        viewModelScope.launch {
            repository.writeUnlessErasedSince(repository.erasureGeneration) {
                repository.deletePressureWindow(id)
                reminderScheduler.cancelActivityReminder("pressure-$id")
            }
        }
    }

    fun updateDemographics(ageYears: Int?, sexAtBirth: SexAtBirth) {
        editProfile { current ->
            current.copy(
                birthYear = ageYears?.takeIf { it in 13..100 }?.let { java.time.Year.now().value - it }
                    ?: current.birthYear,
                sexAtBirth = sexAtBirth.takeUnless { it == SexAtBirth.UNSPECIFIED }?.name,
            )
        }
    }

    fun updateProfile(name: String, heightCm: Double?, ageYears: Int?, sexAtBirth: SexAtBirth) {
        editProfile { current ->
            current.copy(
                displayName = name.trim().ifEmpty { "You" },
                heightCm = heightCm?.takeIf { it.isFinite() && it > 0.0 },
                birthYear = ageYears?.takeIf { it in 13..100 }?.let { java.time.Year.now().value - it },
                sexAtBirth = sexAtBirth.takeUnless { it == SexAtBirth.UNSPECIFIED }?.name,
                updatedAtMillis = System.currentTimeMillis(),
            )
        }
    }

    private fun editProfile(change: (UserProfileEntity) -> UserProfileEntity) {
        if (erasing) return
        val generation = repository.erasureGeneration
        viewModelScope.launch {
            repository.writeUnlessErasedSince(generation) {
                val current = repository.profile.first() ?: UserProfileEntity()
                repository.upsertProfile(change(current))
            }
        }
    }

    /** Called under the repository's erasure guard. Leave previously saved details intact. */
    private suspend fun finishWelcome(sample: Boolean) {
        if (repository.profile.first() == null) repository.upsertProfile(UserProfileEntity())
        preferencesStore.finishWelcome(sample, System.currentTimeMillis())
    }

    fun completeOnboarding(sample: Boolean) {
        if (erasing || importJob?.isActive == true || (sample && whoopAuthManager.isAvailable)) return
        val generation = repository.erasureGeneration
        viewModelScope.launch {
            repository.writeUnlessErasedSince(generation) {
                finishWelcome(sample)
            } ?: return@launch
            whoopImportState.value = null
            loadToday()
        }
    }

    /** You → Display: the calmer colour scheme (it also stills rememberReducedMotion motion). */
    fun setCalmerTheme(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setCalmerTheme(enabled) }
    }

    /** You → Display: colours from the wallpaper on Android 12+. */
    fun setWallpaperColours(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setWallpaperColours(enabled) }
    }

    private val reminderChoices = ReminderChoices(repository, preferencesStore, reminderScheduler)

    fun onNotificationPermissionResult(granted: Boolean) {
        viewModelScope.launch { reminderChoices.onPermissionResult(granted) }
    }

    fun setPlanRemindersEnabled(enabled: Boolean, requestPermission: () -> Unit) {
        viewModelScope.launch { reminderChoices.setPlanEnabled(enabled, requestPermission) }
    }

    fun saveReminder(reminder: ReminderEntity, requestPermission: () -> Unit) {
        viewModelScope.launch { reminderChoices.save(reminder, requestPermission) }
    }

    /** Saves the reflection for [day], the [reflectionDay] offered. Overwrites that day's earlier answer. */
    fun saveReflection(day: Long, mood: ReflectionMood, note: String) {
        viewModelScope.launch { repository.saveReflection(day, mood, note) }
    }

    /** "Not tonight" — no reflection is stored, and [day] is not offered again. */
    fun dismissReflection(day: Long) {
        viewModelScope.launch { preferencesStore.setReflectionDismissedDay(day) }
    }

    fun addMetric(type: MetricType, rawValue: String, note: String): Boolean {
        val value = rawValue.toDoubleOrNull()
        if (!metricEngine.validate(type, value)) return false
        viewModelScope.launch { repository.addMetric(type, value, HealthRepository.manualNote(note)) }
        return true
    }

    fun updateMetric(id: Long, type: MetricType, rawValue: String, note: String): Boolean {
        val value = rawValue.toDoubleOrNull()
        if (!metricEngine.validate(type, value)) return false
        viewModelScope.launch { repository.updateMetric(id, type, value, note) }
        return true
    }

    fun completeWorkout(type: WorkoutType, planned: Int, completed: Int, rpe: Int, pain: Boolean) {
        recordWorkout(WorkoutLog(type, planned, completed, rpe, pain))
    }

    /**
     * Exercise-tracking debrief after checking off a training activity: logs a workout session
     * (actual minutes, RPE, pain flag) that the adaptive rules already consume — pain or high RPE
     * deloads next week's plan, closing the coach→do→adapt loop.
     */
    fun logExerciseDebrief(activity: DailyActivity, actualMinutes: Int, rpe: Int, pain: Boolean) {
        recordWorkout(
            WorkoutLog(
                type = workoutTypeFor(activity.category),
                plannedMinutes = activity.estimatedMinutes,
                completedMinutes = actualMinutes.coerceIn(1, 300),
                rpe = rpe.coerceIn(1, 10),
                painFlag = pain,
            )
        )
    }

    /** Both log paths must reflect a gentler plan even when the device cannot reach WHOOP. */
    private fun recordWorkout(log: WorkoutLog) {
        if (erasing) return
        val generation = repository.erasureGeneration
        viewModelScope.launch {
            val current = synced.value
            val revised = dailyPlanSync.logWorkout(log, generation, current.readiness, current.latestSnapshot) ?: return@launch
            val day = log.completedAt.toEpochDay()
            if (!revised.isCurrent(repository, generation) || day != today) return@launch
            // This is a local change. Keep the original data source, sync timestamp and verdict.
            synced.update { it.copy(plan = revised.plan, bedtime = revised.bedtime) }
            revised.replacedReminderIds.forEach(reminderScheduler::cancelActivityReminder)
            reminderScheduler.updateMorningWork(
                revised, day, generation, repository, preferencesStore, whoopAuthManager, preserveRetry = true,
            )
            runCatching { NextActivityWidget().updateAll(appContext) }
        }
    }

    fun savePlanMinutes(slotKey: String, minutes: Int) {
        viewModelScope.launch { repository.savePlanOverride(slotKey, minutes) }
    }

    // --- Daily check-in actions ---
    fun completeActivity(id: String) {
        viewModelScope.launch {
            resolveActivity(id, ActivityStatus.DONE)
            maybeRequestReview()
        }
    }

    /** Serialize with delivery: a worker either posts first and is dismissed, or sees a resolved row. */
    private suspend fun resolveActivity(id: String, status: ActivityStatus) {
        repository.writeUnlessErasedSince(repository.erasureGeneration) {
            val completedAt = if (status == ActivityStatus.DONE) System.currentTimeMillis() else null
            repository.updateActivityStatus(id, status, completedAtMillis = completedAt)
            reminderScheduler.cancelActivityReminder(id)
        }
    }

    /**
     * In-app review: only at a positive moment (finished today's whole plan), only after a week of
     * use, and at most every 90 days. Never after an error state.
     */
    private suspend fun maybeRequestReview() {
        val activities = repository.dailyActivities(today).first().map { it.toDomain() }
        val planFinished = activities.isNotEmpty() &&
            activities.any { it.status == ActivityStatus.DONE } &&
            activities.all { it.status == ActivityStatus.DONE || it.status == ActivityStatus.SKIPPED }
        if (!planFinished || syncFailed.value) return
        val now = System.currentTimeMillis()
        val firstOpen = preferencesStore.firstOpenMillis.first() ?: now
        val lastPrompt = preferencesStore.lastReviewPromptMillis.first() ?: 0L
        val week = 7L * 24 * 60 * 60 * 1000
        val ninetyDays = 90L * 24 * 60 * 60 * 1000
        if (now - firstOpen >= week && now - lastPrompt >= ninetyDays) {
            reviewRequested.value = true
        }
    }

    /** Called after the Play review flow has been launched (or declined by the system). */
    fun onReviewPromptShown() {
        reviewRequested.value = false
        viewModelScope.launch { preferencesStore.setLastReviewPromptMillis(System.currentTimeMillis()) }
    }

    fun uncompleteActivity(id: String) {
        viewModelScope.launch { repository.updateActivityStatus(id, ActivityStatus.PLANNED) }
    }

    fun snoozeActivity(id: String, minutes: Int = 60) {
        val activity = uiState.value.todayActivities.firstOrNull { it.id == id }
        viewModelScope.launch {
            val wakeAtMillis = System.currentTimeMillis() + minutes * 60_000L
            repository.updateActivityStatus(id, ActivityStatus.SNOOZED, snoozedUntilMillis = wakeAtMillis)
            // Snooze means "remind me later", so schedule the later.
            if (activity != null) {
                reminderScheduler.scheduleActivityReminder(
                    activity.copy(status = ActivityStatus.SNOOZED, snoozedUntilMillis = wakeAtMillis),
                )
                _messages.send(
                    UserMessage(
                        textRes = R.string.snackbar_snoozed_until,
                        formatArg = clockLabel(wakeAtMillis),
                        undo = activity.undoToken(),
                    ),
                )
            }
        }
    }

    fun skipActivity(id: String) {
        val activity = uiState.value.todayActivities.firstOrNull { it.id == id }
        viewModelScope.launch {
            resolveActivity(id, ActivityStatus.SKIPPED)
            if (activity != null) {
                _messages.send(
                    UserMessage(
                        textRes = R.string.snackbar_skipped,
                        formatArg = activity.title,
                        undo = activity.undoToken(),
                    ),
                )
            }
        }
    }

    /**
     * Puts a suggested action into today's plan — the step that turns an insight into something
     * done. Confirms with a snackbar whose Undo takes it back out.
     */
    fun addAction(action: SuggestedAction, metric: MetricType) {
        val activity = ActionPlaybook.toActivity(action, metric, today)
        viewModelScope.launch {
            repository.addActivity(activity, today)
            _messages.send(
                UserMessage(
                    textRes = R.string.snackbar_added_to_plan,
                    formatArg = action.title,
                    undo = UndoToken(activity.id, ActivityStatus.PLANNED, removeOnUndo = true),
                ),
            )
        }
    }

    /** The state an activity was in before the current action, for a true Undo restore. */
    private fun DailyActivity.undoToken() = UndoToken(
        activityId = id,
        previousStatus = status,
        previousSnoozedUntilMillis = snoozedUntilMillis,
        previousScheduledEpochMinute = scheduledEpochMinute,
        previousCompletedAtMillis = completedAtMillis,
    )

    /**
     * Puts an activity back exactly as it was and disarms any reminder the undone action armed.
     * Reversibility is a product requirement: snooze/skip/reschedule are one tap from a menu.
     */
    fun undoActivityAction(token: UndoToken) {
        viewModelScope.launch {
            val generation = repository.erasureGeneration
            repository.writeUnlessErasedSince(generation) {
                reminderScheduler.cancelActivityReminder(token.activityId)
                if (token.removeOnUndo) {
                    repository.removeActivity(token.activityId)
                    return@writeUnlessErasedSince
                }
                repository.updateActivityStatus(
                    id = token.activityId,
                    status = token.previousStatus,
                    completedAtMillis = token.previousCompletedAtMillis,
                    snoozedUntilMillis = token.previousSnoozedUntilMillis,
                    scheduledEpochMinute = token.previousScheduledEpochMinute,
                )
                // Restoring a future snooze or time slot restores its reminder, too.
                val restored = repository.activitiesForDay(today).firstOrNull { it.id == token.activityId }
                if (restored != null && generation == repository.erasureGeneration) {
                    reminderScheduler.scheduleActivityReminder(restored)
                }
            }
        }
    }

    private fun epochDayOf(epochMillis: Long): Long =
        java.time.Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

    private fun clockLabel(epochMillis: Long): String =
        java.time.Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalTime()
            .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.getDefault()))

    /**
     * Find the earliest calendar gap that fits the activity and reschedule it there. The window is
     * anchored to the user's actual sleep pattern from WHOOP (wake + 30 min → bed − 60 min) so a
     * nudge never lands during sleep; static 08:00–21:00 is only the no-data fallback.
     */
    fun scheduleActivity(id: String) {
        val activity = uiState.value.todayActivities.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            val zone = ZoneId.systemDefault()
            val date = LocalDate.now()
            val snap = synced.value.latestSnapshot
            val startMinuteOfDay = maxOf(8 * 60, (snap?.wakeMinuteOfDay ?: (8 * 60 - 30)) + 30)
                // A very late imported wake time must not push the window start past the day's end;
                // an inverted coerceIn range below would throw and take the process down.
                .coerceAtMost(23 * 60 - 30)
            // An onset after midnight (00:40) ends this day; read as minute 40 it would close the window by 9 AM.
            val bedMinute = snap?.bedMinuteOfDay?.let { if (it < 12 * 60) it + 24 * 60 else it } ?: (22 * 60)
            val endMinuteOfDay = (bedMinute - 60).coerceIn(startMinuteOfDay + 30, 23 * 60)
            val dayStartEpochMinute = date.atStartOfDay(zone).toEpochSecond() / 60
            // "Find a time" means a time still to come: searching from the wake window would
            // happily book 8:00 AM at 7:00 PM, and the scheduler then drops the past trigger.
            val nowEpochMinute = System.currentTimeMillis() / 60_000
            val start = maxOf(dayStartEpochMinute + startMinuteOfDay, nowEpochMinute + 5)
            val end = dayStartEpochMinute + endMinuteOfDay
            val slot = if (end - start < activity.estimatedMinutes) {
                null // No usable window left today.
            } else {
                val busy = calendarClient.freeBusy(start, end)
                availabilityService.suggestSlot(activity.estimatedMinutes, start, end, busy)
            }
            if (slot == null) {
                // A tap must never do nothing: say why no time was booked and leave the plan as-is.
                _messages.send(UserMessage(textRes = R.string.snackbar_no_slot_found))
                return@launch
            }
            val previous = activity.undoToken()
            repository.updateActivityStatus(
                id,
                ActivityStatus.RESCHEDULED,
                scheduledEpochMinute = slot.startEpochMinute,
            )
            reminderScheduler.scheduleActivityReminder(
                activity.copy(status = ActivityStatus.RESCHEDULED, scheduledEpochMinute = slot.startEpochMinute),
            )
            _messages.send(
                UserMessage(
                    textRes = if (calendarClient.isStub) {
                        R.string.snackbar_scheduled_for_sample
                    } else {
                        R.string.snackbar_scheduled_for
                    },
                    formatArg = clockLabel(slot.startEpochMinute * 60_000L),
                    undo = previous,
                ),
            )
            // No calendar write here: the consent copy promises event creation is "a separate,
            // optional step you confirm each time" (PRD CR-3). Until an opt-in + per-event
            // confirmation flow exists, "Find a time" only reads free/busy and schedules the
            // local reminder above.
        }
    }

    // --- Integration consent ---
    /** The only entry to browser consent. An offline build can only enable the local example. */
    fun beginWhoopConnection(): Intent? {
        if (erasing || whoopAuthManager.connecting.value || whoopAuthManager.connected.value ||
            importJob?.isActive == true || authJob?.isActive == true
        ) return null
        if (whoopAuthManager.isAvailable) {
            return whoopAuthManager.authorizationIntent().also { intent ->
                if (intent == null) _messages.trySend(UserMessage(R.string.connections_sign_in_unavailable))
            }
        }
        val generation = repository.erasureGeneration
        authJob = viewModelScope.launch {
            repository.writeUnlessErasedSince(generation) {
                if (!preferencesStore.onboardingComplete.first() || whoopCycleDao.cycleCount() != 0) return@writeUnlessErasedSince false
                preferencesStore.setSampleDataEnabled(true)
                repository.setConnection(
                    IntegrationProvider.WHOOP, ConnectionStatus.CONNECTED,
                    scopes = "sample", accountLabel = appContext.getString(R.string.sample_data_a11y),
                )
                repository.invalidateWhoopSource()
                true
            }?.takeIf { it } ?: return@launch
            refreshAfterSourceChange(generation)
        }
        return null
    }

    fun cancelWhoopSignIn(browserUnavailable: Boolean = false) {
        if (!whoopAuthManager.connecting.value) return
        whoopAuthManager.cancelAuthorization()
        _messages.trySend(UserMessage(if (browserUnavailable) R.string.connections_sign_in_unavailable
            else R.string.connections_sign_in_cancelled))
    }

    fun finishWhoopSignIn(data: Intent?) {
        if (erasing || !whoopAuthManager.connecting.value || authJob?.isActive == true) return
        val generation = repository.erasureGeneration
        authJob = viewModelScope.launch {
            val result = whoopAuthManager.handleAuthResponse(data)
            if (generation != repository.erasureGeneration) return@launch
            if (result.isFailure) {
                _messages.send(UserMessage(R.string.connections_sign_in_failed))
                return@launch
            }
            val saved = repository.writeUnlessErasedSince(generation) {
                if (!preferencesStore.onboardingComplete.first() || !whoopAuthManager.isConnected()) {
                    return@writeUnlessErasedSince false
                }
                repository.setConnection(
                    IntegrationProvider.WHOOP, ConnectionStatus.CONNECTED,
                    scopes = WhoopConfig.DEFAULT_SCOPES.joinToString(" "), accountLabel = "WHOOP",
                )
                repository.invalidateWhoopSource()
                true
            }
            if (saved == true && whoopAuthManager.isConnected()) refreshAfterSourceChange(generation)
        }
    }

    private suspend fun refreshAfterSourceChange(generation: Long) {
        if (generation != repository.erasureGeneration) return
        reminderScheduler.cancelMorningRefresh()
        refreshJob?.cancel()
        refreshPlan(forceReseed = true, erasureGeneration = generation)
    }

    fun disconnectWhoop(action: WhoopDisconnect) {
        val generation = repository.erasureGeneration
        if (erasing || (action != WhoopDisconnect.SIGN_OUT && whoopAuthManager.connected.value)) return
        if (whoopImportState.value?.inProgress == true) return
        authJob?.cancel()
        refreshJob?.cancel()
        // A disabled build may still have an encrypted session from a personal install.
        // An explicit disconnect must not let that session revive on a later update.
        if (action == WhoopDisconnect.SIGN_OUT) whoopAuthManager.disconnect()
        else whoopAuthManager.clearLocalSession()
        reminderScheduler.cancelMorningRefresh()
        authJob = viewModelScope.launch {
            val cleared = repository.writeUnlessErasedSince(generation) {
                // Disconnecting live access never removes a separately imported file. Removing
                // an import is a second, explicitly confirmed action with a different warning.
                if (action == WhoopDisconnect.REMOVE_IMPORT) repository.clearImportedWhoopSource()
                else repository.invalidateWhoopSource()
                preferencesStore.recordVerdictSource(today, WhoopSource.NONE)
                val imported = whoopCycleDao.cycleCount() > 0
                if (imported) {
                    repository.setConnection(IntegrationProvider.WHOOP, ConnectionStatus.CONNECTED, "csv:cycles", "CSV import")
                } else {
                    preferencesStore.setSampleDataEnabled(false)
                    repository.setConnection(IntegrationProvider.WHOOP, ConnectionStatus.NOT_CONNECTED)
                    repository.clearOpenPlan(today).forEach(reminderScheduler::cancelActivityReminder)
                }
                true
            }
            if (cleared != true || generation != repository.erasureGeneration) return@launch
            whoopImportState.value = null
            synced.value = SyncedDay()
            refreshAfterSourceChange(generation)
        }
    }

    fun connectCalendar() {
        viewModelScope.launch {
            repository.setConnection(
                provider = IntegrationProvider.GOOGLE_CALENDAR,
                status = ConnectionStatus.CONNECTED,
                scopes = "calendar.freebusy",
                accountLabel = if (calendarClient.isStub) appContext.getString(R.string.sample_data_a11y) else null,
            )
        }
    }

    fun disconnectCalendar() {
        viewModelScope.launch {
            calendarAuthManager.disconnect() // clears stored tokens, matching the privacy policy
            repository.setConnection(IntegrationProvider.GOOGLE_CALENDAR, ConnectionStatus.NOT_CONNECTED)
        }
    }

    /** Consume the temporary picker grant immediately; only the private stream copy survives. */
    fun stageProfilePhoto(uri: Uri) {
        runProfilePhotoOperation { generation ->
            profilePhotoStore.cancelCrop(generation)
            val source = requireNotNull(appContext.contentResolver.openInputStream(uri)) { "Unreadable photo" }
                .use { profilePhotoStore.stage(it, generation) }
            profilePhotoState.value.copy(cropSource = source, isWorking = false, hasError = false)
        }
    }

    fun saveProfilePhotoCrop(crop: ProfileCrop) {
        runProfilePhotoOperation { generation ->
            val photo = profilePhotoStore.saveCrop(crop, generation)
            ProfilePhotoUiState(photo = photo, hasSavedPhoto = true)
        }
    }

    fun cancelProfilePhotoCrop() {
        runProfilePhotoOperation { generation ->
            profilePhotoStore.cancelCrop(generation)
            profilePhotoStore.restore()
        }
    }

    fun removeProfilePhoto() {
        runProfilePhotoOperation { generation ->
            profilePhotoStore.remove(generation)
            ProfilePhotoUiState()
        }
    }

    private fun runProfilePhotoOperation(operation: (Long) -> ProfilePhotoUiState) {
        val generation = profilePhotoStore.invalidate()
        profilePhotoJob?.cancel()
        profilePhotoState.update { it.copy(isWorking = true, hasError = false) }
        profilePhotoJob = viewModelScope.launch {
            try {
                profilePhotoState.value = withContext(Dispatchers.IO) { operation(generation) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Do not expose provider paths, metadata or exception text. Errors show initials;
                // a previous saved JPEG stays intact and can be recovered on a later attempt.
                if (profilePhotoStore.generation == generation) {
                    profilePhotoState.update { it.copy(photo = null, cropSource = null, isWorking = false, hasError = true) }
                }
            }
        }
    }

    private fun openLocalData() {
        access.value = LocalAccess.CHECKING
        viewModelScope.launch {
            val pending = try {
                preferencesStore.erasurePending.first()
            } catch (_: java.io.IOException) {
                access.value = LocalAccess.RETRY_OPEN
                return@launch
            }
            if (pending) {
                deleteAllLocalData()
                return@launch
            }
            access.value = LocalAccess.READY
            runProfilePhotoOperation { profilePhotoStore.restore() }
            loadToday()
        }
    }

    internal fun retryLocalAccess() {
        when (access.value) {
            LocalAccess.RETRY_DELETE -> deleteAllLocalData()
            LocalAccess.RETRY_OPEN -> openLocalData()
            else -> Unit
        }
    }

    fun deleteAllLocalData() {
        if (access.value !in setOf(LocalAccess.READY, LocalAccess.CHECKING, LocalAccess.RETRY_DELETE)) return
        access.value = LocalAccess.DELETING
        // Marked first, synchronously, before the slow teardown below: from here every sync,
        // import, disconnect or worker that began earlier is refused — its writes by the store,
        // its reminders by the check right before each one — not only once the wipe takes the lock.
        repository.beginErasure()
        profilePhotoStore.invalidate()
        profilePhotoJob?.cancel()
        profilePhotoState.value = ProfilePhotoUiState()
        // A sync or import already running must not refill the store once it is emptied: stop
        // them now. The store lock and erasure generation catch whatever slips past — the
        // background worker's sync, a refresh started meanwhile (HealthRepository.writeUnlessErasedSince).
        refreshJob?.cancel()
        importJob?.cancel()
        authJob?.cancel()
        whoopAuthManager.cancelAuthorization()
        resetTransientState()
        viewModelScope.launch {
            // Finish a confirmed request even if the activity closes. After process death
            // openLocalData reads the durable marker before allowing another onboarding.
            withContext(NonCancellable) {
                try {
                    preferencesStore.eraseLocalData {
                        whoopAuthManager.clearLocalSession()
                        calendarAuthManager.clearLocalSession()
                        reminderScheduler.purgeAllForErasure()
                        repository.deleteAllLocalData()
                        withContext(Dispatchers.IO) {
                            profilePhotoStore.remove()
                            val exports = java.io.File(appContext.cacheDir, "exports")
                            check(!exports.exists() || exports.deleteRecursively())
                        }
                        // Sweep again for work already past a cancellation check.
                        reminderScheduler.purgeRemindersAfterErasure()
                    }
                    resetTransientState()
                    access.value = LocalAccess.READY
                    runCatching { NextActivityWidget().updateAll(appContext) }
                } catch (_: Exception) {
                    access.value = LocalAccess.RETRY_DELETE
                }
            }
        }
    }

    /** Clears the in-memory plan/readiness caches so erased data cannot survive on screen. */
    private fun resetTransientState() {
        // Known-empty rather than loading: erasure has disarmed the background sync, so Today says
        // "no data yet" (Pending) instead of the deleted verdict or a wait no sync will end.
        synced.value = SyncedDay(settled = true)
        syncFailed.value = false
        // The cancelled refresh may have been stopped before it could take its spinner down.
        refreshing.value = false
        whoopImportState.value = null
        goalNotice.value = null
    }

    private fun latestReadings(readings: List<MetricReading>): List<MetricReading> =
        MetricType.entries.mapNotNull { type ->
            readings.filter { it.type == type }.maxByOrNull { it.recordedAt }
        }

    /**
     * Weekly-plan emphasis from the active goal: extra Zone-2 volume is spread across the plan's
     * aerobic slots. Intensity and rest days are untouched — the daily engine owns safety.
     */
    private fun applyGoalEmphasis(plan: WeeklyPlan, modifiers: GoalPlanModifiers): WeeklyPlan {
        if (modifiers.extraZone2MinutesPerWeek <= 0) return plan
        val zone2Slots = plan.workouts.count { it.type == WorkoutType.ZONE_2 }
        if (zone2Slots == 0) return plan
        val extraPer = modifiers.extraZone2MinutesPerWeek / zone2Slots
        return plan.copy(
            workouts = plan.workouts.map {
                if (it.type == WorkoutType.ZONE_2) it.copy(minutes = (it.minutes + extraPer).coerceAtMost(90)) else it
            },
        )
    }

    private fun applyPlanOverrides(plan: WeeklyPlan, overrides: List<PlanWorkoutOverrideEntity>): WeeklyPlan {
        val overrideMap = overrides.associateBy(PlanWorkoutOverrideEntity::slotKey)
        return plan.copy(
            workouts = plan.workouts.map { workout ->
                overrideMap[planSlotKey(workout)]?.let { workout.copy(minutes = it.minutes) } ?: workout
            },
        )
    }

    companion object {
        fun planSlotKey(workout: PlannedWorkout): String = "${workout.day}-${workout.type.name}"
    }
}
