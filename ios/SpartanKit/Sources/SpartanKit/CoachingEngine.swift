import Foundation

/// Port of Android's `CoachingEngine.kt`: same rules, same order, same words.

/// Options that tune a day's plan without changing the readiness signal itself. The defaults add
/// nothing: a plan built with default options is exactly the readiness-only plan.
public struct CoachingOptions: Equatable {
    public let maxActivities: Int
    public let missedGoalYesterday: Bool
    public let painFlag: Bool
    /// Tonight's lights-out target; when set, the plan carries an "In bed by …" sleep anchor.
    public let bedtime: BedtimePlan?
    /// The user's one primary goal; adds a goal-focus card for the goals that have one.
    public let goalType: GoalType?
    /// What the user said they won't do, and the minutes a day they have.
    public let constraints: PlanConstraints
    /// The fewest actions a day should hold (never more than `maxActivities`). A shorter plan is
    /// topped up with small, gentle habits, never a training session. 0 is no floor.
    public let minActivities: Int
    /// Write clock times as "22:40" instead of "10:40 PM".
    public let use24HourClock: Bool

    public init(
        maxActivities: Int = 4,
        missedGoalYesterday: Bool = false,
        painFlag: Bool = false,
        bedtime: BedtimePlan? = nil,
        goalType: GoalType? = nil,
        constraints: PlanConstraints = PlanConstraints(),
        minActivities: Int = 0,
        use24HourClock: Bool = false
    ) {
        self.maxActivities = maxActivities
        self.missedGoalYesterday = missedGoalYesterday
        self.painFlag = painFlag
        self.bedtime = bedtime
        self.goalType = goalType
        self.constraints = constraints
        self.minActivities = minActivities
        self.use24HourClock = use24HourClock
    }
}

/// A source of recommended activities for a given readiness: the seam a different policy can be
/// graded or swapped through without changing `CoachingEngine` or the UI.
public protocol RecommendationSource {
    func recommend(readiness: ReadinessSnapshot, options: CoachingOptions) -> [DailyActivity]
}

/// Stable rule identifiers, carried on each activity. Same string values as the Android `RuleIds`.
public enum RuleIds {
    public static let lowRecovery = "LOW_RECOVERY"
    public static let poorSleep = "POOR_SLEEP"
    public static let highStrainLowRecovery = "HIGH_STRAIN_LOW_RECOVERY"
    public static let lowHrvTrend = "LOW_HRV_TREND"
    public static let elevatedRhrTrend = "ELEVATED_RHR_TREND"
    public static let missedGoal = "MISSED_GOAL"
    public static let goodRecoveryGreenlight = "GOOD_RECOVERY_GREENLIGHT"
    public static let painDeload = "PAIN_DELOAD"
    public static let hydrationBaseline = "HYDRATION_BASELINE"
    public static let staleDataFallback = "STALE_DATA_FALLBACK"
    public static let clinicianReferral = "CLINICIAN_REFERRAL"
    /// Today's session on a day planned from how the person feels, not from a reading.
    public static let feelCheckIn = "FEEL_CHECK_IN"
    public static let goalFocus = "GOAL_FOCUS"
    public static let sleepAnchor = "SLEEP_ANCHOR"
    /// The easy walk that stands in for the band session on a good-recovery day with a concerning vital.
    public static let concerningVitalEasy = "CONCERNING_VITAL_EASY"
    /// A small, gentle habit that tops a short plan up to the daily minimum.
    public static let dailyHabit = "DAILY_HABIT"
}

/// Transparent, rules-based daily coaching. Every rule is small, named (see `DailyActivity.ruleId`),
/// and independently testable. All user-facing copy passes through `SafetyEngine`.
///
/// Guidance is wellness, fitness and habit support, never diagnosis. When a vital moves well outside
/// the user's own usual range (never on a population cut-off alone), the engine adds a
/// `RuleIds.clinicianReferral` activity that recommends seeing a qualified clinician.
public final class CoachingEngine {
    private let source: RecommendationSource
    private let safetyEngine: SafetyEngine

