package com.spartan.domain.engine

import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricType

/** A score on its own must never overrule the plan's existing gentle guidance. */
internal val DailyActivity.isGentleGuidance: Boolean
    get() = ruleId == RuleIds.PAIN_DELOAD || ruleId == RuleIds.CLINICIAN_REFERRAL

internal fun List<DailyActivity>.isGentlePlan(): Boolean = any { it.isGentleGuidance }

/** Recorded status affects the count and undo controls, never whether to offer coaching. */
internal val DailyActivity.fitsGentlePlan: Boolean
    get() = intensity == Intensity.REST || intensity == Intensity.EASY

/**
 * Keep the user's history and additions intact, but never promote a strenuous session after
 * the planner has selected gentle movement. This also covers undoing a prior completion.
 */
internal fun List<DailyActivity>.forPlanPrompts(): List<DailyActivity> {
    if (!isGentlePlan()) return this
    return filter {
        it.status == ActivityStatus.DONE || it.status == ActivityStatus.SKIPPED || it.fitsGentlePlan
    }
}

/** How overdue an incomplete plan item has become as the day passes. */
enum class PlanUrgency { NONE, DUE, OVERDUE }

/**
 * Time-of-day escalation for the daily plan. An incomplete, non-optional activity turns amber at
 * midday and red in the evening, so a plan the user meant to do doesn't quietly slip past. Pure
 * and time-injected so it is fully unit-testable; the UI feeds it the device-local minute of day
 * (which is Pacific for a PST user) and the background nudge reuses the same thresholds.
 */
object PlanClock {
    /** 12:00 local — by midday an untouched plan should be underway (amber). */
    const val DUE_MINUTE_OF_DAY = 12 * 60

    /** 18:00 local — after 6pm an untouched plan is overdue (red + a local nudge). */
    const val OVERDUE_MINUTE_OF_DAY = 18 * 60

    fun urgencyFor(priority: ActivityPriority, status: ActivityStatus, minuteOfDay: Int): PlanUrgency {
        val open = status != ActivityStatus.DONE && status != ActivityStatus.SKIPPED
        // Finished work and low-stakes optional items (e.g. hydration) never nag.
        if (!open || priority == ActivityPriority.OPTIONAL) return PlanUrgency.NONE
        return when {
            minuteOfDay >= OVERDUE_MINUTE_OF_DAY -> PlanUrgency.OVERDUE
            minuteOfDay >= DUE_MINUTE_OF_DAY -> PlanUrgency.DUE
            else -> PlanUrgency.NONE
        }
    }
}

/** One plain-language definition for each metric linked from plan steps. */
object MetricBenefits {
    private val phrases = mapOf(
        MetricType.RECOVERY_SCORE to "WHOOP’s estimate of your readiness for the day",
        MetricType.HRV_RMSSD to "how much the time between heartbeats varies",
        MetricType.RESTING_HEART_RATE to "your heart rate while resting",
        MetricType.SLEEP_PERFORMANCE to "how much of your estimated sleep need you met",
        MetricType.SLEEP_DURATION to "how long you slept",
        MetricType.SLEEP_DEBT to "the gap between your estimated sleep need and recorded sleep",
        MetricType.DAY_STRAIN to "WHOOP’s estimate of your effort over the day",
        MetricType.RESPIRATORY_RATE to "your average breaths per minute while asleep",
    )

    fun forMetric(type: MetricType): String? = phrases[type]
}
