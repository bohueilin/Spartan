package com.spartan.robolectric

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.spartan.data.local.ConnectionStatus
import com.spartan.data.local.Converters
import com.spartan.data.local.IntegrationProvider
import com.spartan.data.local.PreferencesStore
import com.spartan.data.local.ReminderEntity
import com.spartan.data.local.ReminderFrequency
import com.spartan.data.reminder.ReminderScheduler
import com.spartan.data.reminder.ReminderWorker
import com.spartan.domain.engine.ReminderEngine
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.TimeOfDay
import com.spartan.domain.model.WorkoutType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * JVM-run Android component tests via Robolectric — no emulator needed, so they run in the fast CI
 * `unit` job. Covers the WorkManager reminder path (enqueue, dedupe, day-mask), the notification
 * worker, and Room type converters.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidComponentsTest {

    private lateinit var context: Context
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // The scheduler correctly refuses to enqueue without POST_NOTIFICATIONS (API 33+);
        // grant it so the enqueue paths are exercised.
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val config = Configuration.Builder().setExecutor { it.run() }.build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
    }

    // --- ReminderScheduler ---

    @Test
    fun schedule_enqueuesUniquePeriodicWork_andDisabledCancelsIt() {
        val scheduler = ReminderScheduler(context, workManager, ReminderEngine())
        val reminder = ReminderEntity(
            id = "exercise", title = "Exercise", body = "Move", hour = 8, minute = 0,
            enabled = true, frequency = ReminderFrequency.DAILY, daysOfWeekMask = 127,
        )
        scheduler.schedule(reminder)
        var info = workManager.getWorkInfosForUniqueWork("exercise").get()
        assertEquals(1, info.size)
        assertTrue(info.first().state == WorkInfo.State.ENQUEUED || info.first().state == WorkInfo.State.RUNNING)

        // Disabling the reminder cancels the unique work rather than leaving a zombie.
        scheduler.schedule(reminder.copy(enabled = false))
        info = workManager.getWorkInfosForUniqueWork("exercise").get()
        assertTrue(info.isEmpty() || info.first().state == WorkInfo.State.CANCELLED)
    }

    @Test
    fun activityReminder_pastTriggerTimeIsNotEnqueued() {
        val scheduler = ReminderScheduler(context, workManager, ReminderEngine())
        scheduler.scheduleActivityReminder(
            activityId = "a1", title = "t", body = "b",
            triggerAtMillis = System.currentTimeMillis() - 60_000,
        )
        assertTrue(workManager.getWorkInfosForUniqueWork("activity-a1").get().isEmpty())
    }

    // --- ReminderWorker ---

    @Test
    fun reminderWorker_succeeds_andRespectsDayOfWeekMask() = runBlocking {
        val preferences = PreferencesStore(context)
        val notifications = context.getSystemService(NotificationManager::class.java)
        val scheduler = ReminderScheduler(context, workManager, ReminderEngine())
        fun job(id: String) = workManager.getWorkInfosForUniqueWork(id).get().single()
        fun nextLocalTime(id: String) =
            Instant.ofEpochMilli(job(id).nextScheduleTimeMillis).atZone(ZoneId.systemDefault()).toLocalTime()
        // A late run for yesterday's 08:00: only the mask and onboarding can hold it back.
        fun lateRun(id: String, mask: Int): ReminderWorker {
            scheduler.schedule(ReminderEntity(id, id, "b", 8, 0, true, daysOfWeekMask = mask))
            return TestListenableWorkerBuilder<ReminderWorker>(context)
                .setId(job(id).id)
                .setInputData(
                    Data.Builder()
                        .putString(ReminderWorker.KEY_REMINDER_ID, id)
                        .putString(ReminderWorker.KEY_TITLE, id)
                        .putString(ReminderWorker.KEY_BODY, "b")
                        .putInt(ReminderWorker.KEY_DAYS_OF_WEEK_MASK, mask)
                        .putInt(ReminderWorker.KEY_HOUR, 8)
                        .putInt(ReminderWorker.KEY_MINUTE, 0)
                        .putLong(ReminderWorker.KEY_DUE_DAY, LocalDate.now().minusDays(1).toEpochDay())
                        .build(),
                )
                .build()
        }
        try {
            preferences.clear()
            preferences.setOnboardingComplete(true)
            // Mask 0 = no days enabled: the worker must exit successfully without posting. It still
            // returns its job to 08:00 by updating it in place.
            assertEquals(ListenableWorker.Result.success(), lateRun("quiet", 0).doWork())
            assertTrue(notifications.activeNotifications.isEmpty())
            assertEquals(1, job("quiet").generation)
            assertEquals(LocalTime.of(8, 0), nextLocalTime("quiet"))

            // All-days mask also succeeds and posts the reminder.
            assertEquals(ListenableWorker.Result.success(), lateRun("active", 127).doWork())
            assertEquals(listOf("active".hashCode()), notifications.activeNotifications.map { it.id })
            assertEquals(LocalTime.of(8, 0), nextLocalTime("active"))

            // Before onboarding, the worker neither posts nor changes its job.
            preferences.setOnboardingComplete(false)
            assertEquals(ListenableWorker.Result.success(), lateRun("waiting", 127).doWork())
            assertEquals(listOf("active".hashCode()), notifications.activeNotifications.map { it.id })
            assertEquals(0, job("waiting").generation)
        } finally {
            preferences.clear()
        }
    }

    // --- Room converters (exhaustive enum round-trips) ---

    @Test
    fun converters_roundTripEveryEnum() {
        val c = Converters()
        MetricType.entries.forEach { assertEquals(it, c.stringToMetricType(c.metricTypeToString(it))) }
        WorkoutType.entries.forEach { assertEquals(it, c.stringToWorkoutType(c.workoutTypeToString(it))) }
        ReminderFrequency.entries.forEach { assertEquals(it, c.stringToReminderFrequency(c.reminderFrequencyToString(it))) }
        ActivityCategory.entries.forEach { assertEquals(it, c.stringToActivityCategory(c.activityCategoryToString(it))) }
        ActivityPriority.entries.forEach { assertEquals(it, c.stringToActivityPriority(c.activityPriorityToString(it))) }
        ActivityStatus.entries.forEach { assertEquals(it, c.stringToActivityStatus(c.activityStatusToString(it))) }
        Intensity.entries.forEach { assertEquals(it, c.stringToIntensity(c.intensityToString(it))) }
        TimeOfDay.entries.forEach { assertEquals(it, c.stringToTimeOfDay(c.timeOfDayToString(it))) }
        IntegrationProvider.entries.forEach { assertEquals(it, c.stringToIntegrationProvider(c.integrationProviderToString(it))) }
        ConnectionStatus.entries.forEach { assertEquals(it, c.stringToConnectionStatus(c.connectionStatusToString(it))) }
    }
}
