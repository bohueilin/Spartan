import Foundation

/// Port of Android's `Signals.kt`: each daily signal against the user's own usual, the small actions
/// that go with a metric, and tonight's sleep target.

/// Where today's reading sits against the user's own recent normal range.
public enum SignalPosition: String, Codable, CaseIterable {
    case above = "ABOVE"
    case within = "WITHIN"
    case below = "BELOW"
    case learning = "LEARNING"
}

/// One daily signal read against the user's own history rather than a population table.
/// `normalLow...normalHigh` holds the middle 8 in 10 of the prior readings. `history` runs oldest to
/// newest and ends with `latest`; `dates` is the epoch day of each value, or empty when unknown.
public struct Signal: Equatable {
    public let metric: MetricType
    public let latest: Double
    public let history: [Double]
    public let normalLow: Double?
    public let normalHigh: Double?
    public let position: SignalPosition
    public let dates: [Int]

    public init(
        metric: MetricType, latest: Double, history: [Double],
        normalLow: Double?, normalHigh: Double?, position: SignalPosition, dates: [Int] = []
    ) {
        self.metric = metric
        self.latest = latest
        self.history = history
        self.normalLow = normalLow
        self.normalHigh = normalHigh
        self.position = position
        self.dates = dates
    }

    /// Days of history behind the normal range (the latest reading is not part of it).
    public var baselineDays: Int { history.count - 1 }
}

public enum SignalEngine {
    /// The daily wearable signals, in the order Spartan presents them.
    public static let daily: [MetricType] = [
        .recoveryScore, .hrvRmssd, .restingHeartRate, .sleepPerformance, .sleepDebt, .respiratoryRate, .dayStrain,
    ]

    /// Prior days needed before Spartan will call anything "your usual".
    public static let minBaselineDays = 5
    private static let windowDays = 30

    public static func signals(_ readings: [MetricReading]) -> [Signal] {
        daily.compactMap { signal($0, readings) }
    }

    public static func signal(_ metric: MetricType, _ readings: [MetricReading]) -> Signal? {
        // One value per day. The newest entry wins, so importing a file twice never double-counts a day.
        var byDay: [Int: Double] = [:]
        for reading in readings where reading.type == metric {
            if let value = reading.value { byDay[reading.recordedAtEpochDay] = value }
        }
        let days = byDay.sorted { $0.key < $1.key }.suffix(windowDays + 1)
        let series = days.map { $0.value }
        let dates = days.map { $0.key }
        guard let latest = series.last else { return nil }
        let prior = series.dropLast().sorted()
        if prior.count < minBaselineDays {
            return Signal(metric: metric, latest: latest, history: series, normalLow: nil, normalHigh: nil, position: .learning, dates: dates)
        }
        let low = percentile(prior, 0.10)
        let high = percentile(prior, 0.90)
        let position: SignalPosition = latest > high ? .above : latest < low ? .below : .within
        return Signal(metric: metric, latest: latest, history: series, normalLow: low, normalHigh: high, position: position, dates: dates)
    }

    /// Linear-interpolated percentile of an already-sorted, non-empty list.
    private static func percentile(_ sorted: [Double], _ p: Double) -> Double {
        let rank = p * Double(sorted.count - 1)
        let index = Int(rank)
        let lower = sorted[index]
        let upper = sorted[min(index + 1, sorted.count - 1)]
        return lower + (upper - lower) * (rank - Double(index))
    }
}

/// A small, concrete thing to do about a metric, ready to drop into today's plan.
public struct SuggestedAction: Equatable {
    public let key: String
    public let title: String
    public let minutes: Int
    public let why: String
    public let category: ActivityCategory
    public let intensity: Intensity
    public let time: TimeOfDay
    public let steps: [String]

    init(_ key: String, _ title: String, _ minutes: Int, _ why: String,
         _ category: ActivityCategory, _ intensity: Intensity, _ time: TimeOfDay, _ steps: [String]) {
        self.key = key
        self.title = title
        self.minutes = minutes
        self.why = why
        self.category = category
        self.intensity = intensity
        self.time = time
        self.steps = steps
    }
}

/// The levers that move each metric, best first. Titles match the coaching engine's own activities
/// where the idea is the same, so an action already in today's plan is recognised as such.
public enum ActionPlaybook {
    /// Rule id stamped on activities the user added themselves.
    public static let userAddedRule = "USER_ADDED"

