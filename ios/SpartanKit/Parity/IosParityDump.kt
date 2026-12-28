package com.spartan.domain

import com.spartan.data.whoop.WhoopMapper
import com.spartan.domain.engine.*
import com.spartan.domain.model.*
import com.spartan.domain.usecase.DailyPlanSync
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Writes the table `ParityTable.swift` must reproduce line for line. Not part of either build:
 * copy it into `app/src/test/java/com/spartan/domain/`, run it with PARITY_OUT set to a file, then
 * run `swift run SpartanChecks --write-parity <file>` and compare the two files.
 * Every input is made up, from a fixed seed.
 */
class IosParityDump {
    private var x = 20261228L
    private fun n(k: Int): Int { x = x * 6364136223846793005L + 1442695040888963407L; return ((x ushr 33) % k).toInt() }
    private fun chance(percent: Int) = n(100) < percent
    private fun <T> pick(items: List<T>) = items[n(items.size)]
    private fun d(v: Double?) = if (v == null) "-" else Math.round(v * 100000).toString()
    private fun o(v: Any?) = v?.toString() ?: "-"
    private val out = ArrayList<String>()
    private fun tenths(low: Int, span: Int) = (low * 10 + n(span * 10)) / 10.0

    private fun snapshot(day: Long) = WhoopSnapshot(
        dateEpochDay = day,
        recoveryScore = if (chance(90)) n(101) else null,
        hrvMs = if (chance(90)) tenths(30, 60) else null,
        restingHeartRate = if (chance(90)) tenths(48, 25) else null,
        sleepPerformance = if (chance(90)) 40 + n(61) else null,
        sleepDurationHours = if (chance(90)) tenths(4, 6) else null,
        sleepDebtHours = if (chance(80)) n(30) / 10.0 else null,
        respiratoryRate = if (chance(90)) tenths(12, 9) else null,
        dayStrain = if (chance(90)) tenths(0, 21) else null,
        energyKcal = if (chance(50)) (1500 + n(2000)).toDouble() else null,
        bedMinuteOfDay = if (chance(70)) n(1440) else null,
        wakeMinuteOfDay = if (chance(80)) 300 + n(300) else null,
        sleepNeedHours = if (chance(50)) tenths(6, 4) else null,
    )

    private fun line(a: DailyActivity) = listOf(
        a.id, a.title, a.category.name, a.priority.name, a.whyItMatters, o(a.relatedMetric?.name), a.instructions.joinToString("/"),
        a.estimatedMinutes, a.intensity.name, a.bestTimeOfDay.name, a.status.name, a.ruleId, o(a.safetyNote),
    ).joinToString("|")

