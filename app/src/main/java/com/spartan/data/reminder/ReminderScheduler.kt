package com.spartan.data.reminder

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Data
import androidx.work.await
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import com.spartan.R
import com.spartan.data.local.PreferencesStore
import com.spartan.data.local.ReminderEntity
import com.spartan.data.repository.HealthRepository
import com.spartan.data.whoop.WhoopAuthManager
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.ReminderEngine
import com.spartan.domain.engine.ReminderRequest
import com.spartan.domain.engine.forPlanPrompts
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.usecase.DailyPlanSync
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Clock
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workManager: WorkManager,
    private val reminderEngine: ReminderEngine,
) {
    /** Both jobs use KEEP. Neither a new install nor an erased profile should schedule them. */
    fun ensureDailyWork() {
        DailyPlanRefreshWorker.schedule(workManager)
        EveningNudgeWorker.schedule(workManager)
    }

    fun schedule(reminder: ReminderEntity, clock: Clock = Clock.systemDefaultZone()) {
        val request = ReminderRequest(reminder.id, reminder.title, reminder.hour, reminder.minute, reminder.enabled)
        if (!reminderEngine.canSchedule(hasNotificationPermission(), request)) {
            cancel(reminder.id)
            return
        }
        // Whole milliseconds, as WorkManager counts from its own enqueue time: the first run can
        // never come before the chosen minute, where the worker would hold it back.
        val now = ZonedDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS)
        val first = nextReminderAt(now, reminder.hour, reminder.minute)
        val work = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(Duration.between(now, first))
            .addTag(REMINDER_TAG)
            .setInputData(
                Data.Builder()
                    .putString(ReminderWorker.KEY_REMINDER_ID, reminder.id)
                    .putString(ReminderWorker.KEY_TITLE, reminder.title)
                    .putString(ReminderWorker.KEY_BODY, reminder.body)
                    .putInt(ReminderWorker.KEY_DAYS_OF_WEEK_MASK, reminder.daysOfWeekMask)
                    // Each run returns the job to this local time and records the day it is due.
                    .putInt(ReminderWorker.KEY_HOUR, reminder.hour)
                    .putInt(ReminderWorker.KEY_MINUTE, reminder.minute)
                    .putLong(ReminderWorker.KEY_DUE_DAY, first.toLocalDate().toEpochDay())
                    .build()
            )
            .build()
        // The delay starts at the edit. UPDATE retains the previous enqueue time and can
        // make a newly chosen time immediately overdue. Replace only this reminder's job.
        workManager.enqueueUniquePeriodicWork(reminder.id, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, work)
    }

    /** Schedule a new or restored plan time. A plain planned row has no alarm to restore. */
    fun scheduleActivityReminder(activity: DailyActivity) {
        val trigger = when (activity.status) {
            ActivityStatus.SNOOZED -> activity.snoozedUntilMillis ?: return
            ActivityStatus.RESCHEDULED -> (activity.scheduledEpochMinute ?: return) * 60_000L
            else -> return
        }
        scheduleActivityReminder(activity.id, triggerAtMillis = trigger)
    }

    /**
     * One-shot reminder for a scheduled activity, at [triggerAtMillis]. Skipped if notifications
     * are not permitted, the time has passed, or it falls in quiet hours. Replaces any prior
     * reminder for the same activity so re-scheduling never spams.
     */
    fun scheduleActivityReminder(activityId: String, title: String = "", body: String = "", triggerAtMillis: Long) {
        if (!hasNotificationPermission()) return
        val delayMs = triggerAtMillis - System.currentTimeMillis()
        if (delayMs <= 0) return
        val local = java.time.Instant.ofEpochMilli(triggerAtMillis).atZone(java.time.ZoneId.systemDefault())
        val minuteOfDay = local.hour * 60 + local.minute
        if (reminderEngine.isQuietHours(minuteOfDay)) return
        val uniqueName = "activity-$activityId"
        val work = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .addTag(REMINDER_TAG)
            .setInputData(
                Data.Builder()
                    .putString(ReminderWorker.KEY_REMINDER_ID, uniqueName)
                    .putInt(ReminderWorker.KEY_DAYS_OF_WEEK_MASK, 127)
                    .putString(ReminderWorker.KEY_ACTIVITY_ID, activityId)
                    .apply {
                        // Only the digest needs precomputed copy. Resolve private event and
                        // workout names against the current record when a reminder runs.
                        if (activityId == MORNING_DIGEST) {
                            putString(ReminderWorker.KEY_TITLE, title)
                            putString(ReminderWorker.KEY_BODY, body)
                            putLong(ReminderWorker.KEY_DIGEST_DAY, local.toLocalDate().toEpochDay())
                        } else if (activityId.startsWith("pressure-")) {
                            putLong(ReminderWorker.KEY_WINDOW_DAY, local.toLocalDate().toEpochDay())
                        }
                    }
                    .build(),
            )
            .build()
        workManager.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.REPLACE, work)
    }

    /**
     * Post a notification immediately (permission-checked). Used by workers that have already
     * decided timing themselves (e.g. the evening nudge, which checks quiet hours first).
     */
    fun notifyNow(id: String, title: String, body: String) {
        if (!hasNotificationPermission()) return
        ReminderWorker.postNotification(context, id, title, body)
    }

    fun cancel(id: String) {
        workManager.cancelUniqueWork(id)
        NotificationManagerCompat.from(context).cancel(id.hashCode())
    }

    /** Keep the independent daily refresh and unrelated reminders intact. */
    fun dismissPlanReminders() {
        cancelActivityReminder(MORNING_DIGEST)
        NotificationManagerCompat.from(context).cancel("evening-nudge".hashCode())
    }

    /** Cancel pending work and dismiss an already-posted reminder, including its action buttons. */
    fun cancelActivityReminder(activityId: String) {
        cancel("activity-$activityId")
    }

    /**
     * Reconcile the morning jobs with a completed sync, including a manual refresh or source
     * switch. Never fetch here. A signed-in user can still get an updated Today with reminders off.
     */
    suspend fun updateMorningWork(
        outcome: DailyPlanSync.Outcome,
        day: Long,
        generation: Long,
        repository: HealthRepository,
        preferences: PreferencesStore,
        whoopAuth: WhoopAuthManager,
        preserveRetry: Boolean = false,
        clock: Clock = Clock.systemDefaultZone(),
    ) {
        if (outcome.replacedForPain && outcome.isCurrent(repository, generation)) {
            // The previous headline and nudge may refer to a training session we just retired.
            dismissPlanReminders()
        }
        fun stillCurrent(now: ZonedDateTime) =
            now.toLocalDate().toEpochDay() == day && now.toLocalTime() < DIGEST_TIME &&
                outcome.isCurrent(repository, generation)

        if (!stillCurrent(ZonedDateTime.now(clock))) return
        val signedIn = whoopAuth.isConnected()
        val eligible = preferences.onboardingComplete.enabled() &&
            (outcome.source != WhoopSource.LIVE || signedIn)
        val plan = outcome.plan?.takeIf {
            eligible && !outcome.failed && it.dateEpochDay == day && outcome.source != WhoopSource.NONE
        }
        val digest = if (plan != null && preferences.planRemindersEnabled.enabled() && hasNotificationPermission()) {
            // Count the saved plan, including retained checkoffs and user-added activities.
            plan.copy(activities = repository.activitiesForDay(day).forPlanPrompts()).takeIf { it.activities.isNotEmpty() }
        } else null

        currentCoroutineContext().ensureActive()
        val now = ZonedDateTime.now(clock)
        if (!stillCurrent(now) || signedIn != whoopAuth.isConnected()) return

        // A refresh can replace a pending attempt or retire it when the score arrives. Never
        // cancel the running retry itself, nor start another one after its 07:00 slot.
        if (!preserveRetry) {
            val target = if (eligible && signedIn) morningRetryAt(outcome, now) else null
            if (target != null) {
                val request = OneTimeWorkRequestBuilder<DailyPlanRefreshWorker>()
                    .setInitialDelay(Duration.between(now, target))
                    .setInputData(workDataOf(DailyPlanRefreshWorker.KEY_RETRY_DAY to day))
                    .build()
                workManager.enqueueUniqueWork(
                    DailyPlanRefreshWorker.UNIQUE_MORNING_RETRY, ExistingWorkPolicy.REPLACE, request,
                )
            } else {
                DailyPlanRefreshWorker.cancelMorningRetry(workManager)
            }
        }
        if (!outcome.isCurrent(repository, generation)) return
        val saved = digestPlan(digest, startedAt = generation, current = repository.erasureGeneration)
        if (saved == null) {
            cancelActivityReminder(MORNING_DIGEST)
            return
        }
        scheduleActivityReminder(
            activityId = MORNING_DIGEST,
            title = digestTitle(context, saved, outcome.source, outcome.usedImportFallback),
            body = context.resources.getQuantityString(
                R.plurals.reminders_digest_body, saved.activities.size, saved.activities.size, saved.totalEstimatedMinutes,
            ),
            triggerAtMillis = now.with(DIGEST_TIME).toInstant().toEpochMilli(),
        )
    }

    /** A source change invalidates the pending retry and summaries for the old plan. */
    fun cancelMorningRefresh() {
        DailyPlanRefreshWorker.cancelMorningRetry(workManager)
        dismissPlanReminders()
    }

    fun cancelAll() {
        workManager.cancelAllWorkByTag(REMINDER_TAG)
    }

    /**
     * Erasure-grade teardown for "Delete all local data": disarms every scheduled job (reminders
     * AND the plan-refresh/nudge workers, which would otherwise repopulate the emptied database),
     * awaits cancellation, prunes WorkManager's own database (reminder title/body live in work
     * input Data for up to ~7 days otherwise), and dismisses any already-shown notifications.
     */
    suspend fun purgeAllForErasure() {
        workManager.cancelAllWorkByTag(REMINDER_TAG).await()
        DailyPlanRefreshWorker.cancel(workManager)
        EveningNudgeWorker.cancel(workManager)
        workManager.pruneWork().await()
        NotificationManagerCompat.from(context).cancelAll()
    }

    /**
     * Erasure's second sweep, run once the store is empty: a sync, import or worker that passed its
     * last erasure check just before the erasure began can still arm a reminder while
     * [purgeAllForErasure] runs. This cancels it and prunes it from WorkManager's database, where
     * its title and body would otherwise outlive the erasure.
     */
    suspend fun purgeRemindersAfterErasure() {
        // Retry sync is independent of notification permission and has no reminder tag.
        DailyPlanRefreshWorker.cancelMorningRetry(workManager)
        workManager.cancelAllWorkByTag(REMINDER_TAG).await()
        workManager.pruneWork().await()
    }

    fun hasNotificationPermission(): Boolean = notificationsAllowed(context)

    companion object {
        internal const val REMINDER_TAG = "spartan_reminders"

        /** The first [hour]:[minute] after [now], in its zone. The zone's DST rules set the instant. */
        internal fun nextReminderAt(now: ZonedDateTime, hour: Int, minute: Int): ZonedDateTime {
            val time = LocalTime.of(hour, minute)
            // Count from the date: a time that a DST gap moves later moves only on that day.
            val today = now.toLocalDate().atTime(time).atZone(now.zone)
            return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
        }

        internal fun notificationsAllowed(context: Context): Boolean {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return false
            val manager = NotificationManagerCompat.from(context)
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(ReminderWorker.CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
        }
    }
}
