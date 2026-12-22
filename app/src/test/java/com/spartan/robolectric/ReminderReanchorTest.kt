package com.spartan.robolectric

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.model.WorkName
import androidx.work.testing.TestDriver
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.spartan.SpartanApp
import com.spartan.data.local.PreferencesStore
import com.spartan.data.local.ReminderEntity
import com.spartan.data.reminder.ActivityActionReceiver
import com.spartan.data.reminder.ReminderScheduler
import com.spartan.data.reminder.ReminderWorker
import com.spartan.domain.engine.ReminderEngine
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * A user reminder keeps the local time the user chose. WorkManager repeats periodic work by
 * elapsed time, so a late run, a time zone change or a DST change would otherwise move every later
 * reminder. These tests run the real periodic job through WorkManager's test driver. Moving the
 * device zone stands in for time passing: the worker only sees local time. Input keys and the tag
 * are spelled out because jobs store them and outlive app updates.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReminderReanchorTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val preferences = PreferencesStore(app)
    private val deviceZone = TimeZone.getDefault()
    private val exercise = ReminderEntity("exercise", "Exercise", "Move", 13, 30, true)
    private var clockSkew = 0L
    private var baseOffsetSeconds = 0
    private lateinit var workManager: WorkManager
    private lateinit var driver: TestDriver
    private lateinit var scheduler: ReminderScheduler

    @Before
    fun setup() = runBlocking {
        startWorkManager()
        scheduler = ReminderScheduler(app, workManager, ReminderEngine())
        preferences.clear()
        preferences.setOnboardingComplete(true)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(deviceZone)
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    private fun startWorkManager() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            app,
            Configuration.Builder()
                .setExecutor { it.run() }
                .setClock { System.currentTimeMillis() + clockSkew }
                .build(),
        )
        workManager = WorkManager.getInstance(app)
        driver = WorkManagerTestInitHelper.getTestDriver(app)!!
    }

    /** Use a fixed device zone in which it is now [hour]:00. [zoneShiftedBy] moves from it. */
    private fun atLocalTime(hour: Int) {
        val utc = LocalTime.now(ZoneOffset.UTC)
        var minutes = hour * 60 - (utc.hour * 60 + utc.minute)
        if (minutes > 12 * 60) minutes -= 24 * 60 else if (minutes < -12 * 60) minutes += 24 * 60
        baseOffsetSeconds = minutes * 60
        zoneShiftedBy(0)
    }

    /** Travel [hours] east (or west, when negative) of the zone [atLocalTime] chose, the same day. */
    private fun zoneShiftedBy(hours: Int) {
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.ofTotalSeconds(baseOffsetSeconds + hours * 3600)))
    }

    private fun at(day: LocalDate, hour: Int, minute: Int): ZonedDateTime =
        day.atTime(hour, minute).atZone(ZoneId.systemDefault())

    private fun schedule(reminder: ReminderEntity, clock: Clock = Clock.systemDefaultZone()): UUID {
        scheduler.schedule(reminder, clock)
        return workManager.getWorkInfosForUniqueWork(reminder.id).get().single().id
    }

    private fun info(id: UUID) = workManager.getWorkInfoById(id).get()!!

    private fun nextRun(id: UUID): ZonedDateTime =
        Instant.ofEpochMilli(info(id).nextScheduleTimeMillis).atZone(ZoneId.systemDefault())

    @SuppressLint("RestrictedApi")
    private fun spec(id: UUID) = WorkManagerImpl.getInstance(app).workDatabase.workSpecDao().getWorkSpec(id.toString())!!

    /**
     * Let WorkManager run the job now and wait until it has recorded the run and queued the job
     * again. A later run first moves WorkManager's clock past its 15-minute minimum between runs.
     */
    @SuppressLint("RestrictedApi")
    private fun runNow(id: UUID) {
        val runs = spec(id).periodCount
        if (runs == 0) {
            driver.setInitialDelayMet(id)
        } else {
            clockSkew += TimeUnit.MINUTES.toMillis(16)
            driver.setPeriodDelayMet(id)
        }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (spec(id).let { it.periodCount == runs || it.state != WorkInfo.State.ENQUEUED || it.scheduleRequestedAt == -1L }) {
            check(System.nanoTime() < deadline) { "The reminder job did not run" }
            Thread.sleep(10)
        }
    }

    private fun notifications() = app.getSystemService(NotificationManager::class.java)

    private fun posted(): List<String> =
        notifications().activeNotifications.map { it.notification.extras.getString(Notification.EXTRA_TITLE).orEmpty() }

    @Test
    fun lateRunPostsOnceThenReturnsToTheChosenLocalTime() = runBlocking<Unit> {
        atLocalTime(12)
        val id = schedule(exercise)
        zoneShiftedBy(3) // 15:00: WorkManager runs today's 13:30 reminder 90 minutes late
        runNow(id)

        val tomorrow = LocalDate.now().plusDays(1)
        assertEquals(listOf("Exercise"), posted())
        assertEquals(at(tomorrow, 13, 30), nextRun(id))
        assertEquals(listOf(id), workManager.getWorkInfosForUniqueWork("exercise").get().map { it.id })
        assertTrue("spartan_reminders" in info(id).tags)
        assertEquals(
            mapOf(
                "reminder_id" to "exercise", "title" to "Exercise", "body" to "Move", "days_of_week_mask" to 127,
                "hour" to 13, "minute" to 30, "due_epoch_day" to tomorrow.toEpochDay(),
            ),
            spec(id).input.keyValueMap,
        )

        // Waking again before tomorrow's 13:30 posts nothing and keeps the time.
        notifications().cancelAll()
        runNow(id)
        assertEquals(emptyList<String>(), posted())
        assertEquals(at(tomorrow, 13, 30), nextRun(id))
        assertEquals(2, info(id).generation)
    }

    @Test
    fun earlyWakePostsNothingAndKeepsTodaysTime() = runBlocking<Unit> {
        atLocalTime(15)
        val id = schedule(exercise.copy(hour = 16, minute = 45))
        runNow(id) // before 16:45, as after a move to a zone further west

        assertEquals(emptyList<String>(), posted())
        assertEquals(at(LocalDate.now(), 16, 45), nextRun(id))
    }

    @Test
    fun firstRunComesAtTheChosenLocalTime() = runBlocking<Unit> {
        // WorkManager adds the delay to its own enqueue time: from the chosen minute, never before.
        atLocalTime(15)
        val due = at(LocalDate.now(), 16, 45)
        val first = nextRun(schedule(exercise.copy(hour = 16, minute = 45)))
        assertTrue("$first", !first.isBefore(due) && first.isBefore(due.plusSeconds(5)))

        // Half a millisecond past 21:00 the evening before DST starts, and past 19:00 the evening
        // before it ends: exactly 10 h and 14 h to 08:00.
        val pacific = ZoneId.of("America/Los_Angeles")
        for ((now, hours) in listOf(
            ZonedDateTime.of(2027, 3, 13, 21, 0, 0, 500_000, pacific) to 10L,
            ZonedDateTime.of(2027, 11, 6, 19, 0, 0, 500_000, pacific) to 14L,
        )) {
            val id = schedule(exercise.copy(hour = 8, minute = 0), Clock.fixed(now.toInstant(), pacific))
            assertEquals(TimeUnit.HOURS.toMillis(hours), info(id).initialDelayMillis)
            assertEquals(now.toLocalDate().plusDays(1).toEpochDay(), spec(id).input.getLong("due_epoch_day", 0))
        }
    }

    @Test
    fun zoneChangeKeepsTheChosenLocalTimeInTheNewZone() = runBlocking<Unit> {
        atLocalTime(15)
        val id = schedule(exercise.copy(hour = 16, minute = 45))
        zoneShiftedBy(-3) // three hours west: 12:00, before the chosen time
        runNow(id)
        assertEquals(emptyList<String>(), posted())
        assertEquals(at(LocalDate.now(), 16, 45), nextRun(id))

        zoneShiftedBy(2) // two hours east of the start: 17:00, after today's 16:45
        runNow(id)
        assertEquals(listOf("Exercise"), posted())
        assertEquals(at(LocalDate.now().plusDays(1), 16, 45), nextRun(id))
    }

    @Test
    fun dstChangeKeepsTheChosenLocalTime() = runBlocking<Unit> {
        val pacific = ZoneId.of("America/Los_Angeles")
        val id = schedule(exercise.copy(hour = 8, minute = 0))
        suspend fun reanchorAt(now: ZonedDateTime): ZonedDateTime {
            TestListenableWorkerBuilder<ReminderWorker>(app).setId(id).setInputData(spec(id).input).build()
                .reanchorReminder(workManager, now) { null }
            return Instant.ofEpochMilli(info(id).nextScheduleTimeMillis).atZone(pacific)
        }
        // A run 40 minutes late on the day before DST starts, then before it ends: 08:00 holds.
        assertEquals(
            ZonedDateTime.of(2027, 3, 14, 8, 0, 0, 0, pacific),
            reanchorAt(ZonedDateTime.of(2027, 3, 13, 8, 40, 0, 0, pacific)),
        )
        assertEquals(
            ZonedDateTime.of(2027, 11, 7, 8, 0, 0, 0, pacific),
            reanchorAt(ZonedDateTime.of(2027, 11, 6, 8, 40, 0, 0, pacific)),
        )
        assertEquals(LocalDate.of(2027, 11, 7).toEpochDay(), spec(id).input.getLong("due_epoch_day", 0))
        assertEquals(listOf(id), workManager.getWorkInfosForUniqueWork("exercise").get().map { it.id })
    }

    @Test
    fun maskedDayPostsNothingButStillReturnsToTheChosenTime() = runBlocking<Unit> {
        atLocalTime(12)
        val today = 1 shl (LocalDate.now().dayOfWeek.value - 1)
        val id = schedule(exercise.copy(daysOfWeekMask = 127 and today.inv()))
        zoneShiftedBy(3) // 15:00: late for 13:30, but today is switched off
        runNow(id)

        assertEquals(emptyList<String>(), posted())
        assertEquals(at(LocalDate.now().plusDays(1), 13, 30), nextRun(id))
    }

    @Test
    @Config(application = SpartanApp::class)
    fun legacyJobWithoutATimeUsesTheSavedReminderOrIsLeftAlone() = runBlocking<Unit> {
        atLocalTime(15)
        // A job scheduled before reminders carried their time.
        val legacy = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(1, TimeUnit.HOURS)
            .addTag("spartan_reminders")
            .setInputData(
                workDataOf("reminder_id" to "exercise", "title" to "Exercise", "body" to "Move", "days_of_week_mask" to 127),
            )
            .build()
        workManager.enqueueUniquePeriodicWork("exercise", ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, legacy).result.get()

        runNow(legacy.id) // no saved reminder: it posts as before and the job is left alone
        assertEquals(listOf("Exercise"), posted())
        assertEquals(0, info(legacy.id).generation)
        assertEquals(setOf("reminder_id", "title", "body", "days_of_week_mask"), spec(legacy.id).input.keyValueMap.keys)

        EntryPointAccessors.fromApplication(app, ActivityActionReceiver.ReceiverEntryPoint::class.java)
            .repository().upsertReminder(exercise)
        notifications().cancelAll()
        runNow(legacy.id) // the saved 13:30 anchors it; without a due day this run still posts
        assertEquals(listOf("Exercise"), posted())
        assertEquals(at(LocalDate.now().plusDays(1), 13, 30), nextRun(legacy.id))
        assertEquals(listOf(legacy.id), workManager.getWorkInfosForUniqueWork("exercise").get().map { it.id })
        assertTrue("spartan_reminders" in info(legacy.id).tags)
        val input = spec(legacy.id).input
        assertEquals(listOf(13, 30), listOf(input.getInt("hour", -1), input.getInt("minute", -1)))
        assertEquals(listOf("exercise", "Exercise", "Move"), listOf("reminder_id", "title", "body").map { input.getString(it) })
    }

    @Test
    @SuppressLint("RestrictedApi")
    fun anchoredJobSurvivesARestartedWorkManager() = runBlocking<Unit> {
        atLocalTime(15)
        val id = schedule(exercise.copy(hour = 16, minute = 45))
        runNow(id)
        val anchored = at(LocalDate.now(), 16, 45)
        assertEquals(anchored, nextRun(id))

        // The test database lives in memory. Carry the job's rows into a new WorkManager, as a
        // restarted process reads them from disk, and reschedule as WorkManager does after a reboot.
        val key = id.toString()
        val before = WorkManagerImpl.getInstance(app).workDatabase
        val row = before.workSpecDao().getWorkSpec(key)!!
        val tags = before.workTagDao().getTagsForWorkSpecId(key).toSet()
        val names = before.workNameDao().getNamesForWorkSpecId(key)
        WorkManagerTestInitHelper.closeWorkDatabase()
        startWorkManager()
        WorkManagerImpl.getInstance(app).run {
            workDatabase.workSpecDao().insertWorkSpec(row)
            workDatabase.workTagDao().insertTags(key, tags)
            names.forEach { workDatabase.workNameDao().insert(WorkName(it, key)) }
            rescheduleEligibleWork()
        }

        assertEquals(listOf(id), workManager.getWorkInfosForUniqueWork("exercise").get().map { it.id })
        assertEquals(WorkInfo.State.ENQUEUED, info(id).state)
        assertTrue("spartan_reminders" in info(id).tags)
        assertEquals(anchored, nextRun(id))
        runNow(id) // still before 16:45: nothing is posted and the time holds
        assertEquals(emptyList<String>(), posted())
        assertEquals(anchored, nextRun(id))
    }
}
