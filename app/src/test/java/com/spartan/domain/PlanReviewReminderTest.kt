package com.spartan.domain

import com.spartan.domain.engine.PlanEngine
import com.spartan.domain.engine.ReminderEngine
import com.spartan.domain.engine.ReminderRequest
import com.spartan.domain.engine.ReviewEngine
import com.spartan.domain.engine.SafetyEngine
import com.spartan.domain.model.DailyReflection
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReflectionMood
import com.spartan.domain.model.ReflectionMood.OKAY
import com.spartan.domain.model.ReflectionMood.STRONG
import com.spartan.domain.model.ReflectionMood.TOUGH
import com.spartan.domain.model.WorkoutLog
import com.spartan.domain.model.WorkoutType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlanReviewReminderTest {
    @Test
    fun weeklyPlan_hasDefaultDistribution() {
        val plan = PlanEngine().defaultPlan()

        assertEquals(3, plan.workouts.count { it.type == WorkoutType.ZONE_2 })
        assertEquals(2, plan.workouts.count { it.type == WorkoutType.STRENGTH })
        assertEquals(1, plan.workouts.count { it.type == WorkoutType.MOBILITY })
        assertEquals(1, plan.workouts.count { it.type == WorkoutType.RECOVERY })
        assertEquals(1, plan.workouts.count { it.type == WorkoutType.REVIEW })
    }

    @Test
    fun weeklyPlan_reducesProgressionAfterPainFlag() {
        val plan = PlanEngine().defaultPlan(
            listOf(WorkoutLog(WorkoutType.STRENGTH, plannedMinutes = 35, completedMinutes = 35, rpe = 8, painFlag = true)),
        )

        assertEquals(30, plan.workouts.first { it.type == WorkoutType.ZONE_2 }.minutes)
        assertEquals(25, plan.workouts.first { it.type == WorkoutType.STRENGTH }.minutes)
        assertTrue(plan.focus.contains("pain-free"))
    }

    @Test
    fun weeklyPlan_holdsProgressionAfterHighRpe() {
        val plan = PlanEngine().defaultPlan(
            listOf(WorkoutLog(WorkoutType.ZONE_2, plannedMinutes = 35, completedMinutes = 35, rpe = 9, painFlag = false)),
        )

        assertEquals(30, plan.workouts.first { it.type == WorkoutType.ZONE_2 }.minutes)
        assertEquals(25, plan.workouts.first { it.type == WorkoutType.STRENGTH }.minutes)
        assertTrue(plan.focus.contains("recovery", ignoreCase = true))
    }

    @Test
    fun adherenceCalculation_capsCompletedAtPlannedMinutes() {
        val logs = listOf(
            WorkoutLog(WorkoutType.ZONE_2, plannedMinutes = 30, completedMinutes = 45, rpe = 5, painFlag = false),
            WorkoutLog(WorkoutType.STRENGTH, plannedMinutes = 30, completedMinutes = 15, rpe = 6, painFlag = false),
        )

        assertEquals(75, PlanEngine().adherencePercent(logs))
    }

    @Test
    fun reviewSummaryCalculatesAdherenceAndLatestValues() {
        val today = LocalDate.now()
        val metrics = listOf(
            MetricReading(MetricType.WEIGHT, 82.0, today.minusDays(1)),
            MetricReading(MetricType.WEIGHT, 81.0, today),
            MetricReading(MetricType.RESTING_HEART_RATE, 70.0, today.minusDays(1)),
            MetricReading(MetricType.RESTING_HEART_RATE, 68.0, today),
            MetricReading(MetricType.SYSTOLIC_BP, 102.0, today),
            MetricReading(MetricType.DIASTOLIC_BP, 67.0, today),
            MetricReading(MetricType.FASTING_GLUCOSE, 108.0, today),
        )
        val logs = listOf(
            WorkoutLog(WorkoutType.ZONE_2, 30, 30, 5, false, today),
            WorkoutLog(WorkoutType.STRENGTH, 35, 35, 6, false, today),
        )

        val review = ReviewEngine().summarize(metrics, logs, referenceDate = today)

        assertEquals(100, review.adherencePercent)
        assertEquals(30, review.zone2Minutes)
        assertEquals(1, review.strengthSessions)
        assertEquals("102/67", review.latestBp)
        assertEquals(108.0, review.latestFastingGlucose!!, 0.0)
    }

    @Test
    fun reviewSummary_neverListsAClinicalThresholdAsNeedingAttention() {
        val today = LocalDate.of(2026, 5, 11)
        // Above-range labs and a manual blood-pressure entry: reported as values, never as flags.
        val metrics = listOf(
            MetricReading(MetricType.FASTING_GLUCOSE, 118.0, today),
            MetricReading(MetricType.SYSTOLIC_BP, 142.0, today),
            MetricReading(MetricType.DIASTOLIC_BP, 92.0, today),
        )

        val labsOnly = ReviewEngine().summarize(metrics, emptyList(), referenceDate = today)
        assertEquals(listOf(ReviewEngine.NOTHING_NEEDS_ATTENTION), labsOnly.needsAttention)
        assertEquals("No changes suggested for your activity plan.", ReviewEngine.NOTHING_NEEDS_ATTENTION)
        assertEquals(118.0, labsOnly.latestFastingGlucose!!, 0.0)
        assertEquals("142/92", labsOnly.latestBp)

        // The user's own week still shows up there.
        val painLog = WorkoutLog(WorkoutType.STRENGTH, 30, 30, 6, painFlag = true, completedAt = today)
        val withPain = ReviewEngine().summarize(metrics, listOf(painLog), referenceDate = today)
        assertEquals(listOf("Pain was reported. Avoid increasing the effort while it hurts."), withPain.needsAttention)
    }

    @Test
    fun reviewSummaryUsesSevenCalendarDayAverages() {
        val today = LocalDate.of(2026, 5, 11)
        val metrics = listOf(
            MetricReading(MetricType.WEIGHT, 90.0, today.minusDays(8)),
            MetricReading(MetricType.WEIGHT, 80.0, today.minusDays(6)),
            MetricReading(MetricType.WEIGHT, 82.0, today),
            MetricReading(MetricType.RESTING_HEART_RATE, 75.0, today.minusDays(7)),
            MetricReading(MetricType.RESTING_HEART_RATE, 70.0, today.minusDays(1)),
            MetricReading(MetricType.RESTING_HEART_RATE, 68.0, today),
        )

        val review = ReviewEngine().summarize(metrics, emptyList(), referenceDate = today)

        assertEquals(81.0, review.sevenDayWeightAverage!!, 0.0)
        assertEquals(69.0, review.sevenDayRhrAverage!!, 0.0)
    }

    @Test
    fun reviewSummaryUsesLatestPairedBpDate() {
        val today = LocalDate.of(2026, 5, 11)
        val metrics = listOf(
            MetricReading(MetricType.SYSTOLIC_BP, 130.0, today),
            MetricReading(MetricType.SYSTOLIC_BP, 102.0, today.minusDays(1)),
            MetricReading(MetricType.DIASTOLIC_BP, 67.0, today.minusDays(1)),
        )

        val review = ReviewEngine().summarize(metrics, emptyList(), referenceDate = today)

        assertEquals("102/67", review.latestBp)
    }

    @Test
    fun reviewSummaryIgnoresOldPainAndOldMetricChanges() {
        val today = LocalDate.of(2026, 5, 11)
        val metrics = listOf(
            MetricReading(MetricType.WEIGHT, 90.0, today.minusDays(30)),
            MetricReading(MetricType.WEIGHT, 80.0, today),
            MetricReading(MetricType.RESTING_HEART_RATE, 80.0, today.minusDays(30)),
            MetricReading(MetricType.RESTING_HEART_RATE, 70.0, today),
        )
        val logs = listOf(
            WorkoutLog(WorkoutType.STRENGTH, 30, 30, 6, painFlag = true, completedAt = today.minusDays(20)),
            WorkoutLog(WorkoutType.ZONE_2, 30, 30, 5, painFlag = false, completedAt = today),
        )

        val review = ReviewEngine().summarize(metrics, logs, referenceDate = today)

        assertFalse(review.improved.any { it.contains("heart rate", ignoreCase = true) || it.contains("weight", ignoreCase = true) })
        assertFalse(review.needsAttention.any { it.contains("Pain was reported", ignoreCase = true) })
    }

    @Test
    fun reminderEnginePreventsDuplicateIds() {
        val engine = ReminderEngine()
        val original = ReminderRequest("logging", "Log", 20, 30, true)
        val updated = ReminderRequest("logging", "Log again", 21, 0, true)

        val result = engine.deduplicate(listOf(original), updated)

        assertEquals(1, result.size)
        assertEquals(21, result.single().hour)
        assertTrue(engine.canSchedule(permissionGranted = true, updated))
        assertFalse(engine.canSchedule(permissionGranted = false, updated))
    }

    @Test
    fun weeklyPlan_deloadLiftsOnceThePainReportAgesOutOfTheWindow() {
        val today = LocalDate.of(2026, 6, 1)
        // A painful session from six months ago must not still be shaping this week's plan.
        val old = WorkoutLog(
            WorkoutType.STRENGTH,
            plannedMinutes = 35,
            completedMinutes = 35,
            rpe = 8,
            painFlag = true,
            completedAt = today.minusDays(180),
        )

        val plan = PlanEngine().defaultPlan(listOf(old), referenceDate = today)

        assertEquals(35, plan.workouts.first { it.type == WorkoutType.STRENGTH }.minutes)
        assertFalse(plan.focus.contains("pain-free"))
    }

    @Test
    fun weeklyPlan_stillDeloadsForPainInsideTheWindow() {
        val today = LocalDate.of(2026, 6, 1)
        val recent = WorkoutLog(
            WorkoutType.STRENGTH,
            plannedMinutes = 35,
            completedMinutes = 35,
            rpe = 8,
            painFlag = true,
            completedAt = today.minusDays(2),
        )

        val plan = PlanEngine().defaultPlan(listOf(recent), referenceDate = today)

        assertEquals(25, plan.workouts.first { it.type == WorkoutType.STRENGTH }.minutes)
        assertTrue(plan.focus.contains("pain-free"))
    }

    @Test
    fun weeklyReview_doesNotScoreAdherenceWhenNoSessionsWereLogged() {
        val summary = ReviewEngine().summarize(metrics = emptyList(), logs = emptyList())

        // 0% out of nothing is the absence of data, not a shortfall to be reported back.
        assertFalse(summary.needsAttention.any { it.contains("less than 60%") })
        assertFalse(summary.nextWeekFocus.contains("easier to complete"))
    }

    private val reviewDay = LocalDate.of(2026, 5, 11)
    private val keepReflecting = "Keep reflecting — patterns need a few more nights to show."

    private fun sleep(daysAgo: Long, hours: Double) =
        MetricReading(MetricType.SLEEP_DURATION, hours, reviewDay.minusDays(daysAgo))

    private fun reflect(daysAgo: Long, mood: ReflectionMood) =
        DailyReflection(reviewDay.minusDays(daysAgo).toEpochDay(), mood)

    private fun fromReflections(metrics: List<MetricReading>, reflections: List<DailyReflection>) =
        ReviewEngine().summarize(metrics, emptyList(), referenceDate = reviewDay, reflections = reflections).fromReflections

    @Test
    fun reflections_newestReadingForEachNightWinsInEitherInputOrder() {
        val nights = listOf(
            sleep(1, 5.0).copy(id = 3),
            sleep(1, 8.0).copy(id = 2),
            sleep(2, 7.5).copy(id = 1),
        )
        val reflections = listOf(reflect(1, STRONG), reflect(2, STRONG))
        for (readings in listOf(nights, nights.reversed())) {
            assertEquals(listOf(keepReflecting), fromReflections(readings, reflections))
        }
    }

    @Test
    fun reviewSummary_countsEachDayOncePerMetric() {
        val metrics = listOf(
            MetricReading(MetricType.WEIGHT, 80.0, reviewDay, id = 4),
            MetricReading(MetricType.RESTING_HEART_RATE, 62.0, reviewDay, id = 3),
            MetricReading(MetricType.WEIGHT, 90.0, reviewDay, id = 2),
            MetricReading(MetricType.WEIGHT, 82.0, reviewDay.minusDays(1), id = 1),
        )
        val review = ReviewEngine().summarize(metrics, emptyList(), referenceDate = reviewDay)
        assertEquals(80.0, review.latestWeight!!, 0.0)
        assertEquals(81.0, review.sevenDayWeightAverage!!, 0.0)
        assertEquals(62.0, review.latestRhr!!, 0.0)
    }

    @Test
    fun reflections_countOnlyDaysWithSleepRecordsAndNameTheWindow() {
        val nights = listOf(sleep(1, 7.0), sleep(12, 7.5))
        val reflections = listOf(reflect(1, STRONG), reflect(5, STRONG), reflect(12, STRONG))
        assertEquals(
            listOf("In the past 14 days, the 2 strong days with sleep records each came after at least 7 hours of sleep."),
            fromReflections(nights, reflections),
        )
    }

    @Test
    fun reflections_toughDaysAfterShortNightsNeedTwoQualifyingDays() {
        val one = fromReflections(listOf(sleep(1, 5.0)), listOf(reflect(1, TOUGH)))
        val two = fromReflections(listOf(sleep(1, 5.0), sleep(3, 5.5)), listOf(reflect(1, TOUGH), reflect(3, TOUGH)))

        assertEquals(listOf(keepReflecting), one)
        assertEquals(
            listOf("In the past 14 days, the 2 tough days with sleep records each came after less than 6 hours of sleep."),
            two,
        )
        val three = fromReflections(
            listOf(sleep(1, 5.0), sleep(3, 5.5), sleep(5, 4.5)),
            listOf(reflect(1, TOUGH), reflect(3, TOUGH), reflect(5, TOUGH)),
        )
        assertEquals(
            listOf("In the past 14 days, the 3 tough days with sleep records each came after less than 6 hours of sleep."),
            three,
        )
    }

    @Test
    fun reflections_oneToughDayAfterAFullNightSuppressesTheSleepPattern() {
        val metrics = listOf(sleep(1, 5.0), sleep(2, 5.5), sleep(3, 7.5))
        val reflections = listOf(reflect(1, TOUGH), reflect(2, TOUGH), reflect(3, TOUGH))

        assertEquals(listOf(keepReflecting), fromReflections(metrics, reflections))
    }

    @Test
    fun reflections_strongDaysAfterLongNightsAreNamed() {
        val metrics = listOf(sleep(0, 7.0), sleep(2, 8.2), sleep(4, 7.6))
        val reflections = listOf(reflect(0, STRONG), reflect(2, STRONG), reflect(4, STRONG))

        assertEquals(
            listOf("In the past 14 days, the 3 strong days with sleep records each came after at least 7 hours of sleep."),
            fromReflections(metrics, reflections),
        )
        // Same evidence bar as the tough rule: one day, or one counterexample, says nothing.
        assertEquals(listOf(keepReflecting), fromReflections(metrics, reflections.take(1)))
        assertEquals(listOf(keepReflecting), fromReflections(metrics + sleep(5, 6.9), reflections + reflect(5, STRONG)))
    }

    @Test
    fun reflections_noRecentReflectionsSayNothing() {
        val metrics = listOf(sleep(1, 5.0), sleep(20, 5.0), sleep(21, 5.0))

        assertTrue(fromReflections(metrics, emptyList()).isEmpty())
        // Outside the 14-day window counts as no reflections at all.
        assertTrue(fromReflections(metrics, listOf(reflect(20, TOUGH), reflect(21, TOUGH))).isEmpty())
    }

    @Test
    fun reflections_withoutAPatternGiveOneNeutralLine() {
        val metrics = listOf(sleep(1, 5.0), sleep(2, 8.0))
        // Tough days without sleep data count neither for nor against the pattern.
        val reflections = listOf(reflect(1, OKAY), reflect(2, OKAY), reflect(3, TOUGH), reflect(4, TOUGH))

        assertEquals(listOf(keepReflecting), fromReflections(metrics, reflections))
    }

    @Test
    fun reflections_useTheNightBeforeTheReflectedDay() {
        val reflections = listOf(reflect(2, TOUGH), reflect(4, TOUGH))
        // WHOOP dates a night by its wake-up day: the reading on day D is the night before D.
        val shortNightsBefore = listOf(sleep(2, 5.0), sleep(4, 5.0), sleep(1, 8.0), sleep(3, 8.0))
        val shortNightsAfter = listOf(sleep(2, 8.0), sleep(4, 8.0), sleep(1, 5.0), sleep(3, 5.0))

        assertTrue(fromReflections(shortNightsBefore, reflections).single().contains("2 tough days with sleep records"))
        assertEquals(listOf(keepReflecting), fromReflections(shortNightsAfter, reflections))
    }

    @Test
    fun reflections_everyLinePassesTheSafetyEngine() {
        val lines = fromReflections(
            listOf(sleep(1, 5.0), sleep(2, 5.0), sleep(3, 8.0), sleep(4, 8.0)),
            listOf(reflect(1, TOUGH), reflect(2, TOUGH), reflect(3, STRONG), reflect(4, STRONG)),
        ) + fromReflections(emptyList(), listOf(reflect(1, OKAY)))

        assertEquals(3, lines.size)
        assertTrue(lines.all(SafetyEngine()::validateCopy))
        // A journal correlation states what lined up, never a cause or a lever.
        val causal = Regex("""followed|because|lever|protecting|caused|leads to|so that""", RegexOption.IGNORE_CASE)
        lines.forEach { assertFalse(it, causal.containsMatchIn(it)) }
    }

    @Test
    fun reminderEngineRejectsInvalidTimesAndDisabledRequests() {
        val engine = ReminderEngine()

        assertFalse(engine.canSchedule(permissionGranted = true, ReminderRequest("bad-hour", "Bad", 24, 0, true)))
        assertFalse(engine.canSchedule(permissionGranted = true, ReminderRequest("bad-minute", "Bad", 20, 60, true)))
        assertFalse(engine.canSchedule(permissionGranted = true, ReminderRequest("off", "Off", 20, 30, false)))
        assertTrue(
            engine.deduplicate(
                listOf(ReminderRequest("logging", "Log", 20, 30, true)),
                ReminderRequest("logging", "Log", 20, 30, false),
            ).isEmpty(),
        )
    }
}