    public init(
        source: RecommendationSource = RuleBasedRecommendationSource(),
        safetyEngine: SafetyEngine = SafetyEngine()
    ) {
        self.source = source
        self.safetyEngine = safetyEngine
    }

    public func buildPlan(readiness: ReadinessSnapshot, options: CoachingOptions = CoachingOptions()) -> DailyPlan {
        let raw = source.recommend(readiness: readiness, options: options)
        let capped = prioritizeAndCap(raw, maxActivities: options.maxActivities)
        let fitted = options.constraints.minutesPerDay.map { fitToBudget(capped, minutesPerDay: $0) } ?? capped
        let activities = topUp(fitted, day: readiness.dateEpochDay, options: options)
        let plan = DailyPlan(
            dateEpochDay: readiness.dateEpochDay,
            headline: headlineFor(readiness, activities: activities),
            band: readiness.band,
            activities: activities,
            safetyBanner: safetyBannerFor(readiness),
            isMock: readiness.isMock,
            strainTarget: strainTargetFor(readiness, options, activities),
            feel: readiness.feel
        )
        // Defensive: every string that can reach the user is validated here.
        for activity in plan.activities {
            safetyEngine.sanitizeOrFatal(activity.title)
            safetyEngine.sanitizeOrFatal(activity.whyItMatters)
            for step in activity.instructions { safetyEngine.sanitizeOrFatal(step) }
            if let note = activity.safetyNote { safetyEngine.sanitizeOrFatal(note) }
        }
        if let banner = plan.safetyBanner { safetyEngine.sanitizeOrFatal(banner) }
        safetyEngine.sanitizeOrFatal(plan.headline)
        return plan
    }

    private func byPriority(_ activities: [DailyActivity]) -> [DailyActivity] {
        activities.stableSorted { [$0.priority.sortRank] }
    }

    /// Required first, then recommended, then optional; always keep required and the check-in. When
    /// the cap forces choices, cover distinct needs (one card per rule) before a second card from a
    /// rule that is already represented.
    private func prioritizeAndCap(_ activities: [DailyActivity], maxActivities: Int) -> [DailyActivity] {
        var seen = Set<String>()
        let ordered = byPriority(activities.filter { seen.insert($0.id).inserted })
        func mustKeep(_ a: DailyActivity) -> Bool { a.priority == .required || a.ruleId == RuleIds.clinicianReferral }
        let required = ordered.filter(mustKeep)
        let optional = ordered.filter { !mustKeep($0) }
        let room = max(maxActivities - required.count, 0)

        var picked: [DailyActivity] = []
        var coveredRules = Set(required.map { $0.ruleId })
        for activity in optional where picked.count < room {
            if coveredRules.insert(activity.ruleId).inserted { picked.append(activity) }
        }
        for activity in optional where picked.count < room {
            if !picked.contains(activity) { picked.append(activity) }
        }
        return byPriority(required + picked)
    }

    /// Trim to the user's minutes a day, least important first: optional cards, then recommended rule
    /// cards, then the goal card, the latest first within each. Required cards, the check-in, the main
    /// session and the sleep anchor are never dropped: if those alone run over, the total stays honest.
    private func fitToBudget(_ activities: [DailyActivity], minutesPerDay: Int) -> [DailyActivity] {
        var kept = activities
        let mainId = mainSession(activities)?.id
        func droppable(_ a: DailyActivity) -> Bool {
            a.priority != .required && a.ruleId != RuleIds.clinicianReferral && a.id != mainId && a.ruleId != RuleIds.sleepAnchor
        }
        while kept.reduce(0, { $0 + $1.estimatedMinutes }) > minutesPerDay {
            let candidates = kept.indices.filter { droppable(kept[$0]) }
            guard let drop = candidates.min(by: { (dropTier(kept[$0]), -$0) < (dropTier(kept[$1]), -$1) }) else { break }
            kept.remove(at: drop)
        }
        return kept
    }

    private func dropTier(_ activity: DailyActivity) -> Int {
        if activity.ruleId == RuleIds.goalFocus { return 2 }
        return activity.priority == .optional ? 0 : 1
    }

