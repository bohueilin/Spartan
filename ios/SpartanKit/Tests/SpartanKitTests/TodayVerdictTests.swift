import XCTest
@testable import SpartanKit

/// Port of Android's `TodayVerdictTest`: zones, today's answer, and the words that explain it.
final class TodayVerdictTests: XCTestCase {
    private let day = 20_000
    private let engine = CoachingEngine()
    private let safety = SafetyEngine()

    private func signal(_ metric: MetricType, _ position: SignalPosition) -> Signal {
        Signal(metric: metric, latest: 60, history: [60], normalLow: 55, normalHigh: 65, position: position)
    }

    private func ready(_ score: Int, previous: Int? = nil) -> MorningVerdict {
        .ready(ReadyVerdict(cycleEpochDay: day, recoveryScore: score, zone: .of(score), band: .fromRecovery(score), previousRecoveryScore: previous, strainTarget: nil))
    }

    private func plan(_ target: StrainZone?) -> DailyPlan {
        DailyPlan(dateEpochDay: day, headline: "h", band: .balanced, activities: [], strainTarget: target)
    }

    private func explain(_ readiness: ReadinessSnapshot?, _ verdict: MorningVerdict, plan: DailyPlan? = nil,
                         signals: [Signal] = [], slept: Double? = nil, need: Double? = nil) -> WhyToday {
        let why = WhyTodayEngine.explain(readiness: readiness, verdict: verdict, plan: plan, signals: signals, sleptHours: slept, sleepNeedHours: need)
        for line in [why.summary, why.conclusion] + why.reasons {
            XCTAssertTrue(safety.validateCopy(line), line)
            XCTAssertFalse(line.lowercased().contains("because"), line)
        }
        return why
    }

    private func explain(_ verdict: MorningVerdict, plan: DailyPlan? = nil, signals: [Signal] = []) -> WhyToday {
        explain(nil, verdict, plan: plan, signals: signals)
    }

    private func carried(daysAgo: Int, score: Int? = 72) -> ReadinessSnapshot {
        DayPlanner.carryForward(.from(today: WhoopSnapshot(dateEpochDay: day - daysAgo, recoveryScore: score)), to: day)
    }

    func testZonesUseWhoopsBands() {
        for (score, zone) in [(100, RecoveryZone.green), (67, .green), (66, .yellow), (34, .yellow), (33, .red), (0, .red), (140, .green), (-5, .red)] {
            XCTAssertEqual(zone, RecoveryZone.of(score), "\(score)")
        }
        for (strain, zone) in [(0, StrainZone.light), (9.9, .light), (10, .moderate), (13.9, .moderate), (14, .high), (17.9, .high), (18, .allOut), (30, .allOut), (-2, .light), (.nan, .light)] {
            XCTAssertEqual(zone, StrainZone.of(strain), "\(strain)")
        }
    }

    func testHoursAndMinutesRoundToTheNearestMinute() {
        for (hours, text) in [(7.6667, "7h 40m"), (7.0833, "7h 05m"), (8, "8h"), (7.9999, "8h"), (0.75, "45m"), (0, "0m"), (-1.5, "0m"), (Double.nan, "0m")] {
            XCTAssertEqual(text, formatHoursMinutes(hours))
        }
    }

    func testAScoreIsOnlyEverTodays() {
        XCTAssertEqual(.pending(reason: .noData, lastCycleEpochDay: nil), VerdictEngine.verdict(nil, strainTarget: .high))
        XCTAssertEqual(.pending(reason: .syncFailed, lastCycleEpochDay: nil), VerdictEngine.verdict(nil, strainTarget: nil, syncFailed: true))
        let unscored = ReadinessSnapshot.from(today: WhoopSnapshot(dateEpochDay: day))
        XCTAssertEqual(.pending(reason: .noCompletedCycle, lastCycleEpochDay: day), VerdictEngine.verdict(unscored, strainTarget: .high))
        // Yesterday's 72% is never presented as today's, and an old blank cycle is old, not "not yet today".
        XCTAssertEqual(.pending(reason: .stale, lastCycleEpochDay: day - 1), VerdictEngine.verdict(carried(daysAgo: 1), strainTarget: nil))
        XCTAssertEqual(.pending(reason: .stale, lastCycleEpochDay: day - 3), VerdictEngine.verdict(carried(daysAgo: 3, score: nil), strainTarget: nil))
        let unmarked = ReadinessSnapshot(dateEpochDay: day, recoveryScore: 80, cycleEpochDay: day - 1)
        XCTAssertEqual(.pending(reason: .stale, lastCycleEpochDay: day - 1), VerdictEngine.verdict(unmarked, strainTarget: .high))
    }

    func testHeadlineFollowsTheBandAndTurnsGentleOnPainAndCheckInDays() {
        for (score, headline) in [(80, VerdictHeadline.bigDay), (60, .steady), (40, .easier), (20, .recovery)] {
            XCTAssertEqual(headline, VerdictEngine.headline(.fromRecovery(score), activities: []))
        }
        func headline(_ r: ReadinessSnapshot, pain: Bool = false) -> VerdictHeadline {
            VerdictEngine.headline(r.band, activities: engine.buildPlan(readiness: r, options: CoachingOptions(painFlag: pain)).activities)
        }
        func primed(nights: Int) -> ReadinessSnapshot {
            ReadinessSnapshot(dateEpochDay: day, recoveryScore: 80, respiratoryRate: 18, respiratoryRateBaseline: 14, band: .primed, rrBaselineDays: nights)
        }
        XCTAssertEqual(.gentle, headline(ReadinessSnapshot(dateEpochDay: day, recoveryScore: 80, band: .primed), pain: true))
        XCTAssertEqual(.gentle, headline(primed(nights: 7)))
        // Under five nights there is no "usual" yet, so no check-in day either.
        XCTAssertEqual(.bigDay, headline(primed(nights: 4)))
    }

