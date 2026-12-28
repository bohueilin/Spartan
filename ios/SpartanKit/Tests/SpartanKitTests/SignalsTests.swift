import XCTest
@testable import SpartanKit

/// Port of Android's `SignalsTest`: the user's own range, the action playbook, sleep need and bedtime.
final class SignalsTests: XCTestCase {
    private let safety = SafetyEngine()
    private let day0 = epochDay(2026, 10, 1)

    /// One reading per day, oldest first.
    private func series(_ type: MetricType, _ values: [Double]) -> [MetricReading] {
        values.enumerated().map { MetricReading(type: type, value: $1, recordedAtEpochDay: day0 + $0) }
    }

    func testNoReadingsMeansNoSignalAndLittleHistoryIsStillLearning() throws {
        XCTAssertNil(SignalEngine.signal(.hrvRmssd, []))
        XCTAssertTrue(SignalEngine.signals([]).isEmpty)
        let s = try XCTUnwrap(SignalEngine.signal(.hrvRmssd, series(.hrvRmssd, [60, 62, 64, 66, 40])))
        XCTAssertEqual(.learning, s.position)
        XCTAssertNil(s.normalLow)
        XCTAssertEqual(4, s.baselineDays)
    }

    func testYourUsualHoldsEightInTenOfPriorDays() throws {
        let month = (1...30).map(Double.init)
        let s = try XCTUnwrap(SignalEngine.signal(.hrvRmssd, series(.hrvRmssd, month + [15])))
        let low = try XCTUnwrap(s.normalLow), high = try XCTUnwrap(s.normalHigh)
        XCTAssertEqual(24, month.filter { $0 >= low && $0 <= high }.count)
        XCTAssertEqual(.within, s.position)
        XCTAssertEqual(15, s.latest)
        // Prior 10...60: the 10th percentile sits at rank 0.5, the 90th at rank 4.5.
        let r = try XCTUnwrap(SignalEngine.signal(.recoveryScore, series(.recoveryScore, [10, 20, 30, 40, 50, 60, 35])))
        XCTAssertEqual(15, r.normalLow ?? 0, accuracy: 1e-9)
        XCTAssertEqual(55, r.normalHigh ?? 0, accuracy: 1e-9)
    }

    func testAboveAndBelowAreADirectionWhicheverWayIsHealthy() {
        for metric in [MetricType.hrvRmssd, .restingHeartRate, .respiratoryRate, .dayStrain] {
            XCTAssertEqual(.above, SignalEngine.signal(metric, series(metric, [60, 62, 64, 66, 68, 80]))?.position)
            XCTAssertEqual(.below, SignalEngine.signal(metric, series(metric, [60, 62, 64, 66, 68, 40]))?.position)
        }
    }

    func testHistoryIsCappedToAMonthPlusTodayAndDatesFollowTheReadings() throws {
        let long = try XCTUnwrap(SignalEngine.signal(.hrvRmssd, series(.hrvRmssd, (0..<45).map { 50 + Double($0) })))
        XCTAssertEqual(31, long.history.count)
        XCTAssertEqual(day0 + 14, long.dates.first)
        XCTAssertEqual(day0 + 44, long.dates.last)
        // Out of order, with gaps and an empty entry: the dates say so, oldest first.
        let gaps = [(4, 61.0), (0, 55.0), (3, 58.0)].map { MetricReading(type: .hrvRmssd, value: $0.1, recordedAtEpochDay: day0 + $0.0) }
            + [MetricReading(type: .hrvRmssd, value: nil, recordedAtEpochDay: day0 + 5)]
        let s = try XCTUnwrap(SignalEngine.signal(.hrvRmssd, gaps))
        XCTAssertEqual([55, 58, 61], s.history)
        XCTAssertEqual([day0, day0 + 3, day0 + 4], s.dates)
        XCTAssertEqual([.recoveryScore, .dayStrain], SignalEngine.signals(series(.dayStrain, [10]) + series(.recoveryScore, [50])).map { $0.metric })
    }

