package com.spartan.domain.usecase

import android.content.Context
import android.text.format.DateFormat
import com.spartan.data.local.PreferencesStore
import com.spartan.data.repository.HealthRepository
import com.spartan.data.whoop.WhoopClient
import com.spartan.data.whoop.WhoopSource
import com.spartan.diagnostics.DebugLog
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.BedtimePlan
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.CoachingOptions
import com.spartan.domain.engine.GoalStatus
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.SleepNeed
import com.spartan.domain.engine.SleepPlanner
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.DailyPlan
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.domain.model.WhoopSnapshot
import com.spartan.domain.model.WorkoutLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one daily sync path: pull recent WHOOP data, normalize + persist it, build today's plan
 * (around the user's plan settings, primary goal and tonight's bedtime), and seed the check-in —
 * used by both [com.spartan.ui.screens.MainViewModel] (app open) and
 * [com.spartan.data.reminder.DailyPlanRefreshWorker] (background, ~04:00), so morning plans are
 * identical no matter which path ran first. A failed sync never throws out of here.
 */
@Singleton
class DailyPlanSync @Inject constructor(
    private val repository: HealthRepository,
    private val whoopClient: WhoopClient,
    private val coachingEngine: CoachingEngine,
    private val preferencesStore: PreferencesStore,
    @param:ApplicationContext private val appContext: Context,
) {
    /** A living activity can outlast the 04:00 worker. Update all of Today with its outcome,
     * including the verdict and sleep target. No replay or second copy kept across screens. */
    data class BackgroundUpdate(val day: Long, val erasureGeneration: Long, val outcome: Outcome)

    private val updates = MutableSharedFlow<BackgroundUpdate>()
    val backgroundUpdates = updates.asSharedFlow()

    suspend fun syncInBackground(day: Long, generation: Long): Outcome {
        val result = sync(day, erasureGeneration = generation)
        if (result.isCurrent(repository, generation)) updates.emit(BackgroundUpdate(day, generation, result))
        return result
    }

    data class Outcome(
        val readiness: ReadinessSnapshot?,
        val plan: DailyPlan?,
        val latestSnapshot: WhoopSnapshot?,
        val failed: Boolean,
        /** Tonight's sleep target the plan's sleep anchor was built from; null when there is none. */
        val bedtime: BedtimePlan? = null,
        /**
         * True when this sync replaced a holding plan — saved before today's cycle was scored —
         * with the plan from today's completed cycle (see [replacesHoldingPlan]). Completed items
         * were kept; the rest were replaced.
         */
        val replacedHoldingPlan: Boolean = false,
        /**
         * Replaced or set-aside activities whose pending or already-posted reminders the caller
         * must dismiss, even when the activity itself remains part of the user's history.
         */
        val replacedReminderIds: List<String> = emptyList(),
        /** Retire an earlier source's cached verdict too, even when the new fetch failed. */
        val clearedPreviousPlan: Boolean = false,
        /**
         * True when all local data was erased while this sync was in flight: it wrote nothing, and
         * nothing it fetched may be shown — the user just deleted it. Not a failure (no retry).
         */
        val superseded: Boolean = false,
        val source: WhoopSource = WhoopSource.NONE,
        val usedImportFallback: Boolean = false,
        val liveFailed: Boolean = false,
        val sourceRevision: Long = 0,
        val replacedForPain: Boolean = false,
    ) {
        fun isCurrent(repository: HealthRepository, generation: Long): Boolean =
            !superseded && repository.erasureGeneration == generation && sourceRevision == repository.whoopRevision
    }

    /**
     * [forceReseed] regenerates the day's not-yet-completed activities instead of keeping the
     * existing plan — used right after a data-source change (CSV import, disconnect) so the plan
     * reflects the data the user just switched to. Without it the saved plan is kept, except a
     * holding plan once today's completed cycle arrives ([replacesHoldingPlan]).
     *
     * [erasureGeneration] is the store's [HealthRepository.erasureGeneration] when the caller
     * started (by default, when this call did). The fetch runs unlocked; everything this sync
     * writes runs under the store lock and only if no erasure has landed since — otherwise the
     * outcome is [Outcome.superseded] and nothing is written.
     */
    suspend fun sync(
        dateEpochDay: Long,
        forceReseed: Boolean = false,
        erasureGeneration: Long = repository.erasureGeneration,
    ): Outcome {
        val revision = repository.whoopRevision
        fun superseded() = erasureGeneration != repository.erasureGeneration || revision != repository.whoopRevision
        val empty = Outcome(null, null, null, failed = false, sourceRevision = revision)
        val discarded = empty.copy(superseded = true)
        if (superseded()) return discarded
        repository.reactivateExpiredSnoozes()
        val response = try {
            whoopClient.fetchWithSource(7)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            DebugLog.log("sync", "fetch failed: ${failure.javaClass.simpleName}")
            null
        }
        if (superseded()) return discarded
        return repository.writeUnlessErasedSince(erasureGeneration) {
            if (revision != repository.whoopRevision) return@writeUnlessErasedSince discarded
            val previous = preferencesStore.planSource(dateEpochDay)
                ?: WhoopSource.SAMPLE.takeIf { repository.hasSampleRecovery(dateEpochDay) }
            val sampleDisabled = response?.source == WhoopSource.SAMPLE && !preferencesStore.sampleDataEnabled.first()
            if (response == null || response.readings.isEmpty() || sampleDisabled) {
                // An offline fetch must preserve a personal plan. It must never leave demo
                // actions under a signed-out or personal heading after an in-place upgrade.
                val source = response?.source?.takeUnless { sampleDisabled } ?: WhoopSource.NONE
                val clear = (previous == WhoopSource.SAMPLE && source != WhoopSource.SAMPLE) ||
                    (response != null && source == WhoopSource.NONE)
                // A saved pain report applies even when signed out or when a live request
                // succeeded without returning readings. Never restore an old training prompt.
                val pain = hasRecentPain(dateEpochDay)
                val revised = if (pain) localDeload(dateEpochDay, null, null) else null
                // Offline after today's score already made the plan: an answer never undoes that plan.
                val scoredEarlier = response == null && !clear &&
                    preferencesStore.verdictSource(dateEpochDay).first() != WhoopSource.NONE
                val felt = if (pain || scoredEarlier) null else planFromFeel(dateEpochDay, null)
                val reminders = when {
                    revised?.plan != null -> repository.reseedDailyPlan(revised.plan)
                    felt?.plan != null && (forceReseed || (clear && previous != WhoopSource.NONE)) -> repository.reseedDailyPlan(felt.plan)
                    felt?.plan != null -> emptyList<String>().also { repository.seedDailyPlanIfNeeded(felt.plan) }
                    clear -> repository.clearOpenPlan(dateEpochDay)
                    else -> emptyList()
                }
                if (clear || response != null) preferencesStore.recordVerdictSource(
                    dateEpochDay, if (clear) WhoopSource.NONE else previous ?: source, scored = false,
                )
                return@writeUnlessErasedSince empty.copy(
                    failed = response == null, source = source, clearedPreviousPlan = clear, plan = (revised ?: felt)?.plan,
                    bedtime = felt?.bedtime,
                    replacedForPain = revised != null,
                    replacedReminderIds = reminders,
                )
            }
            // Imports were normalized when the file was saved. Re-reading an old export
            // offline must not replace newer values that arrived from the live source.
            if (response.source != WhoopSource.IMPORT) repository.persistWhoopReadings(response.readings)
            val sourceChanged = previous != null && previous != response.source
            val outcome = persistAndPlan(dateEpochDay, forceReseed || sourceChanged, response.readings)
            val ready = outcome.latestSnapshot?.let { it.dateEpochDay == dateEpochDay && it.recoveryScore != null } == true
            preferencesStore.recordVerdictSource(dateEpochDay, response.source, scored = ready)
            outcome.copy(
                source = response.source,
                usedImportFallback = response.usedImportFallback,
                liveFailed = response.liveFailed,
                sourceRevision = revision,
            )
        } ?: discarded
    }

    /** The write half of [sync], run under the store lock: persist, plan, seed. */
    private suspend fun persistAndPlan(
        dateEpochDay: Long,
        forceReseed: Boolean,
        snapshots: List<WhoopSnapshot>,
    ): Outcome {
        val latest = snapshots.last()
        val readiness = carryForward(
            ReadinessSnapshot.from(latest, snapshots.dropLast(1)),
            dateEpochDay,
        )
        val pain = hasRecentPain(dateEpochDay)
        val scored = !readiness.isStale && readiness.recoveryScore != null
        // A score settles the day, so the answer it replaces must not return when a later sync fails.
        if (scored) preferencesStore.clearDayFeel()
        val fromReadings = buildDay(readiness, latest, pain)
        // A pain report or a check-in for an unusual reading comes before the answer too.
        val settled = scored || fromReadings.plan?.activities.orEmpty().isGentlePlan()
        val felt = if (settled) null else planFromFeel(dateEpochDay, latest)
        val outcome = felt?.copy(readiness = readiness) ?: fromReadings
        val plan = checkNotNull(outcome.plan)
        val saved = repository.activitiesForDay(dateEpochDay)
        val replaceForPain = pain && (needsDeload(saved) || needsRestOfPlan(saved, plan))
        val undoesAnswer = settled && saved.any { it.ruleId == RuleIds.FEEL_CHECK_IN && it.status != ActivityStatus.DONE }
        val replaceHolding = !forceReseed && (undoesAnswer || replacesHoldingPlan(saved, readiness, plan))
        val replacedReminderIds = if (forceReseed || replaceHolding || replaceForPain) {
            repository.reseedDailyPlan(plan)
        } else {
            repository.seedDailyPlanIfNeeded(plan)
            emptyList()
        }
        DebugLog.log("sync", "ok: activities=${plan.activities.size} stale=${readiness.isStale} replacedHolding=$replaceHolding")
        return outcome.copy(
            replacedHoldingPlan = replaceHolding, replacedReminderIds = replacedReminderIds, replacedForPain = replaceForPain,
        )
    }

    /** Today planned from the person's own answer, or null when they gave none. No old reading comes along. */
    private suspend fun planFromFeel(day: Long, latest: WhoopSnapshot?): Outcome? {
        val feel = try {
            preferencesStore.dayFeel(day)
        } catch (_: IOException) {
            null
        } ?: return null
        return buildDay(ReadinessSnapshot(day, band = feel.band, feel = feel), latest, pain = false).copy(readiness = null)
    }

    private suspend fun hasRecentPain(day: Long) =
        repository.workoutLogsSince(day - PAIN_LOOKBACK_DAYS).any { it.painFlag && it.completedAt.toEpochDay() <= day }

    private fun needsDeload(saved: List<DailyActivity>) =
        saved.none { it.ruleId == RuleIds.PAIN_DELOAD }

    /** A local pain card can precede the first live reading. It isn't a full wearable plan. */
    private fun needsRestOfPlan(saved: List<DailyActivity>, plan: DailyPlan): Boolean =
        saved.all {
            it.ruleId == RuleIds.PAIN_DELOAD || it.ruleId == ActionPlaybook.USER_ADDED_RULE || it.status == ActivityStatus.DONE
        } && plan.activities.any { next -> saved.none { it.id == next.id } }

    /** Reuse the existing plan inputs. Logging a workout never fetches wearable data. */
    suspend fun logWorkout(
        log: WorkoutLog,
        generation: Long,
        readiness: ReadinessSnapshot?,
        latest: WhoopSnapshot?,
    ): Outcome? = repository.writeUnlessErasedSince(generation) {
        val day = log.completedAt.toEpochDay()
        val revised = if (log.painFlag) localDeload(day, readiness, latest) else null
        val reminders = repository.addWorkout(log, revised?.plan)
        if (revised == null) return@writeUnlessErasedSince null
        // A refresh that began with the old inputs can no longer publish an old headline.
        repository.invalidateWhoopSource()
        revised.copy(
            replacedReminderIds = reminders,
            sourceRevision = repository.whoopRevision,
            replacedForPain = true,
            source = try {
                preferencesStore.planSource(day) ?: WhoopSource.NONE
            } catch (_: IOException) {
                WhoopSource.NONE
            },
        )
    }

    private suspend fun localDeload(day: Long, readiness: ReadinessSnapshot?, latest: WhoopSnapshot?): Outcome? {
        val saved = repository.activitiesForDay(day)
        if (!needsDeload(saved)) return null
        val current = readiness?.takeIf { it.dateEpochDay == day }
        if (current != null && saved.any { it.ruleId != ActionPlaybook.USER_ADDED_RULE }) {
            return buildDay(current, latest, pain = true)
        }
        // The report is local. Without a current wearable plan, keep just the engine's
        // guidance. A future user-added session must respect it too, even after disconnect.
        val local = buildDay(ReadinessSnapshot(day, isStale = true), null, pain = true)
        val plan = checkNotNull(local.plan)
        return local.copy(
            readiness = null, bedtime = null,
            plan = plan.copy(activities = plan.activities.filter { it.ruleId == RuleIds.PAIN_DELOAD }),
        )
    }

    private suspend fun buildDay(readiness: ReadinessSnapshot, latest: WhoopSnapshot?, pain: Boolean): Outcome {
        val dateEpochDay = readiness.dateEpochDay
        // What the user told the goal wizard. An unreadable preferences file must never cost the
        // morning plan: it is planned as if nothing was given.
        val constraints = try {
            preferencesStore.planConstraints.first()
        } catch (e: IOException) {
            DebugLog.log("sync", "constraints unreadable: ${e.javaClass.simpleName}")
            PlanConstraints()
        }
        val activeGoal = repository.goals.first().firstOrNull { it.status == GoalStatus.ACTIVE }
        // An older night never sizes tonight's target or its sleep-debt line: with stale data the
        // target comes from the user's own bed / wake times only.
        val bedtime = tonightFor(lastNight(latest, dateEpochDay), constraints)
        val plan = coachingEngine.buildPlan(
            readiness,
            CoachingOptions(
                maxActivities = MAX_DAILY_ACTIONS,
                minActivities = MIN_DAILY_ACTIONS,
                painFlag = pain,
                bedtime = bedtime,
                goalType = activeGoal?.type,
                constraints = constraints,
                // The sleep anchor's "In bed by …" title is stored, so it follows the device's
                // 12/24-hour setting the way the rest of Today does.
                use24HourClock = DateFormat.is24HourFormat(appContext),
            ),
        )
        return Outcome(readiness, plan, latest, failed = false, bedtime = bedtime)
    }

    companion object {
        /**
         * How far back a reported pain flag keeps easing the daily plan. Long enough to cover a
         * sore weekend, short enough that it lifts on its own without the user hunting for a reset.
         */
        const val PAIN_LOOKBACK_DAYS = 3L

        /**
         * Checkable actions a day's plan may hold. Adherence research favours a short list — at most
         * five, ideally four — so the cap leaves room for tonight's sleep anchor beside four others.
         */
        const val MAX_DAILY_ACTIONS = 5

        /** The floor of that short list: a day's plan offers at least three actions. */
        const val MIN_DAILY_ACTIONS = 3

        /**
         * Tonight's sleep target from the newest night and the user's own bed / wake times: the
         * night's need itself — WHOOP's own when the data has it, else the estimate
         * ([SleepNeed.forSnapshot]); WHOOP's need already counts debt — never a fixed eight hours. The one
         * place this is derived, so Today's bedtime card and the plan's sleep anchor always agree.
         * Pass [latest] through [lastNight] first, so an older night never sizes tonight's target.
         */
        fun tonightFor(latest: WhoopSnapshot?, constraints: PlanConstraints): BedtimePlan? =
            SleepPlanner.tonight(
                wakeMinuteOfDay = latest?.wakeMinuteOfDay,
                sleepDebtHours = latest?.sleepDebtHours,
                needHours = SleepNeed.forSnapshot(latest),
                userBedtimeMinute = constraints.bedtimeMinute,
                userWakeMinute = constraints.wakeMinute,
            )

        /**
         * The newest snapshot when its night is the one that just ended for [targetEpochDay] — dated
         * that day, or later, which [carryForward] clamps to it — else null. An older night (lagging
         * sync, old import) is never presented as "last night" and never sizes tonight's target.
         */
        fun lastNight(latest: WhoopSnapshot?, targetEpochDay: Long): WhoopSnapshot? =
            latest?.takeIf { it.dateEpochDay >= targetEpochDay }

        /**
         * The plan always lands on [targetEpochDay], the day being planned. Imported (or lagging)
         * wearable data may end before it: the newest readiness is carried forward and marked stale
         * — the coaching engine then eases intensity and says why. A cycle dated after it (an export
         * made in a time zone already a day ahead) is clamped to it and stays a completed cycle, so
         * its plan is saved under the planned day rather than a future one. Either way
         * [ReadinessSnapshot.cycleEpochDay] still names the original cycle.
         */
        fun carryForward(readiness: ReadinessSnapshot, targetEpochDay: Long): ReadinessSnapshot = when {
            readiness.dateEpochDay == targetEpochDay -> readiness
            readiness.dateEpochDay > targetEpochDay -> readiness.copy(dateEpochDay = targetEpochDay)
            else -> readiness.copy(dateEpochDay = targetEpochDay, isStale = true)
        }

        /**
         * Whether [saved] — the day's persisted activities — is a holding plan that [plan] should
         * replace. A plan is seeded once a day, so one saved before today's cycle was scored (the
         * ~04:00 refresh, or the midnight rollover) would otherwise outlive the morning's verdict,
         * and "It updates when today's cycle arrives" would never come true. True when:
         *  - [readiness] is today's completed cycle (not stale, with a recovery score); and
         *  - [saved] still carries the stand-in, for stale data ([RuleIds.STALE_DATA_FALLBACK]) or from
         *    how the person said they feel ([RuleIds.FEEL_CHECK_IN]), not yet
         *    done — or, when the user already did it, [plan] has not been applied yet (some of its
         *    activities are not saved). A replacement removes every stand-in not done, so once
         *    [plan] is in, a completed stand-in kept as history never triggers another one.
         */
        fun replacesHoldingPlan(saved: List<DailyActivity>, readiness: ReadinessSnapshot, plan: DailyPlan): Boolean {
            if (readiness.isStale || readiness.recoveryScore == null) return false
            val standIns = saved.filter { it.ruleId == RuleIds.STALE_DATA_FALLBACK || it.ruleId == RuleIds.FEEL_CHECK_IN }
            if (standIns.isEmpty()) return false
            if (standIns.any { it.status != ActivityStatus.DONE }) return true
            val savedIds = saved.mapTo(HashSet()) { it.id }
            return plan.activities.any { it.id !in savedIds }
        }
    }
}
