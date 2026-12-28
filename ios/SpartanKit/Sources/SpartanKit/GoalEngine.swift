import Foundation

/// Personal goals, validated against evidence-based safe rates and tracked from the user's own
/// readings. A goal that asks for too much is never refused rudely — the engine counter-offers
/// the nearest safe version (docs/COACH_DESIGN.md §4). Pure Swift, fully unit-tested.
///
/// Port of Android's `GoalEngine.kt`: same caps, same counter-offer arithmetic, same kg to lb
/// conversion, same summary copy.
public enum GoalType: String, Codable, CaseIterable, Equatable {
    case weightLoss = "WEIGHT_LOSS"
    case sleepRecovery = "SLEEP_RECOVERY"
    case stressResilience = "STRESS_RESILIENCE"
    case fitness = "FITNESS"
    case recovery = "RECOVERY"
}

public enum GoalStatus: String, Codable, CaseIterable, Equatable {
    case active = "ACTIVE"
    case paused = "PAUSED"
    case completed = "COMPLETED"
    case abandoned = "ABANDONED"
}

/// A recurring high-pressure window the user declared (e.g. Tue/Thu 11:00–12:00).
public struct PressureWindow: Codable, Equatable {
    public let id: String
    /// Bit 0 = Monday … bit 6 = Sunday (ISO order, matches `DayOfWeek` raw values).
    public let daysOfWeekMask: Int
    public let startMinuteOfDay: Int
    public let endMinuteOfDay: Int
    public let label: String

    public init(id: String, daysOfWeekMask: Int, startMinuteOfDay: Int, endMinuteOfDay: Int, label: String = "") {
        self.id = id
        self.daysOfWeekMask = daysOfWeekMask
        self.startMinuteOfDay = startMinuteOfDay
        self.endMinuteOfDay = endMinuteOfDay
        self.label = label
    }
}

public struct Goal: Codable, Equatable {
    public let id: String
    public let type: GoalType
    /// WEIGHT_LOSS: pounds to lose. SLEEP_RECOVERY: percent improvement. The habit goals: sessions/week.
    public var targetValue: Double
    /// Captured at creation from the user's data (start weight kg / baseline sleep perf %).
    public let baselineValue: Double?
    public let startEpochDay: Int
    public var targetEpochDay: Int
    public var status: GoalStatus

    public init(
        id: String,
        type: GoalType,
        targetValue: Double,
        baselineValue: Double?,
        startEpochDay: Int,
        targetEpochDay: Int,
        status: GoalStatus = .active
    ) {
        self.id = id
        self.type = type
        self.targetValue = targetValue
        self.baselineValue = baselineValue
        self.startEpochDay = startEpochDay
        self.targetEpochDay = targetEpochDay
        self.status = status
    }

    public var totalWeeks: Double {
        Double(max(targetEpochDay - startEpochDay, 1)) / 7.0
    }
}

/// Outcome of validating a requested goal.
public enum GoalValidation: Equatable {
    case ok(Goal)

    /// The ask exceeds a safe rate; `adjusted` is the nearest safe version, `why` explains it.
    case adjusted(adjusted: Goal, why: String)

    case invalid(why: String)
}

/// How an active goal bends the daily/weekly plan. Consumed by the coaching pipeline.
public struct GoalPlanModifiers: Equatable {
    public let extraZone2MinutesPerWeek: Int
    public let protectStrengthSessions: Int
    public let emphasizeWindDown: Bool
    public let preWindowBreathwork: [PressureWindow]

    public init(
        extraZone2MinutesPerWeek: Int = 0,
        protectStrengthSessions: Int = 0,
        emphasizeWindDown: Bool = false,
        preWindowBreathwork: [PressureWindow] = []
    ) {
        self.extraZone2MinutesPerWeek = extraZone2MinutesPerWeek
        self.protectStrengthSessions = protectStrengthSessions
        self.emphasizeWindDown = emphasizeWindDown
        self.preWindowBreathwork = preWindowBreathwork
    }
}

public struct GoalProgress: Equatable {
    /// 0..1+ fraction of the target achieved so far (7-day-averaged, baseline-relative).
    public let fraction: Double
    /// 0..1 fraction of the goal period elapsed.
    public let timeFraction: Double
    /// Nil while there is nothing to measure: no reading means no status, on track or behind.
    public let onTrack: Bool?
    public let summary: String
    /// Habit goals: the sessions done this week, uncapped, so 5 against a target of 3 reads "5 of 3".
    /// Nil for outcome goals, which measure a reading rather than a count.
    public let sessionsThisWeek: Int?
    /// Habit goals: the body-signal context `summary` ends with, without the session count.
    public let contextNote: String?

