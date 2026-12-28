import Foundation

/// Port of Android's `MetricGlossary.kt`: the one human sentence for each daily metric, what its number
/// is always shown with, and the small trend and "vs yesterday" helpers.
public struct GlossaryEntry: Equatable {
    public let metric: MetricType
    public let name: String
    public let sentence: String
    public let showAlongside: String
    /// A labelled population reference. Nothing in the iOS app shows it; HRV deliberately has none.
    public let populationNote: String?

    public var hasPopulationGrade: Bool { populationNote != nil }
}

/// Which way a metric has moved over recent days. Direction only, never better or worse.
public enum Trend: String, Codable, CaseIterable {
    case rising = "RISING"
    case falling = "FALLING"
    case steady = "STEADY"
    case learning = "LEARNING"
}

/// The two groups a `Trend` compares: the earliest and latest readings in its window, split by count.
/// An odd middle reading is in neither.
public struct TrendHalves: Equatable {
    public let earlierAverage: Double
    public let laterAverage: Double
    public let perGroup: Int
    public let middleLeftOut: Bool
    public let direction: Trend
}

public enum MetricGlossary {
    /// Readings a trend needs inside its window before Spartan names a direction.
    public static let minTrendReadings = 4
    /// A move smaller than this share of the older average reads as steady.
    private static let steadyShare = 0.03

    private static let entries: [GlossaryEntry] = [
        GlossaryEntry(metric: .recoveryScore, name: "Recovery",
                      sentence: "How ready your body is for a hard day, based on last night's sleep and heart signals.",
                      showAlongside: "% + Green/Yellow/Red + vs yesterday", populationNote: nil),
        GlossaryEntry(metric: .hrvRmssd, name: "HRV",
                      sentence: "How much the gaps between your heartbeats vary. Staying close to your usual is the goal.",
                      showAlongside: "ms + vs your usual + 7-day trend — never a population grade", populationNote: nil),
        GlossaryEntry(metric: .restingHeartRate, name: "Resting heart rate",
                      sentence: "How fast your heart beats when you're fully at rest. It is usually lower when you're fitter and well-rested.",
                      showAlongside: "bpm + vs your usual — the population range comes second",
                      populationNote: "For most adults, resting heart rate is 60–100 bpm — your own usual matters more."),
        GlossaryEntry(metric: .sleepPerformance, name: "Sleep performance",
                      sentence: "How much of the sleep your body needed last night you actually got.",
                      showAlongside: "% + hours got vs hours needed (never a fixed 8 hours)", populationNote: nil),
        GlossaryEntry(metric: .sleepDebt, name: "Sleep debt",
                      sentence: "The extra sleep you still owe your body from recent short nights.",
                      showAlongside: "hours and minutes — pay it back over a few nights, not one", populationNote: nil),
        GlossaryEntry(metric: .dayStrain, name: "Strain",
                      sentence: "How much load your body took on today, from workouts plus stress, heat and busy days.",
                      showAlongside: "0–21 + zone word + today's target zone",
                      populationNote: "Light 0–9 · Moderate 10–13 · High 14–17 · All out 18–21. There's no universally good strain."),
        GlossaryEntry(metric: .respiratoryRate, name: "Respiratory rate",
                      sentence: "How many breaths you took per minute overnight. It usually stays steady, so a jump stands out.",
                      showAlongside: "breaths per minute + vs your usual",
                      populationNote: "Most adults breathe 12–20 times a minute at rest — your own steady rate matters more."),
    ]

    public static let coachedMetrics: [MetricType] = entries.map { $0.metric }

    public static func entry(_ metric: MetricType) -> GlossaryEntry? { entries.first { $0.metric == metric } }

    /// Direction over the last `window` days; learning until `minTrendReadings` readings fall inside it.
    public static func trend(_ signal: Signal, window: Int = 7) -> Trend {
        trendHalves(signal, window: window)?.direction ?? .learning
    }

    /// The two groups `trend` compares, with their averages; nil while it is still learning.
    public static func trendHalves(_ signal: Signal, window: Int = 7) -> TrendHalves? {
        let recent = recentIndices(signal, window: window).map { signal.history[$0] }
        guard recent.count >= minTrendReadings else { return nil }
        let half = recent.count / 2
        guard let older = mean(Array(recent.prefix(half))), let newer = mean(Array(recent.suffix(half))) else { return nil }
        let delta = newer - older
        let threshold = max(abs(older) * steadyShare, steadyFloor(signal.metric))
        let direction: Trend = delta > threshold ? .rising : delta < -threshold ? .falling : .steady
        return TrendHalves(earlierAverage: older, laterAverage: newer, perGroup: half, middleLeftOut: recent.count % 2 == 1, direction: direction)
    }

    /// Days the readings behind `trend` actually cover, so a label never calls gappy readings "7 days".
    public static func trendSpanDays(_ signal: Signal, window: Int = 7) -> Int {
        let used = recentIndices(signal, window: window)
        guard let first = used.first, let last = used.last, hasDates(signal) else { return used.count }
        return signal.dates[last] - signal.dates[first] + 1
    }

    /// The reading just before the latest, not necessarily yesterday's.
    public static func previousValue(_ signal: Signal) -> Double? {
        signal.history.count < 2 ? nil : signal.history[signal.history.count - 2]
    }

    public static func previousDate(_ signal: Signal) -> Int? {
        !hasDates(signal) || signal.dates.count < 2 ? nil : signal.dates[signal.dates.count - 2]
    }

    public static func previousIsYesterday(_ signal: Signal) -> Bool {
        guard let previous = previousDate(signal), let latest = signal.dates.last else { return false }
        return previous + 1 == latest
    }

    public static func hasDates(_ signal: Signal) -> Bool { signal.dates.count == signal.history.count }

    /// History indices inside the trend window, oldest first. The chart reads the same window, so it
    /// always shows exactly the readings the sentence counts.
    public static func recentIndices(_ signal: Signal, window: Int) -> [Int] {
        guard window > 0 else { return [] }
        let size = signal.history.count
        guard hasDates(signal) else { return Array(max(0, size - window)..<size) }
        guard let last = signal.dates.last else { return [] }
        return signal.history.indices.filter { signal.dates[$0] >= last - (window - 1) }
    }

    /// Smallest move that counts as a direction, in the metric's own unit.
    private static func steadyFloor(_ metric: MetricType) -> Double {
        switch metric {
        case .dayStrain, .respiratoryRate: return 0.1
        case .sleepDebt: return 0.25
        default: return 1.0
        }
    }
}
