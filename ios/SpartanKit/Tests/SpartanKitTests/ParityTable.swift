import XCTest
@testable import SpartanKit

/// The same made-up days as `Parity/IosParityDump.kt`, line for line: plan, answer, reasons, signals,
/// order of the day and goals. `ParityTests` checks its digest against the one Android's output gave.
enum ParityTable {
    struct Random {
        var x: UInt64 = 20_261_228
        mutating func n(_ k: Int) -> Int {
            x = x &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
            return Int((x >> 33) % UInt64(k))
        }
        mutating func chance(_ percent: Int) -> Bool { n(100) < percent }
        mutating func pick<T>(_ items: [T]) -> T { items[n(items.count)] }
        mutating func tenths(_ low: Int, _ span: Int) -> Double { Double(low * 10 + n(span * 10)) / 10 }
        mutating func maybe<T>(_ percent: Int, _ value: (inout Random) -> T) -> T? { chance(percent) ? value(&self) : nil }
    }

    private static func d(_ v: Double?) -> String { v.map { String(Int(($0 * 100_000 + 0.5).rounded(.down))) } ?? "-" }
    private static func o<T>(_ v: T?) -> String { v.map { "\($0)" } ?? "-" }

    private static func snapshot(_ day: Int, _ r: inout Random) -> WhoopSnapshot {
        let recovery = r.maybe(90) { $0.n(101) }
        let hrv = r.maybe(90) { $0.tenths(30, 60) }
        let rhr = r.maybe(90) { $0.tenths(48, 25) }
        let performance = r.maybe(90) { 40 + $0.n(61) }
        let slept = r.maybe(90) { $0.tenths(4, 6) }
        let debt = r.maybe(80) { Double($0.n(30)) / 10 }
        let breaths = r.maybe(90) { $0.tenths(12, 9) }
        let strain = r.maybe(90) { $0.tenths(0, 21) }
        let energy = r.maybe(50) { Double(1500 + $0.n(2000)) }
        let bed = r.maybe(70) { $0.n(1440) }
        let wake = r.maybe(80) { 300 + $0.n(300) }
        let need = r.maybe(50) { $0.tenths(6, 4) }
        return WhoopSnapshot(
            dateEpochDay: day, recoveryScore: recovery, hrvMs: hrv, restingHeartRate: rhr, sleepPerformance: performance,
            sleepDurationHours: slept, sleepDebtHours: debt, respiratoryRate: breaths, dayStrain: strain, energyKcal: energy,
            bedMinuteOfDay: bed, wakeMinuteOfDay: wake, sleepNeedHours: need
        )
    }

    private static func line(_ a: DailyActivity) -> String {
        [a.id, a.title, a.category.rawValue, a.priority.rawValue, a.whyItMatters, o(a.relatedMetric?.rawValue), a.instructions.joined(separator: "/"),
         "\(a.estimatedMinutes)", a.intensity.rawValue, a.bestTimeOfDay.rawValue, a.status.rawValue, a.ruleId, o(a.safetyNote)].joined(separator: "|")
    }

