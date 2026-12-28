package com.spartan.robolectric

import com.spartan.domain.model.DayFeel
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.engine.CoachingOptions
import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.spartan.data.local.AppDatabase
import com.spartan.data.local.PreferencesStore
import com.spartan.data.local.WhoopCycleEntity
import com.spartan.data.reminder.DailyPlanRefreshWorker
import com.spartan.data.reminder.DailyPlanRefreshWorker.Companion.KEY_RETRY_DAY
import com.spartan.data.reminder.DailyPlanRefreshWorker.Companion.UNIQUE_MORNING_RETRY
import com.spartan.data.reminder.ReminderScheduler
import com.spartan.data.reminder.ReminderWorker
import com.spartan.data.reminder.digestTitle
import com.spartan.data.reminder.morningRetryAt
import com.spartan.data.repository.HealthRepository
import com.spartan.data.security.InMemoryTokenStore
import com.spartan.data.security.SecureTokenStore
import com.spartan.data.whoop.LocalFirstWhoopClient
import com.spartan.data.whoop.WhoopAuthManager
import com.spartan.data.whoop.WhoopClient
import com.spartan.data.whoop.WhoopConfig
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.ReminderEngine
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.domain.model.WhoopSnapshot
import com.spartan.domain.usecase.DailyPlanSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** A real Room plan and WorkManager queue, with a local fake WHOOP source and local clock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MorningRefreshTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val preferences = PreferencesStore(context)
    private val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries().build()
    private val repository = HealthRepository(database.healthDao(), database)
    private val tokens = InMemoryTokenStore()
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: ReminderScheduler
    // Future day keeps the one-shot digest queued whatever the test host's current wall time.
    private val date = LocalDate.now().plusDays(1)
    private val day = date.toEpochDay()
    private val retry = workDataOf(KEY_RETRY_DAY to day)
    private val digest = "activity-morning-digest"
    private var fetches = 0
    private var fetch: suspend () -> List<WhoopSnapshot> = { listOf(WhoopSnapshot(day)) }
    private val source = object : WhoopClient {
        override val isMock = false
        override suspend fun fetchRecentDays(days: Int): List<WhoopSnapshot> {
            fetches++
            return fetch()
        }
    }

    @Before
    fun setUp() = runBlocking<Unit> {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor { it.run() }.build())
        workManager = WorkManager.getInstance(context)
        scheduler = ReminderScheduler(context, workManager, ReminderEngine())
        tokens.save(SecureTokenStore.WHOOP_ACCESS, "test-only")
        preferences.setOnboardingComplete(true)
        preferences.setPlanRemindersEnabled(true)
    }

    @After
    fun close() {
        database.close()
    }

    private fun at(hour: Int, minute: Int = 0) = date.atTime(hour, minute).atZone(ZoneId.systemDefault())

    private suspend fun runRefresh(
        hour: Int,
        minute: Int = 0,
        input: Data = Data.EMPTY,
        live: Boolean = true,
        attempt: Int = 0,
        client: WhoopClient = source,
    ) {
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                DailyPlanRefreshWorker(
                    appContext, workerParameters,
                    DailyPlanSync(repository, client, CoachingEngine(), preferences, context),
                    scheduler, repository, preferences,
                    WhoopAuthManager(context, WhoopConfig(clientId = "fake", clientSecret = "fake", enabled = live), tokens),
                )
        }
        val worker = TestListenableWorkerBuilder<DailyPlanRefreshWorker>(context)
            // Production's first run has zero previous attempts. The test builder defaults to one.
            .setRunAttemptCount(attempt).setWorkerFactory(factory).setInputData(input).build()
        val time = at(hour, minute)
        assertEquals(ListenableWorker.Result.success(), worker.refresh(Clock.fixed(time.toInstant(), time.zone)))
    }

    private fun queued(name: String) =
        workManager.getWorkInfosForUniqueWork(name).get().filterNot { it.state.isFinished }.map { it.id }

    @Test
    fun nextRefreshReturnsToLocalFourAfterStandbyAndClockChanges() {
        val pacific = ZoneId.of("America/Los_Angeles")
        for (today in listOf(LocalDate.of(2026, 3, 7), LocalDate.of(2026, 10, 31))) {
            val delayed = today.atTime(9, 19).atZone(pacific)
            val expected = today.plusDays(1).atTime(4, 0).atZone(pacific)
            assertEquals(expected, DailyPlanRefreshWorker.nextRefresh(delayed))
            assertEquals(expected, DailyPlanRefreshWorker.nextRefresh(expected.minusMinutes(1)))
            assertEquals(expected.plusDays(1), DailyPlanRefreshWorker.nextRefresh(expected))
        }
    }

    @Test
    fun reanchoringOnlyUpdatesTheExistingPeriodicRequest() = runBlocking<Unit> {
        DailyPlanRefreshWorker.schedule(workManager)
        val id = queued("daily_plan_refresh").single()
        val delayed = at(9, 30)
        DailyPlanRefreshWorker.reanchor(workManager, id, delayed)
        assertEquals(id, queued("daily_plan_refresh").single())
        assertEquals(
            date.plusDays(1).atTime(4, 0).atZone(delayed.zone).toInstant().toEpochMilli(),
            workManager.getWorkInfoById(id).get()!!.nextScheduleTimeMillis,
        )
        DailyPlanRefreshWorker.cancel(workManager)
        DailyPlanRefreshWorker.reanchor(workManager, id, delayed)
        assertTrue(queued("daily_plan_refresh").isEmpty())
    }

    @Test
    fun pendingSchedulesOneRetryAndReadyReplacesDigestPreservingCheckoffs() = runBlocking<Unit> {
        runRefresh(4)
        runRefresh(4, 5)
        assertEquals(1, queued(UNIQUE_MORNING_RETRY).size)
        val pending = queued(digest).single()
        val doneId = repository.activitiesForDay(day).first().id
        repository.updateActivityStatus(doneId, ActivityStatus.DONE)

        fetch = { listOf(WhoopSnapshot(day, recoveryScore = 74)) }
        runRefresh(7, input = retry)
        assertNotEquals(pending, queued(digest).single())
        assertEquals(ActivityStatus.DONE, repository.activitiesForDay(day).single { it.id == doneId }.status)
        scheduler.cancelMorningRefresh()
        assertTrue(queued(digest).isEmpty())
        assertTrue(queued(UNIQUE_MORNING_RETRY).isEmpty())
    }

    private suspend fun updateFromForeground(outcome: DailyPlanSync.Outcome, hour: Int, minute: Int = 0) {
        val time = at(hour, minute)
        scheduler.updateMorningWork(
            outcome, day, repository.erasureGeneration, repository, preferences,
            WhoopAuthManager(context, WhoopConfig(clientId = "fake", clientSecret = "fake", enabled = true), tokens),
            clock = Clock.fixed(time.toInstant(), time.zone),
        )
    }

    @Test
    fun sixAmSourceSwitchRearmsOnceAndManualScoreReplacesDigestWithoutAnotherFetch() = runBlocking<Unit> {
        runRefresh(4)
        val previousDigest = queued(digest).single()
        val previousRetry = queued(UNIQUE_MORNING_RETRY).single()
        repository.invalidateWhoopSource()
        scheduler.cancelMorningRefresh()

        val sync = DailyPlanSync(repository, source, CoachingEngine(), preferences, context)
        val pending = sync.sync(day, forceReseed = true)
        updateFromForeground(pending, 6)
        updateFromForeground(pending, 6, 5)
        val pendingDigest = queued(digest).single()
        assertNotEquals(previousDigest, pendingDigest)
        assertNotEquals(previousRetry, queued(UNIQUE_MORNING_RETRY).single())
        assertEquals(2, fetches)

        fetch = { listOf(WhoopSnapshot(day, recoveryScore = 74)) }
        updateFromForeground(sync.sync(day), 6, 25)
        assertEquals(3, fetches)
        assertTrue(queued(UNIQUE_MORNING_RETRY).isEmpty())
        assertNotEquals(pendingDigest, queued(digest).single())
    }

    @Test
    fun foregroundUpdateRetiresDisabledDigestAndNeverRearmsLateOrSupersededWork() = runBlocking<Unit> {
        val sync = DailyPlanSync(repository, source, CoachingEngine(), preferences, context)
        val pending = sync.sync(day)
        updateFromForeground(pending, 6)
        assertEquals(1, queued(digest).size)
        preferences.setPlanRemindersEnabled(false)
        updateFromForeground(pending, 6, 5)
        assertTrue(queued(digest).isEmpty())
        assertEquals(1, queued(UNIQUE_MORNING_RETRY).size)

        scheduler.cancelMorningRefresh()
        preferences.setPlanRemindersEnabled(true)
        updateFromForeground(pending, 7, 15)
        repository.invalidateWhoopSource()
        updateFromForeground(pending, 6, 10)
        assertTrue(queued(digest).isEmpty())
        assertTrue(queued(UNIQUE_MORNING_RETRY).isEmpty())
        assertEquals(1, fetches)
    }

    @Test
    fun lateOrDisconnectedRetryNeverFetchesAndErasedOnboardingSuppressesAllWork() = runBlocking<Unit> {
        runRefresh(7, 15, retry)
        runRefresh(7, input = retry, attempt = 1)
        runRefresh(7, input = workDataOf(KEY_RETRY_DAY to day - 1))
        runRefresh(7, input = retry, live = false)
        tokens.clearAll()
        runRefresh(7, input = retry)
        preferences.clear()
        runRefresh(4)
        assertEquals(0, fetches)
        assertTrue(queued(digest).isEmpty())
        assertTrue(queued(UNIQUE_MORNING_RETRY).isEmpty())
    }

    @Test
    fun accessRevokedDuringRetryReplacesPendingDigestWithImportedPlan() = runBlocking<Unit> {
        val dao = database.whoopCycleDao()
        dao.upsertCycles(listOf(WhoopCycleEntity(day, recoveryScore = 74)))
        val client = LocalFirstWhoopClient(source, dao)
        runRefresh(4, client = client)
        val pending = queued(digest).single()

        fetch = { tokens.clearAll(); throw IOException("revoked") }
        runRefresh(7, input = retry, client = client)
        assertEquals(WhoopSource.IMPORT, preferences.planSource(day))
        assertNotEquals(pending, queued(digest).single())
        assertEquals(2, fetches)
    }

    @Test
    fun accessRevokedDuringRetryWithoutAnImportRetiresThePendingDigest() = runBlocking<Unit> {
        runRefresh(4)
        assertEquals(1, queued(digest).size)
        fetch = { tokens.clearAll(); throw IOException("revoked") }
        runRefresh(7, input = retry)
        assertTrue(queued(digest).isEmpty())
        assertEquals(2, fetches)
    }

    @Test
    fun signOutOrErasureDuringRetryCannotRearmTheImportedDigest() = runBlocking<Unit> {
        val dao = database.whoopCycleDao()
        dao.upsertCycles(listOf(WhoopCycleEntity(day, recoveryScore = 74)))
        val client = LocalFirstWhoopClient(source, dao)
        for (erase in listOf(false, true)) {
            tokens.save(SecureTokenStore.WHOOP_ACCESS, "test-only")
            fetch = { listOf(WhoopSnapshot(day)) }
            runRefresh(4, client = client)
            assertEquals(1, queued(digest).size)
            fetch = {
                tokens.clearAll()
                scheduler.cancelMorningRefresh()
                if (erase) repository.beginErasure() else repository.invalidateWhoopSource()
                throw IOException("disconnected")
            }
            runRefresh(7, input = retry, client = client)
            assertTrue(queued(digest).isEmpty())
            assertTrue(queued(UNIQUE_MORNING_RETRY).isEmpty())
        }
        assertEquals(4, fetches)
    }

    @Test
    fun failedFetchGetsOneScheduledAttemptAndNoGenericRetryOrFalseDigest() = runBlocking<Unit> {
        fetch = { throw IOException("offline") }
        runRefresh(4)
        val onlyRetry = queued(UNIQUE_MORNING_RETRY).single()
        runRefresh(7, input = retry)
        assertEquals(onlyRetry, queued(UNIQUE_MORNING_RETRY).single())
        assertTrue(queued(digest).isEmpty())
        assertEquals(2, fetches)
    }

    @Test
    fun optOutAndSystemDenialSuppressOnlyTheNotificationAndSecondErasureSweepCancelsRetry() = runBlocking<Unit> {
        preferences.setPlanRemindersEnabled(false)
        runRefresh(4)
        assertTrue(queued(digest).isEmpty())
        assertEquals(1, queued(UNIQUE_MORNING_RETRY).size)
        preferences.setPlanRemindersEnabled(true)
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runRefresh(4)
        assertTrue(queued(digest).isEmpty())
        scheduler.purgeRemindersAfterErasure()
        assertTrue(queued(UNIQUE_MORNING_RETRY).isEmpty())
    }

    @Test
    fun readyAndImportOnlyDoNotRetryAndErasureOrCancellationCannotArmWork() = runBlocking<Unit> {
        runRefresh(4, live = false)
        assertTrue(queued(UNIQUE_MORNING_RETRY).isEmpty())
        fetch = { listOf(WhoopSnapshot(day, recoveryScore = 74)) }
        runRefresh(4)
        assertTrue(queued(UNIQUE_MORNING_RETRY).isEmpty())
        scheduler.cancelMorningRefresh()

        fetch = { repository.beginErasure(); listOf(WhoopSnapshot(day)) }
        runRefresh(4)
        fetch = { throw CancellationException("stopped") }
        assertTrue(runCatching { runRefresh(4) }.exceptionOrNull() is CancellationException)
        assertTrue(queued(UNIQUE_MORNING_RETRY).isEmpty())
        assertTrue(queued(digest).isEmpty())
    }

    @Test
    fun pendingAndImportedFallbackRetryOnlyBeforeSevenWithExplicitSampleAndImportLabels() {
        val ready = ReadinessSnapshot(day, recoveryScore = 65)
        val plan = CoachingEngine().buildPlan(ready)
        val outcome = DailyPlanSync.Outcome(ready, plan, null, failed = false, source = WhoopSource.LIVE)
        val fallback = outcome.copy(usedImportFallback = true, source = WhoopSource.IMPORT)
        val neutral = DailyPlanSync.Outcome(null, null, null, failed = false)
        assertNull(morningRetryAt(neutral, at(4)))
        assertEquals(at(7), morningRetryAt(neutral.copy(source = WhoopSource.LIVE), at(4)))
        val stale = outcome.copy(readiness = ready.copy(isStale = true, cycleEpochDay = day - 1))
        val sample = stale.copy(plan = plan.copy(isMock = true))
        assertEquals(at(7), morningRetryAt(stale, at(4)))
        assertEquals(at(7), morningRetryAt(fallback, at(4)))
        assertNull(morningRetryAt(outcome, at(4)))
        assertNull(morningRetryAt(stale, at(7)))
        assertNull(morningRetryAt(stale.copy(superseded = true), at(4)))
        assertNull(morningRetryAt(sample, at(4)))
    }

    /** The morning reminder says what Today says, so the two never disagree, and names where the readings came from. */
    @Test
    fun theMorningTitle_isTodaysOwnAnswer() {
        fun title(readiness: ReadinessSnapshot, source: WhoopSource, options: CoachingOptions = CoachingOptions()): String {
            val plan = CoachingEngine().buildPlan(readiness, options)
            return digestTitle(context, plan, DailyPlanSync.Outcome(readiness, plan, null, failed = false, source = source))
        }
        val low = ReadinessSnapshot(day, recoveryScore = 20, band = ReadinessBand.fromRecovery(20))
        val high = ReadinessSnapshot(day, recoveryScore = 90, band = ReadinessBand.fromRecovery(90))
        assertEquals("Make room for rest", title(low, WhoopSource.LIVE))
        assertEquals("Sample data: Make room for rest", title(low, WhoopSource.SAMPLE))
        assertEquals("From your import: Make room for rest", title(low, WhoopSource.IMPORT))
        assertEquals("Make room for rest", title(high, WhoopSource.LIVE, CoachingOptions(painFlag = true)))
        // A day planned from the person's own answer has no reading to name.
        assertEquals("Go easier today", title(ReadinessSnapshot(day, band = DayFeel.TIRED.band, feel = DayFeel.TIRED).copy(isStale = false), WhoopSource.IMPORT))
        assertEquals("From your import: No score for today yet", title(high.copy(isStale = true, cycleEpochDay = day - 1), WhoopSource.IMPORT))
    }

    @Test
    fun disabledSystemNotificationsOrChannelPreventReminderScheduling() {
        val manager = context.getSystemService(NotificationManager::class.java)
        assertTrue(scheduler.hasNotificationPermission())
        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(scheduler.hasNotificationPermission())
        shadowOf(manager).setNotificationsEnabled(true)
        manager.createNotificationChannel(
            NotificationChannel(ReminderWorker.CHANNEL_ID, "Spartan", NotificationManager.IMPORTANCE_NONE),
        )
        assertFalse(scheduler.hasNotificationPermission())
    }

    @Test
    fun digestCannotFireBeforeItsSlotDuringQuietHoursOrAnotherMorning() {
        assertTrue(ReminderWorker.inDigestWindow(day, at(7, 15)))
        assertFalse(ReminderWorker.inDigestWindow(day, at(7, 14)))
        assertFalse(ReminderWorker.inDigestWindow(day, at(22)))
        assertFalse(ReminderWorker.inDigestWindow(day - 1, at(7, 15)))
    }
}
