import Foundation

/// Whose readings a plan was built from.
public enum ReadingSource: String, Codable, CaseIterable {
    case none = "NONE"
    case sample = "SAMPLE"
    case imported = "IMPORT"
}

/// Everything Spartan keeps besides the imported readings. A field added after the first release must
/// be optional, or files saved before it will not open.
struct SpartanState: Codable, Equatable {
    struct DayPlan: Codable, Equatable {
        var activities: [DailyActivity] = []
        var source: ReadingSource?
    }

    struct Feel: Codable, Equatable {
        let day: Int
        let feel: DayFeel
    }

    var onboarded = false
    var sampleData = false
    var days: [Int: DayPlan] = [:]
    var feel: Feel?
    var workouts: [WorkoutLog] = []
    var goals: [Goal] = []
    var constraints = PlanConstraints()
    var lastGoalReviewDay: Int?
    var remindersOn = false
    var remindersOfferSettled = false
    var revealPlayedDay: Int?
}

/// The readings from the person's own WHOOP files.
struct ImportedData: Codable, Equatable {
    var cycles: [WhoopCycleRecord] = []
    var workouts: [WhoopWorkoutRecord] = []
}

/// When files last came in, and the newest day they hold. Two facts that are never merged.
public struct ImportInfo: Equatable {
    public let importedAtMillis: Int
    public let lastDay: Int
    public let days: Int

    public init(importedAtMillis: Int, lastDay: Int, days: Int) {
        self.importedAtMillis = importedAtMillis
        self.lastDay = lastDay
        self.days = days
    }
}

public struct ImportSummary: Equatable {
    public let days: Int
    public let workouts: Int
    public let journalDays: Int
    public let firstDay: Int
    public let lastDay: Int
    public let skippedFiles: [String]

    public init(days: Int, workouts: Int, journalDays: Int, firstDay: Int, lastDay: Int, skippedFiles: [String]) {
        self.days = days
        self.workouts = workouts
        self.journalDays = journalDays
        self.firstDay = firstDay
        self.lastDay = lastDay
        self.skippedFiles = skippedFiles
    }
}

/// Everything Today, Insights and the reminders say about one day, worked out together so that no two
/// screens can disagree.
public struct Today: Equatable {
    public let day: Int
    public let source: ReadingSource
    public let activities: [DailyActivity]
    public let verdict: MorningVerdict
    public let why: WhyToday
    public let signals: [Signal]
    /// `signals` without days that are not over: today's strain and energy are still adding up.
    public let shownSignals: [Signal]
    public let readings: [MetricReading]
    public let bedtime: BedtimePlan?
    public let strainTarget: StrainZone?
    public let safetyBanner: String?
    /// The answer today's plan was built from, on a day without a score.
    public let feel: DayFeel?
    public let planHasCheckIn: Bool
    public let sleptHours: Double?
    public let sleepNeedHours: Double?
    public let weekdayEffects: [WeekdayEffect]
    public let newestNight: WhoopSnapshot?

    public static func newestWholeDay(_ metric: MetricType, _ day: Int) -> Int {
        metric == .dayStrain || metric == .energyKcal ? day - 1 : day
    }
}

/// The person's data and every change to it: what Android spreads over its repository, preferences and
/// `DailyPlanSync`. Nothing here draws, notifies or goes online. Each change is on disk before it shows.
public final class SpartanStore {
    private static let stateFile = "spartan.json"
    private static let importFile = "whoop.json"

    private let files: SpartanFiles
    private let now: () -> Date
    private let use24HourClock: () -> Bool
    private var state: SpartanState
    private var imported: ImportedData
    public private(set) var today: Today

    /// Throws when saved data is there and cannot be read.
    public init(files: SpartanFiles = .standard(), now: @escaping () -> Date = Date.init, use24HourClock: @escaping () -> Bool = { false }) throws {
        self.files = files
        self.now = now
        self.use24HourClock = use24HourClock
        state = try files.read(SpartanState.self, Self.stateFile) ?? SpartanState()
        imported = try files.read(ImportedData.self, Self.importFile) ?? ImportedData()
        today = Self.empty(localEpochDay(now()))
        try sync()
    }

    public var day: Int { localEpochDay(now()) }
    private var nowMillis: Int { Int(now().timeIntervalSince1970 * 1000) }

