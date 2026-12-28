import Foundation

/// What Today puts where, worked out apart from how it is drawn. Mirrors Android's CheckInScreen.
public struct TodayPage: Equatable {
    /// The color of the block the day opens on.
    public enum Block: Equatable { case neutral, noScore, recovery(RecoveryZone) }

    public let headline: String
    public let block: Block
    /// The one step to do now, when it stands out above the others.
    public let raised: DailyActivity?
    /// The day's other stops, in order, without bedtime.
    public let stops: [DailyActivity]
    public let bedtimeStep: DailyActivity?
    /// Bedtime is itself the next step.
    public let bedtimeIsNext: Bool
    /// What the day still asks for, which is less than its stops on a gentle day.
    public let plan: [DailyActivity]
    public let reason: String?
    public let finished: Bool
    public let needsNewerExport: Bool
    public let asksHowYouFeel: Bool
    public let adjustedNote: String?

    private static let firstStops = 5

    public init(_ today: Today, goal: GoalType?, minuteOfDay: Int) {
        let ordered = today.activities.inDayOrder()
        let plan = ordered.forPlanPrompts()
        let gentle = ordered.isGentlePlan
        let late = today.bedtime.map { SleepPlanner.isPastLightsOut($0, nowMinuteOfDay: minuteOfDay) } ?? false
        let lateAnchor = late ? plan.first { $0.ruleId == RuleIds.sleepAnchor && $0.isOpen } : nil
        let next = lateAnchor ?? plan.nextOpen(minuteOfDay: minuteOfDay)
        var ready: ReadyVerdict?
        var waiting = false
        switch today.verdict {
        case .ready(let verdict): ready = verdict
        case .pending(let reason, _): waiting = reason == .stale || reason == .noCompletedCycle
        }
        self.plan = plan
        finished = plan.contains { $0.status == .done } && plan.allSatisfy { !$0.isOpen }
        needsNewerExport = waiting && today.source == .imported && today.feel == nil
        asksHowYouFeel = ready == nil && !finished && !gentle
        bedtimeStep = ordered.first { $0.ruleId == RuleIds.sleepAnchor }
        bedtimeIsNext = next != nil && next?.id == bedtimeStep?.id
        raised = needsNewerExport || bedtimeIsNext ? nil : next
        let raisedId = raised?.id
        stops = ordered.filter { $0.ruleId != RuleIds.sleepAnchor && $0.id != raisedId }
        block = ready.map { gentle ? .neutral : .recovery($0.zone) } ?? .noScore
        adjustedNote = !gentle ? nil
            : ordered.contains { $0.ruleId == RuleIds.painDeload } ? "You reported pain, so hard training is set aside." : "Plan adjusted"
        reason = ready == nil || late ? nil : next.flatMap { Self.reason($0, ordered, goal, today.planHasCheckIn) }

        let band = ready?.band ?? today.feel?.band
        headline = Self.answer(band.map { VerdictEngine.headline($0, activities: today.activities) }, ordered, finished)
    }

    /// How many stops the day shows before "Show more".
    public var firstStops: ArraySlice<DailyActivity> { stops.prefix(Self.firstStops) }

    static func answer(_ plan: VerdictHeadline?, _ activities: [DailyActivity], _ finished: Bool) -> String {
        if finished { return "Done for today" }
        switch plan {
        case nil: return "No score for today yet"
        case .gentle?, .recovery?: return "Make room for rest"
        case .bigDay?:
            return activities.contains { $0.category == .strength && $0.status == .planned } ? "A day for strength" : "A good day to move"
        case .steady?: return "A steady day"
        default: return "Go easier today"
        }
    }

