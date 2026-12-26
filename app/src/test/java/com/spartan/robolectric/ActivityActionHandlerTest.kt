package com.spartan.robolectric

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.workDataOf
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.spartan.R
import com.spartan.data.local.AppDatabase
import com.spartan.data.local.DailyActivityEntity
import com.spartan.data.local.PreferencesStore
import com.spartan.data.local.PressureWindowEntity
import com.spartan.data.local.toDomain
import com.spartan.data.reminder.ActivityActionHandler
import com.spartan.data.reminder.ReminderScheduler
import com.spartan.data.reminder.ReminderWorker
import com.spartan.data.repository.HealthRepository
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.ReminderEngine
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.TimeOfDay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * End-to-end JVM test for the notification action path: the handler behind the "Done" and
 * "Snooze 1 hour" buttons must persist real status changes through the real repository into a
 * real (in-memory) Room database — the plan can be worked without ever opening the app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActivityActionHandlerTest {

    private lateinit var db: AppDatabase
    private lateinit var handler: ActivityActionHandler
    private lateinit var scheduler: ReminderScheduler
    private lateinit var workManager: WorkManager
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var repository: HealthRepository
    private val today = LocalDate.now().toEpochDay()

    @Before
    fun setUp() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor { it.run() }.build(),
        )
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = HealthRepository(db.healthDao(), db)
        workManager = WorkManager.getInstance(context)
        scheduler = ReminderScheduler(context, workManager, ReminderEngine())
        handler = ActivityActionHandler(repository, scheduler)
        runBlocking {
            db.healthDao().upsertActivity(
                DailyActivityEntity(
                    id = "$today:walk",
                    dateEpochDay = today,
                    title = "15-minute easy walk",
                    category = ActivityCategory.ZONE2,
                    priority = ActivityPriority.RECOMMENDED,
                    whyItMatters = "Easy movement aids recovery.",
                    relatedMetric = null,
                    instructions = "Walk at a conversational pace.",
                    estimatedMinutes = 15,
                    intensity = Intensity.EASY,
                    bestTimeOfDay = TimeOfDay.MIDDAY,
                    status = ActivityStatus.PLANNED,
                    ruleId = "LOW_RECOVERY",
                ),
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun activity(): DailyActivityEntity = runBlocking {
        db.healthDao().observeActivitiesForDay(today).first().single()
    }

    @Test
    fun doneAction_marksActivityDoneWithTimestamp() = runBlocking {
        handler.handle(ActivityActionHandler.ACTION_DONE, "$today:walk")
        val updated = activity()
        assertEquals(ActivityStatus.DONE, updated.status)
        assertNotNull(updated.completedAtMillis)
    }

    @Test
    fun snoozeAction_snoozesForAnHour() = runBlocking {
        val before = System.currentTimeMillis()
        handler.handle(ActivityActionHandler.ACTION_SNOOZE, "$today:walk")
        val updated = activity()
        assertEquals(ActivityStatus.SNOOZED, updated.status)
        val until = updated.snoozedUntilMillis
        assertNotNull(until)
        assertTrue("snooze is ~60 min out", until!! >= before + 59 * 60_000L && until <= before + 61 * 60_000L)
    }

    @Test
    fun staleButtonsDoNotChangeCompletedSkippedOrEarlierDays() = runBlocking {
        val original = activity()
        val future = System.currentTimeMillis() + 3_600_000
        for (row in listOf(
            original.copy(status = ActivityStatus.DONE, completedAtMillis = 1L),
            original.copy(status = ActivityStatus.SKIPPED),
            original.copy(status = ActivityStatus.MISSED),
            original.copy(dateEpochDay = today - 1),
            original.copy(status = ActivityStatus.SNOOZED, snoozedUntilMillis = future),
            original.copy(status = ActivityStatus.RESCHEDULED, scheduledEpochMinute = future / 60_000),
        )) {
            db.healthDao().upsertActivity(row)
            handler.handle(ActivityActionHandler.ACTION_DONE, row.id)
            handler.handle(ActivityActionHandler.ACTION_SNOOZE, row.id)
            assertEquals(row, db.healthDao().activitiesForDay(row.dateEpochDay).single())
        }
    }

    @Test
    fun doneCancelsBothTheDisplayedAndQueuedReminder() = runBlocking {
        val row = activity()
        val name = "activity-${row.id}"
        val manager = context.getSystemService(NotificationManager::class.java)
        val noon = LocalDate.now().plusDays(1).atTime(12, 0)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        scheduler.scheduleActivityReminder(row.id, row.title, "Walk", noon)
        ReminderWorker.postNotification(context, name, row.title, "Walk", row.id)
        assertTrue(workManager.getWorkInfosForUniqueWork(name).get().any { !it.state.isFinished })
        assertEquals(1, manager.activeNotifications.size)

        handler.handle(ActivityActionHandler.ACTION_DONE, row.id)
        assertTrue(workManager.getWorkInfosForUniqueWork(name).get().all { it.state.isFinished })
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun aReminderIsInTheAppsOwnColour_onTheLockScreenToo() {
        ReminderWorker.postNotification(context, "plan", "Loosen hips and shoulders", "10 min")

        val teal = context.getColor(R.color.ic_launcher_background)
        val shown = context.getSystemService(NotificationManager::class.java).activeNotifications.single().notification
        assertEquals(teal, shown.color)
        assertEquals(teal, shown.publicVersion.color)
    }

    @Test
    fun snoozeOfRemovedActivityCannotEnqueueAReplacement() = runBlocking {
        val row = activity()
        repository.removeActivity(row.id)
        val tomorrow = LocalDate.now().plusDays(1).atTime(12, 0).atZone(ZoneId.systemDefault())
        handler.handle(ActivityActionHandler.ACTION_SNOOZE, row.id, tomorrow)
        assertTrue(workManager.getWorkInfosForUniqueWork("activity-${row.id}").get().isEmpty())
    }

    @Test
    fun aDeloadRetiresPromptsEvenForAnExistingPersonalSession() = runBlocking<Unit> {
        val row = activity().copy(ruleId = ActionPlaybook.USER_ADDED_RULE, intensity = Intensity.MODERATE)
        db.healthDao().upsertActivity(row)
        db.healthDao().upsertActivity(
            row.copy(id = "gentle", ruleId = RuleIds.PAIN_DELOAD, intensity = Intensity.EASY, status = ActivityStatus.DONE),
        )
        PreferencesStore(context).setOnboardingComplete(true)
        val noon = LocalDate.ofEpochDay(today).atTime(12, 0).atZone(ZoneId.systemDefault())
        TestListenableWorkerBuilder<ReminderWorker>(context).build().deliverActivity(repository, row.id, noon)
        assertTrue(context.getSystemService(NotificationManager::class.java).activeNotifications.isEmpty())
        val saved = repository.activitiesForDay(today).single { it.id == row.id }
        assertEquals(ActivityStatus.PLANNED, saved.status)
    }

    @Test
    fun breathingReminderOnlyUsesAnExistingWindowOnItsIntendedLocalDay() = runBlocking<Unit> {
        PreferencesStore(context).setOnboardingComplete(true)
        val manager = context.getSystemService(NotificationManager::class.java)
        val window = PressureWindowEntity("one", 127, 12 * 60, 13 * 60, "Updated window")
        val time = LocalDate.ofEpochDay(today).atTime(11, 55).atZone(ZoneId.systemDefault())
        val worker = TestListenableWorkerBuilder<ReminderWorker>(context)
            .setInputData(workDataOf(ReminderWorker.KEY_WINDOW_DAY to today, ReminderWorker.KEY_TITLE to "Old private title"))
            .build()
        suspend fun deliver(at: java.time.ZonedDateTime) = worker.deliverActivity(repository, "pressure-one", at)

        deliver(time)
        repository.upsertPressureWindow(window)
        deliver(time.minusMinutes(1))
        deliver(time.plusMinutes(5))
        deliver(time.plusDays(1))
        repository.upsertPressureWindow(window.copy(daysOfWeekMask = 0))
        deliver(time)
        repository.upsertPressureWindow(window.copy(startMinuteOfDay = 7 * 60))
        deliver(time.withHour(6))
        assertTrue(manager.activeNotifications.isEmpty())

        repository.upsertPressureWindow(window)
        deliver(time)
        val reminder = manager.activeNotifications.single().notification
        assertEquals("5-minute breathing before Updated window", reminder.extras.getString("android.title"))
        assertTrue(reminder.actions.isNullOrEmpty())
        manager.cancelAll()
        repository.deletePressureWindow(window.id)
        deliver(time)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun delayedActivityWorkerChecksTheRowAndQuietHoursBeforePosting() = runBlocking {
        val row = activity()
        val noon = LocalDate.ofEpochDay(today).atTime(12, 0).atZone(ZoneId.systemDefault())
        val worker = TestListenableWorkerBuilder<ReminderWorker>(context).build()
        val manager = context.getSystemService(NotificationManager::class.java)
        val preferences = PreferencesStore(context)
        suspend fun deliver(hour: Int = 12) =
            worker.deliverActivity(repository, row.id, noon.withHour(hour))
        preferences.setOnboardingComplete(false)
        deliver()
        assertTrue(manager.activeNotifications.isEmpty())
        preferences.setOnboardingComplete(true)
        deliver(22)
        assertTrue(manager.activeNotifications.isEmpty())
        for (old in listOf(
            row.copy(dateEpochDay = today - 1),
            row.copy(status = ActivityStatus.SKIPPED),
            row.copy(status = ActivityStatus.DONE),
        )) {
            db.healthDao().upsertActivity(old)
            deliver()
            assertTrue(manager.activeNotifications.isEmpty())
        }
        repository.removeActivity(row.id)
        deliver()
        assertTrue(manager.activeNotifications.isEmpty())
        db.healthDao().upsertActivity(
            row.copy(title = "Updated walk", status = ActivityStatus.SNOOZED, snoozedUntilMillis = 1L),
        )
        repository.reactivateExpiredSnoozes()
        deliver()
        val notification = manager.activeNotifications.single().notification
        assertEquals(2, notification.actions.size)
        assertEquals("Updated walk", notification.extras.getCharSequence("android.title").toString())
        assertTrue(notification.extras.getCharSequence("android.text").toString().contains("15 minutes"))
    }

    @Test
    fun restoringATimeReArmsOnlyFutureSnoozesAndReschedules() = runBlocking {
        val row = activity().toDomain()
        val future = LocalDate.now().plusDays(1).atTime(12, 0)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun queued() = workManager.getWorkInfosForUniqueWork("activity-${row.id}").get().any { !it.state.isFinished }
        scheduler.scheduleActivityReminder(row)
        scheduler.scheduleActivityReminder(row.copy(status = ActivityStatus.SNOOZED, snoozedUntilMillis = 1L))
        assertTrue(!queued())
        scheduler.scheduleActivityReminder(row.copy(status = ActivityStatus.SNOOZED, snoozedUntilMillis = future))
        assertTrue(queued())
        scheduler.cancelActivityReminder(row.id)
        scheduler.scheduleActivityReminder(row.copy(status = ActivityStatus.RESCHEDULED, scheduledEpochMinute = future / 60_000))
        assertTrue(queued())
    }

    @Test
    fun unknownAction_changesNothing() = runBlocking {
        handler.handle("com.spartan.action.UNKNOWN", "$today:walk")
        assertEquals(ActivityStatus.PLANNED, activity().status)
    }
}