    /// Lift a short plan with small habits from the playbook, in a fixed order. A habit is added only
    /// when it covers a need the plan doesn't, the won't-do list allows it and it fits the time left.
    /// Never a training session, and on a pain or check-in day no movement at all.
    private func topUp(_ activities: [DailyActivity], day: Int, options: CoachingOptions) -> [DailyActivity] {
        let floor = min(options.minActivities, options.maxActivities)
        guard activities.count < floor else { return activities }
        let avoid = options.constraints.avoid
        let restful = activities.isGentlePlan
        var out = activities
        for (metric, action) in Self.topUps where out.count < floor {
            let used = out.reduce(0) { $0 + $1.estimatedMinutes }
            let movement = movementCategories.contains(action.category)
            if out.contains(where: { $0.category == action.category }) || ActionPlaybook.isPlanned(action, today: out) { continue }
            if action.category == .breathwork && avoid.contains(.breathwork) { continue }
            if movement && restful { continue }
            if movement && action.time == .morning && avoid.contains(.morningSessions) { continue }
            if let budget = options.constraints.minutesPerDay, action.minutes > budget - used { continue }
            out.append(DailyActivity(
                id: "\(day):\(action.key)", title: action.title, category: action.category, priority: .optional,
                whyItMatters: action.why, relatedMetric: metric, instructions: action.steps,
                estimatedMinutes: action.minutes, intensity: action.intensity, bestTimeOfDay: action.time,
                ruleId: RuleIds.dailyHabit
            ))
        }
        return out
    }

    /// The day's strain target, read from the session actually planned so the two never disagree.
    private func strainTargetFor(_ readiness: ReadinessSnapshot, _ options: CoachingOptions, _ activities: [DailyActivity]) -> StrainZone? {
        if readiness.isStale { return nil }
        if options.painFlag { return .light }
        switch mainSession(activities)?.intensity {
        case .hard?: return .high
        case .moderate?: return .moderate
        case .easy?, .rest?: return .light
        case nil: return nil
        }
    }

    /// The day's main training card: the band session, or the pain or stale card that stands in for it.
    private func mainSession(_ activities: [DailyActivity]) -> DailyActivity? {
        activities.first { Self.trainingRules.contains($0.ruleId) }
    }

    private func headlineFor(_ readiness: ReadinessSnapshot, activities: [DailyActivity]) -> String {
        if readiness.isStale { return "Let's ease in while Spartan waits for today's data." }
        // A pain or check-in day never gets "make today count": the plan on it stays gentle.
        if activities.isGentlePlan { return "Take it gently today and notice how you feel." }
        switch readiness.band {
        case .primed: return "You're primed. Make today count."
        case .balanced: return "Balanced day. Steady, quality work."
        case .easy: return "Go lighter today and protect recovery."
        case .rest: return "Recovery first. Today is for rebuilding."
        }
    }

    /// A banner only when the day itself calls for a caution.
    private func safetyBannerFor(_ readiness: ReadinessSnapshot) -> String? {
        if readiness.feel == .wornOut { return "Keep the effort easy today, and stop if anything hurts." }
        return !readiness.isStale && readiness.band == .rest
            ? "For a low-recovery day, keep the effort easy and stop if anything hurts." : nil
    }

    private static let trainingRules: Set<String> = [
        RuleIds.goodRecoveryGreenlight, RuleIds.lowRecovery, RuleIds.painDeload, RuleIds.staleDataFallback,
        RuleIds.concerningVitalEasy, RuleIds.feelCheckIn,
    ]

    /// The gentle habits a short plan is topped up with, in the order they are offered.
    private static let topUps: [(MetricType, SuggestedAction)] = [
        (MetricType.sleepPerformance, "morning-light"), (.dayStrain, "stretch-reset"), (.hrvRmssd, "breathing"),
        (.restingHeartRate, "hydrate"), (.sleepPerformance, "caffeine-cutoff"),
    ].compactMap { metric, key in
        ActionPlaybook.forMetric(metric).first { $0.key == key }.map { (metric, $0) }
    }
}

