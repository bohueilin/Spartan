import Foundation

/// Port of Android's `TodayVerdict.kt`. Today's verdict: one colour, word and number, one strain
/// target, and a plain "why today". Built from the newest completed WHOOP cycle only. When there is no
/// completed cycle for today the verdict is pending, and nothing is fabricated.

/// WHOOP's recovery colour bands (Green 67 to 100, Yellow 34 to 66, Red 0 to 33). Colour is never
/// shown alone: always colour, word and number.
public enum RecoveryZone: String, Codable, CaseIterable {
    case green = "GREEN"
    case yellow = "YELLOW"
    case red = "RED"

    public var label: String {
        switch self {
        case .green: return "Green"
        case .yellow: return "Yellow"
        case .red: return "Red"
        }
    }

    public static func of(_ recoveryScore: Int) -> RecoveryZone {
        recoveryScore >= 67 ? .green : recoveryScore >= 34 ? .yellow : .red
    }
}

/// WHOOP's day-strain zones on its 0 to 21 scale. There is no universally good strain: a zone is a
/// target, never a grade.
public enum StrainZone: String, Codable, CaseIterable {
    case light = "LIGHT"
    case moderate = "MODERATE"
    case high = "HIGH"
    case allOut = "ALL_OUT"

    public var label: String {
        switch self {
        case .light: return "Light"
        case .moderate: return "Moderate"
        case .high: return "High"
        case .allOut: return "All out"
        }
    }

    public var low: Int {
        switch self {
        case .light: return 0
        case .moderate: return 10
        case .high: return 14
        case .allOut: return 18
        }
    }

    public var high: Int {
        switch self {
        case .light: return 9
        case .moderate: return 13
        case .high: return 17
        case .allOut: return 21
        }
    }

    public static func of(_ strain: Double) -> StrainZone {
        // An unreadable value is no load.
        let value = strain.isNaN ? 0 : strain
        return value < 10 ? .light : value < 14 ? .moderate : value < 18 ? .high : .allOut
    }
}

/// Why there is no verdict yet.
public enum PendingReason: String, Codable, CaseIterable {
    /// No wearable data at all.
    case noData = "NO_DATA"
    /// Today's cycle exists but has no recovery score yet.
    case noCompletedCycle = "NO_COMPLETED_CYCLE"
    /// The newest cycle is from another day, so it is not today's verdict.
    case stale = "STALE"
    /// The refresh failed and there is no readiness to show.
    case syncFailed = "SYNC_FAILED"
}

/// Which line the poster shows. Read from the band and the plan: on a pain or check-in day the plan
/// stays gentle, so the headline does too.
public enum VerdictHeadline: String, Codable, CaseIterable {
    case bigDay = "BIG_DAY"
    case steady = "STEADY"
    case easier = "EASIER"
    case recovery = "RECOVERY"
    case gentle = "GENTLE"
}

public enum MorningVerdict: Equatable {
    /// No verdict, never fabricated. `lastCycleEpochDay` is the newest cycle Spartan has, if any.
    case pending(reason: PendingReason, lastCycleEpochDay: Int?)
    /// Today's verdict from today's completed cycle.
    case ready(ReadyVerdict)
}

public struct ReadyVerdict: Equatable {
    public let cycleEpochDay: Int
    public let recoveryScore: Int
    public let zone: RecoveryZone
    /// The coaching band (finer-grained than `zone`) that shapes the plan's wording.
    public let band: ReadinessBand
    public let previousRecoveryScore: Int?
    public let strainTarget: StrainZone?

    public init(cycleEpochDay: Int, recoveryScore: Int, zone: RecoveryZone, band: ReadinessBand, previousRecoveryScore: Int?, strainTarget: StrainZone?) {
        self.cycleEpochDay = cycleEpochDay
        self.recoveryScore = recoveryScore
        self.zone = zone
        self.band = band
        self.previousRecoveryScore = previousRecoveryScore
        self.strainTarget = strainTarget
    }
}

public enum VerdictEngine {
    public static func verdict(_ readiness: ReadinessSnapshot?, strainTarget: StrainZone?, syncFailed: Bool = false) -> MorningVerdict {
        guard let readiness = readiness else {
            return .pending(reason: syncFailed ? .syncFailed : .noData, lastCycleEpochDay: nil)
        }
        // Before the score, so an old cycle with a blank recovery never reads as "not completed yet today".
        if readiness.cycleEpochDay < readiness.dateEpochDay {
            return .pending(reason: .stale, lastCycleEpochDay: readiness.cycleEpochDay)
        }
        guard let score = readiness.recoveryScore else {
            return .pending(reason: .noCompletedCycle, lastCycleEpochDay: readiness.cycleEpochDay)
        }
        if readiness.isStale { return .pending(reason: .stale, lastCycleEpochDay: readiness.cycleEpochDay) }
        return .ready(ReadyVerdict(
            cycleEpochDay: readiness.cycleEpochDay, recoveryScore: score, zone: RecoveryZone.of(score),
            band: readiness.band, previousRecoveryScore: readiness.previousRecoveryScore, strainTarget: strainTarget
        ))
    }

