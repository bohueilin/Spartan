import Foundation

/// The sentences more than one screen shares. Each says what was recorded against the person's own
/// usual: never a grade, a population range or a claim about the body.
public enum Words {

    // MARK: - Numbers

    private static let wholeNumbers: Set<MetricType> = [.recoveryScore, .hrvRmssd, .restingHeartRate, .sleepPerformance, .energyKcal]

    public static func number(_ value: Double, _ metric: MetricType) -> String {
        if metric == .sleepDebt { return formatHoursMinutes(value) }
        if wholeNumbers.contains(metric) { return value.formatted(.number.precision(.fractionLength(0))) }
        return ((value * 10).rounded() / 10).formatted(.number.precision(.fractionLength(0...1)))
    }

    /// "58 ms", "1h 48m", "42%".
    public static func value(_ value: Double, _ metric: MetricType) -> String {
        let text = number(value, metric)
        if metric == .sleepDebt || metric.unit.isEmpty { return text }
        return metric.unit == "%" ? "\(text)%" : "\(text) \(metric.unit)"
    }

    /// "49 to 78%", or nil while the usual is still being learned.
    public static func usual(_ signal: Signal) -> String? {
        guard let low = signal.normalLow, let high = signal.normalHigh else { return nil }
        let top = value(high, signal.metric)
        return value(low, signal.metric) == top ? top : "\(number(low, signal.metric)) to \(top)"
    }

    public static func position(_ signal: Signal) -> String {
        switch signal.position {
        case .within: return "In your usual range"
        case .above: return "Above your usual"
        case .below: return "Below your usual"
        case .learning: return "Learning your usual"
        }
    }

    public static func name(_ metric: MetricType) -> String { MetricGlossary.entry(metric)?.name ?? metric.label }

    public static func strainTarget(_ zone: StrainZone) -> String {
        zone == .light ? "Strain target under \(StrainZone.moderate.low), \(zone.label)" : "Strain target \(zone.low) to \(zone.high), \(zone.label)"
    }

    public static func plural(_ count: Int, _ one: String, _ many: String? = nil) -> String { "\(count) \(count == 1 ? one : many ?? one + "s")" }

    /// "Recovery, HRV and sleep".
    public static func list(_ words: [String]) -> String {
        words.count < 2 ? words.first ?? "" : words.dropLast().joined(separator: ", ") + " and " + words[words.count - 1]
    }

    static func capitalized(_ text: String) -> String { text.prefix(1).uppercased() + text.dropFirst() }

    // MARK: - Days

    /// A day in the person's own language: "MMMd" is "Dec 28" in English.
    public static func date(_ epochDay: Int, _ template: String, _ locale: Locale = .current) -> String {
        let formatter = DateFormatter()
        formatter.locale = locale
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.setLocalizedDateFormatFromTemplate(template)
        return formatter.string(from: Date(timeIntervalSince1970: Double(epochDay) * 86_400))
    }

    /// "Dec 28", with the year when it is not this one.
    public static func shortDay(_ epochDay: Int, today: Int) -> String {
        date(epochDay, date(epochDay, "y") == date(today, "y") ? "MMMd" : "yMMMd")
    }

    /// "today", "yesterday", "Tuesday, Dec 22".
    public static func dayInSentence(_ epochDay: Int, today: Int) -> String {
        if epochDay == today { return "today" }
        if epochDay == today - 1 { return "yesterday" }
        return today - epochDay < 7 ? date(epochDay, "EEEEMMMd") : shortDay(epochDay, today: today)
    }

    // MARK: - Insights

    /// How many readings sit outside the person's usual and which way. "Today" is said only when every
    /// compared reading is today's.
    public static func insights(_ shown: [Signal], today: Int) -> (headline: String, line: String) {
        let newest = shown.compactMap { $0.dates.last }.max()
        let past = newest != nil && newest != today
        let compared = shown.filter { $0.position != .learning }
        let outside = compared.filter { $0.position != .within }.count
        // Beside today's readings the newest whole day of strain is yesterday's, so it is told apart.
        let strain = past ? nil : compared.first { $0.metric == .dayStrain && $0.dates.last == today - 1 }
        let rest = compared.filter { $0.metric != strain?.metric }

        let headline: String
        if past, let newest = newest {
            headline = "Your last readings are from \(dayInSentence(newest, today: today))"
        } else if compared.isEmpty {
            headline = "Learning your usual"
        } else if outside == 0 {
            headline = rest.allSatisfy { $0.dates.last == today } ? "Today looks like your usual" : "Your readings look like your usual"
        } else {
            headline = outside == 1 ? "One reading is outside your usual" : "\(outside) readings are outside your usual"
        }

        if compared.isEmpty {
            let days = shown.map { $0.baselineDays }.max() ?? 0
            return (headline, "Spartan needs \(SignalEngine.minBaselineDays) earlier days to compare. You have \(days == 0 ? "none yet" : "\(days)").")
        }
        if outside == 0 {
            let which = compared.count == shown.count ? "Every reading" : past ? "Every reading that could be compared" : "Every reading that can be compared"
            return (headline, "\(which) \(past ? "was" : "is") inside your usual.")
        }
        func sentence(_ position: SignalPosition, _ way: String) -> String? {
            let names = rest.filter { $0.position == position }.map { inSentence($0.metric) }
            if names.isEmpty { return nil }
            return "\(capitalized(list(names))) \(names.count == 1 ? (past ? "was" : "is") : (past ? "were" : "are")) \(way)."
        }
        var sentences = [sentence(.below, "lower"), sentence(.above, "higher")].compactMap { $0 }
        if strain?.position == .below { sentences.append("Yesterday's strain was lower.") }
        if strain?.position == .above { sentences.append("Yesterday's strain was higher.") }
        return (headline, sentences.joined(separator: " "))
    }