    private static let breathing = SuggestedAction("breathing", "Breathe slowly", 5,
        "Slow breathing is an easy way to settle before bed.",
        .breathwork, .rest, .evening,
        ["Sit comfortably.", "Breathe in for 4 seconds and out for 6.", "Repeat for 5 minutes and let your shoulders drop."])
    private static let easyWalk = SuggestedAction("easy-walk", "Take an easy walk", 15,
        "An easy walk keeps you moving without adding strain.",
        .zone2, .easy, .midday,
        ["Walk at a pace where you could chat.", "Keep it easy from start to finish."])
    private static let zone2 = SuggestedAction("zone2", "Steady cardio", 25,
        "Regular easy cardio tends to bring resting heart rate down slowly, over months.",
        .zone2, .moderate, .afternoon,
        ["Walk briskly, cycle or row.", "Hold a pace where you can still talk.", "Finish feeling like you could keep going."])
    private static let mobility = SuggestedAction("mobility", "Loosen hips and shoulders", 10,
        "Gentle movement loosens you up without adding strain.",
        .mobility, .easy, .morning,
        ["Move your hips, ankles, upper back and shoulders.", "Go slowly, and never force a stretch."])
    private static let windDown = SuggestedAction("wind-down", "Wind down for sleep", 20,
        "A regular wind-down makes it easier to be in bed on time.",
        .sleep, .rest, .evening,
        ["Dim your screens 45 minutes before lights-out.", "Keep the room cool and dark.", "Keep to last night's bedtime, give or take 30 minutes."])
    private static let caffeineCutoff = SuggestedAction("caffeine-cutoff", "No caffeine after 2 PM", 1,
        "Many people find falling asleep easier with no caffeine after early afternoon.",
        .nutrition, .rest, .midday,
        ["Switch to water or decaf after 2 PM."])
    private static let morningLight = SuggestedAction("morning-light", "Get morning daylight", 10,
        "Daylight soon after waking is a simple habit, and many people find bedtime comes easier with it.",
        .movement, .easy, .morning,
        ["Step outside within an hour of waking.", "A short walk counts."])
    private static let hydrate = SuggestedAction("hydrate", "Start with a glass of water", 2,
        "An early glass of water is an easy way to start the day.",
        .hydration, .rest, .morning,
        ["Drink a full glass of water now.", "Keep a bottle within reach this morning."])
    private static let stretchReset = SuggestedAction("stretch-reset", "Stretch and reset", 10,
        "After a big day, light stretching helps you settle for the night.",
        .mobility, .easy, .evening,
        ["Stretch your whole body lightly.", "Breathe slowly and stay comfortable."])
    private static let mealWalk = SuggestedAction("meal-walk", "Walk after a meal", 10,
        "A short, easy walk after a meal is a simple way to add movement to your day.",
        .zone2, .easy, .anytime,
        ["Walk easily for 10 minutes after your biggest meal."])
    private static let strength = SuggestedAction("strength", "Strength session", 30,
        "Regular strength work tends to make everyday lifting and carrying feel easier, over months.",
        .strength, .moderate, .afternoon,
        ["Warm up for 5 minutes.", "Do 3 or 4 full-body lifts with good form.", "End each set while you could still do 2 or 3 more."])

    public static func forMetric(_ metric: MetricType) -> [SuggestedAction] {
        switch metric {
        case .recoveryScore: return [mobility, windDown, easyWalk]
        case .hrvRmssd: return [breathing, zone2, windDown]
        case .restingHeartRate: return [hydrate, zone2, windDown]
        case .sleepPerformance, .sleepDuration, .sleepDebt: return [windDown, caffeineCutoff, morningLight]
        case .respiratoryRate: return [breathing, hydrate]
        case .dayStrain: return [stretchReset, windDown, hydrate]
        case .energyKcal: return [easyWalk, zone2]
        case .weight: return [mealWalk, zone2, strength]
        }
    }

    /// One action per metric for cards shown together, so no suggestion repeats on screen: each
    /// metric, in order, gets its first action that no earlier metric took. A metric whose actions
    /// are all taken is left out.
    public static func uniqueFirstActions(_ metrics: [MetricType]) -> [MetricType: SuggestedAction] {
        var picked: [MetricType: SuggestedAction] = [:]
        var taken = Set<String>()
        for metric in metrics where picked[metric] == nil {
            guard let action = forMetric(metric).first(where: { !taken.contains($0.key) }) else { continue }
            taken.insert(action.key)
            picked[metric] = action
        }
        return picked
    }

    /// The action as a plan item. Same action, same day, same id, so adding it again does nothing.
    public static func toActivity(_ action: SuggestedAction, metric: MetricType, dayEpoch: Int) -> DailyActivity {
        DailyActivity(
            id: "\(dayEpoch):add:\(action.key)", title: action.title, category: action.category,
            priority: .recommended, whyItMatters: action.why, relatedMetric: metric,
            instructions: action.steps, estimatedMinutes: action.minutes, intensity: action.intensity,
            bestTimeOfDay: action.time, ruleId: userAddedRule
        )
    }

    /// True when today's plan already covers this action, generated or user-added.
    public static func isPlanned(_ action: SuggestedAction, today: [DailyActivity]) -> Bool {
        today.contains { $0.title.lowercased() == action.title.lowercased() || $0.id.hasSuffix(":add:\(action.key)") }
    }
}