    /// Gentle whenever the plan carries the pain deload or the check-in, otherwise the band's own line.
    public static func headline(_ band: ReadinessBand, activities: [DailyActivity]) -> VerdictHeadline {
        if activities.isGentlePlan { return .gentle }
        switch band {
        case .primed: return .bigDay
        case .balanced: return .steady
        case .easy: return .easier
        case .rest: return .recovery
        }
    }
}

/// The "Why today?" card. `summary` is the one-liner, `reasons` the short observations behind the plan,
/// and `conclusion` what the plan does about them. Correlational language only, never a diagnosis.
public struct WhyToday: Equatable {
    public let summary: String
    public let reasons: [String]
    public let conclusion: String
    /// The strain sentence on its own: the one reason that is not a reading against the user's usual.
    public let strain: String?

    public init(summary: String, reasons: [String], conclusion: String, strain: String? = nil) {
        self.summary = summary
        self.reasons = reasons
        self.conclusion = conclusion
        self.strain = strain
    }
}

public enum WhyTodayEngine {
    private static let safety = SafetyEngine()

    /// Sleep debt below this is noise, not worth a line of its own.
    private static let debtWorthMentioningHours = 0.25

    private static let cycleRule =
        "A WHOOP cycle runs from when you fall asleep to when you next fall asleep, so recovery is scored after you wake."

    public static func explain(
        readiness: ReadinessSnapshot?, verdict: MorningVerdict, plan: DailyPlan?, signals: [Signal],
        sleptHours: Double?, sleepNeedHours: Double?, signInAvailable: Bool = false, signedIn: Bool = false
    ) -> WhyToday {
        let why: WhyToday
        switch verdict {
        case .ready(let ready):
            why = explainReady(ready, readiness, plan, signals, sleptHours, sleepNeedHours)
        case .pending(let reason, let last):
            why = explainPending(reason, last, readiness, signInAvailable, signedIn)
        }
        ([why.summary, why.conclusion] + why.reasons).forEach { safety.sanitizeOrFatal($0) }
        return why
    }

    private static func explainReady(
        _ verdict: ReadyVerdict, _ readiness: ReadinessSnapshot?, _ plan: DailyPlan?, _ signals: [Signal],
        _ sleptHours: Double?, _ sleepNeedHours: Double?
    ) -> WhyToday {
        let head = "\(verdict.zone.label) · \(verdict.recoveryScore)%"
        let summary: String
        if let previous = verdict.previousRecoveryScore {
            if verdict.recoveryScore > previous {
                summary = "\(head) — up from \(previous)% yesterday"
            } else if verdict.recoveryScore < previous {
                summary = "\(head) — down from \(previous)% yesterday"
            } else {
                summary = "\(head) — same as yesterday"
            }
        } else {
            summary = head
        }
        let strain = strainReason(readiness)
        let reasons = [
            sleepReason(readiness, sleptHours, sleepNeedHours), hrvReason(signals), restingHrReason(signals),
            respiratoryRateReason(signals), strain,
        ].compactMap { $0 }
        return WhyToday(summary: summary, reasons: reasons, conclusion: conclusion(plan), strain: strain)
    }

    /// Hours got of hours needed when both are known; otherwise any debt worth naming.
    private static func sleepReason(_ readiness: ReadinessSnapshot?, _ slept: Double?, _ need: Double?) -> String? {
        if let slept = slept, let need = need {
            return "Sleep was \(formatHoursMinutes(slept)) of about \(formatHoursMinutes(need)) needed."
        }
        guard let debt = readiness?.sleepDebtHours, debt >= debtWorthMentioningHours else { return nil }
        return "You're carrying about \(formatHoursMinutes(debt)) of sleep debt."
    }

    private static func position(_ metric: MetricType, _ signals: [Signal]) -> SignalPosition? {
        signals.first { $0.metric == metric }?.position
    }