    /// Saves the change, then shows it. When it cannot be saved nothing changes.
    private func change(_ edit: (inout SpartanState) -> Void) throws {
        var next = state
        edit(&next)
        try commit(next)
    }

    private func commit(_ edited: SpartanState) throws {
        var next = edited
        // Midnight passed since the last plan: the new day is never shown without one.
        if day != today.day { try plan(&next, replan: false) }
        if next != state {
            try files.write(next, Self.stateFile)
            state = next
        }
        today = view(next)
    }

    // MARK: - The day

    /// Re-reads the clock and brings today's plan up to date. A saved plan is kept, except a holding
    /// plan once today's score is in, or any plan after its data changed (`replan`).
    public func sync(replan: Bool = false) throws {
        var next = state
        try plan(&next, replan: replan)
        try commit(next)
    }

    private func plan(_ s: inout SpartanState, replan: Bool, imported: ImportedData? = nil) throws {
        let day = self.day
        wakeSnoozed(&s)
        let (snapshots, source) = snapshots(s, imported ?? self.imported)
        let saved = s.days[day]?.activities ?? []
        let previous = s.days[day]?.source
        let pain = DayPlanner.hasRecentPain(s.workouts, day: day)
        let goal = s.goals.first { $0.status == .active }?.type
        let clock = use24HourClock()

        func felt() -> DayPlanner.Day? {
            guard !pain, let answer = s.feel, answer.day == day else { return nil }
            return DayPlanner.build(from: answer.feel, day: day, latest: snapshots.last, goalType: goal, constraints: s.constraints, use24HourClock: clock)
        }

        guard let built = DayPlanner.build(snapshots: snapshots, day: day, pain: pain, goalType: goal, constraints: s.constraints, use24HourClock: clock) else {
            // No readings. Suggestions made from readings no longer in use go, and what was done stays.
            if pain {
                if !saved.contains(where: { $0.ruleId == RuleIds.painDeload }) {
                    reseed(&s, day, DayPlanner.painOnly(day: day, constraints: s.constraints))
                }
            } else if let plan = felt()?.plan {
                if replan || (previous != nil && previous != ReadingSource.none) { reseed(&s, day, plan.activities) } else { seed(&s, day, plan.activities) }
            } else {
                clearOpen(&s, day)
            }
            s.days[day, default: .init()].source = ReadingSource.none
            return
        }

        let scored = !built.readiness.isStale && built.readiness.recoveryScore != nil
        // A score settles the day, so the answer it replaces must not come back later.
        if scored { s.feel = nil }
        // A check-in for an unusual reading comes before the answer too.
        let plan = (scored || built.plan.activities.isGentlePlan ? nil : felt()?.plan) ?? built.plan
        let replaces = replan || (previous != nil && previous != source)
            || DayPlanner.replacesHoldingPlan(saved: saved, readiness: built.readiness, plan: plan)
            || (pain && (needsDeload(saved) || needsRestOfPlan(saved, plan)))
        if replaces { reseed(&s, day, plan.activities) } else { seed(&s, day, plan.activities) }
        s.days[day, default: .init()].source = source
    }

    private func needsDeload(_ saved: [DailyActivity]) -> Bool { !saved.contains { $0.ruleId == RuleIds.painDeload } }

    /// The pain guidance can be saved before the first reading. It is not a whole plan.
    private func needsRestOfPlan(_ saved: [DailyActivity], _ plan: DailyPlan) -> Bool {
        saved.allSatisfy { $0.ruleId == RuleIds.painDeload || $0.ruleId == ActionPlaybook.userAddedRule || $0.status == .done }
            && plan.activities.contains { next in !saved.contains { $0.id == next.id } }
    }

    private func snapshots(_ s: SpartanState, _ imported: ImportedData) -> ([WhoopSnapshot], ReadingSource) {
        if !imported.cycles.isEmpty { return (imported.cycles.suffix(7).map { $0.toSnapshot() }, .imported) }
        if s.sampleData { return (MockWhoopClient(today: day).fetchRecentDays(days: 7), .sample) }
        return ([], ReadingSource.none)
    }

    private func wakeSnoozed(_ s: inout SpartanState) {
        edit(&s, day) { a in
            guard a.status == .snoozed, let until = a.snoozedUntilMillis, until <= nowMillis else { return }
            a.status = .planned
            a.snoozedUntilMillis = nil
        }
    }