    @Test
    fun dump() {
        val engine = CoachingEngine()
        for (case in 0 until 1500) {
            val today = 20_000L + n(400)
            val count = 1 + n(20)
            var day = today - (if (chance(75)) 0 else n(4) - 1)
            val days = ArrayList<Long>()
            repeat(count) { days.add(0, day); day -= if (chance(85)) 1 else 1 + n(4) }
            val snapshots = days.map { snapshot(it) }
            val constraints = PlanConstraints(
                minutesPerDay = pick(listOf(null, null, 10, 20, 30, 45, 60)),
                bedtimeMinute = if (chance(30)) n(1440) else null,
                wakeMinute = if (chance(20)) 240 + n(400) else null,
                avoid = AvoidOption.entries.filter { chance(15) }.toSet(),
            )
            val goalType = pick(listOf<GoalType?>(null) + GoalType.entries)
            val pain = chance(12)
            val missed = chance(15)
            val h24 = chance(50)
            val short = chance(20)

            val latest = snapshots.last()
            val real = DailyPlanSync.carryForward(ReadinessSnapshot.from(latest, snapshots.dropLast(1)), today)
            val feel = pick(DayFeel.entries)
            val readiness = if (real.isStale && !pain && case % 2 == 0) ReadinessSnapshot(today, band = feel.band, feel = feel) else real
            val night = DailyPlanSync.lastNight(latest, today)
            val bed = DailyPlanSync.tonightFor(night, constraints)
            val plan = engine.buildPlan(
                readiness,
                CoachingOptions(
                    maxActivities = if (short) 3 else 5, minActivities = if (short) 0 else 3, missedGoalYesterday = missed,
                    painFlag = pain, bedtime = bed, goalType = goalType, constraints = constraints, use24HourClock = h24,
                ),
            )
            out += "case $case day $today"
            with(readiness) {
                out += listOf(dateEpochDay, o(recoveryScore), d(hrvVsBaseline), d(rhrVsBaseline), o(sleepPerformance), d(sleepDebtHours), d(dayStrainPrior),
                    d(respiratoryRateBaseline), band.name, trendNotes.joinToString("/"), isStale, rrBaselineDays, rhrBaselineDays, o(previousRecoveryScore),
                    d(sleepDurationHours), cycleEpochDay, o(previousCycleEpochDay)).joinToString("|")
            }
            out += if (bed == null) "bed -" else "bed ${bed.windDownMinute} ${bed.lightsOutMinute} ${d(bed.sleepHours)} ${d(bed.debtHours)} ${d(bed.needHours)} ${bed.fromUserBedtime}"
            out += "plan ${plan.headline}|${plan.band.name}|${o(plan.safetyBanner)}|${o(plan.strainTarget?.name)}|${o(plan.feel?.name)}"
            plan.activities.forEach { out += line(it) }

            val readings = snapshots.flatMap { WhoopMapper.toReadings(it) }
            val signals = SignalEngine.signals(readings)
            signals.forEach { s ->
                val h = MetricGlossary.trendHalves(s)
                out += "signal ${s.metric.name} ${d(s.latest)} ${s.baselineDays} ${d(s.normalLow)} ${d(s.normalHigh)} ${s.position.name} ${s.dates.last().toEpochDay()} " +
                    "${MetricGlossary.trend(s).name} ${d(h?.earlierAverage)} ${d(h?.laterAverage)} ${o(h?.perGroup)} ${o(h?.middleLeftOut)} " +
                    "${MetricGlossary.trendSpanDays(s)} ${d(MetricGlossary.previousValue(s))} ${MetricGlossary.previousIsYesterday(s)}"
            }
            val verdict = VerdictEngine.verdict(readiness, plan.strainTarget)
            out += when (verdict) {
                is MorningVerdict.Ready -> "ready ${verdict.recoveryScore} ${verdict.zone.name} ${o(verdict.previousRecoveryScore)} ${VerdictEngine.headline(verdict, plan.activities).name}"
                is MorningVerdict.Pending -> "pending ${verdict.reason.name} ${o(verdict.lastCycleEpochDay)}"
            }
            val why = WhyTodayEngine.explain(readiness, verdict, plan, signals, night?.sleepDurationHours, SleepNeed.forSnapshot(night))
            out += "why ${why.summary}|${why.reasons.joinToString("/")}|${why.conclusion}|${o(why.strain)}"

            val acted = plan.activities.map { a -> a.copy(status = pick(listOf(ActivityStatus.PLANNED, ActivityStatus.PLANNED, ActivityStatus.DONE, ActivityStatus.SKIPPED, ActivityStatus.SNOOZED))) }
            out += "order ${acted.inDayOrder().joinToString(",") { it.id }}|${acted.todaysSessions().joinToString(",") { it.id }}|${acted.forPlanPrompts().joinToString(",") { it.id }}|" +
                listOf(5, 8, 12, 15, 19, 22).joinToString(",") { o(acted.nextOpen(it * 60)?.id) }

            val logs = List(n(8)) {
                WorkoutLog(pick(WorkoutType.entries), 25, 25, 1 + n(10), chance(10), LocalDate.ofEpochDay(today - n(35)))
            }
            val calm = n(20)
            val base = GoalPlanning.baselines(readings, logs, calm, today)
            out += "baselines ${d(base.sleepPerformancePercent)} ${d(base.sleepHours)} ${d(base.trainingSessionsPerWeek)} ${d(base.calmSessionsPerWeek)} ${d(base.recoverySessionsPerWeek)}"
            val preset = pick(GoalPreset.entries)
            val target = if (chance(50)) null else if (preset == GoalPreset.SLEEP_BETTER) n(110).toDouble() else n(12).toDouble()
            val weeks = if (chance(50)) null else n(16)
            val draft = GoalPlanning.draft(preset, base, target, weeks)
            out += "draft ${draft.preset.name} ${d(draft.targetValue)} ${draft.weeks} ${d(draft.baselineDisplayValue)} ${d(draft.targetDisplayValue)} ${draft.displayUnit}|${draft.smartSentence}"
            val week = GoalPlanning.preview(draft, constraints, h24)
            out += "week ${week.items.joinToString(";") { "${it.title},${it.timesThisWeek},${it.minutes}" }}|${week.actionsPerDay}|${week.minutesPerDay}|${week.summary}|${GoalPlanning.conflicts(preset, constraints)}"

            val type = pick(GoalType.entries)
            val start = today - n(30)
            val goal = Goal("g", type, 1.0 + n(250) / 10.0, if (chance(80)) GoalEngine.baselineFor(type, readings, today) else null, start, start + n(70))
            val validation = when (val v = GoalEngine.validate(goal)) {
                is GoalValidation.Ok -> "ok"
                is GoalValidation.Adjusted -> "adjusted ${d(v.adjusted.targetValue)} ${v.adjusted.targetEpochDay} ${v.why}"
                is GoalValidation.Invalid -> "invalid ${v.why}"
            }
            val p = GoalEngine.progress(goal, readings, today, n(8), n(8), n(8))
            out += "goal ${type.name} $validation|${d(p.fraction)} ${d(p.timeFraction)} ${o(p.onTrack)} ${p.summary}|${o(p.sessionsThisWeek)}|${o(p.contextNote)}|" +
                "${d(GoalPlanning.sleepTargetPercent(goal))}|${GoalPlanning.isWeeklyReviewDue(goal, if (chance(50)) null else today - n(12), today)}"
        }
        File(System.getenv("PARITY_OUT") ?: "parity.txt").writeText(out.joinToString("\n") + "\n")
    }
}
