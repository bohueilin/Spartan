package com.spartan.data.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.spartan.R
import com.spartan.data.local.PreferencesStore
import com.spartan.data.local.toDomain
import com.spartan.data.repository.HealthRepository
import com.spartan.domain.engine.ReminderEngine
import com.spartan.domain.engine.StressPatterns
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

class ReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val daysOfWeekMask = inputData.getInt(KEY_DAYS_OF_WEEK_MASK, 127)
        if (!isTodayEnabled(daysOfWeekMask)) return Result.success()
        val activityId = inputData.getString(KEY_ACTIVITY_ID)
        val preferences = PreferencesStore(applicationContext)
        if (!preferences.onboardingComplete.enabled()) return Result.success()
        if (activityId == MORNING_DIGEST) {
            // WorkManager may wake late, or permission or consent may change after enqueue.
            val day = inputData.getLong(KEY_DIGEST_DAY, Long.MIN_VALUE)
            if (!preferences.planRemindersEnabled.enabled() ||
                !ReminderScheduler.notificationsAllowed(applicationContext) ||
                !inDigestWindow(day, ZonedDateTime.now())
            ) return Result.success()
        }
        currentCoroutineContext().ensureActive()
        val reminderId = inputData.getString(KEY_REMINDER_ID) ?: inputData.getString(KEY_TITLE) ?: "spartan"
        val title = inputData.getString(KEY_TITLE) ?: "Spartan"
        val body = inputData.getString(KEY_BODY) ?: "Take a minute to log your health data."
        if (activityId == null || activityId == MORNING_DIGEST) {
            postNotification(applicationContext, reminderId, title, body)
        } else {
            val repository = EntryPointAccessors.fromApplication(
                applicationContext, ActivityActionReceiver.ReceiverEntryPoint::class.java,
            ).repository()
            deliverActivity(repository, activityId, ZonedDateTime.now())
        }
        return Result.success()
    }

    /** Resolve the row at delivery, serialized with source changes, erasure and terminal actions. */
    internal suspend fun deliverActivity(
        repository: HealthRepository,
        activityId: String,
        now: ZonedDateTime,
    ) {
        val generation = repository.erasureGeneration
        if (!PreferencesStore(applicationContext).onboardingComplete.enabled() ||
            !ReminderScheduler.notificationsAllowed(applicationContext) ||
            ReminderEngine().isQuietHours(now.hour * 60 + now.minute)
        ) return
        repository.writeUnlessErasedSince(generation) {
            val day = now.toLocalDate().toEpochDay()
            if (activityId.startsWith("pressure-")) {
                // Never reuse a deleted label, an undated legacy job or yesterday's window.
                if (inputData.getLong(KEY_WINDOW_DAY, Long.MIN_VALUE) != day) return@writeUnlessErasedSince
                val window = repository.pressureWindows.first()
                    .find { it.id == activityId.removePrefix("pressure-") }?.toDomain()
                    ?: return@writeUnlessErasedSince
                val minute = now.hour * 60 + now.minute
                if (StressPatterns.windowsForDay(listOf(window), now.toLocalDate()).isEmpty() ||
                    minute !in StressPatterns.nudgeMinuteFor(window) until window.startMinuteOfDay
                ) return@writeUnlessErasedSince
                currentCoroutineContext().ensureActive()
                if (generation != repository.erasureGeneration) return@writeUnlessErasedSince
                val label = window.label.ifBlank { applicationContext.getString(R.string.reminder_window_default) }
                postNotification(
                    applicationContext, "activity-$activityId",
                    applicationContext.getString(R.string.reminder_window_title, label),
                    applicationContext.getString(R.string.reminder_window_body),
                )
                return@writeUnlessErasedSince
            }
            val row = repository.dueActivity(activityId, day, now.toInstant().toEpochMilli())
                ?: return@writeUnlessErasedSince
            currentCoroutineContext().ensureActive()
            if (generation == repository.erasureGeneration) {
                // A queued job may predate a new plan or an app update. Never replay its
                // original health rationale, even for a row with the same deterministic ID.
                val body = applicationContext.resources.getQuantityString(
                    R.plurals.reminder_activity_minutes, row.estimatedMinutes, row.estimatedMinutes,
                )
                postNotification(applicationContext, "activity-$activityId", row.title, body, activityId)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "spartan_reminders"
        const val KEY_REMINDER_ID = "reminder_id"
        const val KEY_TITLE = "title"
        const val KEY_BODY = "body"
        const val KEY_DAYS_OF_WEEK_MASK = "days_of_week_mask"
        const val KEY_ACTIVITY_ID = "activity_id"
        internal const val KEY_DIGEST_DAY = "digest_epoch_day"
        internal const val KEY_WINDOW_DAY = "window_epoch_day"

        /** Same local morning only, entirely outside quiet hours. Old undated digests expire. */
        internal fun inDigestWindow(day: Long, now: ZonedDateTime): Boolean =
            day == now.toLocalDate().toEpochDay() && now.toLocalTime() >= DIGEST_TIME && now.toLocalTime() < LocalTime.NOON

        /**
         * Post a Spartan notification. Tapping deep-links to the daily check-in (spartan://today).
         * Swallows SecurityException (permission revoked mid-flight) — reminders must never crash.
         */
        fun postNotification(
            context: Context,
            id: String,
            title: String,
            body: String,
            activityId: String? = null,
        ) {
            ensureChannel(context)
            val deepLink = Intent(Intent.ACTION_VIEW, Uri.parse("spartan://today")).apply {
                setPackage(context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val contentIntent = PendingIntent.getActivity(
                context,
                id.hashCode(),
                deepLink,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            // Lock-screen privacy: full content only after unlock; a generic public version
            // otherwise, so activity names never sit on a locked screen.
            val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(context.getString(R.string.notification_public_body))
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .build()
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
            // Per-activity reminders get one-tap actions — work the plan without opening the app.
            if (activityId != null) {
                fun actionIntent(action: String, requestOffset: Int): PendingIntent {
                    val intent = Intent(context, ActivityActionReceiver::class.java).apply {
                        this.action = action
                        putExtra(ActivityActionHandler.EXTRA_ACTIVITY_ID, activityId)
                        putExtra(ActivityActionHandler.EXTRA_NOTIFICATION_ID, id.hashCode())
                    }
                    return PendingIntent.getBroadcast(
                        context,
                        id.hashCode() + requestOffset,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                }
                builder.addAction(0, "Done", actionIntent(ActivityActionHandler.ACTION_DONE, 1))
                builder.addAction(0, "Snooze 1 hour", actionIntent(ActivityActionHandler.ACTION_SNOOZE, 2))
            }
            val notification = builder.build()
            try {
                NotificationManagerCompat.from(context).notify(id.hashCode(), notification)
            } catch (_: SecurityException) {
                // Permission revoked between check and notify — stay silent.
            }
        }

        fun ensureChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Spartan reminders",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Local reminders for workouts and health logging."
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        private fun isTodayEnabled(daysOfWeekMask: Int): Boolean {
            val bit = 1 shl (LocalDate.now().dayOfWeek.value - 1)
            return daysOfWeekMask and bit != 0
        }
    }
}