    private static func inSentence(_ metric: MetricType) -> String {
        switch metric {
        case .recoveryScore: return "recovery"
        case .hrvRmssd: return "HRV"
        case .restingHeartRate: return "resting heart rate"
        case .sleepPerformance: return "sleep"
        case .sleepDebt: return "sleep debt"
        case .respiratoryRate: return "respiratory rate"
        case .dayStrain: return "strain"
        default: return metric.label
        }
    }

    // MARK: - One reading

    /// What a reading means for the day, without repeating where it sits, which stands right above.
    public static func meaning(_ signal: Signal, today: Int) -> String {
        if signal.position == .learning { return "Keep wearing WHOOP, and your usual range will show up here." }
        if signal.dates.last != Today.newestWholeDay(signal.metric, today) { return "This is your newest reading, so today may be different." }
        func pick(_ above: String, _ within: String, _ below: String) -> String {
            signal.position == .above ? above : signal.position == .below ? below : within
        }
        switch signal.metric {
        case .recoveryScore:
            switch RecoveryZone.of(Int(signal.latest.rounded())) {
            case .green: return pick("See Today for your next step.", "Follow your plan at a pace that feels comfortable.", "Notice how you feel as you go.")
            case .yellow: return pick("See Today for your next step.", "Pace yourself today.", "Easier movement fits today better than intensity.")
            case .red: return pick("Keep today light and protect tonight's sleep.", "Light movement and an early night fit today.", "Gentle movement fits today better than intensity.")
            }
        case .hrvRmssd:
            return pick("Keep your sleep and training rhythm steady.", "Follow your usual routine if it feels right today.",
                        "Notice how you feel and compare it with your next few nights.")
        case .restingHeartRate:
            return pick("Drink some water, keep training easy, and notice how you slept.", "Look at the past few weeks for a longer view.",
                        "A steady routine helps keep it there.")
        case .sleepPerformance:
            return pick("Keep the same rhythm tonight.", "Consistent bed and wake times keep it steady.", "A wind-down tonight can help you catch up.")
        case .sleepDebt:
            let tip = "Pay it back over a few nights, not one."
            return pick("An earlier lights-out tonight is a start. \(tip)", tip, "Less sleep debt than usual.")
        case .respiratoryRate:
            return pick("Look at the trend over several nights and notice how you feel.", "It is one of your steadiest signals, so a change stands out.",
                        "It tends to stay steady, so the trend matters more than one night.")
        case .dayStrain:
            return pick("Pair it with extra recovery tonight.", "In your usual range for a day's load.", "A lighter day than usual.")
        default:
            return "Compare this with your recent trend rather than any single reading."
        }
    }

    /// "Down from 63 ms yesterday": a direction since the reading before, never a grade.
    public static func change(_ signal: Signal, today: Int) -> String? {
        guard let previous = MetricGlossary.previousValue(signal) else { return nil }
        let before = value(previous, signal.metric)
        let way = value(signal.latest, signal.metric) == before ? "Unchanged from" : signal.latest > previous ? "Up from" : "Down from"
        guard let day = MetricGlossary.previousDate(signal) else { return "\(way) the previous reading of \(before)" }
        if day == today - 1 { return "\(way) \(before) yesterday" }
        return "\(way) \(before) on \(date(day, today - day <= 6 ? "EEE" : "MMMd"))"
    }

    // MARK: - The goal

    public static func target(_ goal: Goal) -> String {
        let n = goal.targetValue.isFinite ? Int(goal.targetValue.rounded()) : 0
        switch goal.type {
        case .weightLoss: return "\(n) lb to lose"
        case .sleepRecovery:
            if let percent = GoalPlanning.sleepTargetPercent(goal), percent.isFinite { return "\(Int(percent.rounded()))% of your sleep need" }
            return "about \(n)% above your starting average"
        case .stressResilience: return plural(n, "calm session") + " a week"
        case .fitness: return plural(n, "training session") + " a week"
        case .recovery: return plural(n, "recovery session") + " a week"
        }
    }

    public static func name(_ goal: Goal) -> String { GoalPreset.forGoalType(goal.type)?.label ?? "Lose weight" }

    /// One line on how the goal is going.
    public static func standing(_ goal: Goal, _ progress: GoalProgress, sleep: Signal?, today: Int, gentle: Bool) -> String? {
        var parts: [String] = []
        if let onTrack = progress.onTrack, progress.sessionsThisWeek != 0, onTrack || !gentle { parts.append(onTrack ? "On track" : "Keep going") }
        if goal.type == .sleepRecovery {
            let week = sleep.map { s in zip(s.dates, s.history).filter { $0.0 > today - 7 && $0.0 <= today }.map { $0.1 } } ?? []
            if progress.onTrack == nil {
                parts.append(goal.baselineValue != nil ? "Your starting average is set. Check back after your next recorded night."
                                : "Import your WHOOP export with sleep performance from the last 7 days.")
            } else if !week.isEmpty {
                parts.append("Averaging \(Int((week.reduce(0, +) / Double(week.count)).rounded()))% over \(plural(week.count, "night"))")
            }
        } else if let note = progress.contextNote {
            parts.append(capitalized(note))
        }
        return parts.isEmpty ? nil : parts.joined(separator: ". ")
    }
}