    func testWhyTodayReadsAsOneShortExplanation() {
        let readiness = ReadinessSnapshot.from(
            today: WhoopSnapshot(dateEpochDay: day, recoveryScore: 72, sleepPerformance: 94, sleepDurationHours: 7.6667),
            history: [WhoopSnapshot(dateEpochDay: day - 1, recoveryScore: 58, dayStrain: 15.1)]
        )
        let plan = engine.buildPlan(readiness: readiness)
        let why = explain(readiness, VerdictEngine.verdict(readiness, strainTarget: plan.strainTarget), plan: plan,
                          signals: [signal(.hrvRmssd, .within), signal(.restingHeartRate, .within)], slept: 7.6667, need: 8 + 10.0 / 60)
        XCTAssertEqual("Green · 72% — up from 58% yesterday", why.summary)
        XCTAssertEqual(["Sleep was 7h 40m of about 8h 10m needed.", "HRV is near your usual.", "Yesterday's strain was 15.1 (High)."], why.reasons)
        XCTAssertEqual("Yesterday's strain was 15.1 (High).", why.strain)
        XCTAssertEqual("So today leans into training, with bedtime held to protect tomorrow.", why.conclusion)
        XCTAssertEqual("Yellow · 45% — down from 58% yesterday", explain(ready(45, previous: 58)).summary)
        XCTAssertEqual("Green · 72% — same as yesterday", explain(ready(72, previous: 72)).summary)
        XCTAssertEqual("Red · 20%", explain(ready(20)).summary)
    }

    func testReadingsAreOnlyComparedWithTheUsersUsual() {
        func reasons(_ metric: MetricType, _ position: SignalPosition) -> [String] {
            explain(ready(72), signals: [signal(metric, position)]).reasons
        }
        XCTAssertEqual(["HRV is above your usual."], reasons(.hrvRmssd, .above))
        XCTAssertEqual(["HRV is below your usual."], reasons(.hrvRmssd, .below))
        XCTAssertEqual(["Spartan is still learning your usual HRV."], reasons(.hrvRmssd, .learning))
        XCTAssertEqual(["Resting heart rate is above your usual."], reasons(.restingHeartRate, .above))
        XCTAssertTrue(reasons(.restingHeartRate, .within).isEmpty)
        XCTAssertEqual(["Respiratory rate is above your usual."], reasons(.respiratoryRate, .above))
        XCTAssertTrue(reasons(.respiratoryRate, .below).isEmpty)
    }

    func testNothingIsCalledYesterdayAfterADayWithoutTheStrap() {
        let gap = ReadinessSnapshot.from(today: WhoopSnapshot(dateEpochDay: day, recoveryScore: 70),
                                         history: [WhoopSnapshot(dateEpochDay: day - 2, recoveryScore: 58, dayStrain: 13)])
        let why = explain(gap, VerdictEngine.verdict(gap, strainTarget: nil))
        XCTAssertEqual("Green · 70%", why.summary)
        XCTAssertEqual(["Your last recorded strain was 13.0 (Moderate)."], why.reasons)
    }

    func testTheConclusionFollowsThePlanAndPain() {
        XCTAssertEqual("So today holds steady: moderate effort and a protected bedtime.", explain(ready(72), plan: plan(.moderate)).conclusion)
        XCTAssertEqual("So today is lighter. Rest is part of the plan.", explain(ready(72), plan: plan(.light)).conclusion)
        XCTAssertEqual("So today keeps things steady.", explain(ready(72), plan: plan(nil)).conclusion)
        let readiness = ReadinessSnapshot(dateEpochDay: day, recoveryScore: 80, band: .primed)
        let pain = engine.buildPlan(readiness: readiness, options: CoachingOptions(painFlag: true))
        XCTAssertEqual("You flagged pain recently, so today stays gentle. Stop anything that hurts.", explain(readiness, ready(80), plan: pain).conclusion)
    }

    func testAnOlderDayNeverQuotesItsScore() {
        func why(_ ago: Int) -> WhyToday {
            let r = carried(daysAgo: ago)
            return explain(r, VerdictEngine.verdict(r, strainTarget: nil), plan: engine.buildPlan(readiness: r), signals: [signal(.hrvRmssd, .within)], slept: 7.5, need: 8)
        }
        XCTAssertEqual("Plan pending — your newest WHOOP data is from yesterday.", why(1).summary)
        XCTAssertEqual("Plan pending — your newest WHOOP data is from 3 days ago.", why(3).summary)
        XCTAssertEqual("Here's a gentle holding plan until a new cycle arrives.", why(1).conclusion)
        for line in [why(1).summary, why(1).conclusion] + why(1).reasons { XCTAssertFalse(line.contains("72") || line.contains("%"), line) }
        let ahead = explain(ReadinessSnapshot(dateEpochDay: day, recoveryScore: 60, isStale: true), .pending(reason: .stale, lastCycleEpochDay: day + 1))
        XCTAssertEqual("Plan pending — your newest WHOOP data is dated after today.", ahead.summary)
    }

    func testNoDataInvitesAnImport() {
        let why = explain(.pending(reason: .noData, lastCycleEpochDay: nil))
        XCTAssertEqual("No WHOOP data yet.", why.summary)
        XCTAssertEqual(["Import your WHOOP export to see your recovery each morning."], why.reasons)
    }
}
