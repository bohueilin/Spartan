package com.spartan.robolectric

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.AppDatabase
import com.spartan.data.local.DailyActivityEntity
import com.spartan.data.local.DailyReflectionEntity
import com.spartan.data.local.GoalEntity
import com.spartan.data.local.HealthDao
import com.spartan.data.local.ConnectionStatus
import com.spartan.data.local.IntegrationProvider
import com.spartan.data.whoop.WhoopConfig
import com.spartan.data.local.MetricEntryEntity
import com.spartan.data.local.PreferencesStore
import com.spartan.data.local.toDomain
import com.spartan.data.repository.HealthRepository
import com.spartan.data.whoop.WhoopClient
import com.spartan.data.whoop.WhoopFetch
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.GoalBaselines
import com.spartan.domain.engine.GoalEngine
import com.spartan.domain.engine.GoalPlanning
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.GoalStatus
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.forPlanPrompts
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.DailyPlan
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.ReflectionMood
import com.spartan.domain.model.TimeOfDay
import com.spartan.domain.model.WhoopSnapshot
import com.spartan.domain.model.WorkoutLog
import com.spartan.domain.model.WorkoutType
import com.spartan.domain.usecase.DailyPlanSync
import com.spartan.ui.widget.currentWidgetVerdict
import kotlinx.coroutines.CoroutineStart
import com.spartan.ui.screens.CONSISTENCY_WINDOW_DAYS
import com.spartan.ui.screens.RECOVERY_CATEGORIES
import com.spartan.ui.screens.RECOVERY_WORKOUTS
import com.spartan.ui.screens.TRAINING_CATEGORIES
import com.spartan.ui.screens.TRAINING_WORKOUTS
import com.spartan.ui.screens.habitSessionsInWindow
import com.spartan.ui.screens.personalGoalHistory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The real queries behind goal progress, the sync's saved-plan check, the export and plan
 * regeneration, run against a real (in-memory) Room database — plus full erasure racing a sync
 * that was already running: whatever the sync fetched or wrote, the erased store stays erased.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HealthDaoTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var dao: HealthDao
    private lateinit var repository: HealthRepository
    private val today = 20_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.healthDao()
        repository = HealthRepository(dao, db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private val waitingGoal = GoalEntity("sleep", GoalType.SLEEP_RECOVERY, 10.0, null, today - 10, today + 18, GoalStatus.ACTIVE)

    @Test
    fun lateSleepImport_usesTheOriginalBaselineWindowAndStartsShowingProgress() = runBlocking<Unit> {
        dao.upsertGoal(waitingGoal)
        val start = waitingGoal.startEpochDay
        val rows = repository.goals.first()
        val empty = repository.personalGoalHistory(rows, emptyList(), today)
        assertNull(empty.goals.single().baselineValue)
        repository.persistWhoopReadings(
            listOf(start - 14 to 50, start - 13 to 70, start to 90, today to 88).map { (day, score) ->
                WhoopSnapshot(day, sleepPerformance = score, isMock = false)
            },
        )

        val history = repository.personalGoalHistory(rows, repository.metricReadings().first(), today)
        val goal = history.goals.single()
        assertEquals(80.0, goal.baselineValue)
        assertEquals(goal, repository.goals.first().single())
        assertEquals(1.0, GoalEngine.progress(goal.toDomain(), history.readings, today).fraction, 0.0001)
    }

    @Test
    fun sleepHistory_backfillsAPausedGoalWithoutRewritingAnUnattributedLegacyBaseline() = runBlocking<Unit> {
        val draft = GoalPlanning.draft(GoalPreset.SLEEP_BETTER, GoalBaselines())
        val paused = waitingGoal.copy(status = GoalStatus.PAUSED, targetValue = draft.targetValue)
        val legacy = waitingGoal.copy(id = "legacy", baselineValue = 75.0)
        dao.upsertGoal(paused)
        dao.upsertGoal(legacy)
        val start = LocalDate.ofEpochDay(paused.startEpochDay)
        repository.addMetric(MetricType.SLEEP_PERFORMANCE, 75.0, HealthRepository.SAMPLE_WHOOP_NOTE, start)
        repository.addMetric(MetricType.SLEEP_PERFORMANCE, 60.0, "WHOOP", start.plusDays(1))

        repository.personalGoalHistory(repository.goals.first(), repository.metricReadings().first(), today)

        val rows = repository.goals.first().associateBy { it.id }
        assertEquals(legacy, rows.getValue(legacy.id))
        val saved = rows.getValue(paused.id)
        assertEquals(paused.copy(baselineValue = 60.0), saved)
        assertEquals(68.0, GoalPlanning.sleepTargetPercent(saved.toDomain())!!, 1e-9)
    }

    @Test
    fun firstLaterWeight_isFixedEvenAcrossAPauseAndALateBackfill() = runBlocking<Unit> {
        val weight = waitingGoal.copy(type = GoalType.WEIGHT_LOSS, targetValue = 4.0)
        dao.upsertGoal(weight)
        val staleRows = repository.goals.first()
        repository.addMetric(MetricType.WEIGHT, 72.0, date = LocalDate.ofEpochDay(today - 3))
        repository.addMetric(MetricType.WEIGHT, 71.0, date = LocalDate.ofEpochDay(today))
        repository.updateGoalStatus(weight.id, GoalStatus.PAUSED)

        val history = repository.personalGoalHistory(staleRows, repository.metricReadings().first(), today)
        val expected = weight.copy(status = GoalStatus.PAUSED, baselineValue = 72.0)
        assertEquals(expected, history.goals.single())
        assertEquals(expected, repository.goals.first().single())
        repository.addMetric(MetricType.WEIGHT, 73.0, date = LocalDate.ofEpochDay(weight.startEpochDay))
        repository.personalGoalHistory(staleRows, repository.metricReadings().first(), today)
        assertEquals(expected, repository.goals.first().single())
    }

    @Test
    fun demoSampleInvalidAndFutureReadings_cannotBecomeAPersonalBaseline() = runBlocking<Unit> {
        dao.upsertGoal(waitingGoal)
        val day = LocalDate.ofEpochDay(today)
        repository.addMetric(MetricType.SLEEP_PERFORMANCE, 60.0, "Seed demo data", day)
        repository.addMetric(MetricType.SLEEP_PERFORMANCE, 50.0, HealthRepository.SAMPLE_WHOOP_NOTE, day)
        repository.addMetric(MetricType.SLEEP_PERFORMANCE, Double.POSITIVE_INFINITY, "WHOOP", day)
        repository.addMetric(MetricType.SLEEP_PERFORMANCE, 80.0, "WHOOP", day.plusDays(1))

        val history = repository.personalGoalHistory(repository.goals.first(), repository.metricReadings().first(), today)
        assertTrue(history.readings.isEmpty())
        assertNull(history.goals.single().baselineValue)
        assertNull(repository.goals.first().single().baselineValue)
    }

    @Test
    fun staleGoalRows_cannotRewriteRetiredOrDeletedGoals() = runBlocking<Unit> {
        dao.upsertGoal(waitingGoal)
        val staleRows = repository.goals.first()
        repository.addMetric(MetricType.SLEEP_PERFORMANCE, 80.0, "WHOOP", LocalDate.ofEpochDay(today))
        val readings = repository.metricReadings().first()
        repository.updateGoalStatus(waitingGoal.id, GoalStatus.ABANDONED)
        repository.personalGoalHistory(staleRows, readings, today)
        assertEquals(waitingGoal.copy(status = GoalStatus.ABANDONED), repository.goals.first().single())
        dao.deleteGoals()
        repository.personalGoalHistory(staleRows, readings, today)
        assertTrue(repository.goals.first().isEmpty())
    }

    private fun activity(
        id: String,
        day: Long = today,
        category: ActivityCategory = ActivityCategory.ZONE2,
        status: ActivityStatus = ActivityStatus.PLANNED,
        ruleId: String = RuleIds.LOW_RECOVERY,
        instructions: String = "",
    ) = DailyActivityEntity(
        id = id,
        dateEpochDay = day,
        title = "Activity $id",
        category = category,
        priority = ActivityPriority.RECOMMENDED,
        whyItMatters = "Steady work helps.",
        relatedMetric = null,
        instructions = instructions,
        estimatedMinutes = 15,
        intensity = Intensity.EASY,
        bestTimeOfDay = TimeOfDay.MIDDAY,
        status = status,
        ruleId = ruleId,
    )

    private fun planned(id: String) = DailyActivity(
        id = id,
        title = "Activity $id",
        category = ActivityCategory.ZONE2,
        priority = ActivityPriority.RECOMMENDED,
        whyItMatters = "Steady work helps.",
        estimatedMinutes = 15,
        intensity = Intensity.EASY,
        bestTimeOfDay = TimeOfDay.MIDDAY,
        ruleId = RuleIds.LOW_RECOVERY,
    )

    // --- completedActivitiesByDay / workoutsByDay ---------------------------------------------

    /** A logged workout on [day], as a debrief or the Training week saves it. */
    private suspend fun logged(type: WorkoutType, day: Long, repo: HealthRepository = repository) {
        repo.addWorkout(WorkoutLog(type, 30, 30, 5, false, LocalDate.ofEpochDay(day)))
    }

    @Test
    fun completedActivitiesByDay_groupsDoneSessionsByPlanDay_withTheExistingExclusions() = runBlocking<Unit> {
        listOf(
            activity("z2-today", category = ActivityCategory.ZONE2, status = ActivityStatus.DONE),
            activity("z2-today-2", category = ActivityCategory.ZONE2, status = ActivityStatus.DONE),
            activity(
                "strength-6d",
                day = today - 6,
                category = ActivityCategory.STRENGTH,
                status = ActivityStatus.DONE,
            ),
            activity("z2-7d", day = today - 7, category = ActivityCategory.ZONE2, status = ActivityStatus.DONE),
            activity("z2-planned", category = ActivityCategory.ZONE2, status = ActivityStatus.PLANNED),
            activity("z2-skipped", category = ActivityCategory.ZONE2, status = ActivityStatus.SKIPPED),
            activity("mobility", category = ActivityCategory.MOBILITY, status = ActivityStatus.DONE),
            activity("wind-down", category = ActivityCategory.SLEEP, status = ActivityStatus.DONE),
            // Not sessions, whatever their category: the bedtime anchor and the clinician check-in.
            activity(
                "anchor",
                category = ActivityCategory.SLEEP,
                status = ActivityStatus.DONE,
                ruleId = RuleIds.SLEEP_ANCHOR,
            ),
            activity(
                "clinician",
                category = ActivityCategory.RECOVERY,
                status = ActivityStatus.DONE,
                ruleId = RuleIds.CLINICIAN_REFERRAL,
            ),
            // In neither family: a calm session (the stress goal's own count) and a movement break.
            activity("breathwork", category = ActivityCategory.BREATHWORK, status = ActivityStatus.DONE),
            activity("movement", category = ActivityCategory.MOVEMENT, status = ActivityStatus.DONE),
        ).forEach { dao.upsertActivity(it) }

        assertEquals(
            mapOf(today to 2, today - 6 to 1),
            repository.completedActivitiesByDay(TRAINING_CATEGORIES, today - 6, today),
        )
        // Mobility and the wind-down only.
        assertEquals(mapOf(today to 2), repository.completedActivitiesByDay(RECOVERY_CATEGORIES, today - 6, today))
        assertEquals(
            mapOf(today to 2, today - 6 to 1, today - 7 to 1),
            repository.completedActivitiesByDay(TRAINING_CATEGORIES, today - 7, today),
        )
        // No categories (a goal type with no sessions) is no days, without a query.
        assertEquals(emptyMap<Long, Int>(), repository.completedActivitiesByDay(emptySet(), today - 6, today))
        // The calm-session count is unchanged.
        assertEquals(1, repository.completedBreathworkCount(today - 6, today))
    }

    @Test
    fun workoutsByDay_groupsLogsByTheirLocalDay_forTheFamilysTypesInTheWindow() = runBlocking<Unit> {
        logged(WorkoutType.ZONE_2, today)
        logged(WorkoutType.ZONE_2, today)
        logged(WorkoutType.STRENGTH, today - 6)
        logged(WorkoutType.ZONE_2, today - 7) // eight days back: last week
        logged(WorkoutType.STRENGTH, today + 1) // tomorrow: not logged yet
        logged(WorkoutType.MOBILITY, today - 2)
        logged(WorkoutType.MOBILITY, today - 8)
        // The Training week's Sunday slots log RECOVERY and REVIEW: sessions for neither family.
        logged(WorkoutType.RECOVERY, today)
        logged(WorkoutType.REVIEW, today)

        assertEquals(mapOf(today to 2, today - 6 to 1), repository.workoutsByDay(TRAINING_WORKOUTS, today - 6, today))
        assertEquals(mapOf(today - 2 to 1), repository.workoutsByDay(RECOVERY_WORKOUTS, today - 6, today))
        assertEquals(emptyMap<Long, Int>(), repository.workoutsByDay(emptySet(), today - 6, today))
    }

    // --- A habit goal's weekly count, from saved rows ----------------------------------------

    // today is Friday 2024-10-04, so today - 4 is a Monday and today - 2 a Wednesday.
    private fun mondayCheckOff() =
        activity("mon", day = today - 4, category = ActivityCategory.ZONE2, status = ActivityStatus.DONE)

    @Test
    fun habitWeek_aCheckOffAndALogOnDifferentDays_areTwoSessions() = runBlocking<Unit> {
        dao.upsertActivity(mondayCheckOff())
        logged(WorkoutType.ZONE_2, today - 2)

        assertEquals(2, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))
        assertEquals(0, repository.habitSessionsInWindow(RECOVERY_CATEGORIES, RECOVERY_WORKOUTS, today))
        // The strip still counts days with a check-off: the Wednesday log never marks a day.
        assertEquals(1, repository.consistencyDays(CONSISTENCY_WINDOW_DAYS, today))
        assertEquals(
            listOf(false, false, true, false, false, false, false),
            repository.consistencyFlags(CONSISTENCY_WINDOW_DAYS, today),
        )
    }

    @Test
    fun habitWeek_aDebriefedCheckOffIsOne_andTwoChecksWithOneLogAreTwo() = runBlocking<Unit> {
        // A check-off and its debrief are one session, recorded twice on the same day.
        dao.upsertActivity(activity("z2", category = ActivityCategory.ZONE2, status = ActivityStatus.DONE))
        logged(WorkoutType.ZONE_2, today)
        assertEquals(1, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))
        // A second check-off that day, not debriefed: two sessions, not three.
        dao.upsertActivity(activity("strength", category = ActivityCategory.STRENGTH, status = ActivityStatus.DONE))
        assertEquals(2, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))

        // Recovery: mobility and the wind-down count; the bedtime anchor, the clinician check-in and
        // a Training-week RECOVERY log do not, whatever their category or type.
        listOf(
            activity("mobility", category = ActivityCategory.MOBILITY, status = ActivityStatus.DONE),
            activity("wind-down", category = ActivityCategory.SLEEP, status = ActivityStatus.DONE),
            activity("anchor", category = ActivityCategory.SLEEP, status = ActivityStatus.DONE, ruleId = RuleIds.SLEEP_ANCHOR),
            activity(
                "clinician",
                category = ActivityCategory.RECOVERY,
                status = ActivityStatus.DONE,
                ruleId = RuleIds.CLINICIAN_REFERRAL,
            ),
        ).forEach { dao.upsertActivity(it) }
        logged(WorkoutType.MOBILITY, today)
        logged(WorkoutType.RECOVERY, today)
        assertEquals(2, repository.habitSessionsInWindow(RECOVERY_CATEGORIES, RECOVERY_WORKOUTS, today))
    }

    @Test
    fun habitWeek_countsOnlyTodayAndTheSixDaysBefore() = runBlocking<Unit> {
        dao.upsertActivity(activity("8-days-back", day = today - 7, status = ActivityStatus.DONE))
        logged(WorkoutType.ZONE_2, today - 7)
        logged(WorkoutType.STRENGTH, today + 1) // dated tomorrow: not in this week
        assertEquals(0, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))

        dao.upsertActivity(activity("7-days-back", day = today - 6, status = ActivityStatus.DONE))
        assertEquals(1, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))
        logged(WorkoutType.ZONE_2, today)
        assertEquals(2, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))
    }

    @Test
    fun habitWeek_undoingACheckOff_dropsItsSession_butASavedDebriefStillCounts() = runBlocking<Unit> {
        dao.upsertActivity(mondayCheckOff())
        logged(WorkoutType.ZONE_2, today - 2)
        assertEquals(2, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))

        // "Mark not done" (uncompleteActivity) puts the row back to PLANNED.
        repository.updateActivityStatus("mon", ActivityStatus.PLANNED)
        assertEquals(1, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))

        // Today's session, checked off and debriefed.
        dao.upsertActivity(activity("t", category = ActivityCategory.ZONE2, status = ActivityStatus.DONE))
        logged(WorkoutType.ZONE_2, today)
        assertEquals(2, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))
        // Undo removes only the check-off: the saved debrief keeps today's session.
        repository.updateActivityStatus("t", ActivityStatus.PLANNED)
        assertEquals(2, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))
        // Checking it off again is still one session today, never two.
        repository.updateActivityStatus("t", ActivityStatus.DONE, completedAtMillis = 1L)
        assertEquals(2, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))
    }

    @Test
    fun habitWeek_isRebuiltFromSavedRows_afterARestart() = runBlocking<Unit> {
        val name = "habit-week-restart.db"
        // A file-backed database, reopened as a fresh process would: nothing about the count is cached.
        suspend fun <T> reopened(block: suspend (AppDatabase, HealthRepository) -> T): T {
            val saved = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
            try {
                return block(saved, HealthRepository(saved.healthDao(), saved))
            } finally {
                saved.close()
            }
        }
        context.deleteDatabase(name)
        try {
            reopened { saved, repo ->
                saved.healthDao().upsertActivity(mondayCheckOff())
                logged(WorkoutType.ZONE_2, today - 2, repo)
            }
            reopened { _, repo ->
                assertEquals(2, repo.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))
                repo.updateActivityStatus("mon", ActivityStatus.PLANNED)
            }
            reopened { _, repo -> assertEquals(1, repo.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today)) }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun habitWeek_aPainReportKeepsTheCheckedOffSession_andCountsItOnce() = runBlocking<Unit> {
        val sync = syncWith(personalFeed(WhoopSource.IMPORT, score = 82))
        val original = sync.sync(today)
        dao.upsertActivity(activity("z2-done", category = ActivityCategory.ZONE2, status = ActivityStatus.DONE))

        // The debrief of that session reports pain: the plan is revised, the check-off stays.
        assertNotNull(sync.logWorkout(painReport(), repository.erasureGeneration, original.readiness, original.latestSnapshot))
        val saved = repository.activitiesForDay(today)
        assertTrue(saved.any { it.ruleId == RuleIds.PAIN_DELOAD })
        assertFalse(saved.any { it.intensity == Intensity.HARD })
        assertEquals(ActivityStatus.DONE, saved.single { it.id == "z2-done" }.status)
        assertEquals(1, repository.habitSessionsInWindow(TRAINING_CATEGORIES, TRAINING_WORKOUTS, today))
    }

    // --- activitiesForDay ---------------------------------------------------------------------

    @Test
    fun activitiesForDay_isThatDaysGeneratedAndUserAddedActivities_asDomain() = runBlocking<Unit> {
        dao.upsertActivity(activity("gen", instructions = "Warm up.\nWalk briskly."))
        dao.upsertActivity(activity("mine", ruleId = ActionPlaybook.USER_ADDED_RULE))
        dao.upsertActivity(activity("yesterday", day = today - 1))

        val day = repository.activitiesForDay(today)

        assertEquals(setOf("gen", "mine"), day.map { it.id }.toSet())
        assertEquals(listOf("Warm up.", "Walk briskly."), day.single { it.id == "gen" }.instructions)
        assertEquals(emptyList<String>(), day.single { it.id == "mine" }.instructions)
        assertTrue(repository.activitiesForDay(today + 1).isEmpty())
    }

    // --- observeAllReflections ----------------------------------------------------------------

    @Test
    fun allReflections_isEveryReflectionNewestFirst_whereTheRecentPageStopsAtThirty() = runBlocking<Unit> {
        (0L until 35L).forEach { back ->
            dao.upsertReflection(DailyReflectionEntity(dateEpochDay = today - back, mood = ReflectionMood.OKAY.name))
        }
        // A second save for a day overwrites it rather than adding a row.
        repository.saveReflection(today, ReflectionMood.STRONG, "  good day  ")

        val all = repository.allReflections.first()
        assertEquals(35, all.size)
        assertEquals((0L until 35L).map { today - it }, all.map { it.dateEpochDay })
        assertEquals(ReflectionMood.STRONG.name, all.first().mood)
        assertEquals("good day", all.first().note)
        assertEquals(30, repository.reflections.first().size)
    }

    // --- reseedDailyPlan ----------------------------------------------------------------------

    @Test
    fun reseedDailyPlan_returnsTheArmedGeneratedActivities_andKeepsDoneAndUserAdded() = runBlocking<Unit> {
        listOf(
            activity("p", status = ActivityStatus.PLANNED),
            activity("s", status = ActivityStatus.SNOOZED),
            activity("r", status = ActivityStatus.RESCHEDULED),
            activity("d", status = ActivityStatus.DONE),
            activity("u", status = ActivityStatus.SNOOZED, ruleId = ActionPlaybook.USER_ADDED_RULE),
            activity("other-day", day = today - 1, status = ActivityStatus.SNOOZED),
        ).forEach { dao.upsertActivity(it) }
        val plan = DailyPlan(
            dateEpochDay = today,
            headline = "Steady day",
            band = ReadinessBand.BALANCED,
            activities = listOf(planned("n"), planned("d")),
        )

        val armed = repository.reseedDailyPlan(plan)

        // Only the replaced generated items that had a reminder armed; the user's own stays.
        assertEquals(setOf("s", "r"), armed.toSet())
        val after = dao.activitiesForDay(today).associateBy { it.id }
        assertEquals(setOf("d", "u", "n"), after.keys)
        // A completed item is history: the regenerated plan never resets it.
        assertEquals(ActivityStatus.DONE, after.getValue("d").status)
        assertEquals(ActivityStatus.SNOOZED, after.getValue("u").status)
        assertEquals(1, dao.activitiesForDay(today - 1).size)
        // Nothing armed to cancel when the day held none.
        assertTrue(repository.reseedDailyPlan(plan.copy(dateEpochDay = today + 1)).isEmpty())
    }

    // --- The widget's one-row read ------------------------------------------------------------

    @Test
    fun latestReadingOnDay_isTheNewestValuedRowOfThatTypeAndDay() = runBlocking<Unit> {
        fun row(type: MetricType, value: Double?, day: Long, createdAt: Long) = MetricEntryEntity(
            type = type,
            value = value,
            unit = type.unit,
            note = "WHOOP",
            recordedAtEpochDay = day,
            createdAtMillis = createdAt,
        )
        dao.insertMetric(row(MetricType.RECOVERY_SCORE, 40.0, today, createdAt = 1))
        dao.insertMetric(row(MetricType.RECOVERY_SCORE, 55.0, today, createdAt = 2))
        dao.insertMetric(row(MetricType.RECOVERY_SCORE, null, today, createdAt = 3))
        dao.insertMetric(row(MetricType.RECOVERY_SCORE, 90.0, today - 1, createdAt = 4))
        dao.insertMetric(row(MetricType.HRV_RMSSD, 70.0, today, createdAt = 5))

        assertEquals(55.0, dao.latestReadingOnDay(MetricType.RECOVERY_SCORE, today)?.value!!, 0.0)
        assertEquals(90.0, dao.latestReadingOnDay(MetricType.RECOVERY_SCORE, today - 1)?.value!!, 0.0)
        assertNull(dao.latestReadingOnDay(MetricType.RECOVERY_SCORE, today + 1))
    }

    // --- Erasure vs a sync already in flight (PR-1) -------------------------------------------

    @Test
    fun writeUnlessErasedSince_runsUntilAnErasure_thenRefusesWritersFromBeforeIt() = runBlocking<Unit> {
        val before = repository.erasureGeneration
        assertEquals("ran", repository.writeUnlessErasedSince(before) { "ran" })

        repository.deleteAllLocalData()

        assertNotEquals(before, repository.erasureGeneration)
        var ran = false
        assertNull(repository.writeUnlessErasedSince(before) { ran = true })
        assertFalse(ran)
        // A writer that started after the erasure is a fresh start and runs.
        assertEquals("fresh", repository.writeUnlessErasedSince(repository.erasureGeneration) { "fresh" })
    }

    @Test
    fun erasure_waitsForAWriterAlreadyHoldingTheStore_thenRemovesWhatItWrote() = runBlocking<Unit> {
        val generation = repository.erasureGeneration
        val holding = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val writer = async {
            repository.writeUnlessErasedSince(generation) {
                repository.addMetric(MetricType.WEIGHT, 80.0, date = LocalDate.ofEpochDay(today))
                holding.complete(Unit)
                release.await()
                "written"
            }
        }
        holding.await()

        val erasure = async { repository.deleteAllLocalData() }
        yield()
        // The writer still holds the store, so the erasure cannot have run yet.
        assertFalse(erasure.isCompleted)
        assertEquals(1, dao.metricCount())

        release.complete(Unit)
        assertEquals("written", writer.await())
        erasure.await()
        assertEquals(0, dao.metricCount())
    }

    /** A WHOOP feed that, mid-fetch, has the user erase everything — the race finding PR-1 names. */
    private class ErasedMidFetch(
        private val repository: HealthRepository,
        private val snapshots: List<WhoopSnapshot>,
    ) : WhoopClient {
        override val isMock: Boolean = true

        override suspend fun fetchRecentDays(days: Int): List<WhoopSnapshot> {
            repository.deleteAllLocalData()
            return snapshots
        }
    }

    private class FixedFeed(private val snapshots: List<WhoopSnapshot>) : WhoopClient {
        override val isMock: Boolean = true

        override suspend fun fetchRecentDays(days: Int): List<WhoopSnapshot> = snapshots
    }

    private val night = WhoopSnapshot(
        dateEpochDay = today,
        recoveryScore = 72,
        hrvMs = 60.0,
        restingHeartRate = 55.0,
        sleepPerformance = 88,
        sleepDurationHours = 7.0,
        wakeMinuteOfDay = 6 * 60 + 30,
        isMock = true,
    )

    private fun syncWith(client: WhoopClient) =
        DailyPlanSync(repository, client, CoachingEngine(), PreferencesStore(context), context)

    @Test
    fun editingCannotTurnAnImportedOrSampleReadingIntoAPersonalEntry() = runBlocking<Unit> {
        val type = MetricType.SLEEP_DURATION
        for (tag in listOf("WHOOP", "WHOOP (sample)", "WHOOP workouts", "Seed demo data")) {
            assertFalse(HealthRepository.manualNote(tag) in HealthRepository.SOURCE_TAGS)
            repository.addMetric(type, 6.5, tag)
            val saved = dao.observeMetric(type).first().single { it.note == tag }
            repository.updateMetric(saved.id, type, 2.0, "")
            assertEquals(saved, dao.observeMetric(type).first().single { it.id == saved.id })
        }
        repository.addMetric(type, 7.0, "manual")
        val manual = dao.observeMetric(type).first().single { it.note == "manual" }
        repository.updateMetric(manual.id, type, 7.5, "corrected")
        val updated = dao.observeMetric(type).first().single { it.id == manual.id }
        assertEquals("corrected", updated.note)
        assertEquals(7.5, updated.value!!, 0.0)
    }

    @Test
    fun onlyCurrentFullLiveConsentAllowsFetching() = runBlocking<Unit> {
        val provider = IntegrationProvider.WHOOP
        val granted = ConnectionStatus.CONNECTED
        assertFalse(repository.hasWhoopConsent())
        for (scope in listOf("csv:cycles", "sample", "read:recovery", "read:recovery1 read:sleep read:cycles read:profile offline")) {
            repository.setConnection(provider, granted, scope)
            assertFalse(repository.hasWhoopConsent())
        }
        repository.setConnection(provider, granted, WhoopConfig.DEFAULT_SCOPES.joinToString(" "))
        assertTrue(repository.hasWhoopConsent())
        repository.setConnection(provider, ConnectionStatus.NOT_CONNECTED)
        assertFalse(repository.hasWhoopConsent())
        repository.setConnection(provider, granted, "sample")
        assertFalse(repository.hasWhoopConsent())
    }

    private fun personalFeed(source: WhoopSource, score: Int? = null, fails: Boolean = false) =
        object : WhoopClient {
            override val isMock = false
            override suspend fun fetchRecentDays(days: Int): List<WhoopSnapshot> {
                if (fails) throw java.io.IOException("offline")
                return listOfNotNull(score?.let { night.copy(isMock = false, recoveryScore = it) })
            }
            override suspend fun fetchWithSource(days: Int) = WhoopFetch(fetchRecentDays(days), source)
        }

    @Test
    fun loggingPainImmediatelyAppliesTheLocalPlanWithoutRefetchingOrLosingHistory() = runBlocking<Unit> {
        val original = syncWith(personalFeed(WhoopSource.IMPORT, score = 82)).sync(today)
        val generation = repository.erasureGeneration
        val rows = repository.activitiesForDay(today)
        val strength = rows.first { it.intensity == Intensity.HARD }
        val done = rows.first { it.id != strength.id }
        repository.updateActivityStatus(done.id, ActivityStatus.DONE)
        repository.updateActivityStatus(strength.id, ActivityStatus.RESCHEDULED, scheduledEpochMinute = Long.MAX_VALUE / 60000L)
        dao.upsertActivity(activity("personal", ruleId = ActionPlaybook.USER_ADDED_RULE))
        val offline = syncWith(object : WhoopClient {
            override val isMock = false
            override suspend fun fetchRecentDays(days: Int): List<WhoopSnapshot> = throw AssertionError("unexpected network")
        })
        val log = WorkoutLog(WorkoutType.STRENGTH, 30, 15, 5, true, LocalDate.ofEpochDay(today))
        assertNull(offline.logWorkout(log.copy(painFlag = false), generation, original.readiness, original.latestSnapshot))
        assertTrue(original.isCurrent(repository, generation))
        val revised = offline.logWorkout(log, generation, original.readiness, original.latestSnapshot)!!
        assertFalse(original.isCurrent(repository, generation))
        assertTrue(revised.replacedForPain)
        assertEquals(WhoopSource.IMPORT, revised.source)
        assertEquals(listOf(strength.id), revised.replacedReminderIds)
        val saved = repository.activitiesForDay(today)
        assertTrue(saved.any { it.ruleId == RuleIds.PAIN_DELOAD })
        assertFalse(saved.any { it.id == strength.id })
        assertEquals(ActivityStatus.DONE, saved.single { it.id == done.id }.status)
        assertTrue(saved.any { it.id == "personal" })
        assertEquals(2, repository.workoutLogsSince(today).size)
        repository.beginErasure()
        assertNull(offline.logWorkout(log, generation, original.readiness, original.latestSnapshot))
        assertEquals(2, repository.workoutLogsSince(today).size)
    }

    @Test
    fun aSavedPlanCannotKeepHardTrainingAfterPainEvenWhenTheSourceDidNotChange() = runBlocking<Unit> {
        val sync = syncWith(personalFeed(WhoopSource.IMPORT, score = 82))
        sync.sync(today)
        val strength = repository.activitiesForDay(today).first { it.intensity == Intensity.HARD }
        repository.updateActivityStatus(strength.id, ActivityStatus.SNOOZED, snoozedUntilMillis = System.currentTimeMillis() + 600_000L)
        repository.addWorkout(WorkoutLog(WorkoutType.ZONE_2, 20, 15, 5, true, LocalDate.ofEpochDay(today)))
        val result = sync.sync(today)
        val saved = repository.activitiesForDay(today)
        assertTrue(saved.any { it.ruleId == RuleIds.PAIN_DELOAD })
        assertFalse(saved.any { it.intensity == Intensity.HARD })
        assertEquals(listOf(strength.id), result.replacedReminderIds)
        val gentle = saved.first { it.ruleId == RuleIds.PAIN_DELOAD }
        repository.updateActivityStatus(gentle.id, ActivityStatus.SKIPPED)
        assertTrue(sync.sync(today).replacedReminderIds.isEmpty())
        assertEquals(ActivityStatus.SKIPPED, repository.activitiesForDay(today).single { it.id == gentle.id }.status)
    }

    @Test
    fun oldOpenSessionIsRetiredEvenIfTheNextWearableFetchFails() = runBlocking<Unit> {
        syncWith(personalFeed(WhoopSource.LIVE, score = 82)).sync(today)
        repository.addWorkout(WorkoutLog(WorkoutType.ZONE_2, 20, 15, 5, true, LocalDate.ofEpochDay(today)))
        val sync = syncWith(personalFeed(WhoopSource.LIVE, fails = true))
        assertTrue(sync.sync(today).failed)
        val saved = repository.activitiesForDay(today)
        assertTrue(saved.any { it.ruleId == RuleIds.PAIN_DELOAD })
        assertFalse(saved.any { it.intensity == Intensity.HARD })
    }

    private fun painReport() = WorkoutLog(WorkoutType.ZONE_2, 20, 15, 5, true, LocalDate.ofEpochDay(today))

    private fun personalSession(id: String = "personal") =
        activity(id, ruleId = ActionPlaybook.USER_ADDED_RULE).copy(intensity = Intensity.MODERATE)

    @Test
    fun painCancelsAlreadyPostedAndPendingWorkoutNotificationsWithoutDeletingPersonalActions() = runBlocking<Unit> {
        val sync = syncWith(personalFeed(WhoopSource.IMPORT, score = 82))
        val original = sync.sync(today)
        // An expired snooze can already be PLANNED while its notification is still visible.
        dao.upsertActivity(personalSession("posted").copy(status = ActivityStatus.SNOOZED, snoozedUntilMillis = 1L))
        repository.reactivateExpiredSnoozes()
        dao.upsertActivity(personalSession("later").copy(status = ActivityStatus.RESCHEDULED, scheduledEpochMinute = 123L))
        dao.upsertActivity(activity("easy", ruleId = ActionPlaybook.USER_ADDED_RULE, status = ActivityStatus.SNOOZED))
        dao.upsertActivity(personalSession("done").copy(status = ActivityStatus.DONE))
        val before = dao.activitiesForDay(today).filter { it.ruleId == ActionPlaybook.USER_ADDED_RULE }.toSet()
        assertNotNull(repository.dueActivity("posted", today, 1L))

        val revised = sync.logWorkout(painReport(), repository.erasureGeneration, original.readiness, original.latestSnapshot)!!

        assertTrue(revised.replacedReminderIds.containsAll(listOf("posted", "later")))
        assertFalse(revised.replacedReminderIds.any { it == "done" || it == "easy" })
        assertEquals(before, dao.activitiesForDay(today).filter { it.ruleId == ActionPlaybook.USER_ADDED_RULE }.toSet())
        assertNull(repository.dueActivity("posted", today, 1L))
    }

    @Test
    fun disconnectAndRepeatedOfflineRefreshKeepPainGuidanceAndUserChoices() = runBlocking<Unit> {
        val sync = syncWith(personalFeed(WhoopSource.IMPORT, score = 82))
        val original = sync.sync(today)
        val personal = personalSession()
        dao.upsertActivity(personal)
        sync.logWorkout(painReport(), repository.erasureGeneration, original.readiness, original.latestSnapshot)
        val guidance = dao.activitiesForDay(today).single { it.ruleId == RuleIds.PAIN_DELOAD }
        repository.updateActivityStatus(guidance.id, ActivityStatus.SKIPPED)
        repository.clearOpenPlan(today)
        assertNull(repository.dueActivity(personal.id, today, 1L))

        val offline = syncWith(personalFeed(WhoopSource.NONE))
        repeat(2) {
            val outcome = offline.sync(today)
            assertEquals(WhoopSource.NONE, outcome.source)
            assertNull(outcome.readiness)
            val saved = repository.activitiesForDay(today)
            assertEquals(setOf(personal.id, guidance.id), saved.map { it.id }.toSet())
            assertEquals(ActivityStatus.SKIPPED, saved.single { it.id == guidance.id }.status)
            assertFalse(saved.forPlanPrompts().any { it.id == personal.id })
            assertNull(repository.dueActivity(personal.id, today, 1L))
        }
    }

    @Test
    fun loggingPainWithOnlyAPersonalSessionAddsOnlyLocalGuidance() = runBlocking<Unit> {
        val sync = syncWith(personalFeed(WhoopSource.NONE))
        sync.sync(today)
        dao.upsertActivity(personalSession())
        val revised = sync.logWorkout(painReport(), repository.erasureGeneration, null, null)
        assertNotNull(revised)
        assertEquals(WhoopSource.NONE, revised!!.source)
        assertTrue("personal" in revised.replacedReminderIds)
        val saved = repository.activitiesForDay(today)
        assertEquals(setOf(ActionPlaybook.USER_ADDED_RULE, RuleIds.PAIN_DELOAD), saved.map { it.ruleId }.toSet())
        assertNull(repository.dueActivity("personal", today, 1L))
    }

    @Test
    fun migratedPersonalOnlyPlanRespectsPainWhileSignedOut() = runBlocking<Unit> {
        dao.upsertActivity(personalSession())
        repository.addWorkout(painReport())
        val result = syncWith(personalFeed(WhoopSource.NONE)).sync(today)
        assertTrue(result.replacedForPain)
        assertTrue("personal" in result.replacedReminderIds)
        assertNull(repository.dueActivity("personal", today, 1L))
        assertEquals(RuleIds.PAIN_DELOAD, repository.activitiesForDay(today).forPlanPrompts().single().ruleId)
    }

    @Test
    fun migratedPlanWithPainCannotKeepHardTrainingWhenLiveReturnsNoRows() = runBlocking<Unit> {
        syncWith(personalFeed(WhoopSource.LIVE, score = 82)).sync(today)
        repository.addWorkout(painReport())
        val result = syncWith(personalFeed(WhoopSource.LIVE)).sync(today)
        assertFalse(result.failed)
        assertTrue(result.replacedForPain)
        assertEquals(WhoopSource.LIVE, result.source)
        assertNull(result.readiness)
        val saved = repository.activitiesForDay(today)
        assertTrue(saved.any { it.ruleId == RuleIds.PAIN_DELOAD })
        assertFalse(saved.any { it.intensity == Intensity.HARD })
    }

    @Test
    fun liveDataAfterAnEmptyResponseCompletesThePlanWithoutResettingLocalGuidance() = runBlocking<Unit> {
        repository.addWorkout(painReport())
        val empty = syncWith(personalFeed(WhoopSource.LIVE))
        empty.sync(today)
        val guidance = repository.activitiesForDay(today).single { it.ruleId == RuleIds.PAIN_DELOAD }
        repository.updateActivityStatus(guidance.id, ActivityStatus.SKIPPED)
        val live = syncWith(personalFeed(WhoopSource.LIVE, score = 82))
        val plan = live.sync(today).plan!!
        val saved = repository.activitiesForDay(today)
        assertTrue(plan.activities.size > 1)
        assertEquals(plan.activities.map { it.id }.toSet(), saved.map { it.id }.toSet())
        assertEquals(ActivityStatus.SKIPPED, saved.single { it.id == guidance.id }.status)
        assertFalse(saved.any { it.intensity == Intensity.HARD })
    }

    @Test
    fun switchingFromSampleToSignedOutRetiresOnlyOpenGeneratedItems() = runBlocking<Unit> {
        syncWith(FixedFeed(listOf(night))).sync(today)
        dao.upsertActivity(activity("snoozed", status = ActivityStatus.RESCHEDULED))
        dao.upsertActivity(activity("custom", ruleId = ActionPlaybook.USER_ADDED_RULE))
        dao.upsertActivity(activity("completed", status = ActivityStatus.DONE))
        val result = syncWith(personalFeed(WhoopSource.NONE)).sync(today)
        assertNull(result.plan)
        assertEquals(listOf("snoozed"), result.replacedReminderIds)
        assertEquals(setOf("completed", "custom"), dao.activitiesForDay(today).map { it.id }.toSet())
    }

    @Test
    fun failedFirstPersonalSyncCannotKeepLegacySampleActions() = runBlocking<Unit> {
        // The previous install predates the source marker, but has tagged sample metrics.
        PreferencesStore(context).clear()
        repository.persistWhoopReadings(listOf(night))
        dao.upsertActivity(activity("old-sample", status = ActivityStatus.SNOOZED))
        val result = syncWith(personalFeed(WhoopSource.LIVE, fails = true)).sync(today)
        assertTrue(result.failed)
        assertEquals(listOf("old-sample"), result.replacedReminderIds)
        assertTrue(dao.activitiesForDay(today).isEmpty())
    }

    @Test
    fun personalPlanSurvivesTransientFailureAndEmptyResponseFromSameProvider() = runBlocking<Unit> {
        val original = syncWith(personalFeed(WhoopSource.LIVE, score = 73)).sync(today)
        assertNotNull(original.plan)
        val expected = dao.activitiesForDay(today)
        assertTrue(syncWith(personalFeed(WhoopSource.LIVE, fails = true)).sync(today).failed)
        assertEquals(expected, dao.activitiesForDay(today))
        syncWith(personalFeed(WhoopSource.LIVE)).sync(today)
        assertEquals(expected, dao.activitiesForDay(today))
    }

    @Test
    fun freshLiveVerdictReplacesAReadyExportPlanOnceWithoutResettingLaterEdits() = runBlocking<Unit> {
        syncWith(personalFeed(WhoopSource.IMPORT, score = 90)).sync(today)
        dao.upsertActivity(activity("import-only", status = ActivityStatus.RESCHEDULED))
        val live = syncWith(personalFeed(WhoopSource.LIVE, score = 12))
        val result = live.sync(today)
        assertEquals(listOf("import-only"), result.replacedReminderIds)
        assertEquals(result.plan!!.activities.map { it.id }.toSet(), dao.activitiesForDay(today).map { it.id }.toSet())
        dao.upsertActivity(activity("rescheduled", status = ActivityStatus.RESCHEDULED))
        assertTrue(live.sync(today).replacedReminderIds.isEmpty())
        assertTrue(dao.activitiesForDay(today).any { it.id == "rescheduled" })
    }

    @Test
    fun workerPublishesOneConsistentDayAndLateConsumersRejectItAfterDisconnect() = runBlocking<Unit> {
        val sync = syncWith(FixedFeed(listOf(night)))
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { sync.backgroundUpdates.first() }
        val result = sync.syncInBackground(today, repository.erasureGeneration)
        val update = waiting.await()
        assertEquals(today, update.day)
        assertEquals(result, update.outcome)
        assertEquals(result.plan?.dateEpochDay, update.outcome.readiness?.dateEpochDay)
        assertEquals(72, update.outcome.latestSnapshot?.recoveryScore)
        assertTrue(update.outcome.isCurrent(repository, update.erasureGeneration))
        repository.clearImportedWhoopSource()
        assertFalse(update.outcome.isCurrent(repository, update.erasureGeneration))
        assertTrue(sync.backgroundUpdates.replayCache.isEmpty())
    }

    @Test
    fun widgetFollowsCurrentVerdictRatherThanManualOrDisconnectedHistory() = runBlocking<Unit> {
        val prefs = PreferencesStore(context)
        prefs.setOnboardingComplete(true)
        try {
            repository.persistWhoopReadings(listOf(night.copy(isMock = false, recoveryScore = 87)))
            syncWith(FixedFeed(listOf(night))).sync(today)
            repository.addMetric(MetricType.RECOVERY_SCORE, 66.0, "manual", LocalDate.ofEpochDay(today))
            assertEquals(72, currentWidgetVerdict(dao, prefs, today)?.recoveryScore)
            assertTrue(currentWidgetVerdict(dao, prefs, today)!!.isSample)
            assertNull(currentWidgetVerdict(dao, prefs, today + 1))
            prefs.recordVerdictSource(today, WhoopSource.LIVE)
            assertEquals(87, currentWidgetVerdict(dao, prefs, today)?.recoveryScore)
            prefs.recordVerdictSource(today, WhoopSource.NONE)
            assertNull(currentWidgetVerdict(dao, prefs, today))
            assertTrue(repository.metrics.first().isNotEmpty())
            syncWith(FixedFeed(listOf(night.copy(recoveryScore = null)))).sync(today)
            assertNull(currentWidgetVerdict(dao, prefs, today))
            prefs.clearAfterErasure()
            assertNull(currentWidgetVerdict(dao, prefs, today))
        } finally {
            prefs.clear()
        }
    }

    @Test
    fun sparseLiveDayOnlyReplacesTheReceivedFields() = runBlocking<Unit> {
        repository.persistWhoopReadings(listOf(night.copy(isMock = false)))
        repository.persistWhoopReadings(listOf(WhoopSnapshot(today, dayStrain = 7.2)))
        repository.persistWhoopReadings(listOf(WhoopSnapshot(today, dayStrain = 9.3)))
        val rows = repository.metrics.first()
        assertEquals(72.0, rows.single { it.type == MetricType.RECOVERY_SCORE }.value!!, 0.0)
        assertEquals(88.0, rows.single { it.type == MetricType.SLEEP_PERFORMANCE }.value!!, 0.0)
        assertEquals(9.3, rows.single { it.type == MetricType.DAY_STRAIN }.value!!, 0.0)
    }

    @Test
    fun fallbackDoesNotOverwriteNewerHistoryWithAnOlderExport() = runBlocking<Unit> {
        repository.persistWhoopReadings(listOf(night.copy(isMock = false)))
        val cached = object : WhoopClient {
            override val isMock = false
            override suspend fun fetchRecentDays(days: Int) =
                listOf(night.copy(isMock = false, recoveryScore = 46))
            override suspend fun fetchWithSource(days: Int) =
                WhoopFetch(fetchRecentDays(days), WhoopSource.IMPORT, usedImportFallback = true, liveFailed = true)
        }
        val result = syncWith(cached).sync(today)
        assertTrue(result.usedImportFallback)
        assertTrue(result.liveFailed)
        assertFalse(result.failed)
        assertEquals(46, result.readiness!!.recoveryScore)
        assertEquals(72.0, dao.latestReadingOnDay(MetricType.RECOVERY_SCORE, today)?.value!!, 0.0)
    }

    @Test
    fun afterErasure_newSyncCannotRefillTheStoreWithSamplesUntilExplicitlyEnabled() = runBlocking<Unit> {
        val prefs = PreferencesStore(context)
        prefs.clearAfterErasure()
        try {
            val result = syncWith(FixedFeed(listOf(night))).sync(today)
            assertFalse(result.failed)
            assertNull(result.plan)
            assertTrue(dao.observeMetrics().first().isEmpty())
            assertTrue(dao.activitiesForDay(today).isEmpty())
            prefs.setSampleDataEnabled(true)
            assertNotNull(syncWith(FixedFeed(listOf(night))).sync(today).plan)
        } finally {
            prefs.clear()
        }
    }

    @Test
    fun refreshFetchedBeforeDisconnect_cannotRestoreReadingsOrSeedAPlan() = runBlocking<Unit> {
        val lateFeed = object : WhoopClient {
            override val isMock = false
            override suspend fun fetchRecentDays(days: Int): List<WhoopSnapshot> {
                repository.clearImportedWhoopSource()
                return listOf(night.copy(isMock = false))
            }
        }
        val result = syncWith(lateFeed).sync(today)
        assertTrue(result.superseded)
        assertTrue(dao.observeMetrics().first().isEmpty())
        assertTrue(dao.activitiesForDay(today).isEmpty())
    }

    @Test
    fun sync_erasedWhileFetching_writesNothing_andIsSuperseded() = runBlocking<Unit> {
        dao.upsertActivity(activity("yesterdays-plan", status = ActivityStatus.DONE))

        val outcome = syncWith(ErasedMidFetch(repository, listOf(night))).sync(today)

        assertTrue(outcome.superseded)
        assertFalse(outcome.failed)
        assertNull(outcome.plan)
        assertNull(outcome.readiness)
        // The fetched day was never written back, and the erased plan stayed erased.
        assertTrue(dao.observeMetrics().first().isEmpty())
        assertTrue(dao.activitiesForDay(today).isEmpty())
    }

    @Test
    fun sync_withoutAnErasure_persistsAndSeedsAsBefore() = runBlocking<Unit> {
        val outcome = syncWith(FixedFeed(listOf(night))).sync(today)

        assertFalse(outcome.superseded)
        assertFalse(outcome.failed)
        assertNotNull(outcome.plan)
        assertEquals(today, outcome.plan!!.dateEpochDay)
        assertEquals(72.0, dao.latestReadingOnDay(MetricType.RECOVERY_SCORE, today)?.value!!, 0.0)
        assertEquals(
            HealthRepository.SAMPLE_WHOOP_NOTE,
            dao.latestReadingOnDay(MetricType.RECOVERY_SCORE, today)?.note,
        )
        assertEquals(outcome.plan!!.activities.size, dao.activitiesForDay(today).size)
    }

    @Test
    fun sync_startedBeforeAnErasure_isSupersededEvenWhenItRunsAfterIt() = runBlocking<Unit> {
        val startedAt = repository.erasureGeneration
        repository.deleteAllLocalData()

        val outcome = syncWith(FixedFeed(listOf(night))).sync(today, erasureGeneration = startedAt)

        assertTrue(outcome.superseded)
        assertEquals(0, dao.metricCount())
    }
}