    static func lines(cases: Int = 1500) -> [String] {
        var r = Random()
        var out: [String] = []
        for number in 0..<cases {
            let today = 20_000 + r.n(400)
            let count = 1 + r.n(20)
            var day = today - (r.chance(75) ? 0 : r.n(4) - 1)
            var days: [Int] = []
            for _ in 0..<count {
                days.insert(day, at: 0)
                day -= r.chance(85) ? 1 : 1 + r.n(4)
            }
            var snapshots: [WhoopSnapshot] = []
            for day in days { snapshots.append(snapshot(day, &r)) }
            let minutes = r.pick([nil, nil, 10, 20, 30, 45, 60] as [Int?])
            let bedtime = r.maybe(30) { $0.n(1440) }
            let wake = r.maybe(20) { 240 + $0.n(400) }
            var avoid = Set<AvoidOption>()
            for option in AvoidOption.allCases where r.chance(15) { avoid.insert(option) }
            let constraints = PlanConstraints(minutesPerDay: minutes, bedtimeMinute: bedtime, wakeMinute: wake, avoid: avoid)
            let goalType = r.pick([nil] + GoalType.allCases.map(Optional.some))
            let pain = r.chance(12), missed = r.chance(15), h24 = r.chance(50), short = r.chance(20)

            let latest = snapshots[snapshots.count - 1]
            let real = DayPlanner.carryForward(ReadinessSnapshot.from(today: latest, history: Array(snapshots.dropLast())), to: today)
            let feel = r.pick(DayFeel.allCases)
            let readiness = real.isStale && !pain && number % 2 == 0 ? ReadinessSnapshot(dateEpochDay: today, band: feel.band, feel: feel) : real
            let night = DayPlanner.lastNight(latest, day: today)
            let bed = DayPlanner.tonight(night, constraints)
            let plan = CoachingEngine().buildPlan(readiness: readiness, options: CoachingOptions(
                maxActivities: short ? 3 : 5, missedGoalYesterday: missed, painFlag: pain, bedtime: bed, goalType: goalType,
                constraints: constraints, minActivities: short ? 0 : 3, use24HourClock: h24
            ))
            out.append("case \(number) day \(today)")
            let s = readiness
            out.append(["\(s.dateEpochDay)", o(s.recoveryScore), d(s.hrvVsBaseline), d(s.rhrVsBaseline), o(s.sleepPerformance), d(s.sleepDebtHours),
                        d(s.dayStrainPrior), d(s.respiratoryRateBaseline), s.band.rawValue, s.trendNotes.joined(separator: "/"), "\(s.isStale)",
                        "\(s.rrBaselineDays)", "\(s.rhrBaselineDays)", o(s.previousRecoveryScore), d(s.sleepDurationHours), "\(s.cycleEpochDay)",
                        o(s.previousCycleEpochDay)].joined(separator: "|"))
            out.append(bed.map { "bed \($0.windDownMinute) \($0.lightsOutMinute) \(d($0.sleepHours)) \(d($0.debtHours)) \(d($0.needHours)) \($0.fromUserBedtime)" } ?? "bed -")
            out.append("plan \(plan.headline)|\(plan.band.rawValue)|\(o(plan.safetyBanner))|\(o(plan.strainTarget?.rawValue))|\(o(plan.feel?.rawValue))")
            out += plan.activities.map(line)

            let readings = snapshots.flatMap { $0.readings }
            let signals = SignalEngine.signals(readings)
            for s in signals {
                let h = MetricGlossary.trendHalves(s)
                out.append("signal \(s.metric.rawValue) \(d(s.latest)) \(s.baselineDays) \(d(s.normalLow)) \(d(s.normalHigh)) \(s.position.rawValue) \(s.dates[s.dates.count - 1]) "
                    + "\(MetricGlossary.trend(s).rawValue) \(d(h?.earlierAverage)) \(d(h?.laterAverage)) \(o(h?.perGroup)) \(o(h?.middleLeftOut)) "
                    + "\(MetricGlossary.trendSpanDays(s)) \(d(MetricGlossary.previousValue(s))) \(MetricGlossary.previousIsYesterday(s))")
            }
            let verdict = VerdictEngine.verdict(readiness, strainTarget: plan.strainTarget)
            switch verdict {
            case .ready(let v):
                out.append("ready \(v.recoveryScore) \(v.zone.rawValue) \(o(v.previousRecoveryScore)) \(VerdictEngine.headline(v.band, activities: plan.activities).rawValue)")
            case .pending(let reason, let last):
                out.append("pending \(reason.rawValue) \(o(last))")
            }
            let why = WhyTodayEngine.explain(readiness: readiness, verdict: verdict, plan: plan, signals: signals,
                                             sleptHours: night?.sleepDurationHours, sleepNeedHours: SleepNeed.forSnapshot(night))
            out.append("why \(why.summary)|\(why.reasons.joined(separator: "/"))|\(why.conclusion)|\(o(why.strain))")

            var acted = plan.activities
            for i in acted.indices { acted[i].status = r.pick([.planned, .planned, .done, .skipped, .snoozed]) }
            func ids(_ list: [DailyActivity]) -> String { list.map { $0.id }.joined(separator: ",") }
            let next = [5, 8, 12, 15, 19, 22].map { o(acted.nextOpen(minuteOfDay: $0 * 60)?.id) }.joined(separator: ",")
            out.append("order \(ids(acted.inDayOrder()))|\(ids(acted.todaysSessions()))|\(ids(acted.forPlanPrompts()))|\(next)")

            var logs: [WorkoutLog] = []
            for _ in 0..<r.n(8) {
                let type = r.pick(WorkoutType.allCases), rpe = 1 + r.n(10), hurt = r.chance(10), ago = r.n(35)
                logs.append(WorkoutLog(type: type, completedAtEpochDay: today - ago, plannedMinutes: 25, completedMinutes: 25, rpe: rpe, painFlag: hurt))
            }
            let calm = r.n(20)
            let base = GoalPlanning.baselines(readings: readings, logs: logs, calmSessionsLast28Days: calm, todayEpochDay: today)
            out.append("baselines \(d(base.sleepPerformancePercent)) \(d(base.sleepHours)) \(d(base.trainingSessionsPerWeek)) \(d(base.calmSessionsPerWeek)) \(d(base.recoverySessionsPerWeek))")
            let preset = r.pick(GoalPreset.allCases)
            let target: Double? = r.chance(50) ? nil : Double(preset == .sleepBetter ? r.n(110) : r.n(12))
            let weeks: Int? = r.chance(50) ? nil : r.n(16)
            let draft = GoalPlanning.draft(preset, baselines: base, targetDisplayValue: target, weeks: weeks)
            out.append("draft \(draft.preset.rawValue) \(d(draft.targetValue)) \(draft.weeks) \(d(draft.baselineDisplayValue)) \(d(draft.targetDisplayValue)) \(draft.displayUnit)|\(draft.smartSentence)")
            let week = GoalPlanning.preview(draft, constraints, use24HourClock: h24)
            out.append("week \(week.items.map { "\($0.title),\($0.timesThisWeek),\($0.minutes)" }.joined(separator: ";"))|\(week.actionsPerDay)|\(week.minutesPerDay)|\(week.summary)|\(GoalPlanning.conflicts(preset, constraints))")

            let type = r.pick(GoalType.allCases)
            let start = today - r.n(30)
            let goalTarget = 1 + Double(r.n(250)) / 10
            let baseline = r.chance(80) ? GoalEngine.baselineFor(type, readings: readings, todayEpochDay: today) : nil
            let goal = Goal(id: "g", type: type, targetValue: goalTarget, baselineValue: baseline, startEpochDay: start, targetEpochDay: start + r.n(70))
            let validation: String
            switch GoalEngine.validate(goal) {
            case .ok: validation = "ok"
            case .adjusted(let adjusted, let why): validation = "adjusted \(d(adjusted.targetValue)) \(adjusted.targetEpochDay) \(why)"
            case .invalid(let why): validation = "invalid \(why)"
            }
            let p = GoalEngine.progress(goal, readings: readings, todayEpochDay: today, breathworkThisWeek: r.n(8), trainingSessionsThisWeek: r.n(8), recoverySessionsThisWeek: r.n(8))
            let reviewed: Int? = r.chance(50) ? nil : today - r.n(12)
            out.append("goal \(type.rawValue) \(validation)|\(d(p.fraction)) \(d(p.timeFraction)) \(o(p.onTrack)) \(p.summary)|\(o(p.sessionsThisWeek))|\(o(p.contextNote))|"
                + "\(d(GoalPlanning.sleepTargetPercent(goal)))|\(GoalPlanning.isWeeklyReviewDue(goal, lastReviewEpochDay: reviewed, todayEpochDay: today))")
        }
        return out
    }

    /// FNV-1a, 64 bit, over the lines each followed by a newline.
    static func digest(_ lines: [String]) -> String {
        var hash: UInt64 = 0xcbf2_9ce4_8422_2325
        for line in lines {
            for byte in line.utf8 { hash = (hash ^ UInt64(byte)) &* 0x100_0000_01b3 }
            hash = (hash ^ 10) &* 0x100_0000_01b3
        }
        return String(hash, radix: 16)
    }
}
