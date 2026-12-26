package com.spartan.ui

import com.spartan.R
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.BedtimePlan
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.CoachingOptions
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.forPlanPrompts
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.domain.model.TimeOfDay
import com.spartan.ui.screens.FirstActionReason
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.RECOVERY_CATEGORIES
import com.spartan.ui.screens.TRAINING_CATEGORIES
import com.spartan.ui.screens.TodayNextStep
import com.spartan.ui.screens.firstActionReason
import com.spartan.ui.screens.offersWindDown
import com.spartan.ui.screens.planFinished
import com.spartan.ui.screens.servesGoal
import com.spartan.ui.screens.todayNextStep
import com.spartan.ui.screens.tonightNoTargetBody
import com.spartan.ui.screens.tonightWindDown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Today's pure decisions: the one step to do now (it follows the clock, bed comes first once
 * lights-out has passed, and there is none once everything is resolved, so nothing is ever invented
 * for tomorrow), its one-line reason, when the night offers its wind-down, and what the night says
 * without a target.
 */
class TodayNextStepTest {
    private fun activity(id: String, status: ActivityStatus = ActivityStatus.PLANNED) = DailyActivity(
        id = id,
        title = "Action $id",
        category = ActivityCategory.MOBILITY,
        priority = ActivityPriority.RECOMMENDED,
        whyItMatters = "Gentle movement.",
        estimatedMinutes = 10,
        intensity = Intensity.EASY,
        bestTimeOfDay = TimeOfDay.MORNING,
        status = status,
        ruleId = "rule-$id",
    )

    // Wind down 9:55 PM, lights out 10:40 PM.
    private val bedtime = BedtimePlan(windDownMinute = 21 * 60 + 55, lightsOutMinute = 22 * 60 + 40, sleepHours = 9.83, debtHours = 0.73, needHours = 9.83)

    private val noon = 12 * 60

    // --- The primary action ---

    @Test
    fun theNextStepFollowsTheClock() {
        val day = listOf(
            activity("morning"),
            activity("afternoon").copy(bestTimeOfDay = TimeOfDay.AFTERNOON),
            activity("evening").copy(bestTimeOfDay = TimeOfDay.EVENING),
        )
        assertEquals("morning", todayNextStep(day, bedtime, 8 * 60)?.activityId)
        assertEquals("afternoon", todayNextStep(day, bedtime, 15 * 60)?.activityId)
        assertEquals("evening", todayNextStep(day, bedtime, 19 * 60)?.activityId)
    }

    @Test
    fun pastLightsOut_goingToBedComesBeforeAnythingLeftOver() {
        val anchor = activity("bed").copy(title = "In bed by 10:40 PM", ruleId = RuleIds.SLEEP_ANCHOR, bestTimeOfDay = TimeOfDay.EVENING)
        val day = listOf(activity("a", ActivityStatus.DONE), activity("b"), anchor)
        val late = 22 * 60 + 58
        assertEquals("b", todayNextStep(day, bedtime, 22 * 60)?.activityId)
        assertEquals("bed", todayNextStep(day, bedtime, late)?.activityId)
        // Ticked off, or without a bedtime to be late for, the day's own steps come back.
        assertEquals("b", todayNextStep(day.map { if (it.id == "bed") it.copy(status = ActivityStatus.DONE) else it }, bedtime, late)?.activityId)
        assertEquals("b", todayNextStep(day, bedtime = null, nowMinuteOfDay = late)?.activityId)
    }

    @Test
    fun noPlan_noPrimaryAction() {
        assertNull(todayNextStep(emptyList(), bedtime, noon))
    }

    @Test
    fun nothingResolvedYet_startsTodaysPlanWithTheFirstOpenAction() {
        val step = todayNextStep(listOf(activity("a"), activity("b")), bedtime, noon)

        assertEquals(TodayNextStep("a", "Action a", first = true), step)
    }

    @Test
    fun onceSomethingIsResolved_itIsTheNextOpenAction() {
        val done = todayNextStep(listOf(activity("a", ActivityStatus.DONE), activity("b")), bedtime, noon)
        val skipped = todayNextStep(listOf(activity("a", ActivityStatus.SKIPPED), activity("b")), bedtime, noon)

        assertEquals(TodayNextStep("b", "Action b", first = false), done)
        assertEquals(TodayNextStep("b", "Action b", first = false), skipped)
    }

