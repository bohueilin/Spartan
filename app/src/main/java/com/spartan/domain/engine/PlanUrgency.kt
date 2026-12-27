package com.spartan.domain.engine

import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.TimeOfDay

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

/** The parts of a day in the order they come. "Anytime" sits before the evening, while there is still time for it. */
private val DAY_PARTS = listOf(TimeOfDay.MORNING, TimeOfDay.MIDDAY, TimeOfDay.AFTERNOON, TimeOfDay.ANYTIME, TimeOfDay.EVENING)

/**
 * The plan in the order the day is lived: pain and check-in guidance first, then morning to evening,
 * and lights-out last. Today and the home-screen widget share it, so they name the same next step.
 */
internal fun List<DailyActivity>.inDayOrder(): List<DailyActivity> = sortedWith(
    compareBy({ !it.isGentleGuidance }, { it.ruleId == RuleIds.SLEEP_ANCHOR }, { DAY_PARTS.indexOf(it.bestTimeOfDay) }, { it.priority.ordinal }),
)

/**
 * What today asks the body to do, as Today lists it: its movement and any pain or check-in guidance,
 * without what was skipped. Every screen that names today's session reads it from here.
 */
internal fun List<DailyActivity>.todaysSessions(): List<DailyActivity> = forPlanPrompts().inDayOrder().filter {
    it.status != ActivityStatus.SKIPPED && (it.isGentleGuidance || it.category in MOVEMENT_CATEGORIES)
}

/** The day's training, worth starting late. A morning habit such as daylight is not. */
private val SESSIONS = setOf(ActivityCategory.STRENGTH, ActivityCategory.ZONE2)

/**
 * The open step to do at [minuteOfDay], from a plan already [inDayOrder]: one that suits this part of
 * the day, then one missed earlier, then one still to come, and lights-out last. So an evening never
 * points back at "this morning" while something fits now, and a late start is still a start. A glass of
 * water always fits, so it never goes ahead of a session that can still be done.
 */
internal fun List<DailyActivity>.nextOpen(minuteOfDay: Int): DailyActivity? {
    val now = DAY_PARTS.indexOf(
        when {
            minuteOfDay < 12 * 60 -> TimeOfDay.MORNING
            minuteOfDay < 14 * 60 -> TimeOfDay.MIDDAY
            minuteOfDay < 18 * 60 -> TimeOfDay.AFTERNOON
            else -> TimeOfDay.EVENING
        },
    )
    return filter { it.status != ActivityStatus.DONE && it.status != ActivityStatus.SKIPPED }.minByOrNull {
        val part = DAY_PARTS.indexOf(it.bestTimeOfDay)
        when {
            it.isGentleGuidance -> 0
            it.ruleId == RuleIds.SLEEP_ANCHOR -> 6
            it.ruleId == RuleIds.HYDRATION_BASELINE -> 3
            part == now || it.bestTimeOfDay == TimeOfDay.ANYTIME -> 1
            part < now -> if (part > 0 || it.category in SESSIONS) 2 else 4
            else -> 5
        }
    }
}