    private func edit(_ s: inout SpartanState, _ day: Int, _ change: (inout DailyActivity) -> Void) {
        guard var plan = s.days[day] else { return }
        for i in plan.activities.indices { change(&plan.activities[i]) }
        s.days[day] = plan
    }

    private func seed(_ s: inout SpartanState, _ day: Int, _ plan: [DailyActivity]) {
        let saved = s.days[day]?.activities ?? []
        if saved.contains(where: { $0.ruleId != ActionPlaybook.userAddedRule }) { return }
        insert(&s, day, plan)
    }

    /// Replaces the day's open suggestions. What was done, what the person added, and a pain day's
    /// guidance as they left it all stay.
    private func reseed(_ s: inout SpartanState, _ day: Int, _ plan: [DailyActivity]) {
        clearOpen(&s, day, keepPain: plan.contains { $0.ruleId == RuleIds.painDeload })
        insert(&s, day, plan)
    }

    private func clearOpen(_ s: inout SpartanState, _ day: Int, keepPain: Bool = true) {
        s.days[day]?.activities.removeAll {
            $0.status != .done && $0.ruleId != ActionPlaybook.userAddedRule && !(keepPain && $0.ruleId == RuleIds.painDeload)
        }
    }

    private func insert(_ s: inout SpartanState, _ day: Int, _ plan: [DailyActivity]) {
        var saved = s.days[day, default: .init()]
        saved.activities += plan.filter { next in !saved.activities.contains { $0.id == next.id } }
        s.days[day] = saved
    }

    // MARK: - What the screens show

    private static func empty(_ day: Int) -> Today {
        let verdict = MorningVerdict.pending(reason: .noData, lastCycleEpochDay: nil)
        return Today(
            day: day, source: ReadingSource.none, activities: [], verdict: verdict,
            why: WhyTodayEngine.explain(readiness: nil, verdict: verdict, plan: nil, signals: [], sleptHours: nil, sleepNeedHours: nil),
            signals: [], shownSignals: [], readings: [], bedtime: nil, strainTarget: nil, safetyBanner: nil, feel: nil, planHasCheckIn: false,
            sleptHours: nil, sleepNeedHours: nil, weekdayEffects: [], newestNight: nil
        )
    }

    private func view(_ s: SpartanState) -> Today {
        let day = self.day
        let (recent, source) = snapshots(s, imported)
        let pain = DayPlanner.hasRecentPain(s.workouts, day: day)
        let goal = s.goals.first { $0.status == .active }?.type
        let clock = use24HourClock()
        let built = DayPlanner.build(snapshots: recent, day: day, pain: pain, goalType: goal, constraints: s.constraints, use24HourClock: clock)
        let scored = built.map { !$0.readiness.isStale && $0.readiness.recoveryScore != nil } ?? false
        let felt = pain || scored || built?.plan.activities.isGentlePlan == true ? nil : s.feel.flatMap { answer in
            answer.day == day ? DayPlanner.build(from: answer.feel, day: day, latest: recent.last, goalType: goal, constraints: s.constraints, use24HourClock: clock) : nil
        }
        let plan = (felt ?? built)?.plan
        let all = source == .imported ? imported.cycles.map { $0.toSnapshot() } : recent
        let readings = all.filter { $0.dateEpochDay <= day }.flatMap { $0.readings }
        let signals = SignalEngine.signals(readings)
        let night = DayPlanner.lastNight(recent.last, day: day)
        let need = SleepNeed.forSnapshot(night)
        let verdict = VerdictEngine.verdict(built?.readiness, strainTarget: plan?.strainTarget)
        return Today(
            day: day, source: source, activities: s.days[day]?.activities ?? [], verdict: verdict,
            why: WhyTodayEngine.explain(readiness: built?.readiness, verdict: verdict, plan: plan, signals: signals,
                                        sleptHours: night?.sleepDurationHours, sleepNeedHours: need),
            signals: signals, shownSignals: SignalEngine.signals(readings.filter { $0.recordedAtEpochDay <= Today.newestWholeDay($0.type, day) }), readings: readings, bedtime: (felt ?? built)?.bedtime ?? DayPlanner.tonight(nil, s.constraints),
            strainTarget: plan?.strainTarget, safetyBanner: plan?.safetyBanner, feel: felt?.plan.feel,
            planHasCheckIn: plan?.activities.contains { $0.ruleId == RuleIds.clinicianReferral } ?? false,
            sleptHours: night?.sleepDurationHours, sleepNeedHours: need,
            weekdayEffects: source == .imported ? StressPatterns.weekdayEffects(all) : [], newestNight: source == .imported ? recent.last : nil
        )
    }