public final class RuleBasedRecommendationSource: RecommendationSource {
    /// Breaths a minute over the user's own baseline that put respiratory rate outside their usual.
    private static let respAboveUsual = 3.0
    /// Beats a minute over the user's own baseline that put resting heart rate outside their usual.
    private static let rhrAboveUsual = 10.0

    public init() {}

    public func recommend(readiness: ReadinessSnapshot, options: CoachingOptions) -> [DailyActivity] {
        var out: [DailyActivity] = []
        let day = readiness.dateEpochDay
        let avoid = options.constraints.avoid

        let referral = clinicianReferral(readiness, day)
        if let referral = referral { out.append(referral) }
        if options.painFlag { out.append(painDeload(day)) }
        // On a pain day the deload is the training guidance, and on a stale day the gentle fallback
        // is: no band-based session on top of either.
        if !options.painFlag && !readiness.isStale {
            if let feel = readiness.feel {
                out += feelSession(feel, day)
            } else if readiness.band == .rest || readiness.band == .easy {
                out += lowRecoveryBlock(day)
            } else if referral != nil {
                // A concerning vital takes even a primed day down to an easy walk.
                out.append(easyCheckInSession(day))
            } else if readiness.band == .primed && !avoid.contains(.strengthTraining) {
                out.append(greenlight(day))
            } else {
                out.append(balancedSession(day))
            }
        }
        // Right after the training block, so the cap's first pass reaches tonight's anchor early.
        if let bedtime = options.bedtime { out.append(sleepAnchor(bedtime, day, options.use24HourClock)) }

        if highStrainLowRecovery(readiness) { out.append(activeRecovery(day)) }
        if poorSleep(readiness) { out.append(sleepHygiene(day)) }
        if lowHrvTrend(readiness) { out.append(breathwork(day)) }
        if (readiness.rhrVsBaseline ?? 0) >= 5.0 { out.append(rhrCheckIn(readiness, day)) }
        if options.missedGoalYesterday { out.append(quickWin(day)) }
        if readiness.isStale { out.append(staleFallback(day)) }

        out.append(hydration(day))
        // After every rule card: a goal card shares its slug with the matching rule card, so the
        // cap's de-dupe keeps the rule version (and its reasoning) when both apply.
        if let goal = options.goalType, let card = goalFocus(goal, day) { out.append(card) }

        return out
            .filter { !(avoid.contains(.breathwork) && $0.category == .breathwork) }
            .map { avoid.contains(.morningSessions) ? awayFromMorning($0) : $0 }
    }

    // MARK: Rule predicates

    private func highStrainLowRecovery(_ r: ReadinessSnapshot) -> Bool {
        (r.dayStrainPrior ?? 0) >= 14.0 && (r.band == .rest || r.band == .easy)
    }

    private func poorSleep(_ r: ReadinessSnapshot) -> Bool {
        r.sleepPerformance.map { $0 < 70 } == true || (r.sleepDebtHours ?? 0) >= 1.5
    }

    private func lowHrvTrend(_ r: ReadinessSnapshot) -> Bool {
        guard let delta = r.hrvVsBaseline, let hrv = r.hrvMs else { return false }
        return delta <= -0.10 * (hrv - delta)
    }

    /// No morning workouts: optional movement cards move to midday; required ones keep their slot.
    private func awayFromMorning(_ a: DailyActivity) -> DailyActivity {
        guard a.priority != .required, movementCategories.contains(a.category), a.bestTimeOfDay == .morning else { return a }
        var moved = a
        moved.bestTimeOfDay = .midday
        return moved
    }

    // MARK: Activity builders

    /// The sessions a scored day of the same band gets, in words that claim no reading.
    private func feelSession(_ feel: DayFeel, _ day: Int) -> [DailyActivity] {
        (feel == .good ? [balancedSession(day)] : lowRecoveryBlock(day)).map { a in
            let why = feel == .good ? "You feel good, so a steady, moderate effort fits today."
                : a.category == .mobility ? "Gentle movement suits how you feel today." : a.whyItMatters
            return DailyActivity(
                id: a.id, title: a.title, category: a.category, priority: a.priority, whyItMatters: why, instructions: a.instructions,
                estimatedMinutes: a.estimatedMinutes, intensity: a.intensity, bestTimeOfDay: a.bestTimeOfDay,
                ruleId: RuleIds.feelCheckIn, safetyNote: a.safetyNote
            )
        }
    }

