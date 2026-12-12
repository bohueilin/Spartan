package com.spartan.robolectric

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.spartan.R
import com.spartan.data.local.AppDatabase
import com.spartan.data.local.PreferencesStore
import com.spartan.data.local.ReminderEntity
import com.spartan.data.reminder.EveningNudgeWorker
import com.spartan.data.reminder.ReminderScheduler
import com.spartan.data.reminder.postEveningNudge
import com.spartan.data.reminder.reanchorDailyWorker
import com.spartan.data.repository.HealthRepository
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.ReminderEngine
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.domain.model.WhoopSnapshot
import com.spartan.ui.screens.ReminderChoices
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReminderConsentTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val preferences = PreferencesStore(app)
    private val exercise = ReminderEntity("exercise", "Exercise", "Move", 10, 30, true)
    private val today = LocalDate.now()
    private lateinit var db: AppDatabase
    private lateinit var repository: HealthRepository
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: ReminderScheduler
    private lateinit var choices: ReminderChoices

    @Before
    fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        repository = HealthRepository(db.healthDao(), db)
        WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().setExecutor { it.run() }.build())
        workManager = WorkManager.getInstance(app)
        scheduler = ReminderScheduler(app, workManager, ReminderEngine())
        choices = ReminderChoices(repository, preferences, scheduler)
        preferences.clear()
        preferences.setOnboardingComplete(true)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        WorkManagerTestInitHelper.closeWorkDatabase()
        db.close()
    }

    private fun grant() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun isScheduled(id: String) = workManager.getWorkInfosForUniqueWork(id).get().any { !it.state.isFinished }

    @Test
    fun grantingExerciseOnlyEnablesThatReminderAndConsumesTheRequest() = runBlocking {
        var requested = false
        choices.save(exercise) { requested = true }
        assertTrue(requested)
        assertTrue(repository.reminders.first().isEmpty())
        grant()
        choices.onPermissionResult(true)
        assertTrue(repository.reminders.first().single().enabled)
        assertTrue(isScheduled("exercise"))
        assertFalse(preferences.planRemindersEnabled.first())
        choices.save(exercise.copy(enabled = false)) { error("No prompt to disable") }
        choices.onPermissionResult(true)
        assertFalse(isScheduled("exercise"))
        assertFalse(repository.reminders.first().single().enabled)
    }

    @Test
    fun editingTheTimeStartsANewDelayForOnlyTheEditedReminder() = runBlocking {
        grant()
        val logging = exercise.copy(id = "health", title = "Health logging")
        listOf(exercise, logging).forEach { choices.save(it) { error("Already granted") } }
        fun activeId(id: String) = workManager.getWorkInfosForUniqueWork(id).get().single { !it.state.isFinished }.id
        val original = activeId(exercise.id)
        val other = activeId(logging.id)

        choices.save(exercise.copy(hour = 15)) { error("Already granted") }

        assertTrue(activeId(exercise.id) != original)
        assertEquals(other, activeId(logging.id))
    }

    private fun postedIds(): Set<Int> =
        app.getSystemService(NotificationManager::class.java).activeNotifications.map { it.id }.toSet()

    @Test
    fun disablingOneReminderDismissesOnlyItsOwnPostedCopy() = runBlocking {
        grant()
        val logging = exercise.copy(id = "health", title = "Health logging")
        listOf(exercise, logging).forEach {
            choices.save(it) { error("Already granted") }
            scheduler.notifyNow(it.id, it.title, it.body)
        }
        assertEquals(setOf(exercise.id.hashCode(), logging.id.hashCode()), postedIds())
        choices.save(exercise.copy(enabled = false)) { error("No prompt to disable") }
        assertEquals(setOf(logging.id.hashCode()), postedIds())
        assertFalse(isScheduled(exercise.id))
        assertTrue(isScheduled(logging.id))
        choices.save(logging.copy(enabled = false)) { error("No prompt to disable") }
        assertTrue(postedIds().isEmpty())
    }

    @Test
    fun disablingPlanRemindersDismissesBothSummariesAndKeepsExercise() = runBlocking {
        grant()
        choices.setPlanEnabled(true) { error("Already granted") }
        val summaries = listOf("activity-morning-digest", "evening-nudge")
        (summaries + exercise.id).forEach { scheduler.notifyNow(it, "Test", "Open") }
        assertEquals(3, postedIds().size)
        choices.setPlanEnabled(false) { error("No prompt to disable") }
        assertEquals(setOf(exercise.id.hashCode()), postedIds())
        assertFalse(preferences.planRemindersEnabled.first())
    }

    @Test
    fun planOfferDeclineAndPermissionDenialLeaveNudgesOffUntilExplicitGrant() = runBlocking {
        choices.setPlanEnabled(false) { error("No prompt for Not now") }
        assertTrue(preferences.remindersOfferSettled.first())
        assertFalse(preferences.planRemindersEnabled.first())
        choices.setPlanEnabled(true) {}
        choices.onPermissionResult(false)
        assertTrue(preferences.notificationPermissionDenied.first())
        grant()
        assertFalse(preferences.planRemindersEnabled.first())
        choices.setPlanEnabled(true) { error("Already granted") }
        assertTrue(PreferencesStore(app).planRemindersEnabled.first())
        assertFalse(preferences.notificationPermissionDenied.first())
        preferences.clear()
        assertFalse(preferences.planRemindersEnabled.first())
    }

    @Test
    fun optingOutCancelsThePendingDigestOnly() = runBlocking {
        choices.setPlanEnabled(true) {}
        assertFalse(preferences.planRemindersEnabled.first())
        grant()
        choices.onPermissionResult(true)
        assertTrue(preferences.planRemindersEnabled.first())
        choices.save(exercise) { error("Already granted") }
        val trigger = today.plusDays(1).atTime(7, 15).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        scheduler.scheduleActivityReminder("morning-digest", "Plan", "Open", trigger)
        assertTrue(isScheduled("activity-morning-digest"))
        choices.setPlanEnabled(false) { error("No prompt to disable") }
        assertFalse(preferences.planRemindersEnabled.first())
        assertFalse(isScheduled("activity-morning-digest"))
        assertTrue(isScheduled("exercise"))
    }

    @Test
    fun grantAfterEraseAndNewOnboardingCannotRestoreThePreviousChoice() = runBlocking {
        choices.save(exercise) {}
        repository.beginErasure()
        repository.deleteAllLocalData()
        preferences.clear()
        preferences.setOnboardingComplete(true)
        grant()
        choices.onPermissionResult(true)
        assertTrue(repository.reminders.first().isEmpty())
        assertFalse(isScheduled("exercise"))
        assertFalse(preferences.planRemindersEnabled.first())
    }

    @Test
    fun eveningTimeUsesLocalSixAfterLateRunsAndClockChangesAndRespectsCancellation() = runBlocking {
        val pacific = ZoneId.of("America/Los_Angeles")
        for (date in listOf(LocalDate.of(2026, 3, 7), LocalDate.of(2026, 10, 31))) {
            val evening = date.atTime(18, 0).atZone(pacific)
            val tomorrow = date.plusDays(1).atTime(18, 0).atZone(pacific)
            assertEquals(evening, EveningNudgeWorker.nextEvening(evening.minusHours(1)))
            assertEquals(tomorrow, EveningNudgeWorker.nextEvening(evening))
            assertEquals(tomorrow, EveningNudgeWorker.nextEvening(evening.plusHours(3)))
        }
        EveningNudgeWorker.schedule(workManager)
        val id = workManager.getWorkInfosForUniqueWork("evening_nudge").get().single().id
        val next = today.plusDays(1).atTime(18, 0).atZone(pacific)
        reanchorDailyWorker<EveningNudgeWorker>(workManager, id, next)
        assertEquals(next.toInstant().toEpochMilli(), workManager.getWorkInfoById(id).get()!!.nextScheduleTimeMillis)
        EveningNudgeWorker.cancel(workManager)
        reanchorDailyWorker<EveningNudgeWorker>(workManager, id, next)
        assertFalse(isScheduled("evening_nudge"))
    }

    @Test
    fun digestUsesTheActualCountForOneOrManyActivities() {
        fun message(count: Int) = app.resources.getQuantityString(R.plurals.reminders_digest_body, count, count, 12)
        assertEquals("1 activity, about 12 min. Tap to see your plan.", message(1))
        assertEquals("3 activities, about 12 min. Tap to see your plan.", message(3))
    }

    @Test
    fun eveningNudgeRequiresBothOnboardingAndOptInAndIdentifiesSamplePlans() = runBlocking {
        grant()
        val day = today.toEpochDay()
        repository.seedDailyPlanIfNeeded(CoachingEngine().buildPlan(ReadinessSnapshot(day, recoveryScore = 55)))
        repository.persistWhoopReadings(listOf(WhoopSnapshot(day, recoveryScore = 55, isMock = true)))
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        suspend fun nudge(hour: Int = 18) = postEveningNudge(
            app, today.atTime(hour, 0), repository, db.healthDao(), preferences, ReminderEngine(), scheduler,
        )
        nudge()
        assertTrue(manager.activeNotifications.isEmpty())
        preferences.setPlanRemindersEnabled(true)
        preferences.setOnboardingComplete(false)
        nudge()
        assertTrue(manager.activeNotifications.isEmpty())
        preferences.setOnboardingComplete(true)
        nudge(hour = 22)
        assertTrue(manager.activeNotifications.isEmpty())
        // The previous day's delayed work or a time zone change can wake this worker early.
        nudge(hour = 10)
        nudge(hour = 17)
        assertTrue(manager.activeNotifications.isEmpty())
        nudge()
        fun title() = manager.activeNotifications.single().notification.extras.getString(Notification.EXTRA_TITLE)!!
        assertTrue(title().startsWith("Sample data"))
        repository.persistWhoopReadings(listOf(WhoopSnapshot(day, recoveryScore = 55)))
        nudge()
        assertFalse(title().contains("Sample data"))
    }
}
