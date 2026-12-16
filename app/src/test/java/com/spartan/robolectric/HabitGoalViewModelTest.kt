package com.spartan.robolectric

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.spartan.data.local.DailyActivityEntity
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.TimeOfDay
import com.spartan.domain.model.WorkoutLog
import com.spartan.domain.model.WorkoutType
import com.spartan.ui.screens.MainViewModel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * A Get fitter or Recover well goal's weekly count end to end: synthetic check-offs and logged
 * workouts saved in Room, a goal started through the wizard's [MainViewModel.startGoalPlan], and
 * the count the view model publishes in its UI state. Today and each of the six days before count
 * the larger of that day's check-offs and logs, and the seven days are added. HealthDaoTest covers
 * the queries, GoalCardRingTest and ProgressScreenTest the rendered ring.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HabitGoalViewModelTest {
    private val app = MainViewModelHarness()
    private val today = LocalDate.now().toEpochDay()

    @Before
    fun setUp() = app.setUp()

    @After
    fun tearDown() = app.tearDown()

    @Test
    fun getFitter_aCheckOffAndALogOnDifferentDays_areTwoSessions() {
        val vm = startViewModel()
        checkedOff("zone2", ActivityCategory.ZONE2, today - 4)
        logged(WorkoutType.ZONE_2, today - 2)

        startGoal(vm, GoalPreset.GET_FITTER)
        assertEquals(2, sessions(vm))
    }

    @Test
    fun getFitter_aCheckOffAndItsDebriefOnOneDay_areOneSession() {
        val vm = startViewModel()
        checkedOff("zone2", ActivityCategory.ZONE2, today - 1)
        logged(WorkoutType.ZONE_2, today - 1)

        startGoal(vm, GoalPreset.GET_FITTER)
        assertEquals(1, sessions(vm))
    }

    @Test
    fun recoverWell_countsMobilityOnDifferentDays_andNeverZone2() {
        val vm = startViewModel()
        checkedOff("mobility", ActivityCategory.MOBILITY, today - 5)
        logged(WorkoutType.MOBILITY, today - 1)
        // Three debriefed Zone 2 sessions count for Get fitter only. Reading any of the training
        // categories or workout types here would show 3 or more.
        for (day in (today - 4)..(today - 2)) {
            checkedOff("zone2-$day", ActivityCategory.ZONE2, day)
            logged(WorkoutType.ZONE_2, day)
        }

        startGoal(vm, GoalPreset.RECOVER_WELL)
        assertEquals(2, sessions(vm))
    }

    @Test
    fun getFitter_markingACheckOffNotDone_andCheckingItAgain_movesTheCount() {
        val vm = startViewModel()
        checkedOff("zone2", ActivityCategory.ZONE2, today - 4)
        logged(WorkoutType.ZONE_2, today - 2)
        checkedOff("strength", ActivityCategory.STRENGTH, today) // no debrief
        startGoal(vm, GoalPreset.GET_FITTER)
        assertEquals(3, sessions(vm))

        vm.uncompleteActivity("strength") // Mark not done
        app.settle(vm, "the count to drop") { sessions(vm) != 3 }
        assertEquals(2, sessions(vm))

        vm.completeActivity("strength")
        app.settle(vm, "the count to rise") { sessions(vm) != 2 }
        assertEquals(3, sessions(vm))
    }

    /** The view model with its UI state collected, as a screen collects it. */
    private fun startViewModel(): MainViewModel = app.start().also { it.uiState.launchIn(it.viewModelScope) }

    /**
     * Starts [preset] at 3 sessions a week, as the goal wizard's Start does. The rows are already
     * saved, so the goal's first progress counts all of them.
     */
    private fun startGoal(vm: MainViewModel, preset: GoalPreset) {
        vm.startGoalPlan(preset, targetValue = 3.0, weeks = 4, constraints = PlanConstraints())
        app.settle(vm, "the goal's progress") { vm.uiState.value.goalProgress != null }
    }

    /** This week's sessions as the view model publishes them for the goal ring. */
    private fun sessions(vm: MainViewModel) = vm.uiState.value.goalProgress?.sessionsThisWeek

    /** A Today activity on [day], checked off. */
    private fun checkedOff(id: String, category: ActivityCategory, day: Long) = runBlocking {
        app.db.healthDao().upsertActivity(
            DailyActivityEntity(
                id = id, dateEpochDay = day, title = "Session $id", category = category,
                priority = ActivityPriority.RECOMMENDED, whyItMatters = "", relatedMetric = null,
                instructions = "", estimatedMinutes = 20, intensity = Intensity.EASY,
                bestTimeOfDay = TimeOfDay.MIDDAY, status = ActivityStatus.DONE, ruleId = RuleIds.GOAL_FOCUS,
            ),
        )
    }

    /** A workout logged on [day], as a debrief or the Training week saves it. */
    private fun logged(type: WorkoutType, day: Long) = runBlocking {
        app.repository.addWorkout(WorkoutLog(type, 30, 30, 5, painFlag = false, completedAt = LocalDate.ofEpochDay(day)))
    }
}