    // MARK: - Steps

    public func complete(_ id: String) throws { try set(id, .done, completedAt: nowMillis) }
    public func uncomplete(_ id: String) throws { try set(id, .planned) }
    public func skip(_ id: String) throws { try set(id, .skipped) }

    @discardableResult
    public func snooze(_ id: String, minutes: Int = 60) throws -> Int {
        let until = nowMillis + minutes * 60_000
        try set(id, .snoozed, snoozedUntil: until)
        return until
    }

    private func set(_ id: String, _ status: ActivityStatus, completedAt: Int? = nil, snoozedUntil: Int? = nil) throws {
        try change { s in
            edit(&s, today.day) { a in
                guard a.id == id else { return }
                a.status = status
                a.completedAtMillis = completedAt
                a.snoozedUntilMillis = snoozedUntil
                a.scheduledEpochMinute = nil
            }
        }
    }

    /// Puts a step back exactly as it was before the last change to it.
    public func restore(_ activity: DailyActivity) throws {
        try change { s in edit(&s, today.day) { if $0.id == activity.id { $0 = activity } } }
    }

    /// Adds a suggested step. Returns its id, or nil when today already has it.
    @discardableResult
    public func add(_ action: SuggestedAction, metric: MetricType) throws -> String? {
        if ActionPlaybook.isPlanned(action, today: today.activities) { return nil }
        let activity = ActionPlaybook.toActivity(action, metric: metric, dayEpoch: today.day)
        try change { insert(&$0, today.day, [activity]) }
        return activity.id
    }

    public func remove(_ id: String) throws {
        try change { $0.days[today.day]?.activities.removeAll { $0.id == id } }
    }

    // MARK: - How the day feels, and how a session went

    public func answer(_ feel: DayFeel) throws {
        var next = state
        next.feel = .init(day: day, feel: feel)
        try plan(&next, replan: true)
        try commit(next)
    }

    /// Pain eases today's plan at once, and stays in it for three days.
    public func log(_ activity: DailyActivity, minutes: Int, effort: Int, pain: Bool) throws {
        var next = state
        next.workouts.append(WorkoutLog(
            type: Self.workoutType(activity.category), completedAtEpochDay: day, plannedMinutes: activity.estimatedMinutes,
            completedMinutes: min(max(minutes, 1), 300), rpe: min(max(effort, 1), 10), painFlag: pain
        ))
        if pain { try plan(&next, replan: false) }
        try commit(next)
    }

    /// Whether saving how `activity` went would add a second session to one already logged today.
    public func alreadyLogged(_ activity: DailyActivity) -> Bool {
        let type = Self.workoutType(activity.category)
        let logged = state.workouts.filter { $0.completedAtEpochDay == today.day && $0.type == type }.count
        let others = today.activities.filter {
            $0.id != activity.id && $0.status == .done && Self.debriefed.contains($0.category) && Self.workoutType($0.category) == type
        }.count
        return logged > others
    }

    /// A step in one of these asks how it went once it is checked off.
    public static let debriefed: Set<ActivityCategory> = [.zone2, .strength, .mobility, .movement]

    public static func workoutType(_ category: ActivityCategory) -> WorkoutType {
        switch category {
        case .strength: return .strength
        case .mobility, .recovery: return .mobility
        default: return .zone2
        }
    }

    // MARK: - Progress and the goal

    /// The last seven days, oldest first: did each hold a completed step?
    public var activeDays: [Bool] {
        ((today.day - 6)...today.day).map { state.days[$0]?.activities.contains { $0.status == .done } ?? false }
    }

    public var activeGoal: Goal? { state.goals.first { $0.status == .active } }
    public var pausedGoal: Goal? { state.goals.last { $0.status == .paused } }
    public var constraints: PlanConstraints { state.constraints }
    public var weeklyReviewDue: Bool {
        GoalPlanning.isWeeklyReviewDue(activeGoal, lastReviewEpochDay: state.lastGoalReviewDay, todayEpochDay: today.day)
    }