    private func lowRecoveryBlock(_ day: Int) -> [DailyActivity] {
        [
            activity(day, "mobility", "Loosen hips and shoulders", .mobility, .required, RuleIds.lowRecovery, .recoveryScore,
                     why: "Gentle movement suits a lower-recovery day.",
                     steps: ["Move your hips, ankles, upper back and shoulders.",
                             "Go slowly, and never force a stretch.", "Breathe easily throughout."],
                     minutes: 10, intensity: .easy, time: .morning,
                     note: "Keep it comfortable. Stop and rest if anything is painful."),
            activity(day, "zone2-walk", "Take an easy walk", .zone2, .recommended, RuleIds.lowRecovery, .recoveryScore,
                     why: "An easy walk keeps you moving without adding strain.",
                     steps: ["Walk at a pace where you could chat.", "Breathe through your nose if that feels easy.",
                             "Keep it easy from start to finish."],
                     minutes: 15, intensity: .easy, time: .midday,
                     note: "Skip hard training today, and make time for sleep tonight."),
        ]
    }

    private func balancedSession(_ day: Int) -> DailyActivity {
        activity(day, "zone2", "Steady cardio", .zone2, .recommended, RuleIds.goodRecoveryGreenlight, .recoveryScore,
                 why: "Your recovery suits a steady, moderate effort today.",
                 steps: ["Choose walking, cycling or rowing.", "Hold a pace where you can still talk.",
                         "Finish feeling like you could keep going."],
                 minutes: 25, intensity: .moderate, time: .afternoon)
    }

    /// The day's only session when a vital is outside the user's usual on a good-recovery day.
    private func easyCheckInSession(_ day: Int) -> DailyActivity {
        activity(day, "zone2-walk", "Take an easy walk", .zone2, .recommended, RuleIds.concerningVitalEasy, .recoveryScore,
                 why: "A reading is outside your usual range, so today stays easy.",
                 steps: ["Walk at a pace where you could chat.", "Keep it easy from start to finish.",
                         "Stop and rest if you feel unwell."],
                 minutes: 15, intensity: .easy, time: .midday,
                 note: "Skip hard training today and notice how you feel.")
    }

    private func greenlight(_ day: Int) -> DailyActivity {
        activity(day, "strength", "Strength session", .strength, .recommended, RuleIds.goodRecoveryGreenlight, .recoveryScore,
                 why: "Your recovery is high, so today suits a harder session.",
                 steps: ["Warm up for 5 minutes.", "Do 3 or 4 full-body lifts with good form.",
                         "End each set while you could still do 2 or 3 more."],
                 minutes: 35, intensity: .hard, time: .afternoon,
                 note: "Add weight gradually. Stop or scale back if your form slips or anything hurts.")
    }

    private func activeRecovery(_ day: Int) -> DailyActivity {
        activity(day, "stretch", "Stretch and reset", .mobility, .recommended, RuleIds.highStrainLowRecovery, .dayStrain,
                 why: "A gentle stretch gives you a lighter option today.",
                 steps: ["Stretch your whole body lightly.", "If you want more, take an easy walk.",
                         "Drink some water and have a snack."],
                 minutes: 10, intensity: .easy, time: .anytime)
    }

    private func sleepHygiene(_ day: Int) -> DailyActivity {
        activity(day, "winddown", "Wind down for sleep", .sleep, .recommended, RuleIds.poorSleep, .sleepPerformance,
                 why: "Recent sleep fell short of your need. A calm evening can help.",
                 steps: ["Dim your screens an hour before bed.", "Keep the room cool and dark.",
                         "Aim for your usual bedtime.", "Skip caffeine after early afternoon."],
                 minutes: 20, intensity: .rest, time: .evening)
    }