    @Test
    fun snoozedAndRescheduledActionsAreStillOpen() {
        val step = todayNextStep(listOf(activity("a", ActivityStatus.DONE), activity("b", ActivityStatus.SNOOZED)), bedtime, noon)

        assertEquals(TodayNextStep("b", "Action b", first = false), step)
    }

    @Test
    fun everyActionResolved_leavesNoPrimaryStep_withOrWithoutABedtime() {
        val resolved = listOf(activity("a", ActivityStatus.DONE), activity("b", ActivityStatus.SKIPPED))
        val added = ActionPlaybook.toActivity(tonightWindDown(), MetricType.SLEEP_DEBT, dayEpoch = 20_000)

        // The night owns bedtime: no second "Set your usual bedtime" or "Add the wind-down".
        assertNull(todayNextStep(resolved, bedtime = null, nowMinuteOfDay = noon))
        for (minute in listOf(7 * 60, noon, 22 * 60 + 40, 23 * 60 + 30, 1 * 60)) {
            assertNull("at minute $minute", todayNextStep(resolved, bedtime, minute))
        }
        // The wind-down already done or skipped is resolved like any other action.
        assertNull(todayNextStep(resolved + added.copy(status = ActivityStatus.DONE), bedtime, noon))
        assertNull(todayNextStep(resolved + added.copy(status = ActivityStatus.SKIPPED), bedtime, noon))
    }

    // --- The night's wind-down ---

    @Test
    fun tonightsWindDown_isTheSleepDebtPlaybookAction() {
        assertEquals(ActionPlaybook.forMetric(MetricType.SLEEP_DEBT).first(), tonightWindDown())
    }

    @Test
    fun tonightsWindDown_isOfferedWithoutATarget_andUntilLightsOutPasses() {
        // No target: no lights-out to pass, so the wind-down is always one tap away.
        for (minute in listOf(7 * 60, noon, 23 * 60 + 30, 1 * 60)) {
            assertTrue("no target, minute $minute", offersWindDown(plan = null, nowMinuteOfDay = minute, planned = false))
        }
        // With a target, through wind-down time and up to lights-out itself, then again next morning.
        for (minute in listOf(7 * 60, noon, 22 * 60 + 10, 22 * 60 + 40)) {
            assertTrue("minute $minute", offersWindDown(bedtime, minute, planned = false))
        }
        // Past lights-out nothing offers a time already gone.
        for (minute in listOf(22 * 60 + 41, 23 * 60 + 30, 1 * 60)) {
            assertFalse("minute $minute", offersWindDown(bedtime, minute, planned = false))
        }
        // Once it is a stop on the day's line, the night does not repeat it.
        assertFalse(offersWindDown(bedtime, noon, planned = true))
        assertFalse(offersWindDown(plan = null, nowMinuteOfDay = noon, planned = true))
    }

    @Test
    fun addedWindDown_isAnOpenAction_soTheStepBecomesNextWindDown() {
        val added = ActionPlaybook.toActivity(tonightWindDown(), MetricType.SLEEP_DEBT, dayEpoch = 20_000)
        val step = todayNextStep(listOf(activity("a", ActivityStatus.DONE), added), bedtime, noon)

        assertEquals(TodayNextStep(added.id, tonightWindDown().title, first = false), step)
    }

    @Test
    fun allSkipped_isNotFinished_andHasNoPrimaryStep() {
        val skipped = listOf(activity("a", ActivityStatus.SKIPPED), activity("b", ActivityStatus.SKIPPED))

        assertFalse(planFinished(MainUiState(todayActivities = skipped)))
        assertNull(todayNextStep(skipped, bedtime, noon))
    }

    @Test
    fun planFinished_needsEverythingResolvedAndOneThingDone() {
        assertTrue(planFinished(MainUiState(todayActivities = listOf(activity("a", ActivityStatus.DONE), activity("b", ActivityStatus.SKIPPED)))))
        assertFalse(planFinished(MainUiState(todayActivities = listOf(activity("a", ActivityStatus.DONE), activity("b")))))
        assertFalse(planFinished(MainUiState()))
    }

