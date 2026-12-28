package com.spartan.data.reminder

import android.content.Context
import androidx.concurrent.futures.await
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.spartan.R
import com.spartan.data.local.PreferencesStore
import com.spartan.data.repository.HealthRepository
import com.spartan.data.whoop.WhoopAuthManager
import com.spartan.data.whoop.WhoopSource
import com.spartan.diagnostics.DebugLog
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.VerdictEngine
import com.spartan.domain.model.DailyPlan
import com.spartan.domain.usecase.DailyPlanSync
import com.spartan.ui.screens.planFinished
import com.spartan.ui.screens.todayAnswer
import com.spartan.ui.widget.NextActivityWidget
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

private val RETRY_TIME = LocalTime.of(7, 0)
internal val DIGEST_TIME: LocalTime = LocalTime.of(7, 15)
internal const val MORNING_DIGEST = "morning-digest"

/**
 * Daily ~04:00 refresh, plus one best-effort 07:00 attempt for signed-in WHOOP if recovery
 * was still pending. WorkManager timing is inexact. A missed morning is never rolled forward.
 */
@HiltWorker
class DailyPlanRefreshWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val dailyPlanSync: DailyPlanSync,
    private val reminderScheduler: ReminderScheduler,
    private val repository: HealthRepository,
    private val preferences: PreferencesStore,
    private val whoopAuth: WhoopAuthManager,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val result = refresh(Clock.systemDefaultZone())
        // A delayed periodic run must not shift every subsequent morning into the afternoon.
        // Updating by ID cannot recreate a job that was canceled during erasure.
        if (preferences.onboardingComplete.enabled()) {
            ignoringFailures { reanchor(WorkManager.getInstance(applicationContext), id, ZonedDateTime.now()) }
        }
        return result
    }

    internal suspend fun refresh(clock: Clock): Result {
        // Capture before the first suspension. Even an old job left over after an upgrade or
        // erasure must observe persisted onboarding before reading or writing any health data.
        val generation = repository.erasureGeneration
        if (!preferences.onboardingComplete.enabled()) return Result.success()
        val start = ZonedDateTime.now(clock)
        val day = start.toLocalDate().toEpochDay()
        val retryDay = inputData.getLong(KEY_RETRY_DAY, Long.MIN_VALUE)
        val retry = retryDay != Long.MIN_VALUE
        val signedIn = whoopAuth.isConnected()
        if (retry && (runAttemptCount != 0 || retryDay != day || !signedIn ||
                start.toLocalTime() < RETRY_TIME || start.toLocalTime() >= DIGEST_TIME)
        ) return Result.success()

        currentCoroutineContext().ensureActive()
        if (generation != repository.erasureGeneration) return Result.success()
        val outcome = dailyPlanSync.syncInBackground(day, generation)
        currentCoroutineContext().ensureActive()
        if (!outcome.isCurrent(repository, generation)) return Result.success()
        DebugLog.log("worker", "daily refresh ${if (outcome.failed) "failed" else "ok"}")
        outcome.replacedReminderIds.forEach(reminderScheduler::cancelActivityReminder)
        ignoringFailures { NextActivityWidget().updateAll(applicationContext) }

        currentCoroutineContext().ensureActive()
        if (!outcome.isCurrent(repository, generation)) return Result.success()
        if (signedIn != whoopAuth.isConnected()) {
            // A new sign-in owns its own refresh. Revocation during a fetch invalidates the
            // earlier live digest even if the response arrived too late to schedule another.
            if (!signedIn) return Result.success()
            if (retry) reminderScheduler.cancelActivityReminder(MORNING_DIGEST)
            else reminderScheduler.cancelMorningRefresh()
            // Only a still-current local fallback can replace it. Explicit disconnects and
            // erasure invalidate the source revision or generation checked again at enqueue.
            if (outcome.source != WhoopSource.IMPORT || !outcome.usedImportFallback) return Result.success()
        }
        reminderScheduler.updateMorningWork(outcome, day, generation, repository, preferences, whoopAuth, retry, clock)
        // No generic backoff: failed or still-pending retry attempts always finish here.
        return Result.success()
    }

    companion object {
        private const val UNIQUE_PERIODIC = "daily_plan_refresh"
        private const val UNIQUE_ONE_SHOT = "post_update_plan_refresh"
        internal const val UNIQUE_MORNING_RETRY = "morning_plan_retry"
        internal const val KEY_RETRY_DAY = "morning_retry_epoch_day"

        internal fun nextRefresh(now: ZonedDateTime): ZonedDateTime {
            val target = now.with(LocalTime.of(4, 0))
            return if (target.isAfter(now)) target else target.plusDays(1)
        }

        internal suspend fun reanchor(workManager: WorkManager, id: UUID, now: ZonedDateTime) {
            reanchorDailyWorker<DailyPlanRefreshWorker>(workManager, id, nextRefresh(now))
        }

        /** Enqueue the daily ~04:00 refresh. KEEP policy: re-calling is a harmless no-op. */
        fun schedule(workManager: WorkManager) {
            val now = ZonedDateTime.now()
            val target = nextRefresh(now)
            val request = PeriodicWorkRequestBuilder<DailyPlanRefreshWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(Duration.between(now, target))
                .build()
            workManager.enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** One-shot refresh right now (used after an app update to re-arm reminders). */
        fun refreshNow(workManager: WorkManager) {
            workManager.enqueueUniqueWork(
                UNIQUE_ONE_SHOT,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<DailyPlanRefreshWorker>().build(),
            )
        }

        internal fun cancelMorningRetry(workManager: WorkManager) {
            workManager.cancelUniqueWork(UNIQUE_MORNING_RETRY)
        }

        /** Disarm all refresh jobs so erasure cannot repopulate the store. */
        fun cancel(workManager: WorkManager) {
            workManager.cancelUniqueWork(UNIQUE_PERIODIC)
            workManager.cancelUniqueWork(UNIQUE_ONE_SHOT)
            cancelMorningRetry(workManager)
        }
    }
}