    /// Why the raised step is on today's plan: a check-in, then pain, then the goal it counts toward.
    private static func reason(_ next: DailyActivity, _ plan: [DailyActivity], _ goal: GoalType?, _ hasCheckIn: Bool) -> String? {
        if next.ruleId == RuleIds.sleepAnchor { return nil }
        if hasCheckIn || plan.contains(where: { $0.ruleId == RuleIds.clinicianReferral && $0.isOpen }) {
            return "One of today's readings is outside your usual range"
        }
        if plan.contains(where: { $0.ruleId == RuleIds.painDeload }) { return "You flagged pain recently, so today stays gentle" }
        if let goal = goal, let preset = GoalPreset.forGoalType(goal), next.serves(goal), next.fitsGentlePlan || !plan.isGentlePlan {
            return "Part of your \(preset.label) goal"
        }
        return nil
    }
}

public extension DailyActivity {
    var isOpen: Bool { status != .done && status != .skipped }

    /// The heading its part of the day has.
    var dayPart: String {
        if isGentleGuidance { return "Start here" }
        switch bestTimeOfDay {
        case .morning: return "This morning"
        case .midday: return "Midday"
        case .afternoon: return "This afternoon"
        case .anytime: return "Any time today"
        case .evening: return "This evening"
        }
    }

    internal func serves(_ goal: GoalType) -> Bool {
        if ruleId == RuleIds.sleepAnchor || ruleId == RuleIds.clinicianReferral { return false }
        switch goal {
        case .stressResilience: return category == .breathwork
        case .fitness: return category == .zone2 || category == .strength
        case .recovery: return [.mobility, .recovery, .sleep].contains(category)
        case .sleepRecovery: return category == .sleep
        case .weightLoss: return false
        }
    }
}

/// What a reading's own page suggests.
public enum Suggestions {
    /// At most two of the metric's actions, best first, and none on a gentle plan. When the day asks for
    /// ease only rest and easy movement are left, and HRV's cardio becomes the easy walk.
    public static func fitting(_ metric: MetricType, _ signal: Signal?, _ today: Today) -> [SuggestedAction] {
        if today.activities.isGentlePlan { return [] }
        let actions = ActionPlaybook.forMetric(metric)
        guard asksForEase(metric, signal, today) else { return Array(actions.prefix(2)) }
        let walk = ActionPlaybook.forMetric(.energyKcal).first
        return Array(actions.map { metric == .hrvRmssd && !isEasy($0.intensity) ? walk ?? $0 : $0 }.filter { isEasy($0.intensity) }.prefix(2))
    }

    /// The metric's follow-along videos that suit today.
    public static func videos(_ metric: MetricType, _ signal: Signal?, _ today: Today) -> [VideoGuide] {
        if today.activities.isGentlePlan { return [] }
        let ease = asksForEase(metric, signal, today)
        return (VideoLibrary.recommend(metric)?.guides ?? []).filter { !ease || isEasy($0.intensity) }
    }

    private static func isEasy(_ intensity: Intensity) -> Bool { intensity == .rest || intensity == .easy }

    /// The reading is on the side that asks for an easier day, is missing or is not today's, or today's
    /// own plan holds nothing harder either.
    private static func asksForEase(_ metric: MetricType, _ signal: Signal?, _ today: Today) -> Bool {
        let plan = today.activities.filter { $0.ruleId != ActionPlaybook.userAddedRule }
        if !plan.isEmpty && plan.allSatisfy({ $0.fitsGentlePlan }) { return true }
        guard let signal = signal else { return true }
        let side: SignalPosition?
        switch metric {
        case .hrvRmssd, .recoveryScore, .sleepPerformance, .sleepDuration: side = .below
        case .restingHeartRate, .sleepDebt, .respiratoryRate, .dayStrain: side = .above
        default: side = nil
        }
        return signal.position == side || signal.dates.last != Today.newestWholeDay(metric, today.day)
    }

    /// Steady cardio's own reason is about resting heart rate, so elsewhere its first step says what it is.
    public static func why(_ action: SuggestedAction, _ metric: MetricType, _ signal: Signal?) -> String {
        if action.key == "zone2" && metric != .restingHeartRate { return action.steps.first ?? action.why }
        if action.key == "stretch-reset" && signal?.position != .above { return action.steps.first ?? action.why }
        return action.why
    }
}