    public var reminders: [PlannedReminder] { ReminderPlan.reminders(on: state.remindersOn, today: today, now: now()) }

    /// The person's own readings. The sample is nobody's average.
    private var ownReadings: [MetricReading] { today.source == .imported ? today.readings : [] }

    public var goalBaselines: GoalBaselines {
        GoalPlanning.baselines(readings: ownReadings, logs: state.workouts,
                               calmSessionsLast28Days: calmSessions(days: 28), todayEpochDay: today.day)
    }

    private func calmSessions(days: Int) -> Int {
        checkOffs([.breathwork], days: days).values.reduce(0, +)
    }

    private func checkOffs(_ categories: Set<ActivityCategory>, days: Int) -> [Int: Int] {
        Dictionary(uniqueKeysWithValues: ((today.day - days + 1)...today.day).map { day in
            (day, (state.days[day]?.activities ?? []).filter {
                $0.status == .done && categories.contains($0.category) && $0.ruleId != RuleIds.sleepAnchor && $0.ruleId != RuleIds.clinicianReferral
            }.count)
        })
    }

    /// A debriefed session is both checked off and logged, so each day counts the larger of the two.
    private func sessions(_ categories: Set<ActivityCategory>, _ types: Set<WorkoutType>) -> Int {
        checkOffs(categories, days: 7).reduce(0) { sum, entry in
            sum + max(entry.value, state.workouts.filter { $0.completedAtEpochDay == entry.key && types.contains($0.type) }.count)
        }
    }

    public var goalProgress: GoalProgress? {
        guard let goal = activeGoal else { return nil }
        return GoalEngine.progress(
            goal, readings: Self.comparable(goal, ownReadings, today: today.day), todayEpochDay: today.day,
            breathworkThisWeek: calmSessions(days: 7),
            trainingSessionsThisWeek: sessions([.zone2, .strength], [.zone2, .strength]),
            recoverySessionsThisWeek: sessions([.mobility, .recovery, .sleep], [.mobility])
        )
    }

    /// A week's average can differ from the starting average on day one. That is no change since the
    /// goal began, so readings count only once there is a newer day of the goal's own metric.
    private static func comparable(_ goal: Goal, _ readings: [MetricReading], today: Int) -> [MetricReading] {
        guard goal.baselineValue != nil, today > goal.startEpochDay else { return [] }
        let metric = GoalEngine.metricFor(goal.type)
        let later = Set(readings.filter { $0.type == metric && $0.recordedAtEpochDay > goal.startEpochDay && $0.recordedAtEpochDay <= today }.map { $0.recordedAtEpochDay })
        let started = GoalEngine.baselineFor(goal.type, readings: readings, todayEpochDay: goal.startEpochDay) != nil
        return later.count >= (started ? 1 : 2) ? readings : []
    }

    /// Starts one goal in place of any other. Returns why its target was made safer, if it was.
    @discardableResult
    public func start(_ draft: GoalDraft, constraints: PlanConstraints) throws -> String? {
        let requested = Goal(
            id: UUID().uuidString, type: draft.preset.goalType, targetValue: draft.targetValue,
            baselineValue: GoalEngine.baselineFor(draft.preset.goalType, readings: ownReadings, todayEpochDay: today.day),
            startEpochDay: today.day, targetEpochDay: today.day + draft.weeks * 7
        )
        let goal: Goal
        var why: String?
        switch GoalEngine.validate(requested) {
        case .ok(let valid): goal = valid
        case .adjusted(let adjusted, let reason): (goal, why) = (adjusted, reason)
        case .invalid(let reason): return reason
        }
        try change { s in
            for i in s.goals.indices where s.goals[i].status == .active || s.goals[i].status == .paused { s.goals[i].status = .abandoned }
            s.goals.append(goal)
            s.constraints = constraints
            s.lastGoalReviewDay = today.day
        }
        return why
    }

    public func setGoal(_ id: String, _ status: GoalStatus) throws {
        try change { s in
            guard s.goals.contains(where: { $0.id == id }) else { return }
            for i in s.goals.indices {
                if s.goals[i].id == id { s.goals[i].status = status } else if status == .active, s.goals[i].status == .active { s.goals[i].status = .abandoned }
            }
            if status != .abandoned { s.lastGoalReviewDay = today.day }
        }
    }