    public init(fraction: Double, timeFraction: Double, onTrack: Bool?, summary: String, sessionsThisWeek: Int? = nil, contextNote: String? = nil) {
        self.fraction = fraction
        self.timeFraction = timeFraction
        self.onTrack = onTrack
        self.summary = summary
        self.sessionsThisWeek = sessionsThisWeek
        self.contextNote = contextNote
    }
}

public enum GoalEngine {
    /// CDC gradual-loss guidance: sustainable loss is roughly 1 to 2 lb per week.
    public static let maxWeightLossLbPerWeek = 2.0
    /// Weight readings are stored in kg; goals speak pounds.
    public static let kgToLb = 2.20462
    /// Sleep-performance gains beyond about 5% a week are not realistic asks.
    public static let maxSleepGainPercentPerWeek = 5.0
    /// Training sessions a week Spartan will plan: at least one rest day, always.
    public static let maxTrainingSessionsPerWeek = 6
    /// Recovery sessions a week Spartan will plan: one a day is plenty.
    public static let maxRecoverySessionsPerWeek = 7

    public static func validate(_ requested: Goal) -> GoalValidation {
        if requested.targetValue <= 0 { return .invalid(why: "Pick a target above zero.") }
        if requested.targetEpochDay <= requested.startEpochDay {
            return .invalid(why: "Give the goal at least a week of runway.")
        }
        switch requested.type {
        case .weightLoss:
            return spread(requested, perWeek: maxWeightLossLbPerWeek) {
                "Spartan uses a planning pace of about 1 to 2 lb per week. That gives you \($0) weeks for this goal."
            }
        case .sleepRecovery:
            return spread(requested, perWeek: maxSleepGainPercentPerWeek) {
                "Spartan spread your goal over \($0) weeks to give you time to try a consistent bedtime and wake time."
            }
        case .stressResilience:
            return .ok(requested)
        case .fitness:
            return capWeeklySessions(requested, maxTrainingSessionsPerWeek,
                why: "Rest days are where fitness is built, so Spartan plans at most \(maxTrainingSessionsPerWeek) sessions a week.")
        case .recovery:
            return capWeeklySessions(requested, maxRecoverySessionsPerWeek,
                why: "One recovery session a day is plenty, so Spartan plans at most \(maxRecoverySessionsPerWeek) a week.")
        }
    }

    /// A target that asks for more than `perWeek` keeps its size and gets the weeks it needs.
    private static func spread(_ requested: Goal, perWeek: Double, why: (Int) -> String) -> GoalValidation {
        if requested.targetValue / requested.totalWeeks <= perWeek { return .ok(requested) }
        let weeks = Int((requested.targetValue / perWeek).rounded(.up))
        var adjusted = requested
        adjusted.targetEpochDay = requested.startEpochDay + weeks * 7
        return .adjusted(adjusted: adjusted, why: why(weeks))
    }

    private static func capWeeklySessions(_ requested: Goal, _ max: Int, why: String) -> GoalValidation {
        if requested.targetValue <= Double(max) { return .ok(requested) }
        var adjusted = requested
        adjusted.targetValue = Double(max)
        return .adjusted(adjusted: adjusted, why: why)
    }

    /// Plan emphasis for the active goal; the recovery-gated daily engine still owns the floor.
    public static func planModifiers(_ goal: Goal?, windows: [PressureWindow]) -> GoalPlanModifiers {
        switch goal?.type {
        case nil:
            return GoalPlanModifiers(preWindowBreathwork: windows)
        case .weightLoss?:
            return GoalPlanModifiers(extraZone2MinutesPerWeek: 60, protectStrengthSessions: 2, preWindowBreathwork: windows)
        case .fitness?:
            return GoalPlanModifiers(extraZone2MinutesPerWeek: 30, protectStrengthSessions: 2, preWindowBreathwork: windows)
        case .sleepRecovery?, .stressResilience?, .recovery?:
            return GoalPlanModifiers(emphasizeWindDown: true, preWindowBreathwork: windows)
        }
    }

