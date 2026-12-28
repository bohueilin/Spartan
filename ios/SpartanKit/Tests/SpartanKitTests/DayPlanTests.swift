import XCTest
@testable import SpartanKit

/// Ports of Android's `DayOrderTest` and `DailyPlanSyncCarryForwardTest`: the order the day is read
/// in, and when a saved plan gives way to a new one.
final class DayPlanTests: XCTestCase {
    private let day = 20_000

    private func step(_ id: String, _ time: TimeOfDay, _ priority: ActivityPriority = .recommended, rule: String = "r",
                      category: ActivityCategory = .movement, status: ActivityStatus = .planned) -> DailyActivity {
        DailyActivity(id: id, title: id, category: category, priority: priority, whyItMatters: "", estimatedMinutes: 5,
                      intensity: .easy, bestTimeOfDay: time, status: status, ruleId: rule)
    }

    private func order(_ plan: [DailyActivity]) -> [String] { plan.inDayOrder().map { $0.id } }

    func testTheDayReadsFromMorningToLightsOut() {
        let plan = [
            step("bed", .evening, .required, rule: RuleIds.sleepAnchor), step("breathe", .evening), step("any", .anytime),
            step("walk", .midday), step("water", .morning, .optional), step("loosen", .morning, .required),
        ]
        XCTAssertEqual(["loosen", "water", "walk", "any", "breathe", "bed"], order(plan))
        XCTAssertEqual(["b", "a"], order([step("b", .morning), step("a", .morning)]))
        let guidance = [step("walk", .morning), step("gentle", .midday, .required, rule: RuleIds.painDeload),
                        step("check-in", .anytime, .required, rule: RuleIds.clinicianReferral)]
        XCTAssertEqual("walk", order(guidance).last)
        XCTAssertEqual("gentle", [step("gentle", .morning, rule: RuleIds.painDeload), step("breathe", .evening)].nextOpen(minuteOfDay: 20 * 60)?.id)
    }

    func testTheNextStepBelongsToNowAndAMissedMorningIsNeverLost() {
        var plan = [step("loosen", .morning), step("walk", .midday), step("cardio", .afternoon), step("water", .anytime), step("breathe", .evening)]
        func at(_ hour: Int) -> String? { plan.nextOpen(minuteOfDay: hour * 60)?.id }
        XCTAssertEqual(["loosen", "walk", "cardio", "water"], [8, 12, 15, 19].map { at($0) ?? "" })
        plan[3].status = .done
        plan[4].status = .done
        XCTAssertEqual("walk", at(19))
        plan[1].status = .done
        plan[2].status = .done
        XCTAssertEqual("loosen", at(19))
        plan[0].status = .skipped
        XCTAssertNil(at(19))
    }

    func testBedtimeWaitsForEverythingElseAndWaterForASession() {
        let evening = [step("walk", .midday), step("breathe", .evening), step("bed", .evening, rule: RuleIds.sleepAnchor)]
        XCTAssertEqual("walk", evening.nextOpen(minuteOfDay: 15 * 60)?.id)
        XCTAssertEqual("breathe", evening.nextOpen(minuteOfDay: 21 * 60)?.id)
        XCTAssertEqual("bed", Array(evening.dropFirst(2)).nextOpen(minuteOfDay: 9 * 60)?.id)
        let water = step("water", .anytime, .optional, rule: RuleIds.hydrationBaseline)
        let daylight = step("daylight", .morning), strength = step("strength", .afternoon, category: .strength)
        XCTAssertEqual("strength", [daylight, strength, water].nextOpen(minuteOfDay: 19 * 60)?.id)
        XCTAssertEqual("water", [daylight, water].nextOpen(minuteOfDay: 19 * 60)?.id)
    }

    func testTodaysSessionsAreTheOnesTodayShowsAtEveryScore() {
        func sessions(_ score: Int?, pain: Bool = false) -> [String] {
            CoachingEngine().buildPlan(
                readiness: ReadinessSnapshot(dateEpochDay: 1, recoveryScore: score, band: .fromRecovery(score), isStale: score == nil),
                options: CoachingOptions(painFlag: pain)
            ).activities.todaysSessions().map { "\($0.title) \($0.estimatedMinutes)" }
        }
        for score in 0...100 {
            let expected = score >= 67 ? ["Strength session 35"] : score >= 50 ? ["Steady cardio 25"]
                : ["Loosen hips and shoulders 10", "Take an easy walk 15"]
            XCTAssertEqual(expected, sessions(score), "recovery \(score)")
            XCTAssertEqual(["Gentle, pain-free movement only 10"], sessions(score, pain: true), "pain at \(score)")
        }
        XCTAssertEqual(["Ease in with gentle movement 10"], sessions(nil))
    }

