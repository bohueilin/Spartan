import Foundation

/// Port of Android's `GoalPlanning.kt`, the goal wizard's rules: one primary goal from four pre-filled
/// presets, a target anchored to the user's own recent average, the constraints the plan must respect,
/// a preview of week one only, and the weekly keep, change or pause check-in.

/// The four presets the wizard offers, one primary goal at a time.
public enum GoalPreset: String, Codable, CaseIterable, Identifiable {
    case sleepBetter = "SLEEP_BETTER"
    case getFitter = "GET_FITTER"
    case feelSteadier = "FEEL_STEADIER"
    case recoverWell = "RECOVER_WELL"

    public var id: String { rawValue }

    public var goalType: GoalType {
        switch self {
        case .sleepBetter: return .sleepRecovery
        case .getFitter: return .fitness
        case .feelSteadier: return .stressResilience
        case .recoverWell: return .recovery
        }
    }

    public var label: String {
        switch self {
        case .sleepBetter: return "Sleep better"
        case .getFitter: return "Get fitter"
        case .feelSteadier: return "Feel steadier"
        case .recoverWell: return "Recover well"
        }
    }

    /// The preset a stored goal came from, or nil for goal types with no preset (weight).
    public static func forGoalType(_ type: GoalType) -> GoalPreset? { allCases.first { $0.goalType == type } }
}

/// Things the user said they won't do. The plan works around them rather than arguing.
public enum AvoidOption: String, Codable, CaseIterable, Identifiable {
    case strengthTraining = "STRENGTH_TRAINING"
    case breathwork = "BREATHWORK"
    case morningSessions = "MORNING_SESSIONS"

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .strengthTraining: return "Strength training"
        case .breathwork: return "Breathing exercises"
        case .morningSessions: return "Morning workouts"
        }
    }
}

/// The constraints from the wizard, all optional and kept on this device. `limitsNote` is free text
/// about injuries or limits: Spartan shows it back on training activities but never interprets it.
public struct PlanConstraints: Codable, Equatable {
    /// Minutes a day the user has for planned activities; nil is no limit given.
    public var minutesPerDay: Int?
    public var limitsNote: String
    /// Usual lights-out and wake time, minute of day; nil is not given.
    public var bedtimeMinute: Int?
    public var wakeMinute: Int?
    public var avoid: Set<AvoidOption>

    public init(minutesPerDay: Int? = nil, limitsNote: String = "", bedtimeMinute: Int? = nil, wakeMinute: Int? = nil, avoid: Set<AvoidOption> = []) {
        self.minutesPerDay = minutesPerDay
        self.limitsNote = limitsNote
        self.bedtimeMinute = bedtimeMinute
        self.wakeMinute = wakeMinute
        self.avoid = avoid
    }

    public var isEmpty: Bool {
        minutesPerDay == nil && limitsNote.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && bedtimeMinute == nil && wakeMinute == nil && avoid.isEmpty
    }
}

/// The user's own recent averages the presets anchor to (nil is not enough data yet).
public struct GoalBaselines: Equatable {
    public let sleepPerformancePercent: Double?
    public let sleepHours: Double?
    public let trainingSessionsPerWeek: Double?
    public let calmSessionsPerWeek: Double?
    public let recoverySessionsPerWeek: Double?

    public init(
        sleepPerformancePercent: Double? = nil, sleepHours: Double? = nil, trainingSessionsPerWeek: Double? = nil,
        calmSessionsPerWeek: Double? = nil, recoverySessionsPerWeek: Double? = nil
    ) {
        self.sleepPerformancePercent = sleepPerformancePercent
        self.sleepHours = sleepHours
        self.trainingSessionsPerWeek = trainingSessionsPerWeek
        self.calmSessionsPerWeek = calmSessionsPerWeek
        self.recoverySessionsPerWeek = recoverySessionsPerWeek
    }
}

/// A pre-filled version of a preset: never a blank form.
public struct GoalDraft: Equatable {
    public let preset: GoalPreset
    /// The value saved as `Goal.targetValue`, in that goal type's units.
    public let targetValue: Double
    public let weeks: Int
    /// The recent average the target is anchored to; nil while Spartan is still learning.
    public let baselineDisplayValue: Double?
    /// Stepper input. Without a personal sleep average, display the relative `targetValue` instead.
    public let targetDisplayValue: Double
    public let displayUnit: String
    /// One sentence: action, number, frequency and review date.
    public let smartSentence: String
}

/// One line of the week-one preview, such as "Wind down for sleep", 5 times, 20 minutes each.
public struct PreviewItem: Equatable {
    public let title: String
    public let timesThisWeek: Int
    public let minutes: Int
}