    /// Progress from the user's own readings, averaged over the trailing 7 days so a single odd day
    /// never whipsaws the goal. The session counts feed the habit goals.
    public static func progress(
        _ goal: Goal, readings: [MetricReading], todayEpochDay: Int,
        breathworkThisWeek: Int = 0, trainingSessionsThisWeek: Int = 0, recoverySessionsThisWeek: Int = 0
    ) -> GoalProgress {
        let timeFraction = clamp(
            Double(todayEpochDay - goal.startEpochDay) / Double(max(goal.targetEpochDay - goal.startEpochDay, 1)), 0, 1)
        let remainingWeeks = max(Int((Double(goal.targetEpochDay - todayEpochDay) / 7.0).rounded(.up)), 0)

        // Habit goals: showing up this week is the progress. The body signal rides along as context,
        // never as a pass or fail judgment.
        let sessions: Int?
        switch goal.type {
        case .stressResilience: sessions = breathworkThisWeek
        case .fitness: sessions = trainingSessionsThisWeek
        case .recovery: sessions = recoverySessionsThisWeek
        case .weightLoss, .sleepRecovery: sessions = nil
        }
        if let sessions = sessions {
            let weeklyTarget = max(goal.targetValue, 1)
            let fraction = clamp(Double(sessions) / weeklyTarget, 0, 1)
            let context = contextNote(goal, readings, todayEpochDay)
            let noun = habitNoun(goal.type) + (Int(weeklyTarget) == 1 ? "" : "s")
            return GoalProgress(
                fraction: fraction, timeFraction: timeFraction, onTrack: fraction >= 0.5 || timeFraction < 0.2,
                summary: "\(sessions) of \(Int(weeklyTarget)) \(noun) this week" + (context.map { " · \($0)" } ?? ""),
                sessionsThisWeek: sessions, contextNote: context
            )
        }

        guard let baseline = goal.baselineValue, let current = trailingAverage(readings, metricFor(goal.type), todayEpochDay) else {
            return GoalProgress(
                fraction: 0, timeFraction: timeFraction, onTrack: nil,
                summary: goal.type == .weightLoss
                    ? "Log weight entries to track this goal." : "Import a recent WHOOP export to track this goal."
            )
        }
        let achieved = goal.type == .weightLoss
            ? (baseline - current) * kgToLb
            : (baseline == 0 ? 0 : (current - baseline) / baseline * 100)
        let fraction = max(achieved / goal.targetValue, 0)
        let left = "\(remainingWeeks) wk left"
        let summary: String
        if goal.type == .weightLoss {
            // Report the direction the data actually moved, never a gain dressed as a loss.
            summary = achieved < 0
                ? "\(roundTo1(-achieved)) lb up since your goal started, \(left)"
                : "\(roundTo1(achieved)) of \(Int(goal.targetValue)) lb down, \(left)"
        } else if roundHalfUp(achieved * 10) == 0 {
            summary = "About the same as your starting average, \(left)"
        } else if achieved < 0 {
            summary = "\(roundTo1(-achieved))% lower since your goal started, \(left)"
        } else {
            summary = "\(roundTo1(achieved))% higher since your goal started, \(left)"
        }
        // On track is progress keeping pace with time, with a small grace margin early on.
        return GoalProgress(fraction: fraction, timeFraction: timeFraction, onTrack: fraction + 0.15 >= timeFraction, summary: summary)
    }

    /// The reading type that measures each goal (habit goals: the context metric shown beside it).
    public static func metricFor(_ type: GoalType) -> MetricType {
        switch type {
        case .weightLoss: return .weight
        case .sleepRecovery: return .sleepPerformance
        case .stressResilience: return .hrvRmssd
        case .fitness: return .restingHeartRate
        case .recovery: return .recoveryScore
        }
    }

    private static func habitNoun(_ type: GoalType) -> String {
        switch type {
        case .fitness: return "training session"
        case .recovery: return "recovery session"
        default: return "calm session"
        }
    }

    /// "resting HR down 1.5 bpm since your goal started", against the value captured at the start.
    private static func contextNote(_ goal: Goal, _ readings: [MetricReading], _ todayEpochDay: Int) -> String? {
        guard let baseline = goal.baselineValue,
              let now = trailingAverage(readings, metricFor(goal.type), todayEpochDay) else { return nil }
        let delta = now - baseline
        let (label, unit): (String, String)
        switch goal.type {
        case .fitness: (label, unit) = ("resting HR", " bpm")
        case .recovery: (label, unit) = ("recovery", "%")
        default: (label, unit) = ("HRV", " ms")
        }
        let size = roundTo1(abs(delta))
        let change = size == "0.0" ? "unchanged" : "\(delta > 0 ? "up" : "down") \(size)\(unit)"
        return "\(label) \(change) since your goal started"
    }

    /// Baseline captured at goal creation: the trailing 14-day average, in the metric's native unit.
    public static func baselineFor(_ type: GoalType, readings: [MetricReading], todayEpochDay: Int) -> Double? {
        trailingAverage(readings, metricFor(type), todayEpochDay, windowDays: 14)
    }

    static func trailingAverage(_ readings: [MetricReading], _ type: MetricType, _ today: Int, windowDays: Int = 7) -> Double? {
        let window = (today - windowDays + 1)...today
        return mean(readings.filter { $0.type == type && window.contains($0.recordedAtEpochDay) }.compactMap { $0.value })
    }

    private static func roundTo1(_ value: Double) -> String { "\(Double(roundHalfUp(value * 10)) / 10)" }
}
