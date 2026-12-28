import XCTest
@testable import SpartanKit

/// Port of Android's `GoalPlanningTest`: presets, safe drafts and the week they lead to.
final class GoalPlanningTests: XCTestCase {
    private let today = 20_000

    private func goal(_ draft: GoalDraft) -> Goal {
        Goal(id: "g", type: draft.preset.goalType, targetValue: draft.targetValue, baselineValue: draft.baselineDisplayValue,
             startEpochDay: today, targetEpochDay: today + draft.weeks * 7)
    }

    private func sleep(_ usual: Double?, target: Double? = nil, weeks: Int? = nil) -> GoalDraft {
        GoalPlanning.draft(.sleepBetter, baselines: GoalBaselines(sleepPerformancePercent: usual), targetDisplayValue: target, weeks: weeks)
    }

    func testPresetsMapOneToOneOntoGoalTypes() {
        for preset in GoalPreset.allCases { XCTAssertEqual(preset, GoalPreset.forGoalType(preset.goalType)) }
        XCTAssertNil(GoalPreset.forGoalType(.weightLoss))
        XCTAssertEqual(["Sleep better", "Get fitter", "Feel steadier", "Recover well"], GoalPreset.allCases.map { $0.label })
        XCTAssertTrue(PlanConstraints().isEmpty)
        XCTAssertFalse(PlanConstraints(avoid: [.breathwork]).isEmpty)
        XCTAssertTrue(GoalPlanning.conflicts(.feelSteadier, PlanConstraints(avoid: [.breathwork])))
        XCTAssertFalse(GoalPlanning.conflicts(.sleepBetter, PlanConstraints(avoid: [.breathwork])))
    }

    func testBaselinesStayUnknownUntilThereIsData() {
        XCTAssertEqual(GoalBaselines(), GoalPlanning.baselines(readings: [], logs: [], calmSessionsLast28Days: 0, todayEpochDay: today))
        let log = WorkoutLog(type: .mobility, completedAtEpochDay: today - 2, plannedMinutes: 25, completedMinutes: 25, rpe: 4, painFlag: false)
        let one = GoalPlanning.baselines(readings: [], logs: [log], calmSessionsLast28Days: 0, todayEpochDay: today)
        XCTAssertEqual(0, one.trainingSessionsPerWeek)
        XCTAssertEqual(0.25, one.recoverySessionsPerWeek)
        XCTAssertNil(one.calmSessionsPerWeek)
    }

    func testSleepDraftAimsForTheNextChoiceAboveTheUsual() {
        let d = sleep(78)
        XCTAssertEqual(85, d.targetDisplayValue)
        XCTAssertEqual("Get 85% of the sleep you need on most nights, up from your usual 78%, and review in 2 weeks.", d.smartSentence)
        for (usual, target) in [(60.0, 70.0), (70, 85), (85, 100), (97.5, 100), (100, 100)] { XCTAssertEqual(target, sleep(usual).targetDisplayValue) }
        XCTAssertEqual(4, sleep(60).weeks)
        XCTAssertEqual(6, sleep(78, target: 120, weeks: 3).weeks)
        XCTAssertEqual(79, sleep(78, target: 50).targetDisplayValue)
        XCTAssertEqual(85, sleep(78, target: .nan).targetDisplayValue)
        XCTAssertEqual("Get 100% of the sleep you need on most nights, keeping up your usual 100%, and review in 2 weeks.", sleep(100).smartSentence)
        XCTAssertTrue(sleep(nil).smartSentence.contains("about 13% above your starting average"))
    }

    func testTheSavedGoalReadsAsTheTargetThatWasOffered() {
        XCTAssertEqual(85, GoalPlanning.sleepTargetPercent(goal(sleep(75))) ?? 0, accuracy: 1e-9)
        XCTAssertEqual(100, GoalPlanning.sleepTargetPercent(goal(sleep(99))) ?? 0, accuracy: 1e-9)
        XCTAssertNil(GoalPlanning.sleepTargetPercent(goal(sleep(nil))))
    }

    func testSessionDraftsStartFromTheUsual() {
        func fitter(_ usual: Double?, _ target: Double? = nil) -> String {
            GoalPlanning.draft(.getFitter, baselines: GoalBaselines(trainingSessionsPerWeek: usual), targetDisplayValue: target).smartSentence
        }
        XCTAssertEqual("Do 3 cardio or strength sessions a week, one more than your usual 2, and review in 4 weeks.", fitter(1.75))
        XCTAssertEqual("Do 2 cardio or strength sessions a week, a gentle start, and review in 4 weeks.", fitter(0))
        XCTAssertEqual("Do 1 cardio or strength session a week and review in 4 weeks.", fitter(nil, 0.4))
        XCTAssertTrue(fitter(20).contains(", 14 fewer than your usual 20 to leave room for rest,"))
        func steadier(_ target: Double) -> String {
            GoalPlanning.draft(.feelSteadier, baselines: GoalBaselines(), targetDisplayValue: target).smartSentence
        }
        XCTAssertEqual("Do a 5-minute breathing session once a week and review in 3 weeks.", steadier(1))
        XCTAssertEqual("Do a 5-minute breathing session twice a week and review in 3 weeks.", steadier(2))
        XCTAssertEqual("Do a 5-minute breathing session 7 times a week and review in 3 weeks.", steadier(10))
    }

    func testEveryDraftIsSafeForAnyInput() {
        let usuals: [Double?] = [nil, .nan, -5, 0, 0.5, 1, 3.4, 50, 69.5, 78, 99.5, 100, 150, 1e12]
        let targets: [Double?] = [nil, .nan, .infinity, -.infinity, -10, 0, 1, 6.5, 50, 85, 100, 1000]
        for preset in GoalPreset.allCases {
            for usual in usuals {
                let base = GoalBaselines(sleepPerformancePercent: usual, sleepHours: 7, trainingSessionsPerWeek: usual, calmSessionsPerWeek: usual, recoverySessionsPerWeek: usual)
                for target in targets {
                    for weeks in [nil, -1, 0, 1, 5, 100] as [Int?] {
                        let d = GoalPlanning.draft(preset, baselines: base, targetDisplayValue: target, weeks: weeks)
                        guard case .ok = GoalEngine.validate(goal(d)) else { XCTAssertTrue(false, "\(preset) \(String(describing: usual)) \(String(describing: target))"); continue }
                        XCTAssertTrue(d.weeks >= 2)
                        XCTAssertTrue(SafetyEngine().validateCopy(d.smartSentence), d.smartSentence)
                        let week = GoalPlanning.preview(d, PlanConstraints(minutesPerDay: 10, bedtimeMinute: 1350, avoid: Set(AvoidOption.allCases)))
                        XCTAssertTrue(SafetyEngine().validateCopy(week.summary), week.summary)
                    }
                }
            }
        }
    }

    func testTheWeeklyReviewComesOnceAWeek() {
        let g = goal(sleep(78))
        XCTAssertFalse(GoalPlanning.isWeeklyReviewDue(nil, lastReviewEpochDay: nil, todayEpochDay: today))
        XCTAssertFalse(GoalPlanning.isWeeklyReviewDue(g, lastReviewEpochDay: nil, todayEpochDay: today + 6))
        XCTAssertTrue(GoalPlanning.isWeeklyReviewDue(g, lastReviewEpochDay: nil, todayEpochDay: today + 7))
        XCTAssertFalse(GoalPlanning.isWeeklyReviewDue(g, lastReviewEpochDay: today + 7, todayEpochDay: today + 9))
    }
}