    // The HRV delta carries no count of prior nights, so the copy can't claim a personal usual.
    private func breathwork(_ day: Int) -> DailyActivity {
        activity(day, "breathing", "Breathe slowly", .breathwork, .recommended, RuleIds.lowHrvTrend, .hrvRmssd,
                 why: "Slow breathing gives you a few quiet minutes to wind down tonight.",
                 steps: ["Sit comfortably.", "Breathe in for 4 seconds and out for 6.",
                         "Repeat for 5 minutes and let your shoulders drop."],
                 minutes: 5, intensity: .rest, time: .evening)
    }

    private func rhrCheckIn(_ r: ReadinessSnapshot, _ day: Int) -> DailyActivity {
        activity(day, "hydrate-rest", "Drink water and take it easy", .hydration, .recommended, RuleIds.elevatedRhrTrend, .restingHeartRate,
                 why: !r.isStale && r.rhrBaselineDays >= SignalEngine.minBaselineDays
                    ? "Resting heart rate is above your usual, so ease off a little today."
                    : "Take a moment to check how you slept and how you feel today.",
                 steps: ["Drink a glass or two of water this morning.", "Keep any training easy today.",
                         "If you feel unwell, rest and notice how you feel."],
                 minutes: 5, intensity: .rest, time: .morning)
    }

    private func quickWin(_ day: Int) -> DailyActivity {
        activity(day, "quickwin", "Move for 5 minutes", .movement, .optional, RuleIds.missedGoal, nil,
                 why: "Five easy minutes is plenty to get going again.",
                 steps: ["Do anything light: a short walk, a stretch or a few easy moves.", "The only goal is to start."],
                 minutes: 5, intensity: .easy, time: .anytime)
    }

    private func painDeload(_ day: Int) -> DailyActivity {
        activity(day, "pain-deload", "Gentle, pain-free movement only", .recovery, .required, RuleIds.painDeload, nil,
                 why: "You flagged pain, so today is for gentle, comfortable movement.",
                 steps: ["Choose only pain-free ranges and light effort.", "Skip anything that aggravates the area."],
                 minutes: 10, intensity: .easy, time: .anytime,
                 note: "If pain is sharp, worsening, or persistent, consider seeing a qualified clinician.")
    }

    private func hydration(_ day: Int) -> DailyActivity {
        activity(day, "hydration", "Drink a glass of water", .hydration, .optional, RuleIds.hydrationBaseline, .recoveryScore,
                 why: "Staying hydrated supports how you feel through the day.",
                 steps: ["Drink a glass of water now.", "Keep water nearby and sip through the day."],
                 minutes: 1, intensity: .rest, time: .anytime)
    }

    /// Tonight's anchor: "In bed by 10:40 PM". The why says it is the user's own bedtime when it is,
    /// or names the night it plans for.
    private func sleepAnchor(_ bedtime: BedtimePlan, _ day: Int, _ use24HourClock: Bool) -> DailyActivity {
        let why: String
        if bedtime.fromUserBedtime {
            why = "Your own bedtime, from your plan settings. A steady bedtime is a good habit to keep."
        } else if let hours = bedtime.sleepHours {
            why = "Gives you about \(formatHoursMinutes(hours)) of sleep, your estimated need."
                + (bedtime.debtHours >= 0.25 ? " It already counts recent short nights." : "")
        } else {
            why = "A steady bedtime helps protect tomorrow's recovery."
        }
        return activity(day, "sleep-anchor", "In bed by \(clockTime(bedtime.lightsOutMinute, use24HourClock: use24HourClock))",
                        .sleep, .recommended, RuleIds.sleepAnchor, .sleepPerformance,
                        why: why,
                        steps: ["Start winding down at \(clockTime(bedtime.windDownMinute, use24HourClock: use24HourClock)).",
                                "Keep the room cool, dark, and quiet."],
                        minutes: 1, intensity: .rest, time: .evening)
    }

