import XCTest
@testable import SpartanKit

/// Port of Android's `MetricGlossaryTest`: plain words for each reading, and an honest trend.
final class MetricGlossaryTests: XCTestCase {
    private let day0 = epochDay(2026, 10, 1)

    private func signal(_ metric: MetricType, _ values: [Double]) -> Signal {
        Signal(metric: metric, latest: values.last ?? 0, history: values, normalLow: nil, normalHigh: nil, position: .learning)
    }

    private func dated(_ metric: MetricType, _ readings: [(Int, Double)]) -> Signal {
        Signal(metric: metric, latest: readings.last?.1 ?? 0, history: readings.map { $0.1 }, normalLow: nil, normalHigh: nil,
               position: .learning, dates: readings.map { day0 + $0.0 })
    }

    func testTheSevenDailySignalsEachHaveSafeWords() throws {
        XCTAssertEqual([.recoveryScore, .hrvRmssd, .restingHeartRate, .sleepPerformance, .sleepDebt, .dayStrain, .respiratoryRate], MetricGlossary.coachedMetrics)
        for metric in MetricGlossary.coachedMetrics {
            let entry = try XCTUnwrap(MetricGlossary.entry(metric))
            for line in [entry.name, entry.sentence, entry.showAlongside, entry.populationNote].compactMap({ $0 }) {
                XCTAssertFalse(line.isEmpty)
                XCTAssertTrue(SafetyEngine().validateCopy(line), line)
            }
            XCTAssertFalse(entry.sentence.contains("8 hours"), entry.sentence)
        }
        let hrv = try XCTUnwrap(MetricGlossary.entry(.hrvRmssd))
        XCTAssertFalse(hrv.hasPopulationGrade)
        XCTAssertNil(hrv.sentence.rangeOfCharacter(from: .decimalDigits))
        XCTAssertNil(MetricGlossary.entry(.energyKcal))
    }

    func testATrendNeedsFourReadingsAndMoreThanThreePercent() {
        func trend(_ metric: MetricType, _ values: [Double], _ window: Int = 7) -> Trend { MetricGlossary.trend(signal(metric, values), window: window) }
        XCTAssertEqual(.learning, trend(.hrvRmssd, []))
        XCTAssertEqual(.learning, trend(.hrvRmssd, [40, 60, 80]))
        XCTAssertEqual(.rising, trend(.hrvRmssd, [40, 40, 80, 80]))
        XCTAssertEqual(.learning, trend(.hrvRmssd, [40, 40, 40, 80, 80, 80], 3))
        XCTAssertEqual(.learning, trend(.hrvRmssd, [40, 40, 40, 80, 80, 80], -2))
        XCTAssertEqual(.rising, trend(.hrvRmssd, [60, 60, 60, 61, 62, 62, 62]))
        XCTAssertEqual(.falling, trend(.restingHeartRate, [62, 62, 62, 61, 58, 58, 58]))
        XCTAssertEqual(.steady, trend(.hrvRmssd, [60, 60, 60, 60, 61, 61, 61]))
        XCTAssertEqual(.steady, trend(.recoveryScore, [50, 50, 50, 99, 50, 50, 50]))
        // Near zero, the metric's own floor sets the threshold.
        XCTAssertEqual(.rising, trend(.dayStrain, [0, 0, 0.15, 0.15]))
        XCTAssertEqual(.steady, trend(.sleepDebt, [0, 0, 0.2, 0.2]))
        XCTAssertEqual(.rising, trend(.sleepDebt, [0, 0, 0.3, 0.3]))
    }

    func testAWindowIsDaysWhenThereAreDates() {
        let s = dated(.hrvRmssd, [(0, 80), (1, 80), (2, 80), (10, 60), (11, 60), (12, 60), (13, 60)])
        XCTAssertEqual(.steady, MetricGlossary.trend(s))
        XCTAssertEqual(4, MetricGlossary.trendSpanDays(s))
        XCTAssertEqual(.falling, MetricGlossary.trend(s, window: 14))
        XCTAssertEqual(14, MetricGlossary.trendSpanDays(s, window: 14))
        XCTAssertEqual(0, MetricGlossary.trendSpanDays(s, window: -3))
    }

    func testTheTwoGroupsAreSplitByCount() throws {
        let six = dated(.recoveryScore, [(0, 62), (1, 72), (2, 65), (3, 31), (5, 58), (6, 82)])
        let halves = try XCTUnwrap(MetricGlossary.trendHalves(six))
        XCTAssertEqual(199.0 / 3, halves.earlierAverage, accuracy: 1e-9)
        XCTAssertEqual(57, halves.laterAverage, accuracy: 1e-9)
        XCTAssertFalse(halves.middleLeftOut)
        let five = try XCTUnwrap(MetricGlossary.trendHalves(dated(.recoveryScore, [(1, 72), (2, 65), (3, 31), (5, 58), (6, 82)])))
        XCTAssertEqual(2, five.perGroup)
        XCTAssertTrue(five.middleLeftOut)
        XCTAssertEqual(.steady, five.direction)
        XCTAssertNil(MetricGlossary.trendHalves(signal(.hrvRmssd, [40, 60, 80])))
    }

    func testYesterdayIsOnlyTheDayBefore() {
        let daily = dated(.hrvRmssd, [(4, 55), (5, 60), (6, 72)])
        XCTAssertEqual(60, MetricGlossary.previousValue(daily))
        XCTAssertTrue(MetricGlossary.previousIsYesterday(daily))
        XCTAssertFalse(MetricGlossary.previousIsYesterday(dated(.hrvRmssd, [(3, 55), (4, 60), (6, 72)])))
        XCTAssertNil(MetricGlossary.previousValue(signal(.hrvRmssd, [72])))
        // Dates that do not match the history are ignored.
        let odd = Signal(metric: .hrvRmssd, latest: 80, history: [40, 40, 80, 80], normalLow: nil, normalHigh: nil, position: .learning, dates: [day0])
        XCTAssertEqual(.rising, MetricGlossary.trend(odd))
        XCTAssertNil(MetricGlossary.previousDate(odd))
    }
}