/** Update just this existing daily job. Never recreate canceled work or turn a one-shot into a loop. */
internal suspend inline fun <reified W : ListenableWorker> reanchorDailyWorker(
    workManager: WorkManager,
    id: UUID,
    target: ZonedDateTime,
) {
    val info = workManager.getWorkInfoById(id).await() ?: return
    if (info.state.isFinished || info.periodicityInfo == null) return
    val update = PeriodicWorkRequestBuilder<W>(1, TimeUnit.DAYS)
        .setId(id)
        .setNextScheduleTimeOverride(target.toInstant().toEpochMilli())
        .build()
    workManager.updateWork(update).await()
}

internal fun morningRetryAt(outcome: DailyPlanSync.Outcome, now: ZonedDateTime): ZonedDateTime? {
    if (outcome.source != WhoopSource.LIVE && !outcome.usedImportFallback && !outcome.failed) return null
    if (outcome.superseded || outcome.plan?.isMock == true || now.toLocalTime() >= RETRY_TIME) return null
    val verdict = VerdictEngine.verdict(outcome.readiness, outcome.plan?.strainTarget, outcome.failed)
    return if (outcome.usedImportFallback || verdict is MorningVerdict.Pending) now.with(RETRY_TIME) else null
}

/** The answer Today opens with, after where its readings came from when that is not a live sync. */
internal fun digestTitle(context: Context, plan: DailyPlan, outcome: DailyPlanSync.Outcome): String {
    val ready = VerdictEngine.verdict(outcome.readiness, plan.strainTarget, outcome.failed) as? MorningVerdict.Ready
    val band = ready?.band ?: plan.feel?.band
    val answer = context.getString(todayAnswer(band?.let { VerdictEngine.headline(it, plan.activities) }, plan.activities, planFinished(plan.activities)))
    val from = when {
        plan.feel != null -> return answer
        plan.isMock || outcome.source == WhoopSource.SAMPLE -> R.string.today_fresh_sample
        outcome.usedImportFallback || outcome.source == WhoopSource.IMPORT -> R.string.reminders_from_import
        else -> return answer
    }
    return context.getString(R.string.reminders_from, context.getString(from), answer)
}

/** An unreadable preference is never consent. Cancellation still propagates. */
internal suspend fun Flow<Boolean>.enabled(): Boolean = try {
    first()
} catch (_: IOException) {
    false
}

/**
 * Runs [block] and swallows its failure — a widget that fails to redraw must never fail the
 * refresh — but never a cancellation: erasure stops this worker, and a stopped run must stop
 * there rather than go on to arm the morning digest.
 */
internal suspend fun ignoringFailures(block: suspend () -> Unit) {
    runCatching { block() }.onFailure { if (it is CancellationException) throw it }
}

/**
 * The plan the morning digest announces: none when the sync produced none, and none once an
 * erasure has begun since the worker read the erasure count [startedAt] ([current] is the count
 * now) — its headline would be a plan the user just deleted.
 */
internal fun digestPlan(plan: DailyPlan?, startedAt: Long, current: Long): DailyPlan? =
    plan?.takeIf { current == startedAt }
