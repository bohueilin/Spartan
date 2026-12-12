package com.spartan.data.reminder

import com.spartan.data.repository.HealthRepository
import java.time.ZonedDateTime

/**
 * The logic behind notification action buttons ("Done", "Snooze 1 hour"), kept free of Android
 * broadcast plumbing so it is unit-testable on the JVM. The receiver stays a thin shell.
 */
class ActivityActionHandler(
    private val repository: HealthRepository,
    private val reminderScheduler: ReminderScheduler,
) {
    suspend fun handle(action: String, activityId: String, now: ZonedDateTime = ZonedDateTime.now()) {
        if (action != ACTION_DONE && action != ACTION_SNOOZE) return
        val generation = repository.erasureGeneration
        repository.writeUnlessErasedSince(generation) {
            val millis = now.toInstant().toEpochMilli()
            val wakeAt = if (action == ACTION_SNOOZE) millis + SNOOZE_MINUTES * 60_000L else null
            repository.applyReminderAction(activityId, now.toLocalDate().toEpochDay(), millis, wakeAt)
                ?: return@writeUnlessErasedSince
            reminderScheduler.cancelActivityReminder(activityId)
            if (wakeAt != null && generation == repository.erasureGeneration) {
                reminderScheduler.scheduleActivityReminder(activityId, triggerAtMillis = wakeAt)
            }
        }
    }

    companion object {
        const val ACTION_DONE = "com.spartan.action.ACTIVITY_DONE"
        const val ACTION_SNOOZE = "com.spartan.action.ACTIVITY_SNOOZE"
        const val EXTRA_ACTIVITY_ID = "activity_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
        const val SNOOZE_MINUTES = 60
    }
}
