package com.spartan.domain.engine

import com.spartan.domain.model.MetricType

/**
 * Plain-language education for a single WHOOP metric: what it is, what moves it, and how
 * Spartan's coaching rules use it.
 *
 * These are wellness explanations, not medical interpretations. Every string is
 * written to pass [SafetyEngine.validateCopy]: no diagnoses, no clinical thresholds
 * presented as judgments, no guarantees. A reading is only ever placed against the
 * user's own usual.
 */
data class MetricExplainer(
    val metric: MetricType,
    val title: String,
    val whatItIs: String,          // 1-2 sentences, plain language
    val whatMovesIt: List<String>, // 3-5 bullets (sleep, alcohol, stress, training load, hydration, feeling unwell...)
    val howSpartanUsesIt: String,  // ties to the coaching rules in CoachingEngine
)

/**
 * Static explainers for the nine WHOOP-sourced metrics Spartan coaches on.
 * Non-WHOOP metric types (labs, body measurements, custom entries) intentionally
 * have no explainer here; [forMetric] returns null for them.
 */
object MetricExplainers {

    val all: List<MetricExplainer> = listOf(
        MetricExplainer(
            metric = MetricType.RECOVERY_SCORE,
            title = "Recovery",
            whatItIs = "Recovery is WHOOP's summary, from 0 to 100 percent, of how ready your body " +
                "looks for load today. It blends overnight signals like HRV, resting heart rate and " +
                "sleep into one morning number.",
            whatMovesIt = listOf(
                "Sleep quantity and quality the night before.",
                "Training load from the previous day or two.",
                "Alcohol, late meals, and dehydration.",
                "Stress, travel, and irregular schedules.",
                "Feeling unwell. Rest comes first on those days.",
            ),
            howSpartanUsesIt = "Recovery sets the tone of your daily plan. On low-recovery days " +
                "Spartan steers you toward mobility and easy walking, mid-range days get steady " +
                "cardio, and well-recovered days can carry a strength session.",
        ),
        MetricExplainer(
            metric = MetricType.HRV_RMSSD,
            title = "Heart rate variability (HRV)",
            whatItIs = "HRV is short for heart rate variability: the small timing differences " +
                "between your heartbeats, in milliseconds. It shifts with sleep, training load and " +
                "stress, so it is most useful read against your own recent days.",
            whatMovesIt = listOf(
                "Sleep, especially consistency and how late you go to bed.",
                "Alcohol, which often lowers HRV the following night.",
                "Hard training, which can suppress HRV for a day or two.",
                "Mental stress and overall life load.",
                "Hydration, and feeling unwell.",
            ),
            howSpartanUsesIt = "Spartan reads your HRV against your own usual, not one number for " +
                "everybody. When it runs below that, your plan adds a short slow-breathing session " +
                "and leans easier for the day.",
        ),
        MetricExplainer(
            metric = MetricType.RESTING_HEART_RATE,
            title = "Resting heart rate",
            whatItIs = "Resting heart rate is how many times your heart beats per minute while " +
                "you sleep. It is one of the simplest windows into how recovered you are.",
            whatMovesIt = listOf(
                "Aerobic fitness, which tends to lower it gradually over months.",
                "Alcohol, late eating, and dehydration, which often raise it overnight.",
                "Hard training or an unusually stressful day.",
                "Heat, poor sleep, or feeling unwell.",
            ),
            howSpartanUsesIt = "When your resting heart rate runs well above your usual, " +
                "Spartan adds a hydration and easy-day check-in and softens the day's " +
                "intensity. If a reading looks far outside your usual range, the plan also " +
                "includes a gentle, non-diagnostic reminder to notice how you feel and to " +
                "consider a qualified clinician if it persists.",
        ),
        MetricExplainer(
            metric = MetricType.SLEEP_PERFORMANCE,
            title = "Sleep performance",
            whatItIs = "Sleep performance compares the sleep you actually got with the sleep " +
                "WHOOP estimates your body needed, shown as a percentage.",
            whatMovesIt = listOf(
                "Bedtime consistency and total time in bed.",
                "Caffeine timing, especially in the afternoon and evening.",
                "Alcohol and heavy late meals.",
                "Screens, light, and room temperature near bedtime.",
                "Higher sleep need after hard training or a string of short nights.",
            ),
            howSpartanUsesIt = "When your recent sleep performance drops below target, Spartan " +
                "adds a wind-down routine to your plan: an earlier caffeine cutoff, dimmer " +
                "screens and a consistent bedtime. Sleep is the biggest lever behind " +
                "tomorrow's recovery.",
        ),
        MetricExplainer(
            metric = MetricType.SLEEP_DURATION,
            title = "Sleep duration",
            whatItIs = "Sleep duration is the total hours you actually slept, which is usually " +
                "less than the time you spent in bed.",
            whatMovesIt = listOf(
                "When you get into bed and how consistent that time is.",
                "Evening light, screens, and stimulation.",
                "Caffeine and alcohol earlier in the day.",
                "Training load, which can raise how much sleep you need.",
                "Stress and a busy mind at lights-out.",
            ),
            howSpartanUsesIt = "Duration feeds your sleep performance and sleep debt, which " +
                "Spartan reads together. When nights run short, your plan leans toward an " +
                "earlier wind-down and lighter training until you catch back up.",
        ),
        MetricExplainer(
            metric = MetricType.SLEEP_DEBT,
            title = "Sleep debt",
            whatItIs = "Sleep debt is the gap between the sleep your body needed recently and " +
                "the sleep you actually got, measured in hours.",
            whatMovesIt = listOf(
                "Several short nights stacking up in a row.",
                "Late nights followed by early alarms.",
                "High training load raising your sleep need.",
                "Travel, schedule changes, and weekend shifts in bedtime.",
            ),
            howSpartanUsesIt = "When sleep debt builds past about an hour and a half, Spartan " +
                "treats sleep as the day's priority: your plan adds a wind-down routine and " +
                "keeps training easier so the debt does not keep compounding.",
        ),
        MetricExplainer(
            metric = MetricType.RESPIRATORY_RATE,
            title = "Respiratory rate",
            whatItIs = "Respiratory rate is how many breaths you take per minute during sleep. " +
                "For most people it is one of the steadiest signals WHOOP tracks, so stability " +
                "matters more than the number itself.",
            whatMovesIt = listOf(
                "Feeling unwell, or a run of short or disrupted nights.",
                "Alcohol and heavy late meals.",
                "Sleeping at altitude or in a very warm room.",
                "Unusually high stress or training load.",
            ),
            howSpartanUsesIt = "Spartan watches for sustained moves away from your usual. " +
                "When your rate looks unusual, the plan pulls back on intensity and adds a " +
                "check-in rather than an interpretation. Spartan does not diagnose. An unusual " +
                "sustained change is worth mentioning to a qualified clinician, especially if " +
                "it comes with symptoms or does not settle.",
        ),
        MetricExplainer(
            metric = MetricType.DAY_STRAIN,
            title = "Day strain",
            whatItIs = "Day strain is WHOOP's measure, from 0 to 21, of the total cardiovascular load " +
                "you took on across the day, from workouts and everything in between.",
            whatMovesIt = listOf(
                "Workout duration and intensity.",
                "Time spent in higher heart-rate zones.",
                "Everyday load like walking, stairs, and physical work.",
                "Heat, stress, and a long day on your feet.",
            ),
            howSpartanUsesIt = "Spartan looks at yesterday's strain next to today's recovery. " +
                "After a high-strain day that lands on low recovery, your plan swaps intensity " +
                "for active recovery, like light stretching, easy walking and water, so the work " +
                "you already did can turn into fitness.",
        ),
        MetricExplainer(
            metric = MetricType.ENERGY_KCAL,
            title = "Energy burned",
            whatItIs = "Energy is WHOOP's estimate of the total calories you burned across the " +
                "day: what your body uses at rest, with activity on top of it.",
            whatMovesIt = listOf(
                "Overall activity and workout volume.",
                "Body size and muscle mass.",
                "Day-to-day movement outside workouts.",
                "Estimation error. Treat it as an approximation, not a measurement.",
            ),
            howSpartanUsesIt = "Spartan uses energy as context alongside strain: on " +
                "higher-output days, plans lean on protein and steady hydration so recovery " +
                "has something to work with. Spartan never uses it to prescribe a diet or a " +
                "calorie target.",
        ),
    )

    private val byMetric: Map<MetricType, MetricExplainer> = all.associateBy { it.metric }

    /** Returns the explainer for a WHOOP-coached metric, or null for any other [MetricType]. */
    fun forMetric(type: MetricType): MetricExplainer? = byMetric[type]
}
