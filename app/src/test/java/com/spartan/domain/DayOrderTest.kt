package com.spartan.domain

import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.inDayOrder
import com.spartan.domain.engine.nextOpen
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.TimeOfDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Today and the widget read the plan in one order: the order the day is lived in. */
class DayOrderTest {

    private fun step(id: String, time: TimeOfDay, priority: ActivityPriority = ActivityPriority.RECOMMENDED, rule: String = "r") =
        DailyActivity(id, id, ActivityCategory.MOVEMENT, priority, "", estimatedMinutes = 5, intensity = Intensity.EASY, bestTimeOfDay = time, ruleId = rule)

    @Test
    fun theDayReadsFromMorningToLightsOut_whateverEachStepsPriority() {
        val plan = listOf(
            step("bed", TimeOfDay.EVENING, ActivityPriority.REQUIRED, RuleIds.SLEEP_ANCHOR),
            step("breathe", TimeOfDay.EVENING),
            step("any", TimeOfDay.ANYTIME),
            step("walk", TimeOfDay.MIDDAY),
            step("water", TimeOfDay.MORNING, ActivityPriority.OPTIONAL),
            step("loosen", TimeOfDay.MORNING, ActivityPriority.REQUIRED),
        )
        assertEquals(listOf("loosen", "water", "walk", "any", "breathe", "bed"), plan.inDayOrder().map { it.id })
    }

    @Test
    fun painAndCheckInGuidanceComeBeforeTheClock() {
        val plan = listOf(
            step("walk", TimeOfDay.MORNING),
            step("gentle", TimeOfDay.MIDDAY, ActivityPriority.REQUIRED, RuleIds.PAIN_DELOAD),
            step("check-in", TimeOfDay.ANYTIME, ActivityPriority.REQUIRED, RuleIds.CLINICIAN_REFERRAL),
        )
        assertEquals("walk", plan.inDayOrder().last().id)
    }

    @Test
    fun stepsWithTheSameTimeAndPriorityKeepTheOrderTheyCameIn() {
        val plan = listOf(step("b", TimeOfDay.MORNING), step("a", TimeOfDay.MORNING))
        assertEquals(listOf("b", "a"), plan.inDayOrder().map { it.id })
    }

    @Test
    fun theNextStepBelongsToNow_andAMissedMorningIsNeverLost() {
        val day = listOf(
            step("loosen", TimeOfDay.MORNING), step("walk", TimeOfDay.MIDDAY), step("cardio", TimeOfDay.AFTERNOON),
            step("water", TimeOfDay.ANYTIME), step("breathe", TimeOfDay.EVENING),
        )
        fun at(hour: Int, plan: List<DailyActivity> = day) = plan.nextOpen(hour * 60)?.id
        assertEquals("loosen", at(8))
        assertEquals("walk", at(12))
        assertEquals("cardio", at(15))
        assertEquals("water", at(19))
        // Everything that suits the evening is done, so what was missed comes back.
        val evening = day.map { if (it.id == "water" || it.id == "breathe") it.copy(status = ActivityStatus.DONE) else it }
        assertEquals("loosen", at(19, evening))
        assertNull(at(19, day.map { it.copy(status = ActivityStatus.SKIPPED) }))
    }

    @Test
    fun aStepMissedAnHourAgoComesBeforeOneThatWaitsForTheEvening() {
        val plan = listOf(step("walk", TimeOfDay.MIDDAY), step("breathe", TimeOfDay.EVENING), step("bed", TimeOfDay.EVENING, rule = RuleIds.SLEEP_ANCHOR))
        assertEquals("walk", plan.nextOpen(15 * 60)?.id)
        // Bedtime waits for everything else, however late it is.
        assertEquals("breathe", plan.nextOpen(21 * 60)?.id)
        assertEquals("bed", plan.drop(2).nextOpen(9 * 60)?.id)
    }

    @Test
    fun guidanceStaysFirstAllDay() {
        val plan = listOf(step("gentle", TimeOfDay.MORNING, rule = RuleIds.PAIN_DELOAD), step("breathe", TimeOfDay.EVENING))
        assertEquals("gentle", plan.nextOpen(20 * 60)?.id)
    }
}
