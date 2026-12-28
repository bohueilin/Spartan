import Foundation

/// The pure half of Android's `DailyPlanSync`: how one day's plan is built from recent snapshots, and
/// when a saved plan gives way to a new one.
public enum DayPlanner {
    /// How far back a reported pain flag keeps easing the daily plan. It lifts on its own.
    public static let painLookbackDays = 3
    /// Actions a day's plan may hold: room for tonight's sleep anchor beside four others.
    public static let maxDailyActions = 5
    public static let minDailyActions = 3

    /// Tonight's sleep target. The one place it is derived, so every screen agrees. Pass the snapshot
    /// through `lastNight` first, so an older night never sizes tonight's target.
    public static func tonight(_ latest: WhoopSnapshot?, _ constraints: PlanConstraints) -> BedtimePlan? {
        SleepPlanner.tonight(
            wakeMinuteOfDay: latest?.wakeMinuteOfDay, sleepDebtHours: latest?.sleepDebtHours,
            needHours: SleepNeed.forSnapshot(latest), userBedtimeMinute: constraints.bedtimeMinute,
            userWakeMinute: constraints.wakeMinute
        )
    }

    /// The newest snapshot when its night is the one that just ended for `day`, else nil.
    public static func lastNight(_ latest: WhoopSnapshot?, day: Int) -> WhoopSnapshot? {
        latest.flatMap { $0.dateEpochDay >= day ? $0 : nil }
    }

    /// The plan always lands on `day`. Older data is carried forward and marked stale; a cycle dated
    /// after it (an export made in a time zone already a day ahead) is clamped to it.
    public static func carryForward(_ readiness: ReadinessSnapshot, to day: Int) -> ReadinessSnapshot {
        var carried = readiness
        if readiness.dateEpochDay < day { carried.isStale = true }
        carried.dateEpochDay = day
        return carried
    }

    /// Whether `saved` is a holding plan, saved before today's cycle was scored, that `plan` should
    /// replace. A stand-in the user already did is kept as history and never triggers a second one.
    public static func replacesHoldingPlan(saved: [DailyActivity], readiness: ReadinessSnapshot, plan: DailyPlan) -> Bool {
        if readiness.isStale || readiness.recoveryScore == nil { return false }
        let standIns = saved.filter { $0.ruleId == RuleIds.staleDataFallback || $0.ruleId == RuleIds.feelCheckIn }
        if standIns.isEmpty { return false }
        if standIns.contains(where: { $0.status != .done }) { return true }
        let savedIds = Set(saved.map { $0.id })
        return plan.activities.contains { !savedIds.contains($0.id) }
    }

    public static func hasRecentPain(_ logs: [WorkoutLog], day: Int) -> Bool {
        logs.contains { $0.painFlag && $0.completedAtEpochDay <= day && $0.completedAtEpochDay >= day - painLookbackDays }
    }

    public struct Day: Equatable {
        public let readiness: ReadinessSnapshot
        public let plan: DailyPlan
        /// Tonight's sleep target the plan's sleep anchor was built from.
        public let bedtime: BedtimePlan?
    }

    /// Today's plan from the newest snapshots (oldest first). Nil without any.
    public static func build(
        snapshots: [WhoopSnapshot], day: Int, pain: Bool, goalType: GoalType?, constraints: PlanConstraints, use24HourClock: Bool
    ) -> Day? {
        guard let latest = snapshots.last else { return nil }
        let readiness = carryForward(ReadinessSnapshot.from(today: latest, history: Array(snapshots.dropLast())), to: day)
        return plan(readiness, latest: latest, pain: pain, goalType: goalType, constraints: constraints, use24HourClock: use24HourClock)
    }

    /// `day` planned from the person's own answer. No old reading comes along.
    public static func build(from feel: DayFeel, day: Int, latest: WhoopSnapshot?, goalType: GoalType?, constraints: PlanConstraints, use24HourClock: Bool) -> Day {
        plan(ReadinessSnapshot(dateEpochDay: day, band: feel.band, feel: feel), latest: latest, pain: false,
             goalType: goalType, constraints: constraints, use24HourClock: use24HourClock)
    }

    private static func plan(
        _ readiness: ReadinessSnapshot, latest: WhoopSnapshot?, pain: Bool, goalType: GoalType?, constraints: PlanConstraints, use24HourClock: Bool
    ) -> Day {
        let bedtime = tonight(lastNight(latest, day: readiness.dateEpochDay), constraints)
        let plan = CoachingEngine().buildPlan(readiness: readiness, options: CoachingOptions(
            maxActivities: maxDailyActions, painFlag: pain, bedtime: bedtime, goalType: goalType,
            constraints: constraints, minActivities: minDailyActions, use24HourClock: use24HourClock
        ))
        return Day(readiness: readiness, plan: plan, bedtime: bedtime)
    }

    /// The pain guidance alone, for a day with no wearable plan to ease.
    public static func painOnly(day: Int, constraints: PlanConstraints) -> [DailyActivity] {
        CoachingEngine().buildPlan(readiness: ReadinessSnapshot(dateEpochDay: day, isStale: true),
                                   options: CoachingOptions(painFlag: true, constraints: constraints))
            .activities.filter { $0.ruleId == RuleIds.painDeload }
    }
}