    private func readiness(_ cycle: Int, score: Int? = 80) -> ReadinessSnapshot {
        .from(today: WhoopSnapshot(dateEpochDay: cycle, recoveryScore: score))
    }

    func testOlderDataIsCarriedToTheDayAndMarkedStaleAndLaterDataIsClamped() {
        XCTAssertEqual(readiness(day), DayPlanner.carryForward(readiness(day), to: day))
        let old = DayPlanner.carryForward(readiness(day - 5), to: day)
        XCTAssertEqual(day, old.dateEpochDay)
        XCTAssertTrue(old.isStale)
        XCTAssertEqual(day - 5, old.cycleEpochDay)
        let ahead = DayPlanner.carryForward(readiness(day + 1), to: day)
        XCTAssertFalse(ahead.isStale)
        XCTAssertEqual(day + 1, ahead.cycleEpochDay)
        XCTAssertTrue(CoachingEngine().buildPlan(readiness: ahead).activities.allSatisfy { $0.id.hasPrefix("20000:") })
    }

    func testAnOlderNightIsNotLastNight() {
        let night = WhoopSnapshot(dateEpochDay: day, sleepPerformance: 80, sleepDurationHours: 6, sleepDebtHours: 2, wakeMinuteOfDay: 360)
        XCTAssertEqual(night, DayPlanner.lastNight(night, day: day))
        XCTAssertNil(DayPlanner.lastNight(night, day: day + 1))
        XCTAssertNil(DayPlanner.tonight(nil, PlanConstraints()))
        XCTAssertEqual(0, DayPlanner.tonight(nil, PlanConstraints(bedtimeMinute: 22 * 60 + 30))?.debtHours)
    }

    func testAHoldingPlanGivesWayOnceTodaysScoreArrives() {
        let holding = CoachingEngine().buildPlan(readiness: DayPlanner.carryForward(readiness(day - 1), to: day))
        let fresh = CoachingEngine().buildPlan(readiness: readiness(day))
        func replaces(_ saved: [DailyActivity], _ r: ReadinessSnapshot) -> Bool { DayPlanner.replacesHoldingPlan(saved: saved, readiness: r, plan: fresh) }
        XCTAssertTrue(replaces(holding.activities, readiness(day)))
        XCTAssertFalse(replaces(holding.activities, DayPlanner.carryForward(readiness(day - 1), to: day)))
        XCTAssertFalse(replaces(holding.activities, readiness(day, score: nil)))
        XCTAssertFalse(replaces([], readiness(day)))
        XCTAssertFalse(replaces(fresh.activities, readiness(day)))
        // A stand-in already done is history: it lets today's plan in once, then never again.
        var done = holding.activities
        for i in done.indices where done[i].ruleId == RuleIds.staleDataFallback { done[i].status = .done }
        XCTAssertTrue(replaces(done, readiness(day)))
        XCTAssertFalse(replaces(done.filter { $0.status == .done } + fresh.activities, readiness(day)))
    }

    func testPainEasesThreeDaysThenLifts() {
        func log(_ ago: Int, pain: Bool = true) -> WorkoutLog {
            WorkoutLog(type: .zone2, completedAtEpochDay: day - ago, plannedMinutes: 25, completedMinutes: 25, rpe: 4, painFlag: pain)
        }
        XCTAssertTrue(DayPlanner.hasRecentPain([log(0)], day: day))
        XCTAssertTrue(DayPlanner.hasRecentPain([log(3)], day: day))
        XCTAssertFalse(DayPlanner.hasRecentPain([log(4), log(-1), log(0, pain: false)], day: day))
        XCTAssertEqual([RuleIds.painDeload], DayPlanner.painOnly(day: day, constraints: PlanConstraints()).map { $0.ruleId })
    }
}