    func testEveryActionIsSafeAndClaimsNothingAboutTheBody() {
        let claims = "\\b(lifts?|raises?|boosts?|lowers?|improves?|protects?|anchors?|supports?)\\b|rest-and-recover|nervous system|circulation|body clock|deep sleep|dehydration|fuel|long-term health|most reliable|sleep deeper"
        for metric in MetricType.allCases {
            let actions = ActionPlaybook.forMetric(metric)
            XCTAssertFalse(actions.isEmpty, "\(metric)")
            for action in actions {
                for line in [action.title, action.why] + action.steps { XCTAssertTrue(safety.validateCopy(line), line) }
                XCTAssertTrue(action.minutes > 0)
                XCTAssertNil(action.why.range(of: claims, options: [.regularExpression, .caseInsensitive]), action.why)
            }
        }
    }

    func testFirstActionsNeverRepeatAcrossTheCards() {
        let picks = ActionPlaybook.uniqueFirstActions(SignalEngine.daily)
        XCTAssertEqual(picks.count, Set(picks.values.map { $0.key }).count)
        XCTAssertEqual("wind-down", picks[.sleepPerformance]?.key)
        XCTAssertEqual("caffeine-cutoff", picks[.sleepDebt]?.key)
        XCTAssertEqual("breathing", picks[.hrvRmssd]?.key)
        XCTAssertEqual("hydrate", picks[.restingHeartRate]?.key)
        XCTAssertNil(picks[.respiratoryRate])
        // Order decides who keeps a shared action, and a metric given twice keeps its first.
        XCTAssertEqual("wind-down", ActionPlaybook.uniqueFirstActions([.sleepDebt, .sleepPerformance])[.sleepDebt]?.key)
        let twice = ActionPlaybook.uniqueFirstActions([.hrvRmssd, .hrvRmssd, .respiratoryRate])
        XCTAssertEqual("breathing", twice[.hrvRmssd]?.key)
        XCTAssertEqual("hydrate", twice[.respiratoryRate]?.key)
    }

    func testAnActionBecomesAStablePlanItemAndIsKnownByTitleOrId() throws {
        let action = try XCTUnwrap(ActionPlaybook.forMetric(.hrvRmssd).first)
        let item = ActionPlaybook.toActivity(action, metric: .hrvRmssd, dayEpoch: 20_000)
        XCTAssertEqual("20000:add:\(action.key)", item.id)
        XCTAssertEqual(ActionPlaybook.userAddedRule, item.ruleId)
        XCTAssertEqual(action.steps, item.instructions)
        func plan(_ id: String, _ title: String) -> [DailyActivity] {
            [DailyActivity(id: id, title: title, category: .sleep, priority: .recommended, whyItMatters: "why", estimatedMinutes: 5,
                           intensity: .rest, bestTimeOfDay: .evening, ruleId: "R")]
        }
        XCTAssertTrue(ActionPlaybook.isPlanned(action, today: plan("1:x", action.title.uppercased())))
        XCTAssertTrue(ActionPlaybook.isPlanned(action, today: plan("1:add:\(action.key)", "renamed")))
        XCTAssertFalse(ActionPlaybook.isPlanned(action, today: plan("1:hydration", "Drink a glass of water")))
    }

    func testSleepNeedIsNeverInvented() {
        XCTAssertEqual(7 / 0.85, SleepNeed.neededHours(sleptHours: 7, performancePercent: 85) ?? 0, accuracy: 1e-9)
        // At WHOOP's 100% cap the need is only known to be at most the hours slept.
        let unknown: [(Double?, Int?)] = [(9.75, 100), (8.25, 110), (nil, 85), (7, nil), (0, 85), (-1, 85), (7, 0), (7, -10), (.nan, 85), (7, 40), (3, 90)]
        for (slept, performance) in unknown { XCTAssertNil(SleepNeed.neededHours(sleptHours: slept, performancePercent: performance)) }
        XCTAssertEqual(4, SleepNeed.neededHours(sleptHours: 2, performancePercent: 50) ?? 0, accuracy: 1e-9)
        XCTAssertEqual(14, SleepNeed.neededHours(sleptHours: 7, performancePercent: 50) ?? 0, accuracy: 1e-9)

        func night(_ need: Double?, performance: Int = 85) -> WhoopSnapshot {
            WhoopSnapshot(dateEpochDay: 1, sleepPerformance: performance, sleepDurationHours: 7, sleepNeedHours: need)
        }
        // WHOOP's own figure wins, unless it is implausible.
        XCTAssertEqual(8.5, SleepNeed.forSnapshot(night(8.5)))
        XCTAssertEqual(7.9, SleepNeed.forSnapshot(night(7.9, performance: 100)))
        for bad in [nil, 20, 0, Double.nan] as [Double?] { XCTAssertEqual(7 / 0.85, SleepNeed.forSnapshot(night(bad)) ?? 0, accuracy: 1e-9) }
        XCTAssertNil(SleepNeed.forSnapshot(nil))
        XCTAssertNil(SleepNeed.forSnapshot(WhoopSnapshot(dateEpochDay: 1, sleepNeedHours: 30)))
    }