public struct WeekPreview: Equatable {
    public let items: [PreviewItem]
    public let actionsPerDay: Int
    public let minutesPerDay: Int
    public let summary: String
}

/// The weekly re-plan. A missed goal is a goal-design problem, never a failure.
public enum WeeklyDecision: String, Codable, CaseIterable {
    case keep = "KEEP"
    case change = "CHANGE"
    case pause = "PAUSE"
}

public enum GoalPlanning {
    private static let sleepWindowDays = 14
    private static let habitWindowDays = 28
    private static let habitWindowWeeks = 4.0
    /// The sleep-performance anchor while Spartan is still learning the user's usual.
    private static let defaultSleepPerformance = 75.0
    /// WHOOP's own sleep-goal choices, as % of the sleep you need.
    private static let sleepGoalChoices = [70.0, 85.0, 100.0]
    private static let minSleepGainPercent = 2.0
    /// The gain saved when the usual is already 100%: just above zero, so the goal is valid.
    private static let keepUpSleepGainPercent = 0.1
    private static let minWeeks = 2
    private static let maxWeeks = 12
    private static let maxCalmSessionsPerWeek = 7

    /// Every playbook action by key, so preview lines carry exactly the titles the plan uses.
    private static let playbook: [String: SuggestedAction] = Dictionary(
        MetricType.allCases.flatMap { ActionPlaybook.forMetric($0) }.map { ($0.key, $0) }, uniquingKeysWith: { _, new in new })

    /// The user's own recent averages. A field is nil while its window holds no data at all: a new user
    /// is "still learning", not "0". Once any session is logged, a zero for the other kinds is real.
    public static func baselines(readings: [MetricReading], logs: [WorkoutLog], calmSessionsLast28Days: Int, todayEpochDay: Int) -> GoalBaselines {
        let days = (todayEpochDay - habitWindowDays + 1)...todayEpochDay
        let recent = logs.filter { days.contains($0.completedAtEpochDay) }
        func perWeek(_ types: Set<WorkoutType>) -> Double? {
            recent.isEmpty ? nil : Double(recent.filter { types.contains($0.type) }.count) / habitWindowWeeks
        }
        return GoalBaselines(
            sleepPerformancePercent: GoalEngine.trailingAverage(readings, .sleepPerformance, todayEpochDay, windowDays: sleepWindowDays),
            sleepHours: GoalEngine.trailingAverage(readings, .sleepDuration, todayEpochDay, windowDays: sleepWindowDays),
            trainingSessionsPerWeek: perWeek([.zone2, .strength]),
            calmSessionsPerWeek: calmSessionsLast28Days > 0 ? Double(calmSessionsLast28Days) / habitWindowWeeks : nil,
            recoverySessionsPerWeek: perWeek([.mobility])
        )
    }

    /// The pre-filled draft for `preset`. The overrides replace the suggestion when the user nudges it;
    /// the result is clamped to safe values, so every draft passes `GoalEngine.validate` as it is.
    public static func draft(_ preset: GoalPreset, baselines: GoalBaselines, targetDisplayValue: Double? = nil, weeks: Int? = nil) -> GoalDraft {
        let target = targetDisplayValue.flatMap { $0.isFinite ? $0 : nil }
        switch preset {
        case .sleepBetter:
            return sleepDraft(usual: baselines.sleepPerformancePercent, target, weeks)
        case .getFitter:
            return sessionsDraft(preset, usual: baselines.trainingSessionsPerWeek, fallbackUsual: 2, step: 1, minSuggested: 2,
                                 maxSessions: GoalEngine.maxTrainingSessionsPerWeek, defaultWeeks: 4, target, weeks) { n, usual, w in
                "Do \(n) cardio or strength \(n == 1 ? "session" : "sessions") a week\(versusUsual(n, usual)) and review in \(w) weeks."
            }
        case .feelSteadier:
            return sessionsDraft(preset, usual: baselines.calmSessionsPerWeek, fallbackUsual: 1, step: 2, minSuggested: 3,
                                 maxSessions: maxCalmSessionsPerWeek, defaultWeeks: 3, target, weeks) { n, _, w in
                "Do a 5-minute breathing session \(timesAWeek(n)) and review in \(w) weeks."
            }
        case .recoverWell:
            return sessionsDraft(preset, usual: baselines.recoverySessionsPerWeek, fallbackUsual: 1, step: 2, minSuggested: 3,
                                 maxSessions: GoalEngine.maxRecoverySessionsPerWeek, defaultWeeks: 3, target, weeks) { n, _, w in
                "Do a 10-minute mobility or wind-down session \(timesAWeek(n)) and review in \(w) weeks."
            }
        }
    }

