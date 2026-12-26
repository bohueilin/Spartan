package com.spartan.data.reminder

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.spartan.R
import com.spartan.data.local.HealthDao
import com.spartan.data.local.PreferencesStore
import com.spartan.data.repository.HealthRepository
import com.spartan.domain.engine.ReminderEngine
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.forPlanPrompts
import com.spartan.domain.engine.isGentleGuidance
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.MetricType
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal val EVENING_TIME = LocalTime.of(18, 0)

/** One optional evening reminder for today's open recommended or required activities. */
@HiltWorker
class EveningNudgeWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: HealthRepository,
    private val dao: HealthDao,
    private val preferences: PreferencesStore,
    private val reminderEngine: ReminderEngine,
    private val reminderScheduler: ReminderScheduler,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        postEveningNudge(applicationContext, LocalDateTime.now(), repository, dao, preferences, reminderEngine, reminderScheduler)
        if (preferences.onboardingComplete.enabled()) {
            // An OS delay or zone change can move a 24-hour interval outside the evening.
            ignoringFailures {
                reanchorDailyWorker<EveningNudgeWorker>(
                    WorkManager.getInstance(applicationContext), id, nextEvening(ZonedDateTime.now()),
                )
            }
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "evening_nudge"

        internal fun nextEvening(now: ZonedDateTime): ZonedDateTime {
            val target = now.with(EVENING_TIME)
            return if (target.isAfter(now)) target else target.plusDays(1)
        }

        /** Enqueue the daily ~18:00 (6pm) check. KEEP policy — harmless to call repeatedly. */
        fun schedule(workManager: WorkManager) {
            val now = ZonedDateTime.now()
            val target = nextEvening(now)
            val request = PeriodicWorkRequestBuilder<EveningNudgeWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(Duration.between(now, target))
                .build()
            workManager.enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** Disarm the nudge — part of full data erasure. */
        fun cancel(workManager: WorkManager) {
            workManager.cancelUniqueWork(UNIQUE_NAME)
        }
    }
}

/** Read the saved plan and its provenance together, serialized with imports, erasure and opt-out. */
internal suspend fun postEveningNudge(
    context: Context,
    now: LocalDateTime,
    repository: HealthRepository,
    dao: HealthDao,
    preferences: PreferencesStore,
    reminderEngine: ReminderEngine,
    reminderScheduler: ReminderScheduler,
) {
    if (now.toLocalTime() < EVENING_TIME || reminderEngine.isQuietHours(now.hour * 60 + now.minute)) return
    val generation = repository.erasureGeneration
    repository.writeUnlessErasedSince(generation) {
        if (!preferences.onboardingComplete.enabled() || !preferences.planRemindersEnabled.enabled()) return@writeUnlessErasedSince
        val today = now.toLocalDate().toEpochDay()
        val open = repository.activitiesForDay(today).forPlanPrompts()
            .filter { it.status == ActivityStatus.PLANNED || it.status == ActivityStatus.SNOOZED || it.status == ActivityStatus.RESCHEDULED }
            .filter { it.priority != ActivityPriority.OPTIONAL && it.ruleId != RuleIds.SLEEP_ANCHOR && !it.isGentleGuidance }
        if (open.isEmpty()) return@writeUnlessErasedSince

        val recovery = dao.latestReadingOnDay(MetricType.RECOVERY_SCORE, today)
        val summary = context.resources.getQuantityString(R.plurals.reminders_evening_title, open.size, open.size)
        val title = if (recovery?.note == HealthRepository.SAMPLE_WHOOP_NOTE) {
            context.getString(R.string.reminders_evening_sample, context.getString(R.string.today_fresh_sample), summary)
        } else summary
        val body = context.getString(R.string.reminders_evening_body, open.sumOf { it.estimatedMinutes }, open.first().title)
        currentCoroutineContext().ensureActive()
        if (repository.erasureGeneration == generation) {
            reminderScheduler.notifyNow(id = "evening-nudge", title = title, body = body)
        }
    }
}