    /// One card for the user's primary goal, reusing the slug of the rule card with the same idea so
    /// the two de-duplicate. Fitness has no extra card: the day's session already is the work.
    private func goalFocus(_ goalType: GoalType, _ day: Int) -> DailyActivity? {
        guard let preset = GoalPreset.forGoalType(goalType) else { return nil }
        let lead = "Part of your \(preset.label) goal:"
        switch preset {
        case .sleepBetter:
            return activity(day, "winddown", "Wind down for sleep", .sleep, .recommended, RuleIds.goalFocus, .sleepPerformance,
                            why: "\(lead) a calm, regular end to the day.",
                            steps: ["Dim your screens 45 minutes before lights-out.", "Keep the room cool and dark.",
                                    "Keep to last night's bedtime, give or take 30 minutes."],
                            minutes: 20, intensity: .rest, time: .evening)
        case .feelSteadier:
            return activity(day, "breathing", "Breathe slowly", .breathwork, .recommended, RuleIds.goalFocus, .hrvRmssd,
                            why: "\(lead) slow breathing is a simple way to settle.",
                            steps: ["Sit comfortably.", "Breathe in for 4 seconds and out for 6.",
                                    "Repeat for 5 minutes and let your shoulders drop."],
                            minutes: 5, intensity: .rest, time: .evening)
        case .recoverWell:
            return activity(day, "mobility", "Loosen hips and shoulders", .mobility, .recommended, RuleIds.goalFocus, .recoveryScore,
                            why: "\(lead) easy movement without adding strain.",
                            steps: ["Move your hips, ankles, upper back and shoulders.", "Go slowly, and never force a stretch."],
                            minutes: 10, intensity: .easy, time: .morning,
                            note: "Keep it comfortable. Stop and rest if anything is painful.")
        case .getFitter:
            return nil
        }
    }

    private func staleFallback(_ day: Int) -> DailyActivity {
        activity(day, "connect-whoop", "Ease in with gentle movement", .mobility, .recommended, RuleIds.staleDataFallback, .recoveryScore,
                 why: "Here’s an easy option while you wait for a new cycle.",
                 steps: ["Move easily for 10 minutes.", "Stay within a comfortable range."],
                 minutes: 10, intensity: .easy, time: .anytime)
    }

    /// A non-diagnostic check-in when a vital moves well away from the user's own usual, never on an
    /// absolute value alone, and only once enough prior nights stand behind that usual.
    private func clinicianReferral(_ r: ReadinessSnapshot, _ day: Int) -> DailyActivity? {
        var respHigh = false
        if let rate = r.respiratoryRate, let baseline = r.respiratoryRateBaseline, r.rrBaselineDays >= SignalEngine.minBaselineDays {
            respHigh = rate - baseline >= Self.respAboveUsual
        }
        let rhrHigh = r.rhrBaselineDays >= SignalEngine.minBaselineDays && r.rhrVsBaseline.map { $0 >= Self.rhrAboveUsual } == true
        guard respHigh || rhrHigh else { return nil }
        // A carried-forward day still holds an earlier day's readings: never call them today's.
        let readings = r.isStale ? "your most recent readings" : "today's readings"
        return activity(day, "clinician", "Check in with how you feel", .recovery, .required, RuleIds.clinicianReferral,
                        respHigh ? .respiratoryRate : .restingHeartRate,
                        why: "One or more of \(readings) is outside your usual range. This is not a diagnosis, and one reading is not a conclusion.",
                        steps: ["Notice how you feel today: energy, sleep, anything unusual.",
                                "Rest and take it easy today.",
                                "If readings stay unusual or you have symptoms, consider consulting a qualified clinician."],
                        minutes: 2, intensity: .rest, time: .morning,
                        note: "Spartan does not diagnose. For medical concerns, contact a qualified clinician.")
    }

    private func activity(
        _ day: Int, _ slug: String, _ title: String, _ category: ActivityCategory,
        _ priority: ActivityPriority, _ ruleId: String, _ metric: MetricType?,
        why: String, steps: [String], minutes: Int, intensity: Intensity,
        time: TimeOfDay, note: String? = nil
    ) -> DailyActivity {
        DailyActivity(
            id: "\(day):\(slug)", title: title, category: category, priority: priority,
            whyItMatters: why, relatedMetric: metric, instructions: steps,
            estimatedMinutes: minutes, intensity: intensity, bestTimeOfDay: time,
            ruleId: ruleId, safetyNote: note
        )
    }
}