    public func keepGoal() throws { try change { $0.lastGoalReviewDay = today.day } }
    public func save(_ constraints: PlanConstraints) throws { try change { $0.constraints = constraints } }

    // MARK: - WHOOP files

    public var importInfo: ImportInfo? {
        guard let last = imported.cycles.last else { return nil }
        return ImportInfo(importedAtMillis: imported.cycles.map { $0.importedAtMillis }.max() ?? 0, lastDay: last.dateEpochDay, days: imported.cycles.count)
    }

    /// Adds staged files to what is saved: a newer value wins, and earlier days stay.
    public func add(_ staged: WhoopCsvReader.Staged) throws -> ImportSummary {
        var next = imported
        var cycles = Dictionary(uniqueKeysWithValues: next.cycles.map { ($0.dateEpochDay, $0) })
        for cycle in staged.data.cycles { cycles[cycle.dateEpochDay] = cycle.withEarlierFields(cycles[cycle.dateEpochDay]) }
        next.cycles = cycles.values.sorted { $0.dateEpochDay < $1.dateEpochDay }
        var workouts = Dictionary(next.workouts.map { ($0.id, $0) }, uniquingKeysWith: { $1 })
        for workout in staged.data.workouts { workouts[workout.id] = workout }
        next.workouts = workouts.values.sorted { ($0.dateEpochDay, $0.startMinuteOfDay ?? 0, $0.id) < ($1.dateEpochDay, $1.startMinuteOfDay ?? 0, $1.id) }
        try replaceImport(next)

        let days = staged.data.cycles.map { $0.dateEpochDay } + staged.data.workouts.map { $0.dateEpochDay }
        return ImportSummary(
            days: staged.data.cycles.count, workouts: staged.data.workouts.count,
            journalDays: staged.data.cycles.filter { $0.journalCaffeine != nil || $0.journalAlcohol != nil || $0.journalLateMeal != nil }.count,
            firstDay: days.min() ?? day, lastDay: days.max() ?? day, skippedFiles: staged.skippedFiles
        )
    }

    /// Workouts count too: they are kept without changing the plan, so they must be removable.
    public var hasImport: Bool { !imported.cycles.isEmpty || !imported.workouts.isEmpty }

    public func removeImport() throws { try replaceImport(ImportedData()) }

    private func replaceImport(_ next: ImportedData) throws {
        let before = imported
        try files.write(next, Self.importFile)
        imported = next
        do {
            var s = state
            // The person's own readings always take the place of the sample. Workouts alone plan nothing.
            if !next.cycles.isEmpty { s.sampleData = false }
            try plan(&s, replan: true)
            try commit(s)
        } catch {
            imported = before
            try? files.write(before, Self.importFile)
            throw error
        }
    }

    public var usesSample: Bool { today.source == .sample }

    public func useSample(_ on: Bool) throws {
        var next = state
        next.sampleData = on
        try plan(&next, replan: true)
        try commit(next)
    }

    // MARK: - Settings

    public var onboarded: Bool { state.onboarded }
    public var remindersOn: Bool { state.remindersOn }
    /// Offered once a plan is on screen, and never again once answered.
    public var offersReminders: Bool { !state.remindersOfferSettled && !state.remindersOn && !today.activities.isEmpty }
    public var revealPlayedDay: Int? { state.revealPlayedDay }

    public func finishWelcome(sample: Bool) throws {
        var next = state
        next.onboarded = true
        next.sampleData = sample
        try plan(&next, replan: true)
        try commit(next)
    }

    public func setReminders(_ on: Bool) throws {
        try change {
            $0.remindersOn = on
            $0.remindersOfferSettled = true
        }
    }

    public func markRevealPlayed(_ day: Int) throws { try change { $0.revealPlayedDay = day } }

    // MARK: - Taking it out, and deleting it

    /// Every record Spartan holds, as plain text. The sample is made up, so it is left out.
    public func export() -> String {
        LocalExport.format(state, imported)
    }

    /// Deletes everything, and starts again as on the first day.
    public func deleteEverything() throws {
        try files.erase()
        state = SpartanState()
        imported = ImportedData()
        today = view(state)
    }
}