    /// Against the user's own usual only. HRV never gets a population number or grade.
    private static func hrvReason(_ signals: [Signal]) -> String? {
        switch position(.hrvRmssd, signals) {
        case .within?: return "HRV is near your usual."
        case .above?: return "HRV is above your usual."
        case .below?: return "HRV is below your usual."
        case .learning?: return "Spartan is still learning your usual HRV."
        case nil: return nil
        }
    }

    /// Only worth a line when it has moved off the user's usual.
    private static func restingHrReason(_ signals: [Signal]) -> String? {
        switch position(.restingHeartRate, signals) {
        case .above?: return "Resting heart rate is above your usual."
        case .below?: return "Resting heart rate is below your usual."
        default: return nil
        }
    }

    /// Only the rise is worth a line.
    private static func respiratoryRateReason(_ signals: [Signal]) -> String? {
        position(.respiratoryRate, signals) == .above ? "Respiratory rate is above your usual." : nil
    }

    /// "Yesterday" only when the strain really is from the day before.
    private static func strainReason(_ readiness: ReadinessSnapshot?) -> String? {
        guard let r = readiness, let strain = r.dayStrainPrior, strain.isFinite else { return nil }
        let value = "\(oneDecimal(strain)) (\(StrainZone.of(strain).label))"
        return r.previousCycleEpochDay == r.cycleEpochDay - 1
            ? "Yesterday's strain was \(value)."
            : "Your last recorded strain was \(value)."
    }

    /// What the plan does about it, read from the plan itself so the card never contradicts it.
    private static func conclusion(_ plan: DailyPlan?) -> String {
        let rules = Set((plan?.activities ?? []).map { $0.ruleId })
        if rules.contains(RuleIds.clinicianReferral) {
            return "One of today's readings is outside your usual range, so today stays easy. Notice how you feel. One reading is not a diagnosis."
        }
        if rules.contains(RuleIds.painDeload) {
            return "You flagged pain recently, so today stays gentle. Stop anything that hurts."
        }
        switch plan?.strainTarget {
        case .high?, .allOut?: return "So today leans into training, with bedtime held to protect tomorrow."
        case .moderate?: return "So today holds steady: moderate effort and a protected bedtime."
        case .light?: return "So today is lighter. Rest is part of the plan."
        case nil: return "So today keeps things steady."
        }
    }

    /// No recovery number here: a pending verdict explains the wait, it never guesses the score.
    private static func explainPending(
        _ reason: PendingReason, _ last: Int?, _ readiness: ReadinessSnapshot?, _ signInAvailable: Bool, _ signedIn: Bool
    ) -> WhyToday {
        switch reason {
        case .noCompletedCycle:
            return WhyToday(summary: "Plan pending — no completed WHOOP cycle yet today.", reasons: [cycleRule],
                            conclusion: "Here's a gentle holding plan. It updates when today's cycle arrives.")
        case .stale:
            return WhyToday(summary: "Plan pending — your newest WHOOP data is \(staleAge(last, readiness)).", reasons: [cycleRule],
                            conclusion: "Here's a gentle holding plan until a new cycle arrives.")
        case .noData:
            return WhyToday(
                summary: "No WHOOP data yet.",
                reasons: [signedIn ? "WHOOP hasn’t returned a cycle yet."
                    : signInAvailable ? "Sign in to WHOOP or import your WHOOP export to see your recovery each morning."
                    : "Import your WHOOP export to see your recovery each morning."],
                conclusion: signedIn ? "Pull down to check again." : "Your saved actions are still available."
            )
        case .syncFailed:
            return WhyToday(summary: "Couldn't refresh your WHOOP data.",
                            reasons: ["Spartan keeps what it already has and tries again next time."],
                            conclusion: "Pull down to try again.")
        }
    }

    private static func staleAge(_ last: Int?, _ readiness: ReadinessSnapshot?) -> String {
        guard let last = last, let readiness = readiness else { return "from an earlier day" }
        let days = readiness.dateEpochDay - last
        if days == 1 { return "from yesterday" }
        if days > 1 { return "from \(days) days ago" }
        // A cycle dated after the device's today, such as an export made across the date line.
        if days < 0 { return "dated after today" }
        return "from an earlier day"
    }
}

/// Hours as "7h 40m", rounded to the nearest minute: 8.0 is "8h", 0.75 is "45m". Never negative.
public func formatHoursMinutes(_ hours: Double) -> String {
    let total = hours.isNaN || hours <= 0 ? 0 : roundHalfUp(hours * 60)
    let h = total / 60
    let m = total % 60
    if h == 0 { return "\(m)m" }
    if m == 0 { return "\(h)h" }
    return "\(h)h \(m < 10 ? "0" : "")\(m)m"
}
