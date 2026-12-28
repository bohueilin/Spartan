package com.spartan.robolectric

import android.app.Application
import com.spartan.data.local.AppDatabase
import com.spartan.data.local.toDomain
import com.spartan.data.whoop.WhoopClient
import com.spartan.data.whoop.WhoopFetch
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.VerdictEngine
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.DayFeel
import com.spartan.domain.model.WhoopSnapshot
import com.spartan.domain.model.WorkoutLog
import com.spartan.domain.model.WorkoutType
import com.spartan.domain.usecase.DailyPlanSync
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate

/** A day without a score is planned from the person's own answer, until a score or a pain report takes over. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DayFeelTest {
    private val app = MainViewModelHarness()
    private val day = LocalDate.now().toEpochDay()
    private var readings: List<WhoopSnapshot> = emptyList()
    private var offline = false
    private val whoop = object : WhoopClient {
        override val isMock = false
        override suspend fun fetchRecentDays(days: Int) = readings
        override suspend fun fetchWithSource(days: Int) =
            if (offline) throw IOException("offline") else WhoopFetch(readings, if (readings.isEmpty()) WhoopSource.NONE else WhoopSource.IMPORT)
    }

    @Before fun setUp() = app.setUp()
    @After fun tearDown() = app.tearDown()

    private fun sync(force: Boolean = false) = runBlocking {
        DailyPlanSync(app.repository, whoop, CoachingEngine(), app.preferences, app.context).sync(day, forceReseed = force)
    }

    private fun answer(feel: DayFeel) = runBlocking { app.preferences.setDayFeel(day, feel) }.let { sync(force = true) }

    private fun saved(): List<DailyActivity> = runBlocking { app.repository.activitiesForDay(day) }

    private fun feltRows() = saved().filter { it.ruleId == RuleIds.FEEL_CHECK_IN }

    @Test
    fun withNoDataAtAll_anAnswerGivesAPlan_andALaterSyncKeepsIt() {
        app.start()
        assertNull(sync().plan)
        assertTrue(saved().isEmpty())

        val outcome = answer(DayFeel.GOOD)
        assertEquals(DayFeel.GOOD, outcome.plan?.feel)
        assertEquals(listOf("Steady cardio"), feltRows().map { it.title })
        assertTrue("no reading is invented", VerdictEngine.verdict(outcome.readiness, null) is MorningVerdict.Pending)

        runBlocking { app.repository.updateActivityStatus(feltRows().single().id, ActivityStatus.DONE) }
        assertEquals(DayFeel.GOOD, sync().plan?.feel)
        assertEquals(ActivityStatus.DONE, feltRows().single().status)
    }

    @Test
    fun changingTheAnswer_replansTheDay() {
        app.start()
        answer(DayFeel.GOOD)
        answer(DayFeel.WORN_OUT)
        assertEquals(setOf("Loosen hips and shoulders", "Take an easy walk"), feltRows().map { it.title }.toSet())
    }

    @Test
    fun yesterdaysAnswer_neverPlansToday() {
        app.start()
        runBlocking { app.preferences.setDayFeel(day - 1, DayFeel.GOOD) }
        assertNull(sync().plan)
    }

    @Test
    fun oldFiles_areReplacedByTheAnswer_andAScoreReplacesTheAnswer() {
        app.start()
        readings = listOf(WhoopSnapshot(dateEpochDay = day - 2, recoveryScore = 90))
        sync()
        assertTrue(saved().any { it.ruleId == RuleIds.STALE_DATA_FALLBACK })

        val felt = answer(DayFeel.TIRED)
        assertTrue(saved().none { it.ruleId == RuleIds.STALE_DATA_FALLBACK })
        assertEquals("the old cycle is still named", day - 2, felt.readiness?.cycleEpochDay)

        readings = listOf(WhoopSnapshot(dateEpochDay = day, recoveryScore = 55))
        val scored = sync()
        assertNull(scored.plan?.feel)
        assertTrue(scored.replacedHoldingPlan)
        assertTrue(feltRows().isEmpty())
        assertTrue(saved().any { it.ruleId == RuleIds.GOOD_RECOVERY_GREENLIGHT })
    }

    @Test
    fun onceAScorePlannedTheDay_goingOfflineNeverBringsTheAnswerBack() {
        app.start()
        answer(DayFeel.WORN_OUT)
        readings = listOf(WhoopSnapshot(dateEpochDay = day, recoveryScore = 55))
        sync()
        val planned = saved().map { it.id }.toSet()

        offline = true
        assertNull(sync().plan?.feel)
        assertTrue(feltRows().isEmpty())
        assertEquals(planned, saved().map { it.id }.toSet())
    }

    @Test
    fun aFailedSync_keepsWhatThePersonSnoozed() {
        app.start()
        readings = listOf(WhoopSnapshot(dateEpochDay = day - 2, recoveryScore = 90))
        answer(DayFeel.GOOD)
        runBlocking { app.repository.updateActivityStatus(feltRows().single().id, ActivityStatus.SKIPPED) }
        offline = true
        sync()
        assertEquals(ActivityStatus.SKIPPED, feltRows().single().status)
    }

    @Test
    fun aPainReport_comesBeforeTheAnswer() {
        app.start()
        answer(DayFeel.GOOD)
        runBlocking { app.repository.addWorkout(WorkoutLog(WorkoutType.ZONE_2, 20, 20, 5, painFlag = true)) }
        sync()
        assertTrue(saved().any { it.ruleId == RuleIds.PAIN_DELOAD })
        assertTrue(feltRows().isEmpty())
    }

    @Test
    fun anUnusualReadingWithoutAScore_comesBeforeTheAnswer() {
        app.start()
        val usual = (2L..7L).map { WhoopSnapshot(dateEpochDay = day - it, respiratoryRate = 14.0) }.reversed()
        readings = usual
        answer(DayFeel.GOOD)
        assertEquals(1, feltRows().size)

        readings = usual + WhoopSnapshot(dateEpochDay = day, respiratoryRate = 18.0)
        assertNull(sync().plan?.feel)
        assertTrue(saved().any { it.ruleId == RuleIds.CLINICIAN_REFERRAL })
        assertTrue(feltRows().isEmpty())
    }

    @Test
    fun anAnswerGivenOffline_neverReplacesAPlanMadeFromAScore() {
        app.start()
        runBlocking { app.preferences.setOnboardingComplete(true) }
        readings = listOf(WhoopSnapshot(dateEpochDay = day, recoveryScore = 25))
        sync()
        val planned = saved().map { it.id }.toSet()

        offline = true
        assertNull(answer(DayFeel.GOOD).plan?.feel)
        assertEquals(planned, saved().map { it.id }.toSet())
    }
}