/// Last night's sleep need: WHOOP's own figure when the data carries it, otherwise an estimate from
/// WHOOP's ratio (sleep performance is hours slept over hours needed).
public enum SleepNeed {
    /// Anything outside this is a rounding artefact or a bad reading, not a sleep need.
    private static let plausibleHours = 4.0...14.0

    public static func forSnapshot(_ snapshot: WhoopSnapshot?) -> Double? {
        if let need = snapshot?.sleepNeedHours, plausibleHours.contains(need) { return need }
        return neededHours(sleptHours: snapshot?.sleepDurationHours, performancePercent: snapshot?.sleepPerformance)
    }

    /// Nil when either value is missing or the result is implausible: no need is better than an
    /// invented one. WHOOP caps performance at 100%, so at 100 the need is unknown, not "what you slept".
    public static func neededHours(sleptHours: Double?, performancePercent: Int?) -> Double? {
        guard let slept = sleptHours, let performance = performancePercent, slept > 0,
              performance > 0, performance < 100 else { return nil }
        let need = slept / (Double(performance) / 100.0)
        return plausibleHours.contains(need) ? need : nil
    }
}

/// Tonight's sleep target: when to start winding down and when the lights go out. `sleepHours` is the
/// night it plans for. `debtHours` is shown alongside, never added on top: WHOOP's sleep need already
/// counts recent short nights.
public struct BedtimePlan: Codable, Equatable {
    public let windDownMinute: Int
    public let lightsOutMinute: Int
    public let sleepHours: Double?
    public let debtHours: Double
    public let needHours: Double?
    /// True when the target is the bedtime the user gave in plan settings, not one Spartan derived.
    public let fromUserBedtime: Bool

    public init(windDownMinute: Int, lightsOutMinute: Int, sleepHours: Double?, debtHours: Double, needHours: Double?, fromUserBedtime: Bool = false) {
        self.windDownMinute = windDownMinute
        self.lightsOutMinute = lightsOutMinute
        self.sleepHours = sleepHours
        self.debtHours = debtHours
        self.needHours = needHours
        self.fromUserBedtime = fromUserBedtime
    }
}

/// Tonight's lights-out: the bedtime the user gave, else one from their own sleep need, never a fixed
/// eight hours. With neither, Spartan sets no target.
public enum SleepPlanner {
    private static let windDownMinutes = 45
    private static let minutesPerDay = 24 * 60

    public static func tonight(
        wakeMinuteOfDay: Int?, sleepDebtHours: Double?, needHours: Double?,
        userBedtimeMinute: Int? = nil, userWakeMinute: Int? = nil
    ) -> BedtimePlan? {
        let debt = max(sleepDebtHours ?? 0, 0)
        let wake = userWakeMinute ?? wakeMinuteOfDay
        if let bedtime = userBedtimeMinute {
            let lightsOut = roundDown(bedtime)
            let inBed = wake.map { Double(floorMod($0 - lightsOut, minutesPerDay)) / 60.0 }.flatMap { $0 > 0 ? $0 : nil }
            return BedtimePlan(windDownMinute: windDown(lightsOut), lightsOutMinute: lightsOut, sleepHours: inBed,
                               debtHours: debt, needHours: needHours, fromUserBedtime: true)
        }
        if let need = needHours, let wake = wake {
            let lightsOut = roundDown(wake - roundHalfUp(need * 60))
            return BedtimePlan(windDownMinute: windDown(lightsOut), lightsOutMinute: lightsOut, sleepHours: need,
                               debtHours: debt, needHours: need)
        }
        return nil
    }

    // Rounded down to five minutes: "10:40 PM" reads as a plan, "10:43 PM" as a calculation.
    private static func roundDown(_ minute: Int) -> Int { floorMod(minute, minutesPerDay) / 5 * 5 }

    private static func windDown(_ lightsOut: Int) -> Int { floorMod(lightsOut - windDownMinutes, minutesPerDay) }

    /// True from lights-out until six hours after it: the target has passed but the night is still on.
    public static func isPastLightsOut(_ plan: BedtimePlan, nowMinuteOfDay: Int) -> Bool {
        (1..<(6 * 60)).contains(floorMod(nowMinuteOfDay - plan.lightsOutMinute, minutesPerDay))
    }
}

public extension WhoopSnapshot {
    /// The cycle as dated readings, one per value it holds (Android's `WhoopMapper`).
    var readings: [MetricReading] {
        let values: [(MetricType, Double?)] = [
            (.recoveryScore, recoveryScore.map(Double.init)), (.hrvRmssd, hrvMs), (.restingHeartRate, restingHeartRate),
            (.sleepPerformance, sleepPerformance.map(Double.init)), (.sleepDuration, sleepDurationHours), (.sleepDebt, sleepDebtHours),
            (.respiratoryRate, respiratoryRate), (.dayStrain, dayStrain), (.energyKcal, energyKcal),
        ]
        return values.compactMap { type, value in
            value.map { MetricReading(type: type, value: $0, recordedAtEpochDay: dateEpochDay) }
        }
    }
}