    // --- Copy ---

    @Test
    fun tonightWithoutATarget_saysWhatToDo() {
        assertEquals(R.string.today_tonight_set_bedtime_body, tonightNoTargetBody(hasLastNight = true))
        assertEquals(R.string.today_tonight_no_sleep_body, tonightNoTargetBody(hasLastNight = false))
    }

    // --- The first action's reason ---

    private fun row(id: String, category: ActivityCategory, rule: String = "rule-$id", status: ActivityStatus = ActivityStatus.PLANNED) =
        activity(id, status).copy(category = category, ruleId = rule)

    /** The reason beside the highlighted action, picked as Today picks it from [plan]. */
    private fun reasonFor(plan: List<DailyActivity>, goal: GoalType?, planHasCheckIn: Boolean = false): FirstActionReason? =
        todayNextStep(plan.forPlanPrompts(), null, 8 * 60)?.let { firstActionReason(it, plan, goal, planHasCheckIn) }

    @Test
    fun firstActionReason_checkInBeforePainBeforeGoal() {
        val breathing = row("breathing", ActivityCategory.BREATHWORK)
        val pain = row("pain", ActivityCategory.RECOVERY, RuleIds.PAIN_DELOAD)
        val checkIn = row("check-in", ActivityCategory.RECOVERY, RuleIds.CLINICIAN_REFERRAL)
        val goal = GoalType.STRESS_RESILIENCE
        assertEquals(FirstActionReason.GOAL, reasonFor(listOf(breathing), goal))
        assertEquals(FirstActionReason.PAIN, reasonFor(listOf(pain, breathing), goal))
        assertEquals(FirstActionReason.CHECK_IN, reasonFor(listOf(checkIn, pain, breathing), goal))
        // Done guidance still shapes the day, as "Plan adjusted" reads it.
        assertEquals(FirstActionReason.PAIN, reasonFor(listOf(pain.copy(status = ActivityStatus.DONE), breathing), goal))
        // A done check-in speaks for today only while today's plan still carries it.
        val doneCheckIn = checkIn.copy(status = ActivityStatus.DONE)
        assertEquals(FirstActionReason.CHECK_IN, reasonFor(listOf(doneCheckIn, breathing), goal, planHasCheckIn = true))
        assertEquals(FirstActionReason.GOAL, reasonFor(listOf(doneCheckIn, breathing), goal))
        assertNull(reasonFor(listOf(doneCheckIn, breathing), null))
        // Today's plan can carry a check-in its saved rows lack (a re-plan after they were seeded): the line
        // follows the plan's own conclusion, ahead of pain, and never offers the goal beside the session.
        val zone2 = row("zone2", ActivityCategory.ZONE2)
        assertEquals(FirstActionReason.CHECK_IN, reasonFor(listOf(zone2), GoalType.FITNESS, planHasCheckIn = true))
        assertEquals(FirstActionReason.CHECK_IN, reasonFor(listOf(pain, breathing), goal, planHasCheckIn = true))
        assertEquals(FirstActionReason.CHECK_IN, reasonFor(listOf(breathing), null, planHasCheckIn = true))
    }

    @Test
    fun firstActionReason_isNullWithoutSupport() {
        val breathing = row("breathing", ActivityCategory.BREATHWORK)
        assertNull(reasonFor(listOf(breathing), null))
        assertNull(reasonFor(listOf(breathing), GoalType.FITNESS))
        assertNull(reasonFor(listOf(breathing), GoalType.WEIGHT_LOSS))
        // The bedtime anchor never carries a reason, even on an adjusted day.
        val anchor = row("anchor", ActivityCategory.SLEEP, RuleIds.SLEEP_ANCHOR)
        assertNull(reasonFor(listOf(anchor), GoalType.SLEEP_RECOVERY))
        assertNull(reasonFor(listOf(row("pain", ActivityCategory.RECOVERY, RuleIds.PAIN_DELOAD, ActivityStatus.DONE), anchor), GoalType.SLEEP_RECOVERY))
        // A step whose row has since left the list has nothing to explain.
        assertNull(firstActionReason(TodayNextStep("gone", "Gone", first = true), listOf(breathing), GoalType.STRESS_RESILIENCE, false))
    }