    private func tonight(_ wake: Int?, _ debt: Double?, _ need: Double?, bed: Int? = nil, up: Int? = nil) -> BedtimePlan? {
        SleepPlanner.tonight(wakeMinuteOfDay: wake, sleepDebtHours: debt, needHours: need, userBedtimeMinute: bed, userWakeMinute: up)
    }

    func testLightsOutComesFromTheUsersOwnNeed() throws {
        XCTAssertNil(tonight(nil, nil, nil))
        XCTAssertNil(tonight(7 * 60, 1, nil))
        XCTAssertNil(tonight(nil, 0, 8))
        let plan = try XCTUnwrap(tonight(7 * 60, 0, 8 + 10.0 / 60))
        XCTAssertEqual(22 * 60 + 50, plan.lightsOutMinute)
        XCTAssertEqual(22 * 60 + 5, plan.windDownMinute)
        XCTAssertFalse(plan.fromUserBedtime)
        // WHOOP's need already counts debt, so it is shown and never added again.
        let debt = try XCTUnwrap(tonight(7 * 60, 1.8, 8))
        XCTAssertEqual(23 * 60, debt.lightsOutMinute)
        XCTAssertEqual(1.8, debt.debtHours)
        XCTAssertEqual(22 * 60, tonight(7 * 60, 0, 8, up: 6 * 60)?.lightsOutMinute)
        XCTAssertEqual(22 * 60, tonight(nil, 0, 8, up: 6 * 60)?.lightsOutMinute)
        let rounded = try XCTUnwrap(tonight(7 * 60 + 3, -2, 8))
        XCTAssertEqual(23 * 60, rounded.lightsOutMinute)
        XCTAssertEqual(0, rounded.debtHours)
    }

    func testTheUsersBedtimeWins() throws {
        let plan = try XCTUnwrap(tonight(7 * 60, 0.4, 8, bed: 23 * 60 + 30))
        XCTAssertTrue(plan.fromUserBedtime)
        XCTAssertEqual(23 * 60 + 30, plan.lightsOutMinute)
        XCTAssertEqual(7.5, plan.sleepHours ?? 0, accuracy: 1e-9)
        XCTAssertEqual(8, plan.needHours)
        XCTAssertEqual(22 * 60 + 30, tonight(7 * 60, 1.2, nil, bed: 22 * 60 + 33)?.lightsOutMinute)
        // A bedtime equal to the wake time is no night at all: no hours claimed.
        let none = try XCTUnwrap(tonight(7 * 60, nil, nil, bed: 7 * 60))
        XCTAssertNil(none.sleepHours)
        XCTAssertEqual(23 * 60 + 35, tonight(nil, nil, nil, bed: 20)?.windDownMinute)
    }

    func testPastLightsOutCoversTheNightButNotTheNextDay() throws {
        let plan = try XCTUnwrap(tonight(7 * 60, 0, 8))
        for (minute, past) in [(22 * 60, false), (23 * 60, false), (23 * 60 + 30, true), (2 * 60, true), (9 * 60, false)] {
            XCTAssertEqual(past, SleepPlanner.isPastLightsOut(plan, nowMinuteOfDay: minute), "\(minute)")
        }
    }
}