    /// True when the constraints rule out the very sessions this goal counts.
    public static func conflicts(_ preset: GoalPreset, _ constraints: PlanConstraints) -> Bool {
        preset == .feelSteadier && constraints.avoid.contains(.breathwork)
    }

    /// Week one of `draft` under `constraints` (time budget and won't-do options respected).
    public static func preview(_ draft: GoalDraft, _ constraints: PlanConstraints, use24HourClock: Bool = false) -> WeekPreview {
        let n = max(roundHalfUp(draft.targetDisplayValue), 1)
        let avoid = constraints.avoid
        let planned: [PreviewItem]
        switch draft.preset {
        case .sleepBetter:
            let bed = SleepPlanner.tonight(wakeMinuteOfDay: nil, sleepDebtHours: nil, needHours: nil, userBedtimeMinute: constraints.bedtimeMinute)
            planned = [
                PreviewItem(title: bed.map { "In bed by \(clockTime($0.lightsOutMinute, use24HourClock: use24HourClock))" }
                    ?? "In bed at the same time each night", timesThisWeek: 5, minutes: 1),
                item("wind-down", 5), item("morning-light", 3), item("caffeine-cutoff", 5),
            ]
        case .getFitter:
            planned = avoid.contains(.strengthTraining)
                ? [item("zone2", n), item("mobility", 2)]
                : [item("zone2", (n + 1) / 2), item("strength", n / 2), item("mobility", 2)]
        case .feelSteadier:
            planned = [item(avoid.contains(.breathwork) ? "easy-walk" : "breathing", n), item("easy-walk", 3), item("wind-down", 3)]
        case .recoverWell:
            planned = [item("mobility", n), item("wind-down", 4), item("easy-walk", 3)]
        }
        // A walk standing in for breathing joins the other walks as one line; empty lines drop out.
        var items: [PreviewItem] = []
        for next in planned where next.timesThisWeek > 0 {
            if let i = items.firstIndex(where: { $0.title == next.title }) {
                items[i] = PreviewItem(title: next.title, timesThisWeek: items[i].timesThisWeek + next.timesThisWeek, minutes: items[i].minutes)
            } else {
                items.append(next)
            }
        }
        // Over the time budget: drop from the end, where the least important actions sit. The first stays.
        let budget = constraints.minutesPerDay.flatMap { $0 > 0 ? $0 : nil }
        var kept = items
        while let budget = budget, kept.count > 1, minutesPerDay(kept) > budget { kept.removeLast() }
        let actions = max(Int((Double(kept.reduce(0) { $0 + $1.timesThisWeek }) / 7.0).rounded(.up)), 1)
        let minutes = minutesPerDay(kept)
        var summary = "This week: about \(actions) \(actions == 1 ? "action" : "actions") a day, about \(minutes) min a day. Review in a week."
        if let budget = budget, kept.count != items.count {
            let label = budget == 1 ? "1 minute" : "\(budget) minutes"
            summary += minutes <= budget
                ? " Trimmed to fit your \(label) a day."
                : " Trimmed to the main action. It still takes more than your \(label) a day, so a smaller target may fit better."
        }
        if conflicts(draft.preset, constraints) {
            summary += " This goal counts breathing sessions, which you'd rather skip. The walks won't count toward it, so a different goal may fit better."
        }
        return WeekPreview(items: kept, actionsPerDay: actions, minutesPerDay: minutes, summary: summary)
    }

    /// The absolute sleep-performance % a sleep goal aims for, so it reads as the "85%" the wizard offered.
    public static func sleepTargetPercent(_ goal: Goal) -> Double? {
        guard goal.type == .sleepRecovery, let baseline = goal.baselineValue, baseline.isFinite, baseline > 0 else { return nil }
        return min(100, baseline * (1 + goal.targetValue / 100))
    }

    /// True when an active goal has run a week since it started or since the last weekly check-in.
    public static func isWeeklyReviewDue(_ goal: Goal?, lastReviewEpochDay: Int?, todayEpochDay: Int) -> Bool {
        guard let goal = goal, goal.status == .active else { return false }
        // A check-in left over from an earlier goal predates this one, so the goal's own start wins.
        return todayEpochDay - max(goal.startEpochDay, lastReviewEpochDay ?? goal.startEpochDay) >= 7
    }

