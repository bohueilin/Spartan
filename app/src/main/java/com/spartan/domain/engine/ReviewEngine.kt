package com.spartan.domain.engine

import com.spartan.domain.model.DailyReflection
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReflectionMood
import com.spartan.domain.model.WeeklyReviewSummary
import com.spartan.domain.model.WorkoutLog
import com.spartan.domain.model.WorkoutType
import java.time.LocalDate

class ReviewEngine(
    private val planEngine: PlanEngine = PlanEngine(),
    private val safetyEngine: SafetyEngine = SafetyEngine(),
) {
    fun summarize(
        metrics: List<MetricReading>,
        logs: List<WorkoutLog>,
        referenceDate: LocalDate = LocalDate.now(),
        reflections: List<DailyReflection> = emptyList(),
    ): WeeklyReviewSummary {
        val windowStart = referenceDate.minusDays(6)
        // Match SignalEngine: choose the newest numeric entry per day and metric, even when
        // the repository returns rows newest first. A corrected night only counts once.
        val daily = metrics.asSequence()
            .filter { it.value?.isFinite() == true }
            .groupingBy { it.type to it.recordedAt }
            .reduce { _, previous, row -> if (row.id >= previous.id) row else previous }
            .values.toList()
        val weight = values(daily, MetricType.WEIGHT)
        val rhr = values(daily, MetricType.RESTING_HEART_RATE)
        val sevenDayWeight = valuesInWindow(daily, MetricType.WEIGHT, referenceDate)
        val sevenDayRhr = valuesInWindow(daily, MetricType.RESTING_HEART_RATE, referenceDate)
        val glucose = values(daily, MetricType.FASTING_GLUCOSE).lastOrNull()
        val recentLogs = logs.filter { it.completedAt in windowStart..referenceDate }
        val adherence = planEngine.adherencePercent(recentLogs)
        val zone2 = recentLogs.filter { it.type == WorkoutType.ZONE_2 }.sumOf { it.completedMinutes }
        val strength = recentLogs.count { it.type == WorkoutType.STRENGTH && it.completedMinutes > 0 }

        val improved = buildList {
            if (adherence >= 70) add("You completed $adherence% of the planned minutes in your logged sessions.")
            if (sevenDayRhr.size >= 2 && sevenDayRhr.last() < sevenDayRhr.first()) add("Resting heart rate trend moved lower.")
            if (sevenDayWeight.size >= 2 && sevenDayWeight.last() < sevenDayWeight.first()) add("Weight trend moved lower.")
        }
        val needsAttention = buildList {
            // Only score adherence when there were sessions to adhere to: 0% out of nothing is the
            // absence of data, not a shortfall, and must never be reported back as one.
            if (recentLogs.isNotEmpty() && adherence < 60) add("You completed less than 60% of your planned minutes. Try a shorter session next week.")
            // Only the user's own activities and reflections belong in this review.
            if (recentLogs.any { it.painFlag }) add("Pain was reported. Avoid increasing the effort while it hurts.")
        }
        // WHOOP dates each night's sleep by its local wake-up day, so the reading on day D is the night before D.
        val sleepByDay = daily.filter { it.type == MetricType.SLEEP_DURATION }
            .mapNotNull { r -> r.value?.let { r.recordedAt.toEpochDay() to it } }.toMap()
        val reflectionWindow = referenceDate.minusDays(13).toEpochDay()..referenceDate.toEpochDay()
        val recentReflections = reflections.filter { it.dateEpochDay in reflectionWindow }
        val toughNights = recentReflections.filter { it.mood == ReflectionMood.TOUGH }.mapNotNull { sleepByDay[it.dateEpochDay] }
        val strongNights = recentReflections.filter { it.mood == ReflectionMood.STRONG }.mapNotNull { sleepByDay[it.dateEpochDay] }
        // Two matching days minimum, and one counterexample silences the pattern: never overclaim.
        // Each line states only what lined up, never a cause — it is a journal correlation.
        val fromReflections = buildList {
            if (toughNights.size >= 2 && toughNights.all { it < 6.0 }) {
                add("In the past 14 days, the ${toughNights.size} tough days with sleep records each came after less than 6 hours of sleep.")
            }
            if (strongNights.size >= 2 && strongNights.all { it >= 7.0 }) {
                add("In the past 14 days, the ${strongNights.size} strong days with sleep records each came after at least 7 hours of sleep.")
            }
            if (isEmpty() && recentReflections.isNotEmpty()) add("Keep reflecting — patterns need a few more nights to show.")
        }

        return WeeklyReviewSummary(
            adherencePercent = adherence,
            zone2Minutes = zone2,
            strengthSessions = strength,
            latestWeight = weight.lastOrNull(),
            sevenDayWeightAverage = sevenDayWeight.averageOrNull(),
            latestRhr = rhr.lastOrNull(),
            sevenDayRhrAverage = sevenDayRhr.averageOrNull(),
            latestBp = latestPairedBp(daily),
            latestFastingGlucose = glucose,
            improved = improved.ifEmpty { listOf("You collected data to make next week more informed.") },
            needsAttention = needsAttention.ifEmpty { listOf(NOTHING_NEEDS_ATTENTION) },
            nextWeekFocus = if (recentLogs.isNotEmpty() && adherence < 60) {
                "Make the plan easier to complete."
            } else {
                "Keep the parts of your routine that fit your week."
            },
            fromReflections = fromReflections,
        ).also { summary ->
            listOf(
                summary.improved,
                summary.needsAttention,
                summary.fromReflections,
                listOf(summary.nextWeekFocus),
            ).flatten().forEach(safetyEngine::sanitize)
        }
    }

    private fun values(metrics: List<MetricReading>, type: MetricType) =
        metrics.filter { it.type == type && it.value != null }.sortedBy { it.recordedAt }.mapNotNull { it.value }

    private fun latestPairedBp(metrics: List<MetricReading>): String? {
        val byDate = metrics
            .filter { it.type == MetricType.SYSTOLIC_BP || it.type == MetricType.DIASTOLIC_BP }
            .groupBy { it.recordedAt }

        return byDate.keys.sortedDescending().firstNotNullOfOrNull { date ->
            val readings = byDate.getValue(date)
            val systolic = readings.lastOrNull { it.type == MetricType.SYSTOLIC_BP }?.value
            val diastolic = readings.lastOrNull { it.type == MetricType.DIASTOLIC_BP }?.value
            if (systolic != null && diastolic != null) "${systolic.toInt()}/${diastolic.toInt()}" else null
        }
    }

    private fun valuesInWindow(metrics: List<MetricReading>, type: MetricType, referenceDate: LocalDate): List<Double> {
        val start = referenceDate.minusDays(6)
        return metrics
            .filter { it.type == type && it.value != null && it.recordedAt in start..referenceDate }
            .sortedBy { it.recordedAt }
            .mapNotNull { it.value }
    }

    private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

    companion object {
        /** The "Needs attention" line when nothing does: a neutral note, never a caution. */
        const val NOTHING_NEEDS_ATTENTION = "No changes suggested for your activity plan."
    }
}
