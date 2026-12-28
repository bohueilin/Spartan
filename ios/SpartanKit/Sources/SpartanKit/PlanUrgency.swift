import Foundation

/// Port of Android's `PlanUrgency.kt`: the day's order, its next open step, and what counts as gentle.

/// Cards that are a workout, so "no morning workouts" applies to them.
let movementCategories: Set<ActivityCategory> = [.mobility, .zone2, .strength, .movement]

public extension DailyActivity {
    /// A score on its own must never overrule the plan's existing gentle guidance.
    var isGentleGuidance: Bool { ruleId == RuleIds.painDeload || ruleId == RuleIds.clinicianReferral }

    /// Recorded status affects the count and undo controls, never whether to offer coaching.
    var fitsGentlePlan: Bool { intensity == .rest || intensity == .easy }
}

/// The parts of a day in the order they come. "Anytime" sits before the evening, while there is still time for it.
private let dayParts: [TimeOfDay] = [.morning, .midday, .afternoon, .anytime, .evening]

private func dayPart(_ time: TimeOfDay) -> Int { dayParts.firstIndex(of: time) ?? 0 }

/// The day's training, worth starting late. A morning habit such as daylight is not.
private let sessions: Set<ActivityCategory> = [.strength, .zone2]

public extension Array where Element == DailyActivity {
    var isGentlePlan: Bool { contains { $0.isGentleGuidance } }

    /// Keep the user's history and additions intact, but never promote a strenuous session after the
    /// planner has selected gentle movement. This also covers undoing a prior completion.
    func forPlanPrompts() -> [DailyActivity] {
        guard isGentlePlan else { return self }
        return filter { $0.status == .done || $0.status == .skipped || $0.fitsGentlePlan }
    }

    /// The plan in the order the day is lived: pain and check-in guidance first, then morning to
    /// evening, and lights-out last.
    func inDayOrder() -> [DailyActivity] {
        stableSorted {
            [$0.isGentleGuidance ? 0 : 1, $0.ruleId == RuleIds.sleepAnchor ? 1 : 0, dayPart($0.bestTimeOfDay), $0.priority.sortRank]
        }
    }

    /// What today asks the body to do: its movement and any pain or check-in guidance, without what
    /// was skipped. Every screen that names today's session reads it from here.
    func todaysSessions() -> [DailyActivity] {
        forPlanPrompts().inDayOrder().filter {
            $0.status != .skipped && ($0.isGentleGuidance || movementCategories.contains($0.category))
        }
    }

    /// The open step to do at `minuteOfDay`, from a plan already `inDayOrder()`: one that suits this
    /// part of the day, then one missed earlier, then one still to come, and lights-out last. A glass
    /// of water always fits, so it never goes ahead of a session that can still be done.
    func nextOpen(minuteOfDay: Int) -> DailyActivity? {
        let now = dayPart(
            minuteOfDay < 12 * 60 ? .morning : minuteOfDay < 14 * 60 ? .midday : minuteOfDay < 18 * 60 ? .afternoon : .evening
        )
        func rank(_ a: DailyActivity) -> Int {
            let part = dayPart(a.bestTimeOfDay)
            if a.isGentleGuidance { return 0 }
            if a.ruleId == RuleIds.sleepAnchor { return 6 }
            if a.ruleId == RuleIds.hydrationBaseline { return 3 }
            if part == now || a.bestTimeOfDay == .anytime { return 1 }
            if part < now { return part > 0 || sessions.contains(a.category) ? 2 : 4 }
            return 5
        }
        return filter { $0.status != .done && $0.status != .skipped }.stableSorted { [rank($0)] }.first
    }
}