    @Test
    fun firstActionReason_neverPutsTheGoalBesideAStrenuousRowOnAnAdjustedDay() {
        val strength = row("strength", ActivityCategory.STRENGTH).copy(intensity = Intensity.HARD)
        val next = TodayNextStep(strength.id, strength.title, first = false)
        // Today sets this session aside; even asked about it directly, the goal line stays off.
        val doneCheckIn = row("check-in", ActivityCategory.RECOVERY, RuleIds.CLINICIAN_REFERRAL, ActivityStatus.DONE)
        assertNull(firstActionReason(next, listOf(doneCheckIn, strength), GoalType.FITNESS, planHasCheckIn = false))
        // On an ordinary day the same session is part of the goal.
        assertEquals(FirstActionReason.GOAL, firstActionReason(next, listOf(strength), GoalType.FITNESS, planHasCheckIn = false))
    }

    /** The goal line's rule is the weekly counts' rule: the same category sets, and neither the anchor nor the check-in is a session. */
    @Test
    fun servesGoal_matchesTheWeeklyCounts_forEveryCategoryAndRule() {
        val notSessions = setOf(RuleIds.SLEEP_ANCHOR, RuleIds.CLINICIAN_REFERRAL)
        ActivityCategory.entries.forEach { category ->
            listOf("rule-x", RuleIds.GOAL_FOCUS, RuleIds.PAIN_DELOAD, RuleIds.SLEEP_ANCHOR, RuleIds.CLINICIAN_REFERRAL).forEach { rule ->
                val action = row("x", category, rule)
                val session = rule !in notSessions
                val case = "$category/$rule"
                assertEquals(case, session && category in TRAINING_CATEGORIES, action.servesGoal(GoalType.FITNESS))
                assertEquals(case, session && category in RECOVERY_CATEGORIES, action.servesGoal(GoalType.RECOVERY))
                assertEquals(case, session && category == ActivityCategory.BREATHWORK, action.servesGoal(GoalType.STRESS_RESILIENCE))
                // Sleep better has no weekly count: its sleep actions count here as a display rule.
                assertEquals(case, session && category == ActivityCategory.SLEEP, action.servesGoal(GoalType.SLEEP_RECOVERY))
                assertFalse(case, action.servesGoal(GoalType.WEIGHT_LOSS))
            }
        }
    }

    /** Each goal's own card serves it, and so does the poor-sleep wind-down that takes the sleep goal's card's place. */
    @Test
    fun servesGoal_coversTheEnginesGoalCards() {
        val day = 20_000L
        fun readiness(sleepPerformance: Int) = ReadinessSnapshot(
            dateEpochDay = day, recoveryScore = 80, hrvMs = 60.0, restingHeartRate = 55.0, sleepPerformance = sleepPerformance,
            sleepDebtHours = 0.0, dayStrainPrior = 8.0, respiratoryRate = 15.0, band = ReadinessBand.fromRecovery(80),
        )
        val engine = CoachingEngine()
        mapOf(GoalType.SLEEP_RECOVERY to "winddown", GoalType.STRESS_RESILIENCE to "breathing", GoalType.RECOVERY to "mobility").forEach { (goal, slug) ->
            val card = engine.buildPlan(readiness(90), CoachingOptions(goalType = goal)).activities.single { it.id == "$day:$slug" }
            assertEquals(RuleIds.GOAL_FOCUS, card.ruleId)
            assertTrue("$goal: ${card.title}", card.servesGoal(goal))
        }
        val windDown = engine.buildPlan(readiness(55), CoachingOptions(goalType = GoalType.SLEEP_RECOVERY)).activities.single { it.id == "$day:winddown" }
        assertEquals(RuleIds.POOR_SLEEP, windDown.ruleId)
        assertTrue(windDown.servesGoal(GoalType.SLEEP_RECOVERY))
    }
}