    /// Sleep better: the next of WHOOP's sleep-goal choices above the usual, saved as % gained over it.
    private static func sleepDraft(usual: Double?, _ targetOverride: Double?, _ weeksOverride: Int?) -> GoalDraft {
        let known = usual.flatMap { $0.isFinite ? clamp($0, 1, 100) : nil }
        let baseline = known ?? defaultSleepPerformance
        let target = targetOverride.map { clamp($0, min(baseline + 1, 100), 100) } ?? sleepGoalChoices.first { $0 > baseline } ?? 100
        // Never asks for more than 100%; at a usual of 100% a token gain keeps the goal valid.
        let headroom = (100 - baseline) / baseline * 100
        let smallest = min(minSleepGainPercent, headroom)
        let gain = max(smallest > 0 ? smallest : keepUpSleepGainPercent, (target - baseline) / baseline * 100)
        let safeWeeks = safeSleepWeeks(gain)
        let weeks = max(weeksOverride.map { clamp($0, minWeeks, maxWeeks) } ?? safeWeeks, safeWeeks)
        let sentence: String
        if let known = known {
            let change = roundHalfUp(target) > roundHalfUp(known) ? "up from" : "keeping up"
            sentence = "Get \(roundHalfUp(target))% of the sleep you need on most nights, \(change) your usual \(roundHalfUp(known))%, and review in \(weeks) weeks."
        } else {
            // The default only sizes the suggested gain. It cannot predict a personal target.
            sentence = "Aim for sleep performance about \(roundHalfUp(gain))% above your starting average. Review in \(weeks) weeks."
        }
        return GoalDraft(preset: .sleepBetter, targetValue: gain, weeks: weeks, baselineDisplayValue: known,
                         targetDisplayValue: target, displayUnit: "%", smartSentence: sentence)
    }

    private static func safeSleepWeeks(_ gainPercent: Double) -> Int {
        var weeks = max(minWeeks, Int((gainPercent / GoalEngine.maxSleepGainPercentPerWeek).rounded(.up)))
        // `validate` divides rather than multiplies; check the same way so a rounding edge never disagrees.
        while gainPercent / Double(weeks) > GoalEngine.maxSleepGainPercentPerWeek { weeks += 1 }
        return weeks
    }

    /// A sessions-a-week draft: a small step up from the usual, never past `maxSessions`.
    private static func sessionsDraft(
        _ preset: GoalPreset, usual: Double?, fallbackUsual: Int, step: Int, minSuggested: Int, maxSessions: Int, defaultWeeks: Int,
        _ targetOverride: Double?, _ weeksOverride: Int?, sentence: (Int, Int?, Int) -> String
    ) -> GoalDraft {
        let base = usual.flatMap { $0.isFinite ? max(roundHalfUp($0), 0) : nil }
        let target = targetOverride.map { roundHalfUp(clamp($0, 1, Double(maxSessions))) }
            ?? clamp(min(base ?? fallbackUsual, maxSessions) + step, minSuggested, maxSessions)
        let weeks = weeksOverride.map { clamp($0, minWeeks, maxWeeks) } ?? defaultWeeks
        return GoalDraft(preset: preset, targetValue: Double(target), weeks: weeks, baselineDisplayValue: base.map(Double.init),
                         targetDisplayValue: Double(target), displayUnit: "sessions a week", smartSentence: sentence(target, base, weeks))
    }

    private static func versusUsual(_ target: Int, _ usual: Int?) -> String {
        guard let usual = usual else { return "" }
        if usual == 0 { return ", a gentle start," }
        if target > usual { return ", \(inWords(target - usual)) more than your usual \(usual)," }
        if target < usual { return ", \(inWords(usual - target)) fewer than your usual \(usual) to leave room for rest," }
        return ", the same as your usual \(usual),"
    }

    private static func inWords(_ n: Int) -> String {
        let words = ["zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"]
        return words.indices.contains(n) ? words[n] : "\(n)"
    }

    private static func timesAWeek(_ n: Int) -> String {
        n == 1 ? "once a week" : n == 2 ? "twice a week" : "\(n) times a week"
    }

    private static func item(_ key: String, _ times: Int) -> PreviewItem {
        guard let action = playbook[key] else { preconditionFailure("No playbook action named \(key)") }
        return PreviewItem(title: action.title, timesThisWeek: times, minutes: action.minutes)
    }

    /// Average planned minutes a day, to the nearest five, at least five.
    private static func minutesPerDay(_ items: [PreviewItem]) -> Int {
        max(roundHalfUp(Double(items.reduce(0) { $0 + $1.timesThisWeek * $1.minutes }) / 7.0 / 5.0) * 5, 5)
    }
}
